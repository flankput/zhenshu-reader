package config

import (
	"crypto/rand"
	"encoding/hex"
	"encoding/json"
	"errors"
	"net"
	"net/netip"
	"os"
	"path/filepath"
	"strconv"
	"strings"
)

const AppVersion = "1.1.0"

type Config struct {
	Version         string `json:"-"`
	Listen          string `json:"listen"`
	LibraryDir      string `json:"libraryDir"`
	DataDir         string `json:"dataDir"`
	JWTSecret       string `json:"jwtSecret,omitempty"`
	ScanIntervalSec int    `json:"scanIntervalSec"`
	Registration    string `json:"registration"`
	CORSOrigin      string `json:"corsOrigin"`
	TLSCert         string `json:"tlsCert,omitempty"`
	TLSKey          string `json:"tlsKey,omitempty"`
}

func Default() Config {
	return Config{
		Version:         AppVersion,
		Listen:          "0.0.0.0:8080",
		LibraryDir:      "",
		DataDir:         "data",
		ScanIntervalSec: 30,
		Registration:    "invite_only",
		CORSOrigin:      "*",
	}
}

func Load(configPath string) (Config, error) {
	return LoadWithOverrides(configPath, "", "", "", 0)
}

func LoadWithOverrides(configPath, dataDirOverride, libraryDirOverride, listenOverride string, scanIntervalOverride int) (Config, error) {
	cfg := Default()
	if configPath != "" {
		raw, err := os.ReadFile(configPath)
		if err != nil && !errors.Is(err, os.ErrNotExist) {
			return cfg, err
		}
		if err == nil && len(strings.TrimSpace(string(raw))) > 0 {
			if err := json.Unmarshal(raw, &cfg); err != nil {
				return cfg, err
			}
		}
	}

	if v := strings.TrimSpace(os.Getenv("YUEYE_LISTEN")); v != "" {
		cfg.Listen = v
	}
	if v := strings.TrimSpace(os.Getenv("YUEYE_LIBRARY_DIR")); v != "" {
		cfg.LibraryDir = v
	}
	if v := strings.TrimSpace(os.Getenv("YUEYE_DATA_DIR")); v != "" {
		cfg.DataDir = v
	}
	if v := strings.TrimSpace(os.Getenv("YUEYE_JWT_SECRET")); v != "" {
		cfg.JWTSecret = v
	}
	if v := strings.TrimSpace(os.Getenv("YUEYE_SCAN_INTERVAL")); v != "" {
		if n, err := strconv.Atoi(v); err == nil && n > 0 {
			cfg.ScanIntervalSec = n
		}
	}
	if v := strings.TrimSpace(os.Getenv("YUEYE_REGISTRATION")); v != "" {
		cfg.Registration = v
	}
	if v := strings.TrimSpace(os.Getenv("YUEYE_CORS_ORIGINS")); v != "" {
		cfg.CORSOrigin = v
	}
	if v := strings.TrimSpace(os.Getenv("YUEYE_TLS_CERT")); v != "" {
		cfg.TLSCert = v
	}
	if v := strings.TrimSpace(os.Getenv("YUEYE_TLS_KEY")); v != "" {
		cfg.TLSKey = v
	}

	if strings.TrimSpace(dataDirOverride) != "" {
		cfg.DataDir = dataDirOverride
	} else if !filepath.IsAbs(cfg.DataDir) && configPath != "" {
		cfg.DataDir = filepath.Join(filepath.Dir(configPath), cfg.DataDir)
	}
	if strings.TrimSpace(libraryDirOverride) != "" {
		cfg.LibraryDir = libraryDirOverride
	}
	if strings.TrimSpace(listenOverride) != "" {
		cfg.Listen = listenOverride
	}
	if scanIntervalOverride > 0 {
		cfg.ScanIntervalSec = scanIntervalOverride
	}

	if cfg.Listen == "" {
		cfg.Listen = "0.0.0.0:8080"
	}
	if cfg.DataDir == "" {
		cfg.DataDir = "data"
	}
	if cfg.ScanIntervalSec <= 0 {
		cfg.ScanIntervalSec = 30
	}
	if cfg.Registration == "" {
		cfg.Registration = "invite_only"
	}
	cfg.Version = AppVersion

	if err := os.MkdirAll(cfg.DataDir, 0o700); err != nil {
		return cfg, err
	}
	if cfg.JWTSecret == "" {
		secret, err := loadOrCreateSecret(filepath.Join(cfg.DataDir, "jwt.secret"))
		if err != nil {
			return cfg, err
		}
		cfg.JWTSecret = secret
	}
	return cfg, nil
}

func SaveFile(configPath string, cfg Config) error {
	if configPath == "" {
		return nil
	}
	if dir := filepath.Dir(configPath); dir != "" && dir != "." {
		if err := os.MkdirAll(dir, 0o700); err != nil {
			return err
		}
	}
	out := cfg
	out.JWTSecret = "" // keep secret in data/jwt.secret rather than duplicating
	data, err := json.MarshalIndent(out, "", "  ")
	if err != nil {
		return err
	}
	return os.WriteFile(configPath, append(data, '\n'), 0o600)
}

func loadOrCreateSecret(path string) (string, error) {
	if raw, err := os.ReadFile(path); err == nil {
		s := strings.TrimSpace(string(raw))
		if len(s) >= 32 {
			return s, nil
		}
	}
	buf := make([]byte, 32)
	if _, err := rand.Read(buf); err != nil {
		return "", err
	}
	s := hex.EncodeToString(buf)
	if err := os.WriteFile(path, []byte(s+"\n"), 0o600); err != nil {
		return "", err
	}
	return s, nil
}

var tailscalePrefix = netip.MustParsePrefix("100.64.0.0/10")

func ClassifyIPv4(addr netip.Addr) string {
	if !addr.Is4() {
		return "other"
	}
	if addr.IsLoopback() {
		return "loopback"
	}
	if tailscalePrefix.Contains(addr) {
		return "tailscale"
	}
	if addr.IsPrivate() {
		return "lan"
	}
	return "other"
}

type DetectedAddresses struct {
	LAN       []string
	Tailscale []string
}

func DetectAddresses() DetectedAddresses {
	var res DetectedAddresses
	ifaces, err := net.Interfaces()
	if err != nil {
		return res
	}
	for _, iface := range ifaces {
		if iface.Flags&net.FlagUp == 0 || iface.Flags&net.FlagLoopback != 0 {
			continue
		}
		addrs, err := iface.Addrs()
		if err != nil {
			continue
		}
		for _, a := range addrs {
			var ip net.IP
			switch v := a.(type) {
			case *net.IPNet:
				ip = v.IP
			case *net.IPAddr:
				ip = v.IP
			}
			if ip == nil {
				continue
			}
			addr, ok := netip.AddrFromSlice(ip.To4())
			if !ok {
				continue
			}
			switch ClassifyIPv4(addr) {
			case "lan":
				res.LAN = append(res.LAN, addr.String())
			case "tailscale":
				res.Tailscale = append(res.Tailscale, addr.String())
			}
		}
	}
	return res
}
