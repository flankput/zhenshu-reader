package auth

import (
	"context"
	"path/filepath"
	"testing"
	"time"

	"yueye-server/internal/db"
)

func TestPasswordHashAndVerify(t *testing.T) {
	hash, err := HashPassword("s3cr3t-pass!")
	if err != nil {
		t.Fatalf("HashPassword failed: %v", err)
	}
	if !VerifyPassword("s3cr3t-pass!", hash) {
		t.Fatalf("expected VerifyPassword to succeed")
	}
	if VerifyPassword("wrong-pass", hash) {
		t.Fatalf("expected VerifyPassword to fail on wrong password")
	}
}

func TestJWTSignAndParse(t *testing.T) {
	secret := "super-secret-key-for-tests"
	now := time.Now()
	tok, err := SignAccessToken(secret, Claims{
		UserID:   "u-123",
		Username: "admin",
		Role:     "admin",
	}, now, 2*time.Hour)
	if err != nil {
		t.Fatalf("SignAccessToken failed: %v", err)
	}

	claims, err := ParseAccessToken(secret, tok, now.Add(time.Minute))
	if err != nil {
		t.Fatalf("ParseAccessToken failed: %v", err)
	}
	if claims.UserID != "u-123" || claims.Username != "admin" || claims.Role != "admin" {
		t.Fatalf("unexpected claims: %+v", claims)
	}

	if _, err := ParseAccessToken(secret, tok, now.Add(3*time.Hour)); err == nil {
		t.Fatalf("expected expired token to fail")
	}
	if _, err := ParseAccessToken("wrong-secret", tok, now.Add(time.Minute)); err == nil {
		t.Fatalf("expected wrong secret to fail")
	}
}

func TestRefreshTokenRotationAndRevocation(t *testing.T) {
	ctx := context.Background()
	store, err := db.Open(filepath.Join(t.TempDir(), "auth.db"))
	if err != nil {
		t.Fatalf("Open db: %v", err)
	}
	defer store.Close()

	svc := NewService(store, "test-jwt-secret")
	hash, _ := HashPassword("pass123456")
	u, err := store.CreateUser(ctx, db.User{
		ID:           "u1",
		Username:     "admin",
		PasswordHash: hash,
		Role:         "admin",
		Status:       "active",
		CreatedAt:    time.Now().UnixMilli(),
	})
	if err != nil {
		t.Fatalf("CreateUser: %v", err)
	}

	pair1, err := svc.IssueTokens(ctx, u, "phone")
	if err != nil {
		t.Fatalf("IssueTokens: %v", err)
	}
	if pair1.AccessToken == "" || pair1.RefreshToken == "" {
		t.Fatalf("expected non-empty token pair")
	}

	// Rotate refresh token
	pair2, gotUser, err := svc.RotateRefreshToken(ctx, pair1.RefreshToken, "phone")
	if err != nil {
		t.Fatalf("RotateRefreshToken: %v", err)
	}
	if gotUser.ID != u.ID || pair2.RefreshToken == pair1.RefreshToken {
		t.Fatalf("expected rotated refresh token for same user")
	}

	// Replaying old refresh token must fail
	if _, _, err := svc.RotateRefreshToken(ctx, pair1.RefreshToken, "phone"); err == nil {
		t.Fatalf("expected old refresh token replay to be rejected")
	}

	// Logout revokes pair2
	if err := svc.RevokeRefreshToken(ctx, pair2.RefreshToken); err != nil {
		t.Fatalf("RevokeRefreshToken: %v", err)
	}
	if _, _, err := svc.RotateRefreshToken(ctx, pair2.RefreshToken, "phone"); err == nil {
		t.Fatalf("expected revoked refresh token to be rejected")
	}
}

func TestLoginRateLimiter(t *testing.T) {
	lim := NewRateLimiter(3, time.Minute)
	now := time.Now()
	for i := 0; i < 3; i++ {
		if !lim.Allow("192.168.1.10", now) {
			t.Fatalf("attempt %d should be allowed", i+1)
		}
		lim.RecordFailure("192.168.1.10", now)
	}
	if lim.Allow("192.168.1.10", now.Add(time.Second)) {
		t.Fatalf("4th attempt within window should be rate limited")
	}
	if !lim.Allow("192.168.1.11", now.Add(time.Second)) {
		t.Fatalf("different IP should not be rate limited")
	}
	if !lim.Allow("192.168.1.10", now.Add(2*time.Minute)) {
		t.Fatalf("should recover after window expires")
	}
}
