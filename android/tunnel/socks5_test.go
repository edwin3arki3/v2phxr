package main

import (
	"bytes"
	"errors"
	"io"
	"net"
	"testing"
	"time"
)

// conversation is what a client sent, to be read, and what it is answered, to be looked at.
type conversation struct {
	io.Reader
	answered bytes.Buffer
}

func (c *conversation) Write(p []byte) (int, error) { return c.answered.Write(p) }

func said(sent ...byte) *conversation {
	return &conversation{Reader: bytes.NewReader(sent)}
}

func TestNegotiateAcceptsNoAuthentication(t *testing.T) {
	client := said(5, 2, 2, 0)
	if err := negotiate(client); err != nil {
		t.Fatalf("negotiate: %v", err)
	}
	if got := client.answered.Bytes(); !bytes.Equal(got, []byte{5, 0}) {
		t.Fatalf("answer = %v, want [5 0]", got)
	}
}

func TestNegotiateRefusesAuthenticationOnly(t *testing.T) {
	client := said(5, 1, 2)
	if err := negotiate(client); err == nil {
		t.Fatal("a client that offers only user/password was accepted")
	}
	if got := client.answered.Bytes(); !bytes.Equal(got, []byte{5, 0xFF}) {
		t.Fatalf("answer = %v, want [5 255]", got)
	}
}

func TestNegotiateRefusesOtherVersions(t *testing.T) {
	client := said(4, 1, 0)
	if err := negotiate(client); err == nil {
		t.Fatal("SOCKS4 was accepted")
	}
	if client.answered.Len() != 0 {
		t.Fatalf("answered %v to something that is not SOCKS5", client.answered.Bytes())
	}
}

func TestNegotiateTruncated(t *testing.T) {
	if err := negotiate(said(5, 3, 0)); err == nil {
		t.Fatal("a greeting cut short was accepted")
	}
}

func TestReadRequestDomain(t *testing.T) {
	sent := append([]byte{5, cmdConnect, 0, atypDomain, 11}, "example.com"...)
	sent = append(sent, 0x01, 0xBB)
	request, err := readRequest(bytes.NewReader(sent))
	if err != nil {
		t.Fatalf("readRequest: %v", err)
	}
	if request.command != cmdConnect || request.host != "example.com" || request.port != 443 {
		t.Fatalf("request = %+v", request)
	}
	if got := request.address(); got != "example.com:443" {
		t.Fatalf("address = %q", got)
	}
}

func TestReadRequestIPv4(t *testing.T) {
	request, err := readRequest(bytes.NewReader([]byte{5, cmdConnect, 0, atypIPv4, 192, 0, 2, 7, 0, 80}))
	if err != nil {
		t.Fatalf("readRequest: %v", err)
	}
	if got := request.address(); got != "192.0.2.7:80" {
		t.Fatalf("address = %q", got)
	}
}

func TestReadRequestIPv6(t *testing.T) {
	sent := []byte{5, cmdConnect, 0, atypIPv6}
	sent = append(sent, net.ParseIP("2001:db8::1").To16()...)
	sent = append(sent, 0x1F, 0x90)
	request, err := readRequest(bytes.NewReader(sent))
	if err != nil {
		t.Fatalf("readRequest: %v", err)
	}
	if got := request.address(); got != "[2001:db8::1]:8080" {
		t.Fatalf("address = %q", got)
	}
}

func TestReadRequestKeepsOtherCommands(t *testing.T) {
	for _, command := range []byte{cmdBind, cmdUDPAssociate} {
		request, err := readRequest(bytes.NewReader([]byte{5, command, 0, atypIPv4, 0, 0, 0, 0, 0, 0}))
		if err != nil {
			t.Fatalf("command %d: %v", command, err)
		}
		if request.command != command {
			t.Fatalf("command = %d, want %d", request.command, command)
		}
	}
}

func TestReadRequestUnknownAddressType(t *testing.T) {
	_, err := readRequest(bytes.NewReader([]byte{5, cmdConnect, 0, 9, 1, 2, 3, 4, 0, 80}))
	var refused *socksError
	if !errors.As(err, &refused) || refused.reply != replyAddressNotSupported {
		t.Fatalf("err = %v, want the reply \"address type not supported\"", err)
	}
}

func TestReadRequestEmptyDomain(t *testing.T) {
	_, err := readRequest(bytes.NewReader([]byte{5, cmdConnect, 0, atypDomain, 0, 0, 80}))
	var refused *socksError
	if !errors.As(err, &refused) || refused.reply != replyGeneralFailure {
		t.Fatalf("err = %v, want a general failure", err)
	}
}

func TestReadRequestTruncated(t *testing.T) {
	whole := append([]byte{5, cmdConnect, 0, atypDomain, 11}, "example.com"...)
	whole = append(whole, 0x01, 0xBB)
	for length := 0; length < len(whole); length++ {
		if _, err := readRequest(bytes.NewReader(whole[:length])); err == nil {
			t.Fatalf("a request cut to %d bytes was accepted", length)
		}
	}
}

func TestWriteReply(t *testing.T) {
	var out bytes.Buffer
	if err := writeReply(&out, replyCommandNotSupported); err != nil {
		t.Fatalf("writeReply: %v", err)
	}
	want := []byte{5, 7, 0, 1, 0, 0, 0, 0, 0, 0}
	if !bytes.Equal(out.Bytes(), want) {
		t.Fatalf("reply = %v, want %v", out.Bytes(), want)
	}
}

// exchange sends to the helper and reads its answer of the given length.
func exchange(t *testing.T, conn net.Conn, send []byte, answer int) []byte {
	t.Helper()
	_ = conn.SetDeadline(time.Now().Add(5 * time.Second))
	if _, err := conn.Write(send); err != nil {
		t.Fatalf("write: %v", err)
	}
	got := make([]byte, answer)
	if _, err := io.ReadFull(conn, got); err != nil {
		t.Fatalf("read: %v", err)
	}
	return got
}

func waitFor(t *testing.T, done <-chan struct{}) {
	t.Helper()
	select {
	case <-done:
	case <-time.After(5 * time.Second):
		t.Fatal("the helper did not finish with the client")
	}
}

func TestServeSocksConnect(t *testing.T) {
	client, served := net.Pipe()
	near, far := net.Pipe()
	// The far end answers with what it is sent.
	go func() {
		_, _ = io.Copy(far, far)
		_ = far.Close()
	}()

	var asked string
	done := make(chan struct{})
	go func() {
		defer close(done)
		serveSocks(served, func(address string) (net.Conn, byte) {
			asked = address
			return near, replySucceeded
		})
	}()

	if got := exchange(t, client, []byte{5, 1, 0}, 2); !bytes.Equal(got, []byte{5, 0}) {
		t.Fatalf("greeting answered with %v", got)
	}
	request := append([]byte{5, cmdConnect, 0, atypDomain, 11}, "example.com"...)
	request = append(request, 0x01, 0xBB)
	if got := exchange(t, client, request, 10); got[1] != replySucceeded {
		t.Fatalf("CONNECT answered with %v", got)
	}
	if got := exchange(t, client, []byte("ping"), 4); string(got) != "ping" {
		t.Fatalf("relayed %q, want \"ping\"", got)
	}
	_ = client.Close()
	waitFor(t, done)
	if asked != "example.com:443" {
		t.Fatalf("dialled %q, want example.com:443", asked)
	}
}

func TestServeSocksRefusesBindAndUDP(t *testing.T) {
	for _, command := range []byte{cmdBind, cmdUDPAssociate} {
		client, served := net.Pipe()
		dialled := false
		done := make(chan struct{})
		go func() {
			defer close(done)
			serveSocks(served, func(string) (net.Conn, byte) {
				dialled = true
				return nil, replyGeneralFailure
			})
		}()

		exchange(t, client, []byte{5, 1, 0}, 2)
		got := exchange(t, client, []byte{5, command, 0, atypIPv4, 0, 0, 0, 0, 0, 0}, 10)
		if got[1] != replyCommandNotSupported {
			t.Fatalf("command %d answered with reply %d, want %d", command, got[1], replyCommandNotSupported)
		}
		waitFor(t, done)
		_ = client.Close()
		if dialled {
			t.Fatalf("command %d opened a connection", command)
		}
	}
}

func TestServeSocksReportsFailedConnect(t *testing.T) {
	client, served := net.Pipe()
	done := make(chan struct{})
	go func() {
		defer close(done)
		serveSocks(served, func(string) (net.Conn, byte) { return nil, replyConnectionRefused })
	}()

	exchange(t, client, []byte{5, 1, 0}, 2)
	got := exchange(t, client, []byte{5, cmdConnect, 0, atypIPv4, 192, 0, 2, 7, 0, 80}, 10)
	if got[1] != replyConnectionRefused {
		t.Fatalf("reply = %d, want %d", got[1], replyConnectionRefused)
	}
	waitFor(t, done)
	_ = client.Close()
}
