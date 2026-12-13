package auth

import (
	"context"
	"crypto/hmac"
	"crypto/rand"
	"crypto/sha256"
	"crypto/subtle"
	"encoding/base64"
	"encoding/hex"
	"encoding/json"
	"errors"
	"fmt"
	"strconv"
	"strings"
	"sync"
	"time"

	"golang.org/x/crypto/argon2"

	"yueye-server/internal/db"
)

const (
	AccessTokenTTL  = 2 * time.Hour
	RefreshTokenTTL = 30 * 24 * time.Hour

	argonMemory  uint32 = 64 * 1024
	argonTime    uint32 = 3
	argonThreads uint8  = 2
	argonKeyLen  uint32 = 32
)

var (
	ErrInvalidToken = errors.New("invalid token")
	ErrExpiredToken = errors.New("token expired")
	ErrRevokedToken = errors.New("token revoked")
)

func HashPassword(password string) (string, error) {
	salt := make([]byte, 16)
	if _, err := rand.Read(salt); err != nil {
		return "", err
	}
	hash := argon2.IDKey([]byte(password), salt, argonTime, argonMemory, argonThreads, argonKeyLen)
	return fmt.Sprintf("$argon2id$v=%d$m=%d,t=%d,p=%d$%s$%s",
		argon2.Version,
		argonMemory,
		argonTime,
		argonThreads,
		base64.RawStdEncoding.EncodeToString(salt),
		base64.RawStdEncoding.EncodeToString(hash),
	), nil
}

func VerifyPassword(password, encoded string) bool {
	parts := strings.Split(encoded, "$")
	if len(parts) != 6 || parts[1] != "argon2id" {
		return false
	}
	var mem, iter uint32
	var par uint8
	for _, kv := range strings.Split(parts[3], ",") {
		pair := strings.SplitN(kv, "=", 2)
		if len(pair) != 2 {
			return false
		}
		val, err := strconv.ParseUint(pair[1], 10, 32)
		if err != nil {
			return false
		}
		switch pair[0] {
		case "m":
			mem = uint32(val)
		case "t":
			iter = uint32(val)
		case "p":
			par = uint8(val)
		}
	}
	salt, err := base64.RawStdEncoding.DecodeString(parts[4])
	if err != nil {
		return false
	}
	want, err := base64.RawStdEncoding.DecodeString(parts[5])
	if err != nil || len(want) == 0 {
		return false
	}
	got := argon2.IDKey([]byte(password), salt, iter, mem, par, uint32(len(want)))
	return subtle.ConstantTimeCompare(got, want) == 1
}

type Claims struct {
	UserID   string `json:"sub"`
	Username string `json:"usr"`
	Role     string `json:"role"`
	IssuedAt int64  `json:"iat"`
	Expires  int64  `json:"exp"`
	TokenID  string `json:"jti"`
}

func SignAccessToken(secret string, c Claims, now time.Time, ttl time.Duration) (string, error) {
	c.IssuedAt = now.Unix()
	c.Expires = now.Add(ttl).Unix()
	if c.TokenID == "" {
		c.TokenID = RandomHex(12)
	}
	header := base64.RawURLEncoding.EncodeToString([]byte(`{"alg":"HS256","typ":"JWT"}`))
	payloadBytes, err := json.Marshal(c)
	if err != nil {
		return "", err
	}
	payload := base64.RawURLEncoding.EncodeToString(payloadBytes)
	signingInput := header + "." + payload
	mac := hmac.New(sha256.New, []byte(secret))
	mac.Write([]byte(signingInput))
	sig := base64.RawURLEncoding.EncodeToString(mac.Sum(nil))
	return signingInput + "." + sig, nil
}

func ParseAccessToken(secret, token string, now time.Time) (Claims, error) {
	var c Claims
	parts := strings.Split(token, ".")
	if len(parts) != 3 {
		return c, ErrInvalidToken
	}
	signingInput := parts[0] + "." + parts[1]
	mac := hmac.New(sha256.New, []byte(secret))
	mac.Write([]byte(signingInput))
	expectedSig := mac.Sum(nil)
	actualSig, err := base64.RawURLEncoding.DecodeString(parts[2])
	if err != nil || !hmac.Equal(expectedSig, actualSig) {
		return c, ErrInvalidToken
	}
	payloadBytes, err := base64.RawURLEncoding.DecodeString(parts[1])
	if err != nil {
		return c, ErrInvalidToken
	}
	if err := json.Unmarshal(payloadBytes, &c); err != nil {
		return c, ErrInvalidToken
	}
	if c.UserID == "" || c.Expires <= now.Unix() {
		return c, ErrExpiredToken
	}
	return c, nil
}

func RandomHex(nBytes int) string {
	b := make([]byte, nBytes)
	_, _ = rand.Read(b)
	return hex.EncodeToString(b)
}

func HashToken(raw string) string {
	sum := sha256.Sum256([]byte(raw))
	return hex.EncodeToString(sum[:])
}

type TokenPair struct {
	AccessToken  string `json:"accessToken"`
	RefreshToken string `json:"refreshToken"`
	ExpiresIn    int64  `json:"expiresIn"`
}

type Service struct {
	store     *db.Store
	jwtSecret string
}

func NewService(store *db.Store, jwtSecret string) *Service {
	return &Service{store: store, jwtSecret: jwtSecret}
}

func (s *Service) IssueTokens(ctx context.Context, u db.User, deviceName string) (TokenPair, error) {
	now := time.Now()
	access, err := SignAccessToken(s.jwtSecret, Claims{
		UserID:   u.ID,
		Username: u.Username,
		Role:     u.Role,
	}, now, AccessTokenTTL)
	if err != nil {
		return TokenPair{}, err
	}

	rawBytes := make([]byte, 32)
	if _, err := rand.Read(rawBytes); err != nil {
		return TokenPair{}, err
	}
	refresh := base64.RawURLEncoding.EncodeToString(rawBytes)
	rt := db.RefreshToken{
		ID:         RandomHex(16),
		UserID:     u.ID,
		TokenHash:  HashToken(refresh),
		DeviceName: strings.TrimSpace(deviceName),
		ExpiresAt:  now.Add(RefreshTokenTTL).UnixMilli(),
		RevokedAt:  0,
		CreatedAt:  now.UnixMilli(),
	}
	if err := s.store.InsertRefreshToken(ctx, rt); err != nil {
		return TokenPair{}, err
	}
	return TokenPair{
		AccessToken:  access,
		RefreshToken: refresh,
		ExpiresIn:    int64(AccessTokenTTL.Seconds()),
	}, nil
}

func (s *Service) ParseAccess(token string) (Claims, error) {
	return ParseAccessToken(s.jwtSecret, token, time.Now())
}

func (s *Service) RotateRefreshToken(ctx context.Context, refreshToken, deviceName string) (TokenPair, db.User, error) {
	var zeroUser db.User
	hash := HashToken(refreshToken)
	rt, err := s.store.GetRefreshTokenByHash(ctx, hash)
	if err != nil {
		return TokenPair{}, zeroUser, ErrInvalidToken
	}
	nowMs := time.Now().UnixMilli()
	if rt.RevokedAt != 0 {
		return TokenPair{}, zeroUser, ErrRevokedToken
	}
	if rt.ExpiresAt <= nowMs {
		return TokenPair{}, zeroUser, ErrExpiredToken
	}

	u, err := s.store.GetUserByID(ctx, rt.UserID)
	if err != nil || u.Status != "active" {
		return TokenPair{}, zeroUser, ErrInvalidToken
	}

	if err := s.store.RevokeRefreshTokenByHash(ctx, hash, nowMs); err != nil {
		return TokenPair{}, zeroUser, err
	}
	if strings.TrimSpace(deviceName) == "" {
		deviceName = rt.DeviceName
	}
	pair, err := s.IssueTokens(ctx, u, deviceName)
	return pair, u, err
}

func (s *Service) RevokeRefreshToken(ctx context.Context, refreshToken string) error {
	if strings.TrimSpace(refreshToken) == "" {
		return nil
	}
	return s.store.RevokeRefreshTokenByHash(ctx, HashToken(refreshToken), time.Now().UnixMilli())
}

// RateLimiter tracks failed login attempts per client IP inside a sliding window.
type RateLimiter struct {
	mu      sync.Mutex
	maxFail int
	window  time.Duration
	fails   map[string][]time.Time
}

func NewRateLimiter(maxFail int, window time.Duration) *RateLimiter {
	return &RateLimiter{
		maxFail: maxFail,
		window:  window,
		fails:   map[string][]time.Time{},
	}
}

func (r *RateLimiter) pruneLocked(ip string, now time.Time) []time.Time {
	cutoff := now.Add(-r.window)
	list := r.fails[ip]
	var kept []time.Time
	for _, ts := range list {
		if ts.After(cutoff) {
			kept = append(kept, ts)
		}
	}
	if len(kept) == 0 {
		delete(r.fails, ip)
	} else {
		r.fails[ip] = kept
	}
	return kept
}

func (r *RateLimiter) Allow(ip string, now time.Time) bool {
	r.mu.Lock()
	defer r.mu.Unlock()
	kept := r.pruneLocked(ip, now)
	return len(kept) < r.maxFail
}

func (r *RateLimiter) RecordFailure(ip string, now time.Time) {
	r.mu.Lock()
	defer r.mu.Unlock()
	kept := r.pruneLocked(ip, now)
	r.fails[ip] = append(kept, now)
}

func (r *RateLimiter) Reset(ip string) {
	r.mu.Lock()
	defer r.mu.Unlock()
	delete(r.fails, ip)
}
