package main

import (
	"encoding/binary"
	"errors"
	"fmt"
	"io"
	"net"
	"strconv"
	"time"
)

// The part of SOCKS5 (RFC 1928) the helper speaks: no authentication, CONNECT only.

const (
	socksVersion = 5

	methodNoAuth       = 0x00
	methodNoAcceptable = 0xFF

	cmdConnect      = 1
	cmdBind         = 2
	cmdUDPAssociate = 3

	atypIPv4   = 1
	atypDomain = 3
	atypIPv6   = 4

	replySucceeded           = 0
	replyGeneralFailure      = 1
	replyNotAllowed          = 2
	replyHostUnreachable     = 4
	replyConnectionRefused   = 5
	replyCommandNotSupported = 7
	replyAddressNotSupported = 8
)

const (
	// How long a client has to say where it wants to go.
	socksHandshakeTimeout = 30 * time.Second
	// How long one direction may stay open after the other has ended.
	halfCloseGrace = 60 * time.Second
)

// socksError is a request that cannot be served, with the reply the client is owed.
type socksError struct {
	reply byte
	text  string
}

func (e *socksError) Error() string { return e.text }

// socksRequest is what the client asked for.
type socksRequest struct {
	command byte
	host    string // a domain name or an IP address, as the client gave it
	port    uint16
}

func (r *socksRequest) address() string {
	return net.JoinHostPort(r.host, strconv.Itoa(int(r.port)))
}

// negotiate reads the client's greeting and answers it: "no authentication" when the client
// offers it, "no acceptable method" otherwise.
func negotiate(rw io.ReadWriter) error {
	var head [2]byte
	if _, err := io.ReadFull(rw, head[:]); err != nil {
		return err
	}
	if head[0] != socksVersion {
		return fmt.Errorf("not SOCKS5 (version %d)", head[0])
	}
	methods := make([]byte, int(head[1]))
	if _, err := io.ReadFull(rw, methods); err != nil {
		return err
	}
	for _, method := range methods {
		if method == methodNoAuth {
			_, err := rw.Write([]byte{socksVersion, methodNoAuth})
			return err
		}
	}
	_, _ = rw.Write([]byte{socksVersion, methodNoAcceptable})
	return errors.New("the client does not offer SOCKS5 without authentication")
}

// readRequest reads one request. The whole request is read whatever its command is, so that
// the caller can answer a command it does not serve. An error of type *socksError carries the
// reply to send.
func readRequest(r io.Reader) (*socksRequest, error) {
	var head [4]byte
	if _, err := io.ReadFull(r, head[:]); err != nil {
		return nil, err
	}
	if head[0] != socksVersion {
		return nil, &socksError{replyGeneralFailure, fmt.Sprintf("not SOCKS5 (version %d)", head[0])}
	}
	request := &socksRequest{command: head[1]}
	switch head[3] {
	case atypIPv4:
		var address [net.IPv4len]byte
		if _, err := io.ReadFull(r, address[:]); err != nil {
			return nil, err
		}
		request.host = net.IP(address[:]).String()
	case atypIPv6:
		var address [net.IPv6len]byte
		if _, err := io.ReadFull(r, address[:]); err != nil {
			return nil, err
		}
		request.host = net.IP(address[:]).String()
	case atypDomain:
		var length [1]byte
		if _, err := io.ReadFull(r, length[:]); err != nil {
			return nil, err
		}
		if length[0] == 0 {
			return nil, &socksError{replyGeneralFailure, "empty domain name"}
		}
		name := make([]byte, int(length[0]))
		if _, err := io.ReadFull(r, name); err != nil {
			return nil, err
		}
		request.host = string(name)
	default:
		return nil, &socksError{replyAddressNotSupported, fmt.Sprintf("address type %d is not supported", head[3])}
	}
	var port [2]byte
	if _, err := io.ReadFull(r, port[:]); err != nil {
		return nil, err
	}
	request.port = binary.BigEndian.Uint16(port[:])
	return request, nil
}

// writeReply answers a request. The bound address is always 0.0.0.0:0: the connection is made
// by the SSH server, and its end of it is not known here.
func writeReply(w io.Writer, reply byte) error {
	_, err := w.Write([]byte{socksVersion, reply, 0, atypIPv4, 0, 0, 0, 0, 0, 0})
	return err
}

// dialFunc opens the connection a client asked for. It returns the connection and
// replySucceeded, or nil and the reply that says why not.
type dialFunc func(address string) (net.Conn, byte)

// serveSocks serves one client from its greeting to the end of its connection.
func serveSocks(conn net.Conn, dial dialFunc) {
	defer conn.Close()

	_ = conn.SetDeadline(time.Now().Add(socksHandshakeTimeout))
	if err := negotiate(conn); err != nil {
		return
	}
	request, err := readRequest(conn)
	if err != nil {
		var refused *socksError
		if errors.As(err, &refused) {
			_ = writeReply(conn, refused.reply)
		}
		return
	}
	if request.command != cmdConnect {
		// BIND and UDP ASSOCIATE: an SSH server forwards TCP connections only.
		_ = writeReply(conn, replyCommandNotSupported)
		return
	}
	_ = conn.SetDeadline(time.Time{})

	remote, reply := dial(request.address())
	if reply != replySucceeded || remote == nil {
		if reply == replySucceeded {
			reply = replyGeneralFailure
		}
		_ = writeReply(conn, reply)
		return
	}
	defer remote.Close()
	if err := writeReply(conn, replySucceeded); err != nil {
		return
	}
	relay(conn, remote)
}

// relay copies both ways until both directions have ended, or until one has ended and the
// other has had its grace. The caller closes both connections afterwards, which ends whatever
// is still being copied.
func relay(local net.Conn, remote net.Conn) {
	done := make(chan struct{}, 2)
	pipe := func(to net.Conn, from net.Conn) {
		_, _ = io.Copy(to, from)
		closeWrite(to)
		done <- struct{}{}
	}
	go pipe(remote, local)
	go pipe(local, remote)

	<-done
	grace := time.NewTimer(halfCloseGrace)
	defer grace.Stop()
	select {
	case <-done:
	case <-grace.C:
	}
}

// closeWrite tells the other end that no more data follows. A connection that cannot be
// closed in one direction only is closed altogether.
func closeWrite(conn net.Conn) {
	if half, ok := conn.(interface{ CloseWrite() error }); ok {
		_ = half.CloseWrite()
		return
	}
	_ = conn.Close()
}
