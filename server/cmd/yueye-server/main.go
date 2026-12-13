package main

import (
	"context"
	"errors"
	"flag"
	"fmt"
	"log"
	"net"
	"net/http"
	"os"
	"os/signal"
	"path/filepath"
	"strings"
	"syscall"
	"time"

	"yueye-server/internal/auth"
	"yueye-server/internal/config"
	"yueye-server/internal/db"
	"yueye-server/internal/httpapi"
	"yueye-server/internal/scanner"
)

func main() {
	if len(os.Args) < 2 {
		printUsage()
		os.Exit(2)
	}

	cmd := os.Args[1]
	args := os.Args[2:]
	var err error
	switch cmd {
	case "init-admin":
		err = cmdInitAdmin(args)
	case "serve":
		err = cmdServe(args)
	case "rescan":
		err = cmdRescan(args)
	case "create-invite":
		err = cmdCreateInvite(args)
	case "reset-password":
		err = cmdResetPassword(args)
	case "version", "-v", "--version":
		fmt.Printf("yueye-server %s\n", config.AppVersion)
		return
	case "-h", "--help", "help":
		printUsage()
		return
	default:
		fmt.Fprintf(os.Stderr, "未知子命令: %s\n\n", cmd)
		printUsage()
		os.Exit(2)
	}

	if err != nil {
		fmt.Fprintf(os.Stderr, "错误: %v\n", err)
		os.Exit(1)
	}
}

func printUsage() {
	fmt.Printf(`yueye-server %s — 枕书（Zhenshu）本机个人书库与跨端同步服务

用法:
  yueye-server init-admin      --username <name> --password <pass> [--library <dir>] [--data-dir <dir>] [--config <file>]
  yueye-server serve           [--listen 0.0.0.0:8080] [--library <dir>] [--data-dir <dir>] [--scan-interval 30] [--config <file>]
  yueye-server rescan          [--library <dir>] [--data-dir <dir>] [--config <file>]
  yueye-server create-invite   [--subdir <rel>] [--max-uses 1] [--expires-hours 168] [--data-dir <dir>] [--config <file>]
  yueye-server reset-password  --username <name> --password <newpass> [--data-dir <dir>] [--config <file>]
  yueye-server version
`, config.AppVersion)
}

func defaultConfigPath() string {
	exe, err := os.Executable()
	if err == nil {
		return filepath.Join(filepath.Dir(exe), "config.json")
	}
	return "config.json"
}

func loadConfigWithFlags(configPath, dataDir, libraryDir, listen string, scanInterval int) (config.Config, error) {
	return config.LoadWithOverrides(configPath, dataDir, libraryDir, listen, scanInterval)
}

func cmdInitAdmin(args []string) error {
	fs := flag.NewFlagSet("init-admin", flag.ContinueOnError)
	username := fs.String("username", "admin", "管理员用户名")
	password := fs.String("password", "", "管理员密码（至少 6 位）")
	libraryDir := fs.String("library", "", "电脑本地书库目录（如 Google Drive 镜像目录）")
	dataDir := fs.String("data-dir", "", "数据库与配置数据目录")
	configPath := fs.String("config", defaultConfigPath(), "配置文件路径")
	listen := fs.String("listen", "", "监听地址（默认 0.0.0.0:8080）")
	if err := fs.Parse(args); err != nil {
		return err
	}
	if len(strings.TrimSpace(*username)) < 2 {
		return errors.New("用户名长度至少 2 位")
	}
	if len(*password) < 6 {
		return errors.New("请通过 --password 提供至少 6 位密码")
	}

	cfg, err := loadConfigWithFlags(*configPath, *dataDir, *libraryDir, *listen, 0)
	if err != nil {
		return err
	}
	store, err := db.Open(filepath.Join(cfg.DataDir, "yueye.db"))
	if err != nil {
		return err
	}
	defer store.Close()

	hash, err := auth.HashPassword(*password)
	if err != nil {
		return err
	}

	ctx := context.Background()
	if existing, err := store.GetUserByUsername(ctx, *username); err == nil {
		if err := store.UpdateUserPassword(ctx, existing.Username, hash); err != nil {
			return err
		}
		fmt.Printf("已更新管理员 [%s] 密码。\n", existing.Username)
	} else {
		u := db.User{
			ID:            auth.RandomHex(12),
			Username:      strings.TrimSpace(*username),
			PasswordHash:  hash,
			Role:          "admin",
			LibrarySubdir: "",
			Status:        "active",
			CreatedAt:     time.Now().UnixMilli(),
		}
		if _, err := store.CreateUser(ctx, u); err != nil {
			return err
		}
		fmt.Printf("已创建管理员账号: %s (id=%s)\n", u.Username, u.ID)
	}

	if cfg.LibraryDir != "" {
		if err := config.SaveFile(*configPath, cfg); err != nil {
			return err
		}
		fmt.Printf("已保存配置至: %s (书库目录: %s)\n", *configPath, cfg.LibraryDir)
	}
	return nil
}

func cmdServe(args []string) error {
	fs := flag.NewFlagSet("serve", flag.ContinueOnError)
	listen := fs.String("listen", "", "HTTP 监听地址（默认 0.0.0.0:8080）")
	libraryDir := fs.String("library", "", "电脑本地书库目录（只读扫描）")
	dataDir := fs.String("data-dir", "", "SQLite 数据目录")
	configPath := fs.String("config", defaultConfigPath(), "配置文件路径")
	scanInterval := fs.Int("scan-interval", 0, "增量扫描间隔（秒，默认 30）")
	tlsCert := fs.String("tls-cert", "", "可选 TLS 证书路径")
	tlsKey := fs.String("tls-key", "", "可选 TLS 私钥路径")
	if err := fs.Parse(args); err != nil {
		return err
	}

	cfg, err := loadConfigWithFlags(*configPath, *dataDir, *libraryDir, *listen, *scanInterval)
	if err != nil {
		return err
	}
	if strings.TrimSpace(*tlsCert) != "" {
		cfg.TLSCert = *tlsCert
	}
	if strings.TrimSpace(*tlsKey) != "" {
		cfg.TLSKey = *tlsKey
	}
	if strings.TrimSpace(cfg.LibraryDir) == "" {
		return errors.New("请通过 --library、YUEYE_LIBRARY_DIR 或 config.json 指定电脑书库目录")
	}

	store, err := db.Open(filepath.Join(cfg.DataDir, "yueye.db"))
	if err != nil {
		return err
	}
	defer store.Close()

	sc := scanner.New(cfg.LibraryDir, store)
	res, err := sc.Scan(context.Background())
	if err != nil {
		return fmt.Errorf("首次扫描书库失败: %w", err)
	}
	log.Printf("首次扫描完成: 共 %d 本书 (新增 %d, 更新 %d, 缺失 %d, 耗时 %dms)",
		res.Total, res.Added, res.Updated, res.Missing, res.DurationMs)

	ctx, stop := signal.NotifyContext(context.Background(), os.Interrupt, syscall.SIGTERM)
	defer stop()

	// Background incremental rescan loop
	go func() {
		ticker := time.NewTicker(time.Duration(cfg.ScanIntervalSec) * time.Second)
		defer ticker.Stop()
		for {
			select {
			case <-ctx.Done():
				return
			case <-ticker.C:
				r, err := sc.Scan(ctx)
				if err != nil {
					log.Printf("定时扫描出错: %v", err)
					continue
				}
				if r.Added > 0 || r.Updated > 0 || r.Missing > 0 {
					log.Printf("定时增量扫描: 共 %d 本 (新增 %d, 更新 %d, 缺失 %d, %dms)",
						r.Total, r.Added, r.Updated, r.Missing, r.DurationMs)
				}
			}
		}
	}()

	authSvc := auth.NewService(store, cfg.JWTSecret)
	handler := httpapi.NewHandler(cfg, store, authSvc, sc)

	srv := &http.Server{
		Addr:              cfg.Listen,
		Handler:           handler,
		ReadHeaderTimeout: 15 * time.Second,
	}

	ln, err := net.Listen("tcp", cfg.Listen)
	if err != nil {
		return fmt.Errorf("监听 %s 失败: %w", cfg.Listen, err)
	}

	printBanner(cfg, ln.Addr().String())

	errCh := make(chan error, 1)
	go func() {
		if cfg.TLSCert != "" && cfg.TLSKey != "" {
			errCh <- srv.ServeTLS(ln, cfg.TLSCert, cfg.TLSKey)
		} else {
			errCh <- srv.Serve(ln)
		}
	}()

	select {
	case <-ctx.Done():
		log.Println("正在优雅关闭服务...")
		shutdownCtx, cancel := context.WithTimeout(context.Background(), 5*time.Second)
		defer cancel()
		return srv.Shutdown(shutdownCtx)
	case serveErr := <-errCh:
		if errors.Is(serveErr, http.ErrServerClosed) {
			return nil
		}
		return serveErr
	}
}

func printBanner(cfg config.Config, boundAddr string) {
	scheme := "http"
	if cfg.TLSCert != "" && cfg.TLSKey != "" {
		scheme = "https"
	}
	_, port, err := net.SplitHostPort(boundAddr)
	if err != nil || port == "" {
		port = "8080"
	}
	addrs := config.DetectAddresses()

	fmt.Println("============================================================")
	fmt.Printf("  枕书（Zhenshu）本机个人书库同步服务 yueye-server v%s\n", config.AppVersion)
	fmt.Println("------------------------------------------------------------")
	fmt.Printf("  书库目录 (只读): %s\n", cfg.LibraryDir)
	fmt.Printf("  数据目录 (WAL) : %s\n", cfg.DataDir)
	fmt.Printf("  注册策略       : %s\n", cfg.Registration)
	fmt.Printf("  本机访问地址   : %s://127.0.0.1:%s\n", scheme, port)
	if len(addrs.LAN) > 0 {
		for _, ip := range addrs.LAN {
			fmt.Printf("  局域网 Wi-Fi   : %s://%s:%s\n", scheme, ip, port)
		}
	} else {
		fmt.Println("  局域网 Wi-Fi   : (未检测到私有局域网 IPv4)")
	}
	if len(addrs.Tailscale) > 0 {
		for _, ip := range addrs.Tailscale {
			fmt.Printf("  Tailscale 直连 : %s://%s:%s\n", scheme, ip, port)
		}
	}
	fmt.Println("============================================================")
}

func cmdRescan(args []string) error {
	fs := flag.NewFlagSet("rescan", flag.ContinueOnError)
	libraryDir := fs.String("library", "", "电脑本地书库目录")
	dataDir := fs.String("data-dir", "", "数据库目录")
	configPath := fs.String("config", defaultConfigPath(), "配置文件路径")
	if err := fs.Parse(args); err != nil {
		return err
	}
	cfg, err := loadConfigWithFlags(*configPath, *dataDir, *libraryDir, "", 0)
	if err != nil {
		return err
	}
	if strings.TrimSpace(cfg.LibraryDir) == "" {
		return errors.New("请指定 --library 或在 config.json 中配置 libraryDir")
	}
	store, err := db.Open(filepath.Join(cfg.DataDir, "yueye.db"))
	if err != nil {
		return err
	}
	defer store.Close()

	sc := scanner.New(cfg.LibraryDir, store)
	res, err := sc.Scan(context.Background())
	if err != nil {
		return err
	}
	fmt.Printf("扫描完成: 共 %d 本书 (新增 %d, 更新 %d, 缺失 %d, 耗时 %dms)\n",
		res.Total, res.Added, res.Updated, res.Missing, res.DurationMs)
	return nil
}

func cmdCreateInvite(args []string) error {
	fs := flag.NewFlagSet("create-invite", flag.ContinueOnError)
	createdBy := fs.String("created-by", "admin", "创建者")
	subdir := fs.String("subdir", "", "可见书库子目录（留空则可见根目录）")
	maxUses := fs.Int("max-uses", 1, "最大可用次数")
	expiresHours := fs.Int("expires-hours", 168, "有效期小时数（0 表示不过期）")
	dataDir := fs.String("data-dir", "", "数据库目录")
	configPath := fs.String("config", defaultConfigPath(), "配置文件路径")
	if err := fs.Parse(args); err != nil {
		return err
	}
	cfg, err := loadConfigWithFlags(*configPath, *dataDir, "", "", 0)
	if err != nil {
		return err
	}
	store, err := db.Open(filepath.Join(cfg.DataDir, "yueye.db"))
	if err != nil {
		return err
	}
	defer store.Close()

	now := time.Now()
	var expMs int64
	if *expiresHours > 0 {
		expMs = now.Add(time.Duration(*expiresHours) * time.Hour).UnixMilli()
	}
	code := "YY-" + strings.ToUpper(auth.RandomHex(6))
	err = store.CreateInviteCode(context.Background(), db.InviteCode{
		Code:          code,
		CreatedBy:     *createdBy,
		LibrarySubdir: *subdir,
		MaxUses:       *maxUses,
		UsedCount:     0,
		ExpiresAt:     expMs,
		CreatedAt:     now.UnixMilli(),
	})
	if err != nil {
		return err
	}
	fmt.Printf("邀请码已生成: %s (目录范围: %q, 最大次数: %d)\n", code, db.CleanSubdir(*subdir), *maxUses)
	return nil
}

func cmdResetPassword(args []string) error {
	fs := flag.NewFlagSet("reset-password", flag.ContinueOnError)
	username := fs.String("username", "", "用户名")
	password := fs.String("password", "", "新密码（至少 6 位）")
	dataDir := fs.String("data-dir", "", "数据库目录")
	configPath := fs.String("config", defaultConfigPath(), "配置文件路径")
	if err := fs.Parse(args); err != nil {
		return err
	}
	if strings.TrimSpace(*username) == "" || len(*password) < 6 {
		return errors.New("请提供 --username 和至少 6 位 --password")
	}
	cfg, err := loadConfigWithFlags(*configPath, *dataDir, "", "", 0)
	if err != nil {
		return err
	}
	store, err := db.Open(filepath.Join(cfg.DataDir, "yueye.db"))
	if err != nil {
		return err
	}
	defer store.Close()

	hash, err := auth.HashPassword(*password)
	if err != nil {
		return err
	}
	if err := store.UpdateUserPassword(context.Background(), strings.TrimSpace(*username), hash); err != nil {
		return err
	}
	fmt.Printf("已重置账号 [%s] 的密码。\n", strings.TrimSpace(*username))
	return nil
}
