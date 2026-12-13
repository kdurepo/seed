package main

import (
	"crypto/aes"
	"crypto/cipher"
	"crypto/hmac"
	"crypto/rand"
	"crypto/sha256"
	"encoding/base64"
	"encoding/binary"
	"errors"
	"regexp"
	"strings"
)

// Same frame format as app.s.hub.Gateway on the phone:
// base64(nonce[12] | AES-256-GCM ciphertext+tag), key = PBKDF2-HMAC-SHA256(code, "s-hub-gateway-v1", 120000, 32).
type sealer struct{ aead cipher.AEAD }

var nonAlnum = regexp.MustCompile(`[^A-Za-z0-9]`)

func normalizeCode(code string) string { return strings.ToUpper(nonAlnum.ReplaceAllString(code, "")) }

func pbkdf2SHA256(password, salt []byte, iter, keyLen int) []byte {
	prf := hmac.New(sha256.New, password)
	var out []byte
	for block := uint32(1); len(out) < keyLen; block++ {
		prf.Reset()
		prf.Write(salt)
		var b [4]byte
		binary.BigEndian.PutUint32(b[:], block)
		prf.Write(b[:])
		u := prf.Sum(nil)
		t := append([]byte(nil), u...)
		for i := 1; i < iter; i++ {
			prf.Reset()
			prf.Write(u)
			u = prf.Sum(u[:0])
			for j := range t {
				t[j] ^= u[j]
			}
		}
		out = append(out, t...)
	}
	return out[:keyLen]
}

func newSealer(code string) (*sealer, error) {
	n := normalizeCode(code)
	if len(n) < 8 {
		return nil, errors.New(T("code_short"))
	}
	key := pbkdf2SHA256([]byte(n), []byte("s-hub-gateway-v1"), 120000, 32)
	blk, err := aes.NewCipher(key)
	if err != nil {
		return nil, err
	}
	g, err := cipher.NewGCM(blk)
	if err != nil {
		return nil, err
	}
	return &sealer{g}, nil
}

func (s *sealer) seal(plain []byte) string {
	nonce := make([]byte, 12)
	rand.Read(nonce)
	return base64.StdEncoding.EncodeToString(s.aead.Seal(nonce, nonce, plain, nil))
}

func (s *sealer) open(line string) ([]byte, error) {
	in, err := base64.StdEncoding.DecodeString(strings.TrimSpace(line))
	if err != nil || len(in) < 28 {
		return nil, errors.New("bad frame")
	}
	return s.aead.Open(nil, in[:12], in[12:], nil)
}
