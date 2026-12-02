package main

import (
	"bytes"
	"context"
	"errors"
	"fmt"
	"net"
	"strings"
	"sync"
	"time"

	"golang.org/x/crypto/ssh"
)

const (
	dialTimeout      = 15 * time.Second
	handshakeTimeout = 25 * time.Second
	// How often the server is asked whether it is still there, and how long it has to answer.
	keepaliveInterval = 30 * time.Second
	keepaliveTimeout  = 15 * time.Second
	// A SOCKS client that arrives while the SSH connection is being made waits this long for it.
	waitForServer = 10 * time.Second
	// How long the SSH server has to open one forwarded connection.
	channelTimeout = 20 * time.Second

	firstBackoff = 1 * time.Second
	maxBackoff   = 30 * time.Second

	// What the helper calls itself to the server: an OpenSSH client, as the desktop app's SSH
	// client does, rather than the library's own name.
	clientVersion = "SSH-2.0-OpenSSH_9.6"
)

// fatalError is a failure that trying again cannot cure; the program ends with its code.
type fatalError struct {
	code int
	text string
}

func (e *fatalError) Error() string { return e.text }

// tunnel keeps one connection to the SSH server and opens forwarded connections through it.
type tunnel struct {
	server   string
	user     string
	auth     []ssh.AuthMethod
	hostKeys *hostKeySet

	mu       sync.Mutex
	client   *ssh.Client
	changed  chan struct{} // closed, and replaced, whenever client changes
	accepted ssh.PublicKey // the key accepted at first sight, when none is given
	rejected string        // why the server's key was refused in the attempt under way
}

func newTunnel(server string, user string, auth []ssh.AuthMethod, hostKeys *hostKeySet) *tunnel {
	return &tunnel{
		server:   server,
		user:     user,
		auth:     auth,
		hostKeys: hostKeys,
		changed:  make(chan struct{}),
	}
}

// run connects, keeps the connection alive and connects again when it drops. It returns only
// with a failure that trying again cannot cure.
func (t *tunnel) run() *fatalError {
	backoff := firstBackoff
	for {
		logf("connecting to %s as %s", t.server, t.user)
		client, err := t.connect()
		if err != nil {
			if fatal := t.fatalFor(err); fatal != nil {
				return fatal
			}
			logf("cannot connect to %s: %v; trying again in %d s", t.server, err, int(backoff/time.Second))
			time.Sleep(backoff)
			backoff *= 2
			if backoff > maxBackoff {
				backoff = maxBackoff
			}
			continue
		}
		backoff = firstBackoff
		logf("connected to %s", t.server)
		t.setClient(client)

		reason := keepAlive(client)
		t.setClient(nil)
		_ = client.Close()
		logf("disconnected from %s: %v; connecting again", t.server, reason)
		time.Sleep(firstBackoff)
	}
}

// connect makes the TCP connection and the SSH handshake, authentication included.
func (t *tunnel) connect() (*ssh.Client, error) {
	t.mu.Lock()
	t.rejected = ""
	t.mu.Unlock()

	conn, err := net.DialTimeout("tcp", t.server, dialTimeout)
	if err != nil {
		return nil, err
	}
	if tcp, ok := conn.(*net.TCPConn); ok {
		_ = tcp.SetKeepAlive(true)
		_ = tcp.SetKeepAlivePeriod(keepaliveInterval)
	}
	// The handshake has no timeout of its own.
	_ = conn.SetDeadline(time.Now().Add(handshakeTimeout))
	config := &ssh.ClientConfig{
		User:              t.user,
		Auth:              t.auth,
		HostKeyCallback:   t.checkHostKey,
		HostKeyAlgorithms: t.hostKeys.algorithms(),
		ClientVersion:     clientVersion,
	}
	sshConn, channels, requests, err := ssh.NewClientConn(conn, t.server, config)
	if err != nil {
		_ = conn.Close()
		return nil, err
	}
	_ = conn.SetDeadline(time.Time{})
	return ssh.NewClient(sshConn, channels, requests), nil
}

// checkHostKey is asked by the handshake whether the server's key is to be trusted.
func (t *tunnel) checkHostKey(_ string, _ net.Addr, key ssh.PublicKey) error {
	shown := key.Type() + " " + ssh.FingerprintSHA256(key)
	t.mu.Lock()
	defer t.mu.Unlock()

	if !t.hostKeys.empty() {
		if t.hostKeys.matches(key) {
			return nil
		}
		t.rejected = "the server's host key (" + shown + ") is not one of the accepted host keys"
		return errors.New("host key refused")
	}
	if t.accepted == nil {
		t.accepted = key
		logf("no host key is set: accepted the server's host key %s", shown)
		return nil
	}
	if bytes.Equal(t.accepted.Marshal(), key.Marshal()) {
		return nil
	}
	t.rejected = "the server's host key changed to " + shown + " since this run first connected"
	return errors.New("host key refused")
}

// fatalFor tells a failure of the server's key or of authentication, which ends the program,
// from a failure of the network, which is tried again.
func (t *tunnel) fatalFor(err error) *fatalError {
	t.mu.Lock()
	rejected := t.rejected
	t.mu.Unlock()
	if rejected != "" {
		return &fatalError{exitHostKey, "host key check failed: " + rejected}
	}
	text := err.Error()
	if strings.Contains(text, "unable to authenticate") {
		how := "no password or private key was given"
		if len(t.auth) > 0 {
			how = "wrong password or private key, or the server does not allow this way of signing in"
		}
		return &fatalError{exitAuth, fmt.Sprintf("authentication failed for %s at %s: %s", t.user, t.server, how)}
	}
	if !t.hostKeys.empty() && strings.Contains(text, "no common algorithm for host key") {
		return &fatalError{exitHostKey, "host key check failed: the server has no host key of the kind of the accepted host keys"}
	}
	return nil
}

func (t *tunnel) setClient(client *ssh.Client) {
	t.mu.Lock()
	t.client = client
	close(t.changed)
	t.changed = make(chan struct{})
	t.mu.Unlock()
}

// currentClient is the SSH connection, waited for up to the given time when there is none.
func (t *tunnel) currentClient(wait time.Duration) *ssh.Client {
	deadline := time.NewTimer(wait)
	defer deadline.Stop()
	for {
		t.mu.Lock()
		client := t.client
		changed := t.changed
		t.mu.Unlock()
		if client != nil {
			return client
		}
		select {
		case <-changed:
		case <-deadline.C:
			return nil
		}
	}
}

// dial opens one forwarded connection: an SSH "direct-tcpip" channel to the address, which
// the SSH server resolves and connects to.
func (t *tunnel) dial(address string) (net.Conn, byte) {
	client := t.currentClient(waitForServer)
	if client == nil {
		return nil, replyGeneralFailure
	}
	ctx, cancel := context.WithTimeout(context.Background(), channelTimeout)
	defer cancel()
	conn, err := client.DialContext(ctx, "tcp", address)
	if err != nil {
		return nil, replyFor(err)
	}
	return conn, replySucceeded
}

// replyFor turns the SSH server's refusal to open a channel into the SOCKS reply nearest to it.
func replyFor(err error) byte {
	var refused *ssh.OpenChannelError
	if errors.As(err, &refused) {
		switch refused.Reason {
		case ssh.Prohibited:
			return replyNotAllowed
		case ssh.ConnectionFailed:
			return replyConnectionRefused
		}
		return replyGeneralFailure
	}
	if errors.Is(err, context.DeadlineExceeded) {
		return replyHostUnreachable
	}
	return replyGeneralFailure
}

// keepAlive asks the server at intervals whether it is still there, and returns why the
// connection ended.
func keepAlive(client *ssh.Client) error {
	closed := make(chan error, 1)
	go func() { closed <- client.Wait() }()

	ticker := time.NewTicker(keepaliveInterval)
	defer ticker.Stop()
	for {
		select {
		case err := <-closed:
			return endReason(err)
		case <-ticker.C:
		}

		answered := make(chan error, 1)
		go func() {
			_, _, err := client.SendRequest("keepalive@openssh.com", true, nil)
			answered <- err
		}()
		timeout := time.NewTimer(keepaliveTimeout)
		select {
		case err := <-closed:
			timeout.Stop()
			return endReason(err)
		case err := <-answered:
			timeout.Stop()
			if err != nil {
				return fmt.Errorf("the keepalive could not be sent: %w", err)
			}
		case <-timeout.C:
			return fmt.Errorf("the server did not answer for %d s", int(keepaliveTimeout/time.Second))
		}
	}
}

func endReason(err error) error {
	if err == nil {
		return errors.New("the server closed the connection")
	}
	return err
}
