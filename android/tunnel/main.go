// libv2pherssh.so: v2pher's SSH helper for Android. It connects to an SSH server and offers a
// SOCKS5 proxy on this device, as "ssh -D" does, so that the Xray core reaches the SSH server
// through an ordinary SOCKS outbound. See README.md.
package main

import (
	"errors"
	"flag"
	"fmt"
	"io"
	"net"
	"os"
	"os/signal"
	"strconv"
	"strings"
	"sync"
	"syscall"
	"time"

	"golang.org/x/crypto/ssh"
)

// Where the secrets come from: never the command line, which every program on the device can read.
const (
	envPassword   = "V2PHER_SSH_PASSWORD"
	envPassphrase = "V2PHER_SSH_KEY_PASSPHRASE"
)

// What the program ends with. A network failure never ends it.
const (
	exitFailure = 1 // the local port cannot be listened on
	exitUsage   = 2 // the arguments, the private key or its passphrase are wrong
	exitAuth    = 3 // the server refused the user, password or key
	exitHostKey = 4 // the server's host key is not an accepted one
)

const usage = "usage: libv2pherssh.so --listen 127.0.0.1:<port> --server <host>:<port> --user <name> [--key-file <path>] [--host-key <fingerprint or public key>]..."

type options struct {
	listen   string
	server   string
	user     string
	keyFile  string
	hostKeys []string
}

// stringList is an option that may be given several times.
type stringList []string

func (l *stringList) String() string {
	if l == nil {
		return ""
	}
	return strings.Join(*l, ",")
}

func (l *stringList) Set(value string) error {
	*l = append(*l, value)
	return nil
}

func parseArgs(args []string) (*options, error) {
	flags := flag.NewFlagSet("libv2pherssh.so", flag.ContinueOnError)
	flags.SetOutput(io.Discard)
	flags.Usage = func() {}

	parsed := &options{}
	var hostKeys stringList
	flags.StringVar(&parsed.listen, "listen", "", "")
	flags.StringVar(&parsed.server, "server", "", "")
	flags.StringVar(&parsed.user, "user", "", "")
	flags.StringVar(&parsed.keyFile, "key-file", "", "")
	flags.Var(&hostKeys, "host-key", "")
	if err := flags.Parse(args); err != nil {
		return nil, err
	}
	if flags.NArg() > 0 {
		return nil, fmt.Errorf("unexpected argument %q", flags.Arg(0))
	}
	parsed.hostKeys = hostKeys

	if err := checkAddress("--listen", parsed.listen, true); err != nil {
		return nil, err
	}
	if err := checkAddress("--server", parsed.server, false); err != nil {
		return nil, err
	}
	if parsed.user == "" {
		return nil, errors.New("--user is needed")
	}
	return parsed, nil
}

// checkAddress: host:port, with a port that is a port number. Port 0 (any free port) makes
// sense only for listening.
func checkAddress(name string, value string, zeroPort bool) error {
	if value == "" {
		return fmt.Errorf("%s is needed", name)
	}
	host, portText, err := net.SplitHostPort(value)
	if err != nil {
		return fmt.Errorf("%s %q is not host:port", name, value)
	}
	port, err := strconv.Atoi(portText)
	if err != nil || port < 0 || port > 65535 || (port == 0 && !zeroPort) {
		return fmt.Errorf("%s %q has no valid port", name, value)
	}
	if host == "" && !zeroPort {
		return fmt.Errorf("%s %q has no host", name, value)
	}
	return nil
}

// authMethods builds the ways of signing in, in the order they are tried: the private key,
// the password, and the password again for a server that asks for it as a question
// ("keyboard-interactive"), as many do.
func authMethods(keyFile string, password string, passphrase string) ([]ssh.AuthMethod, error) {
	var methods []ssh.AuthMethod
	if keyFile != "" {
		signer, err := loadKey(keyFile, passphrase)
		if err != nil {
			return nil, err
		}
		methods = append(methods, ssh.PublicKeys(signer))
	}
	if password != "" {
		methods = append(methods, ssh.Password(password))
		methods = append(methods, ssh.KeyboardInteractive(
			func(_ string, _ string, questions []string, _ []bool) ([]string, error) {
				answers := make([]string, len(questions))
				for i := range answers {
					answers[i] = password
				}
				return answers, nil
			}))
	}
	return methods, nil
}

// loadKey reads a private key in PEM or OpenSSH form, with its passphrase when it has one.
func loadKey(path string, passphrase string) (ssh.Signer, error) {
	text, err := os.ReadFile(path)
	if err != nil {
		return nil, fmt.Errorf("cannot read the private key: %v", err)
	}
	signer, err := ssh.ParsePrivateKey(text)
	if err == nil {
		return signer, nil
	}
	var locked *ssh.PassphraseMissingError
	if !errors.As(err, &locked) {
		return nil, fmt.Errorf("the private key is not a PEM or OpenSSH private key: %v", err)
	}
	if passphrase == "" {
		return nil, errors.New("the private key is protected by a passphrase, and none was given")
	}
	signer, err = ssh.ParsePrivateKeyWithPassphrase(text, []byte(passphrase))
	if err != nil {
		return nil, errors.New("the passphrase does not open the private key")
	}
	return signer, nil
}

var logLock sync.Mutex

// logf writes one line to standard output, which the app shows in its log.
func logf(format string, values ...any) {
	line := oneLine(fmt.Sprintf(format, values...))
	logLock.Lock()
	defer logLock.Unlock()
	fmt.Fprintln(os.Stdout, line)
}

func oneLine(text string) string {
	return strings.Join(strings.Fields(text), " ")
}

// die writes the last line, the one the app shows to the user, and ends the program.
func die(code int, text string) {
	logf("error: %s", text)
	os.Exit(code)
}

func main() {
	parsed, err := parseArgs(os.Args[1:])
	if err != nil {
		logf("%s", usage)
		die(exitUsage, err.Error())
	}
	hostKeys, err := parseHostKeys(parsed.hostKeys)
	if err != nil {
		die(exitUsage, err.Error())
	}

	password := os.Getenv(envPassword)
	passphrase := os.Getenv(envPassphrase)
	_ = os.Unsetenv(envPassword)
	_ = os.Unsetenv(envPassphrase)
	auth, err := authMethods(parsed.keyFile, password, passphrase)
	if err != nil {
		die(exitUsage, err.Error())
	}

	// The port is open before the SSH server is reached, so that the core finds it at once; a
	// client that arrives early waits a little for the connection.
	listener, err := net.Listen("tcp", parsed.listen)
	if err != nil {
		die(exitFailure, fmt.Sprintf("cannot listen on %s: %v", parsed.listen, err))
	}
	logf("SOCKS5 proxy listening on %s", listener.Addr())

	sshTunnel := newTunnel(parsed.server, parsed.user, auth, hostKeys)
	go accept(listener, sshTunnel.dial)

	signals := make(chan os.Signal, 1)
	signal.Notify(signals, syscall.SIGTERM, os.Interrupt)
	go func() {
		<-signals
		logf("stopped")
		os.Exit(0)
	}()

	if fatal := sshTunnel.run(); fatal != nil {
		_ = listener.Close()
		die(fatal.code, fatal.text)
	}
}

// accept serves every client that connects to the local port.
func accept(listener net.Listener, dial dialFunc) {
	for {
		conn, err := listener.Accept()
		if err != nil {
			if errors.Is(err, net.ErrClosed) {
				return
			}
			// Out of file descriptors, most likely: wait for some to be given back.
			time.Sleep(200 * time.Millisecond)
			continue
		}
		go serveSocks(conn, dial)
	}
}
