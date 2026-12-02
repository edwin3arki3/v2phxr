package main

import (
	"bytes"
	"crypto/sha256"
	"encoding/base64"
	"encoding/hex"
	"fmt"
	"strings"

	"golang.org/x/crypto/ssh"
)

// hostKeySet is the set of host keys the user accepts for the server. An entry is either a
// fingerprint, as "ssh-keygen -lf" prints it (SHA256:..., or the old MD5:aa:bb:...), or a
// whole public key, as a line of authorized_keys or known_hosts has it ("ssh-ed25519 AAAA...").
// An empty set accepts the first key the server shows.
type hostKeySet struct {
	sha256 map[string]bool // unpadded base64 of the SHA-256 of the key
	md5    map[string]bool // lower-case hex pairs with colons between
	keys   []ssh.PublicKey
}

// parseHostKeys reads the values of --host-key. A value may hold several entries, one per line;
// empty lines and lines that start with # are skipped.
func parseHostKeys(values []string) (*hostKeySet, error) {
	set := &hostKeySet{sha256: map[string]bool{}, md5: map[string]bool{}}
	for _, value := range values {
		for _, line := range strings.Split(value, "\n") {
			line = strings.TrimSpace(line)
			if line == "" || strings.HasPrefix(line, "#") {
				continue
			}
			if err := set.add(line); err != nil {
				return nil, err
			}
		}
	}
	return set, nil
}

func (s *hostKeySet) add(entry string) error {
	if isFingerprint(entry) {
		return s.addFingerprint(entry)
	}
	if key, _, _, _, err := ssh.ParseAuthorizedKey([]byte(entry)); err == nil {
		s.keys = append(s.keys, key)
		return nil
	}
	fields := strings.Fields(entry)
	// The key alone, without its type in front.
	if len(fields) == 1 {
		if raw, err := base64.StdEncoding.DecodeString(entry); err == nil {
			if key, err := ssh.ParsePublicKey(raw); err == nil {
				s.keys = append(s.keys, key)
				return nil
			}
		}
	}
	// A whole line of "ssh-keygen -lf": 256 SHA256:... comment (ED25519)
	for _, field := range fields {
		if isFingerprint(field) {
			return s.addFingerprint(field)
		}
	}
	return fmt.Errorf("host key %q is neither a fingerprint (SHA256:...) nor a public key line (ssh-ed25519 AAAA...)", shorten(entry))
}

func isFingerprint(text string) bool {
	upper := strings.ToUpper(text)
	return strings.HasPrefix(upper, "SHA256:") || strings.HasPrefix(upper, "MD5:")
}

func (s *hostKeySet) addFingerprint(entry string) error {
	// Whatever follows the fingerprint on its line (a comment, the kind of key) is not part of it.
	if fields := strings.Fields(entry); len(fields) > 0 {
		entry = fields[0]
	}
	if strings.HasPrefix(strings.ToUpper(entry), "SHA256:") {
		digest := strings.TrimRight(strings.TrimSpace(entry[len("SHA256:"):]), "=")
		raw, err := base64.RawStdEncoding.DecodeString(digest)
		if err != nil || len(raw) != sha256.Size {
			return fmt.Errorf("host key %q is not an SHA256 fingerprint", shorten(entry))
		}
		s.sha256[base64.RawStdEncoding.EncodeToString(raw)] = true
		return nil
	}
	digest := strings.ReplaceAll(strings.TrimSpace(entry[len("MD5:"):]), ":", "")
	raw, err := hex.DecodeString(digest)
	if err != nil || len(raw) != 16 {
		return fmt.Errorf("host key %q is not an MD5 fingerprint", shorten(entry))
	}
	s.md5[colonHex(raw)] = true
	return nil
}

func (s *hostKeySet) empty() bool {
	return len(s.sha256) == 0 && len(s.md5) == 0 && len(s.keys) == 0
}

// matches says whether the key the server showed is one of the accepted ones.
func (s *hostKeySet) matches(key ssh.PublicKey) bool {
	if s.sha256[strings.TrimPrefix(ssh.FingerprintSHA256(key), "SHA256:")] {
		return true
	}
	if s.md5[ssh.FingerprintLegacyMD5(key)] {
		return true
	}
	shown := key.Marshal()
	for _, accepted := range s.keys {
		if bytes.Equal(accepted.Marshal(), shown) {
			return true
		}
	}
	return false
}

// algorithms is what to ask the server for, so that it shows a key of a kind that is accepted:
// a server with several host keys otherwise picks one by its own order. Known only when every
// entry is a whole key; nil (the library's own choice) when a fingerprint is among them.
func (s *hostKeySet) algorithms() []string {
	if len(s.keys) == 0 || len(s.sha256) > 0 || len(s.md5) > 0 {
		return nil
	}
	var algorithms []string
	seen := map[string]bool{}
	for _, key := range s.keys {
		for _, algorithm := range algorithmsFor(key.Type()) {
			if !seen[algorithm] {
				seen[algorithm] = true
				algorithms = append(algorithms, algorithm)
			}
		}
	}
	return algorithms
}

// algorithmsFor: an RSA key signs with SHA-2 on every server of the last ten years, and with
// SHA-1 ("ssh-rsa") on the ones before.
func algorithmsFor(keyType string) []string {
	if keyType == ssh.KeyAlgoRSA {
		return []string{ssh.KeyAlgoRSASHA512, ssh.KeyAlgoRSASHA256, ssh.KeyAlgoRSA}
	}
	return []string{keyType}
}

func colonHex(raw []byte) string {
	pairs := make([]string, len(raw))
	for i, b := range raw {
		pairs[i] = hex.EncodeToString([]byte{b})
	}
	return strings.Join(pairs, ":")
}

func shorten(text string) string {
	const limit = 48
	if len(text) <= limit {
		return text
	}
	return text[:limit] + "..."
}
