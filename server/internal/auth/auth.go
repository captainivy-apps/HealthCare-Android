// Package auth implements the account-less device identity: each device owns an
// Ed25519 key pair; the server stores only the public key and verifies a
// signature over every request.
package auth

import (
	"crypto/ed25519"
	"crypto/sha256"
	"encoding/base64"
	"encoding/hex"
	"errors"
	"fmt"
	"strconv"
	"strings"
	"time"
)

const (
	HeaderDeviceID  = "X-Device-Id"
	HeaderTimestamp = "X-Timestamp"
	HeaderNonce     = "X-Nonce"
	HeaderSignature = "X-Signature"
)

var ErrBadSignature = errors.New("bad signature")

// RegistrationCanonical is the message signed at device registration.
func RegistrationCanonical(role, platform, name string, pubkey []byte) []byte {
	return []byte("register\n" + role + "\n" + platform + "\n" + name + "\n" + base64.StdEncoding.EncodeToString(pubkey))
}

// RequestCanonical is the message signed for every authenticated API request.
// path must include the configured server base path (for example
// /healthcare/v1/bind-codes). bodyHash is the lowercase hex SHA-256 of the raw
// request body ("" hashes to the SHA-256 of the empty string).
func RequestCanonical(method, path string, body []byte, timestamp, nonce string) []byte {
	sum := sha256.Sum256(body)
	return []byte(strings.ToUpper(method) + "\n" + path + "\n" + hex.EncodeToString(sum[:]) + "\n" + timestamp + "\n" + nonce)
}

func ParsePublicKey(b64 string) (ed25519.PublicKey, error) {
	raw, err := base64.StdEncoding.DecodeString(strings.TrimSpace(b64))
	if err != nil {
		return nil, fmt.Errorf("public key is not valid base64")
	}
	if len(raw) != ed25519.PublicKeySize {
		return nil, fmt.Errorf("public key must be %d bytes", ed25519.PublicKeySize)
	}
	return ed25519.PublicKey(raw), nil
}

func Verify(pub ed25519.PublicKey, msg []byte, sigB64 string) error {
	sig, err := base64.StdEncoding.DecodeString(strings.TrimSpace(sigB64))
	if err != nil || len(sig) != ed25519.SignatureSize {
		return ErrBadSignature
	}
	if !ed25519.Verify(pub, msg, sig) {
		return ErrBadSignature
	}
	return nil
}

// ParseTimestamp validates the unix-seconds timestamp and returns it.
func ParseTimestamp(ts string) (time.Time, error) {
	sec, err := strconv.ParseInt(strings.TrimSpace(ts), 10, 64)
	if err != nil {
		return time.Time{}, fmt.Errorf("bad timestamp")
	}
	return time.Unix(sec, 0).UTC(), nil
}

// WithinSkew reports whether t is within maxSkew of now.
func WithinSkew(t, now time.Time, maxSkew time.Duration) bool {
	d := now.Sub(t)
	if d < 0 {
		d = -d
	}
	return d <= maxSkew
}

// ValidateNonce accepts 8..64 characters of base64url / hex-like printable text.
func ValidateNonce(nonce string) bool {
	if len(nonce) < 8 || len(nonce) > 64 {
		return false
	}
	for _, r := range nonce {
		switch {
		case r >= 'a' && r <= 'z', r >= 'A' && r <= 'Z', r >= '0' && r <= '9', r == '-', r == '_':
		default:
			return false
		}
	}
	return true
}
