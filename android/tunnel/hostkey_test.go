package main

import (
	"crypto/ed25519"
	"crypto/rand"
	"crypto/rsa"
	"encoding/base64"
	"reflect"
	"strings"
	"testing"

	"golang.org/x/crypto/ssh"
)

func newEd25519Key(t *testing.T) ssh.PublicKey {
	t.Helper()
	public, _, err := ed25519.GenerateKey(rand.Reader)
	if err != nil {
		t.Fatal(err)
	}
	key, err := ssh.NewPublicKey(public)
	if err != nil {
		t.Fatal(err)
	}
	return key
}

func newRSAKey(t *testing.T) ssh.PublicKey {
	t.Helper()
	private, err := rsa.GenerateKey(rand.Reader, 2048)
	if err != nil {
		t.Fatal(err)
	}
	key, err := ssh.NewPublicKey(&private.PublicKey)
	if err != nil {
		t.Fatal(err)
	}
	return key
}

func keyLine(key ssh.PublicKey) string {
	return strings.TrimSpace(string(ssh.MarshalAuthorizedKey(key)))
}

func mustParse(t *testing.T, values ...string) *hostKeySet {
	t.Helper()
	set, err := parseHostKeys(values)
	if err != nil {
		t.Fatalf("parseHostKeys(%q): %v", values, err)
	}
	return set
}

func TestNoHostKeys(t *testing.T) {
	set := mustParse(t)
	if !set.empty() {
		t.Fatal("a set made of nothing is not empty")
	}
	if set.algorithms() != nil {
		t.Fatal("a set made of nothing asks for kinds of key")
	}
	if !mustParse(t, "", "  \n# a remark\n").empty() {
		t.Fatal("empty lines and remarks made an entry")
	}
}

func TestSHA256Fingerprint(t *testing.T) {
	key, other := newEd25519Key(t), newEd25519Key(t)
	fingerprint := ssh.FingerprintSHA256(key)

	for _, entry := range []string{
		fingerprint,
		fingerprint + "=",
		"sha256:" + strings.TrimPrefix(fingerprint, "SHA256:"),
		"  " + fingerprint + "\r",
		"256 " + fingerprint + " root@server (ED25519)",
		fingerprint + " root@server (ED25519)",
	} {
		set := mustParse(t, entry)
		if set.empty() {
			t.Fatalf("%q made no entry", entry)
		}
		if !set.matches(key) {
			t.Fatalf("%q does not match its own key", entry)
		}
		if set.matches(other) {
			t.Fatalf("%q matches another key", entry)
		}
		if set.algorithms() != nil {
			t.Fatalf("%q asks for kinds of key, which a fingerprint does not tell", entry)
		}
	}
}

func TestMD5Fingerprint(t *testing.T) {
	key, other := newEd25519Key(t), newEd25519Key(t)
	legacy := ssh.FingerprintLegacyMD5(key)

	for _, entry := range []string{"MD5:" + legacy, "md5:" + strings.ToUpper(legacy)} {
		set := mustParse(t, entry)
		if !set.matches(key) {
			t.Fatalf("%q does not match its own key", entry)
		}
		if set.matches(other) {
			t.Fatalf("%q matches another key", entry)
		}
	}
}

func TestPublicKeyLine(t *testing.T) {
	key, other := newEd25519Key(t), newEd25519Key(t)
	line := keyLine(key)

	for _, entry := range []string{
		line,
		line + " root@server",
		"server.example.com " + line,
		base64.StdEncoding.EncodeToString(key.Marshal()),
	} {
		set := mustParse(t, entry)
		if !set.matches(key) {
			t.Fatalf("%q does not match its own key", entry)
		}
		if set.matches(other) {
			t.Fatalf("%q matches another key", entry)
		}
		if got := set.algorithms(); !reflect.DeepEqual(got, []string{"ssh-ed25519"}) {
			t.Fatalf("%q asks for %v, want [ssh-ed25519]", entry, got)
		}
	}
}

func TestSeveralEntries(t *testing.T) {
	first, second, third := newEd25519Key(t), newEd25519Key(t), newEd25519Key(t)

	// Given one by one, and as the lines of one value.
	for _, set := range []*hostKeySet{
		mustParse(t, keyLine(first), ssh.FingerprintSHA256(second)),
		mustParse(t, keyLine(first)+"\r\n\r\n"+ssh.FingerprintSHA256(second)+"\n"),
	} {
		if !set.matches(first) || !set.matches(second) {
			t.Fatal("an entry of several does not match its key")
		}
		if set.matches(third) {
			t.Fatal("a key that is no entry matches")
		}
		if set.algorithms() != nil {
			t.Fatal("kinds of key are asked for although a fingerprint is among the entries")
		}
	}
}

func TestRSAKeyAlgorithms(t *testing.T) {
	rsaKey, edKey := newRSAKey(t), newEd25519Key(t)

	set := mustParse(t, keyLine(rsaKey))
	if !set.matches(rsaKey) {
		t.Fatal("the RSA line does not match its own key")
	}
	want := []string{"rsa-sha2-512", "rsa-sha2-256", "ssh-rsa"}
	if got := set.algorithms(); !reflect.DeepEqual(got, want) {
		t.Fatalf("algorithms = %v, want %v", got, want)
	}

	both := mustParse(t, keyLine(edKey), keyLine(rsaKey), keyLine(edKey))
	want = []string{"ssh-ed25519", "rsa-sha2-512", "rsa-sha2-256", "ssh-rsa"}
	if got := both.algorithms(); !reflect.DeepEqual(got, want) {
		t.Fatalf("algorithms = %v, want %v", got, want)
	}
}

func TestBadHostKeys(t *testing.T) {
	for _, entry := range []string{
		"SHA256:tooshort",
		"SHA256:!!!!",
		"MD5:aa:bb",
		"not a key at all",
		"ssh-ed25519 AAAAnotbase64!",
		"AAAA",
	} {
		if _, err := parseHostKeys([]string{entry}); err == nil {
			t.Fatalf("%q was accepted", entry)
		}
	}
}

func TestParseArgs(t *testing.T) {
	parsed, err := parseArgs([]string{
		"--listen", "127.0.0.1:10900", "--server", "[2001:db8::1]:22", "--user", "root",
		"--key-file", "/data/key", "--host-key", "SHA256:a", "--host-key=ssh-ed25519 AAAA",
	})
	if err != nil {
		t.Fatalf("parseArgs: %v", err)
	}
	want := &options{
		listen:   "127.0.0.1:10900",
		server:   "[2001:db8::1]:22",
		user:     "root",
		keyFile:  "/data/key",
		hostKeys: []string{"SHA256:a", "ssh-ed25519 AAAA"},
	}
	if !reflect.DeepEqual(parsed, want) {
		t.Fatalf("parsed = %+v, want %+v", parsed, want)
	}

	for _, args := range [][]string{
		{},
		{"--listen", "127.0.0.1:10900", "--server", "example.com:22"},
		{"--listen", "127.0.0.1:10900", "--user", "root"},
		{"--server", "example.com:22", "--user", "root"},
		{"--listen", "127.0.0.1", "--server", "example.com:22", "--user", "root"},
		{"--listen", "127.0.0.1:10900", "--server", "example.com", "--user", "root"},
		{"--listen", "127.0.0.1:10900", "--server", "example.com:0", "--user", "root"},
		{"--listen", "127.0.0.1:10900", "--server", "example.com:70000", "--user", "root"},
		{"--listen", "127.0.0.1:10900", "--server", "example.com:22", "--user", "root", "--password", "x"},
		{"--listen", "127.0.0.1:10900", "--server", "example.com:22", "--user", "root", "extra"},
	} {
		if _, err := parseArgs(args); err == nil {
			t.Fatalf("%q was accepted", args)
		}
	}
}
