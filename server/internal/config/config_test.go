package config

import (
	"net/netip"
	"os"
	"path/filepath"
	"testing"
)

func TestLoadDefaultsAndOverrides(t *testing.T) {
	tmp := t.TempDir()
	cfgPath := filepath.Join(tmp, "config.json")
	if err := os.WriteFile(cfgPath, []byte(`{
		"listen": "0.0.0.0:9090",
		"libraryDir": "D:/Books",
		"scanIntervalSec": 15,
		"registration": "invite_only"
	}`), 0o600); err != nil {
		t.Fatalf("write config: %v", err)
	}

	t.Setenv("YUEYE_LISTEN", "0.0.0.0:8081")
	t.Setenv("YUEYE_DATA_DIR", filepath.Join(tmp, "data"))

	cfg, err := Load(cfgPath)
	if err != nil {
		t.Fatalf("Load failed: %v", err)
	}
	if cfg.Listen != "0.0.0.0:8081" {
		t.Fatalf("expected env override listen 0.0.0.0:8081, got %q", cfg.Listen)
	}
	if cfg.LibraryDir != "D:/Books" {
		t.Fatalf("expected libraryDir D:/Books, got %q", cfg.LibraryDir)
	}
	if cfg.ScanIntervalSec != 15 {
		t.Fatalf("expected scanIntervalSec 15, got %d", cfg.ScanIntervalSec)
	}
	if cfg.Registration != "invite_only" {
		t.Fatalf("expected invite_only, got %q", cfg.Registration)
	}
	if cfg.JWTSecret == "" {
		t.Fatalf("expected auto-generated JWTSecret")
	}

	// Reloading should reuse persisted JWTSecret from data/jwt.secret.
	cfg2, err := Load(cfgPath)
	if err != nil {
		t.Fatalf("second Load failed: %v", err)
	}
	if cfg2.JWTSecret != cfg.JWTSecret {
		t.Fatalf("expected persisted JWTSecret to match across restarts")
	}
}

func TestClassifyIPv4(t *testing.T) {
	cases := []struct {
		ip   string
		want string
	}{
		{"192.168.1.8", "lan"},
		{"10.0.0.5", "lan"},
		{"172.16.10.2", "lan"},
		{"100.64.0.1", "tailscale"},
		{"100.101.22.33", "tailscale"},
		{"100.127.255.254", "tailscale"},
		{"127.0.0.1", "loopback"},
		{"8.8.8.8", "other"},
	}
	for _, tc := range cases {
		addr := netip.MustParseAddr(tc.ip)
		got := ClassifyIPv4(addr)
		if got != tc.want {
			t.Errorf("ClassifyIPv4(%s) = %q, want %q", tc.ip, got, tc.want)
		}
	}
}
