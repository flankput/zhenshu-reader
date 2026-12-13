package httpapi

import (
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"net"
	"net/http"
	"net/url"
	"os"
	"path/filepath"
	"regexp"
	"sort"
	"strconv"
	"strings"
	"time"

	"yueye-server/internal/auth"
	"yueye-server/internal/config"
	"yueye-server/internal/db"
	"yueye-server/internal/scanner"
	"yueye-server/internal/series"
)

type ctxKey string

const userCtxKey ctxKey = "auth_user"

type Server struct {
	cfg     config.Config
	store   *db.Store
	authSvc *auth.Service
	scanner *scanner.Scanner
	limiter *auth.RateLimiter
}

func NewHandler(cfg config.Config, store *db.Store, authSvc *auth.Service, sc *scanner.Scanner) http.Handler {
	s := &Server{
		cfg:     cfg,
		store:   store,
		authSvc: authSvc,
		scanner: sc,
		limiter: auth.NewRateLimiter(10, 15*time.Minute),
	}

	mux := http.NewServeMux()
	mux.HandleFunc("GET /api/v1/health", s.handleHealth)
	mux.HandleFunc("POST /api/v1/auth/login", s.handleLogin)
	mux.HandleFunc("POST /api/v1/auth/register", s.handleRegister)
	mux.HandleFunc("POST /api/v1/auth/refresh", s.handleRefresh)
	mux.HandleFunc("POST /api/v1/auth/logout", s.handleLogout)

	mux.Handle("GET /api/v1/books", s.requireAuth(http.HandlerFunc(s.handleListBooks)))
	mux.Handle("POST /api/v1/books/rescan", s.requireAuth(http.HandlerFunc(s.handleRescan)))
	mux.Handle("GET /api/v1/books/{id}/download", s.requireAuth(http.HandlerFunc(s.handleDownload)))

	mux.Handle("GET /api/v1/sync/state", s.requireAuth(http.HandlerFunc(s.handleSyncState)))
	mux.Handle("PUT /api/v1/sync/progress/{bookKey}", s.requireAuth(http.HandlerFunc(s.handlePutProgress)))
	mux.Handle("PUT /api/v1/sync/settings", s.requireAuth(http.HandlerFunc(s.handlePutSettings)))

	return s.corsMiddleware(mux)
}

func (s *Server) corsMiddleware(next http.Handler) http.Handler {
	return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		origin := r.Header.Get("Origin")
		allowOrigin := s.cfg.CORSOrigin
		if allowOrigin == "" || allowOrigin == "*" {
			if origin != "" {
				allowOrigin = origin
				w.Header().Set("Vary", "Origin")
			} else {
				allowOrigin = "*"
			}
		}
		w.Header().Set("Access-Control-Allow-Origin", allowOrigin)
		w.Header().Set("Access-Control-Allow-Methods", "GET, POST, PUT, DELETE, OPTIONS")
		w.Header().Set("Access-Control-Allow-Headers", "Authorization, Content-Type, Range, If-None-Match")
		w.Header().Set("Access-Control-Expose-Headers", "ETag, Content-Length, Content-Range, Content-Disposition, X-Content-Sha256")
		if r.Method == http.MethodOptions {
			w.WriteHeader(http.StatusNoContent)
			return
		}
		next.ServeHTTP(w, r)
	})
}

func (s *Server) requireAuth(next http.Handler) http.Handler {
	return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		hdr := strings.TrimSpace(r.Header.Get("Authorization"))
		if !strings.HasPrefix(strings.ToLower(hdr), "bearer ") {
			writeError(w, http.StatusUnauthorized, "missing bearer token")
			return
		}
		token := strings.TrimSpace(hdr[7:])
		claims, err := s.authSvc.ParseAccess(token)
		if err != nil {
			writeError(w, http.StatusUnauthorized, "invalid or expired access token")
			return
		}
		u, err := s.store.GetUserByID(r.Context(), claims.UserID)
		if err != nil || u.Status != "active" {
			writeError(w, http.StatusUnauthorized, "user unavailable")
			return
		}
		ctx := context.WithValue(r.Context(), userCtxKey, u)
		next.ServeHTTP(w, r.WithContext(ctx))
	})
}

func currentUser(ctx context.Context) db.User {
	u, _ := ctx.Value(userCtxKey).(db.User)
	return u
}

func (s *Server) handleHealth(w http.ResponseWriter, r *http.Request) {
	ver := s.cfg.Version
	if ver == "" {
		ver = config.AppVersion
	}
	reg := s.cfg.Registration
	if reg == "" {
		reg = "invite_only"
	}
	writeJSON(w, http.StatusOK, map[string]any{
		"version":      ver,
		"mode":         "local_folder",
		"registration": reg,
		"serverTime":   time.Now().UnixMilli(),
	})
}

func (s *Server) handleLogin(w http.ResponseWriter, r *http.Request) {
	ip := clientIP(r)
	now := time.Now()
	if !s.limiter.Allow(ip, now) {
		writeError(w, http.StatusTooManyRequests, "登录失败次数过多，请稍后再试")
		return
	}

	var req struct {
		Username   string `json:"username"`
		Password   string `json:"password"`
		DeviceName string `json:"deviceName"`
	}
	if err := decodeJSON(r, &req); err != nil {
		writeError(w, http.StatusBadRequest, "invalid request body")
		return
	}
	req.Username = strings.TrimSpace(req.Username)
	if req.Username == "" || req.Password == "" {
		writeError(w, http.StatusBadRequest, "请输入用户名和密码")
		return
	}

	u, err := s.store.GetUserByUsername(r.Context(), req.Username)
	if err != nil || u.Status != "active" || !auth.VerifyPassword(req.Password, u.PasswordHash) {
		s.limiter.RecordFailure(ip, now)
		writeError(w, http.StatusUnauthorized, "用户名或密码错误")
		return
	}
	s.limiter.Reset(ip)

	pair, err := s.authSvc.IssueTokens(r.Context(), u, req.DeviceName)
	if err != nil {
		writeError(w, http.StatusInternalServerError, "issue tokens failed")
		return
	}
	writeJSON(w, http.StatusOK, map[string]any{
		"accessToken":  pair.AccessToken,
		"refreshToken": pair.RefreshToken,
		"expiresIn":    pair.ExpiresIn,
		"user":         publicUser(u),
	})
}

func (s *Server) handleRegister(w http.ResponseWriter, r *http.Request) {
	var req struct {
		Username   string `json:"username"`
		Password   string `json:"password"`
		InviteCode string `json:"inviteCode"`
		DeviceName string `json:"deviceName"`
	}
	if err := decodeJSON(r, &req); err != nil {
		writeError(w, http.StatusBadRequest, "invalid request body")
		return
	}
	req.Username = strings.TrimSpace(req.Username)
	req.InviteCode = strings.TrimSpace(req.InviteCode)
	if len(req.Username) < 2 || len(req.Username) > 48 {
		writeError(w, http.StatusBadRequest, "用户名长度需为 2-48 位")
		return
	}
	if len(req.Password) < 6 {
		writeError(w, http.StatusBadRequest, "密码长度至少 6 位")
		return
	}

	if s.cfg.Registration == "closed" {
		writeError(w, http.StatusForbidden, "当前服务器已关闭注册")
		return
	}
	if s.cfg.Registration != "open" && req.InviteCode == "" {
		writeError(w, http.StatusForbidden, "需要有效邀请码才能注册")
		return
	}

	hash, err := auth.HashPassword(req.Password)
	if err != nil {
		writeError(w, http.StatusInternalServerError, "hash password failed")
		return
	}

	nowMs := time.Now().UnixMilli()
	newUser := db.User{
		ID:           auth.RandomHex(12),
		Username:     req.Username,
		PasswordHash: hash,
		Role:         "member",
		Status:       "active",
		CreatedAt:    nowMs,
	}

	var created db.User
	if s.cfg.Registration == "open" && req.InviteCode == "" {
		created, err = s.store.CreateUser(r.Context(), newUser)
	} else {
		created, err = s.store.ConsumeInviteCodeAndCreateUser(r.Context(), req.InviteCode, nowMs, newUser)
	}
	if err != nil {
		if errors.Is(err, db.ErrNotFound) || strings.Contains(err.Error(), "invite code") {
			writeError(w, http.StatusForbidden, "邀请码无效、已过期或已用尽")
			return
		}
		if strings.Contains(strings.ToLower(err.Error()), "unique") {
			writeError(w, http.StatusConflict, "用户名已存在")
			return
		}
		writeError(w, http.StatusBadRequest, err.Error())
		return
	}

	pair, err := s.authSvc.IssueTokens(r.Context(), created, req.DeviceName)
	if err != nil {
		writeError(w, http.StatusInternalServerError, "issue tokens failed")
		return
	}
	writeJSON(w, http.StatusCreated, map[string]any{
		"accessToken":  pair.AccessToken,
		"refreshToken": pair.RefreshToken,
		"expiresIn":    pair.ExpiresIn,
		"user":         publicUser(created),
	})
}

func (s *Server) handleRefresh(w http.ResponseWriter, r *http.Request) {
	var req struct {
		RefreshToken string `json:"refreshToken"`
		DeviceName   string `json:"deviceName"`
	}
	if err := decodeJSON(r, &req); err != nil || strings.TrimSpace(req.RefreshToken) == "" {
		writeError(w, http.StatusBadRequest, "missing refreshToken")
		return
	}

	pair, u, err := s.authSvc.RotateRefreshToken(r.Context(), req.RefreshToken, req.DeviceName)
	if err != nil {
		writeError(w, http.StatusUnauthorized, "refresh token invalid or expired")
		return
	}
	writeJSON(w, http.StatusOK, map[string]any{
		"accessToken":  pair.AccessToken,
		"refreshToken": pair.RefreshToken,
		"expiresIn":    pair.ExpiresIn,
		"user":         publicUser(u),
	})
}

func (s *Server) handleLogout(w http.ResponseWriter, r *http.Request) {
	var req struct {
		RefreshToken string `json:"refreshToken"`
	}
	_ = decodeJSON(r, &req)
	if strings.TrimSpace(req.RefreshToken) != "" {
		_ = s.authSvc.RevokeRefreshToken(r.Context(), req.RefreshToken)
	}
	writeJSON(w, http.StatusOK, map[string]any{"ok": true})
}

type bookListItem struct {
	ID           string              `json:"id"`
	Title        string              `json:"title"`
	Format       string              `json:"format"`
	EntryKind    string              `json:"entryKind"`
	SizeBytes    int64               `json:"sizeBytes"`
	SHA256       string              `json:"sha256"`
	RelPath      string              `json:"relPath"`
	FileName     string              `json:"fileName"`
	UpdatedAt    int64               `json:"updatedAt"`
	SeriesKey    string              `json:"seriesKey"`
	SeriesTitle  string              `json:"seriesTitle"`
	SegmentLabel string              `json:"segmentLabel"`
	SegmentOrder int                 `json:"segmentOrder"`
	Progress     *db.ReadingProgress `json:"progress,omitempty"`
}

type seriesListItem struct {
	SeriesKey    string              `json:"seriesKey"`
	Title        string              `json:"title"`
	SegmentCount int                 `json:"segmentCount"`
	TotalBytes   int64               `json:"totalBytes"`
	Formats      []string            `json:"formats"`
	UpdatedAt    int64               `json:"updatedAt"`
	Segments     []bookListItem      `json:"segments"`
	Progress     *db.ReadingProgress `json:"progress,omitempty"`
}

func (s *Server) handleListBooks(w http.ResponseWriter, r *http.Request) {
	u := currentUser(r.Context())
	q := r.URL.Query().Get("q")
	format := r.URL.Query().Get("format")

	entries, err := s.store.ListLibraryEntries(r.Context(), u.LibrarySubdir, q, format)
	if err != nil {
		writeError(w, http.StatusInternalServerError, "list books failed")
		return
	}
	progressList, err := s.store.ListProgressSince(r.Context(), u.ID, 0)
	if err != nil {
		writeError(w, http.StatusInternalServerError, "list progress failed")
		return
	}
	progressByKey := make(map[string]db.ReadingProgress, len(progressList))
	for _, p := range progressList {
		progressByKey[p.BookKey] = p
	}

	items := make([]bookListItem, 0, len(entries))
	seriesMap := make(map[string]*seriesListItem)
	seriesOrder := make([]string, 0)

	for _, e := range entries {
		sKey := e.SeriesKey
		if sKey == "" {
			sKey = series.SeriesKeyFromTitle(e.Title)
		}
		sTitle := e.SeriesTitle
		if sTitle == "" {
			sTitle = e.Title
		}
		var progPtr *db.ReadingProgress
		if sKey != "" {
			if p, ok := progressByKey[sKey]; ok {
				cp := p
				progPtr = &cp
			}
		}
		if progPtr == nil {
			if p, ok := progressByKey[e.SHA256]; ok {
				cp := p
				progPtr = &cp
			}
		}
		fileName := filepath.Base(filepath.FromSlash(e.RelPath))
		if e.EntryKind == scanner.KindFolderZip && !strings.HasSuffix(strings.ToLower(fileName), ".zip") {
			fileName += ".zip"
		}
		item := bookListItem{
			ID:           e.ID,
			Title:        e.Title,
			Format:       e.Format,
			EntryKind:    e.EntryKind,
			SizeBytes:    e.SizeBytes,
			SHA256:       e.SHA256,
			RelPath:      e.RelPath,
			FileName:     fileName,
			UpdatedAt:    e.UpdatedAt,
			SeriesKey:    sKey,
			SeriesTitle:  sTitle,
			SegmentLabel: e.SegmentLabel,
			SegmentOrder: e.SegmentOrder,
			Progress:     progPtr,
		}
		items = append(items, item)

		groupKey := sKey
		if groupKey == "" {
			groupKey = "entry:" + e.ID
		}
		grp, exists := seriesMap[groupKey]
		if !exists {
			grp = &seriesListItem{
				SeriesKey: groupKey,
				Title:     sTitle,
				UpdatedAt: e.UpdatedAt,
				Progress:  progPtr,
			}
			seriesMap[groupKey] = grp
			seriesOrder = append(seriesOrder, groupKey)
		}
		grp.Segments = append(grp.Segments, item)
		grp.SegmentCount = len(grp.Segments)
		grp.TotalBytes += e.SizeBytes
		if e.UpdatedAt > grp.UpdatedAt {
			grp.UpdatedAt = e.UpdatedAt
		}
		if grp.Progress == nil && progPtr != nil {
			grp.Progress = progPtr
		}
		hasFmt := false
		for _, f := range grp.Formats {
			if f == e.Format {
				hasFmt = true
				break
			}
		}
		if !hasFmt {
			grp.Formats = append(grp.Formats, e.Format)
		}
	}

	seriesOut := make([]seriesListItem, 0, len(seriesOrder))
	for _, k := range seriesOrder {
		grp := seriesMap[k]
		sort.SliceStable(grp.Segments, func(i, j int) bool {
			if grp.Segments[i].SegmentOrder != grp.Segments[j].SegmentOrder {
				return grp.Segments[i].SegmentOrder < grp.Segments[j].SegmentOrder
			}
			return grp.Segments[i].RelPath < grp.Segments[j].RelPath
		})
		seriesOut = append(seriesOut, *grp)
	}

	writeJSON(w, http.StatusOK, map[string]any{
		"books":      items,
		"series":     seriesOut,
		"total":      len(items),
		"lastScanAt": s.scanner.LastScanAt(),
	})
}

func (s *Server) handleRescan(w http.ResponseWriter, r *http.Request) {
	u := currentUser(r.Context())
	res, err := s.scanner.Scan(r.Context())
	if err != nil {
		writeError(w, http.StatusInternalServerError, fmt.Sprintf("scan failed: %v", err))
		return
	}
	visible, err := s.store.ListLibraryEntries(r.Context(), u.LibrarySubdir, "", "")
	if err != nil {
		writeError(w, http.StatusInternalServerError, "list visible books failed")
		return
	}
	writeJSON(w, http.StatusOK, map[string]any{
		"scanned":    res.Scanned,
		"added":      res.Added,
		"updated":    res.Updated,
		"missing":    res.Missing,
		"total":      len(visible),
		"durationMs": res.DurationMs,
		"lastScanAt": s.scanner.LastScanAt(),
	})
}

func (s *Server) handleDownload(w http.ResponseWriter, r *http.Request) {
	u := currentUser(r.Context())
	id := strings.TrimSpace(r.PathValue("id"))
	if id == "" {
		writeError(w, http.StatusBadRequest, "missing book id")
		return
	}
	entry, err := s.store.GetLibraryEntryByID(r.Context(), id)
	if err != nil || entry.Missing {
		writeError(w, http.StatusNotFound, "book not found")
		return
	}
	if !db.MatchesSubdir(entry.RelPath, u.LibrarySubdir) {
		writeError(w, http.StatusForbidden, "access denied")
		return
	}

	resolved, err := scanner.SafeResolvePath(s.cfg.LibraryDir, entry.RelPath)
	if err != nil {
		if errors.Is(err, os.ErrNotExist) {
			writeError(w, http.StatusNotFound, "file unavailable")
		} else {
			writeError(w, http.StatusForbidden, "unsafe file path")
		}
		return
	}
	if subdir := db.CleanSubdir(u.LibrarySubdir); subdir != "" {
		allowed, err := scanner.SafeResolvePath(s.cfg.LibraryDir, subdir)
		rel, relErr := filepath.Rel(allowed, resolved)
		if err != nil || relErr != nil || !filepath.IsLocal(rel) {
			writeError(w, http.StatusForbidden, "access denied")
			return
		}
	}

	etag := fmt.Sprintf(`"%s"`, entry.SHA256)
	w.Header().Set("ETag", etag)
	w.Header().Set("X-Content-Sha256", entry.SHA256)
	w.Header().Set("Cache-Control", "private, max-age=0, must-revalidate")

	if inm := strings.TrimSpace(r.Header.Get("If-None-Match")); inm != "" && (inm == etag || inm == "W/"+etag) {
		w.WriteHeader(http.StatusNotModified)
		return
	}

	fileName := filepath.Base(filepath.FromSlash(entry.RelPath))
	if entry.EntryKind == scanner.KindFolderZip {
		if !strings.HasSuffix(strings.ToLower(fileName), ".zip") {
			fileName += ".zip"
		}
		w.Header().Set("Content-Type", "application/zip")
		w.Header().Set("Content-Disposition", contentDisposition(fileName))
		if entry.SizeBytes > 0 {
			w.Header().Set("Content-Length", strconv.FormatInt(entry.SizeBytes, 10))
		}
		w.WriteHeader(http.StatusOK)
		_ = scanner.WriteFolderZip(s.cfg.LibraryDir, entry.RelPath, w)
		return
	}

	f, err := os.Open(resolved)
	if err != nil {
		writeError(w, http.StatusNotFound, "file unavailable")
		return
	}
	defer f.Close()

	info, err := f.Stat()
	if err != nil || info.IsDir() {
		writeError(w, http.StatusNotFound, "file unavailable")
		return
	}

	w.Header().Set("Content-Type", mimeForFormat(entry.Format))
	w.Header().Set("Content-Disposition", contentDisposition(fileName))
	http.ServeContent(w, r, fileName, info.ModTime(), f)
}

func (s *Server) handleSyncState(w http.ResponseWriter, r *http.Request) {
	u := currentUser(r.Context())
	var sinceMs int64
	if raw := strings.TrimSpace(r.URL.Query().Get("since")); raw != "" {
		if v, err := strconv.ParseInt(raw, 10, 64); err == nil && v >= 0 {
			sinceMs = v
		}
	}
	progress, err := s.store.ListProgressSince(r.Context(), u.ID, sinceMs)
	if err != nil {
		writeError(w, http.StatusInternalServerError, "query progress failed")
		return
	}
	if progress == nil {
		progress = []db.ReadingProgress{}
	}
	settings, err := s.store.GetSettings(r.Context(), u.ID)
	if err != nil {
		writeError(w, http.StatusInternalServerError, "query settings failed")
		return
	}
	writeJSON(w, http.StatusOK, map[string]any{
		"serverTime": time.Now().UnixMilli(),
		"progress":   progress,
		"settings":   settings,
	})
}

func (s *Server) handlePutProgress(w http.ResponseWriter, r *http.Request) {
	u := currentUser(r.Context())
	bookKey := strings.TrimSpace(r.PathValue("bookKey"))
	if bookKey == "" || len(bookKey) > 128 {
		writeError(w, http.StatusBadRequest, "invalid bookKey")
		return
	}
	var req struct {
		ChapterIndex int     `json:"chapterIndex"`
		ChapterTitle string  `json:"chapterTitle"`
		ScrollBlock  int     `json:"scrollBlock"`
		ScrollOffset int     `json:"scrollOffset"`
		Percent      float64 `json:"percent"`
		Anchor       string  `json:"anchor"`
		DeviceName   string  `json:"deviceName"`
		UpdatedAt    int64   `json:"updatedAt"`
	}
	if err := decodeJSON(r, &req); err != nil {
		writeError(w, http.StatusBadRequest, "invalid request body")
		return
	}
	if req.UpdatedAt <= 0 {
		req.UpdatedAt = time.Now().UnixMilli()
	}
	if req.ChapterIndex < 0 {
		req.ChapterIndex = 0
	}
	if req.Percent < 0 {
		req.Percent = 0
	}
	if req.Percent > 100 {
		req.Percent = 100
	}

	applied, saved, err := s.store.UpsertProgressLWW(r.Context(), db.ReadingProgress{
		UserID:       u.ID,
		BookKey:      bookKey,
		ChapterIndex: req.ChapterIndex,
		ChapterTitle: req.ChapterTitle,
		ScrollBlock:  req.ScrollBlock,
		ScrollOffset: req.ScrollOffset,
		Percent:      req.Percent,
		Anchor:       req.Anchor,
		DeviceName:   req.DeviceName,
		UpdatedAt:    req.UpdatedAt,
	})
	if err != nil {
		writeError(w, http.StatusInternalServerError, "save progress failed")
		return
	}
	writeJSON(w, http.StatusOK, map[string]any{
		"applied":  applied,
		"progress": saved,
	})
}

var hexColorPattern = regexp.MustCompile(`^#[0-9a-fA-F]{6}$`)

const maxCustomThemesJSONBytes = 8 * 1024

func sanitizeOptionalHex(raw string, fallback string) string {
	trimmed := strings.TrimSpace(raw)
	if trimmed == "" {
		return ""
	}
	if hexColorPattern.MatchString(trimmed) {
		return strings.ToUpper(trimmed)
	}
	return fallback
}

func sanitizeCustomThemesJSON(raw string, fallback string) string {
	trimmed := strings.TrimSpace(raw)
	if trimmed == "" {
		return "[]"
	}
	if len(trimmed) > maxCustomThemesJSONBytes {
		return fallback
	}
	var arr []any
	if err := json.Unmarshal([]byte(trimmed), &arr); err != nil || arr == nil {
		return fallback
	}
	return trimmed
}

func (s *Server) handlePutSettings(w http.ResponseWriter, r *http.Request) {
	u := currentUser(r.Context())
	var req struct {
		FontSize         int     `json:"fontSize"`
		LineSpacing      float64 `json:"lineSpacing"`
		Theme            string  `json:"theme"`
		ReaderMode       string  `json:"readerMode"`
		KeepAwake        bool    `json:"keepAwake"`
		FirstLineIndent  *bool   `json:"firstLineIndent"`
		ParagraphSpacing *int    `json:"paragraphSpacing"`
		HorizontalMargin *int    `json:"horizontalMargin"`
		FontFamily       *string `json:"fontFamily"`
		AccentColor      *string `json:"accentColor"`
		CustomBgColor    *string `json:"customBgColor"`
		CustomTextColor  *string `json:"customTextColor"`
		BgTexture        *string `json:"bgTexture"`
		BgApplyGlobal    *bool   `json:"bgApplyGlobal"`
		IconStyle        *string `json:"iconStyle"`
		ButtonStyle      *string `json:"buttonStyle"`
		IconTintMode     *string `json:"iconTintMode"`
		CustomThemesJson *string `json:"customThemesJson"`
		UpdatedAt        int64   `json:"updatedAt"`
	}
	if err := decodeJSON(r, &req); err != nil {
		writeError(w, http.StatusBadRequest, "invalid request body")
		return
	}
	if req.FontSize < 12 || req.FontSize > 32 {
		req.FontSize = 18
	}
	if req.LineSpacing < 1.2 || req.LineSpacing > 2.6 {
		req.LineSpacing = 1.8
	}
	switch req.Theme {
	case "light", "eyecare", "dark", "bamboo", "blossom", "slate", "pine_night", "oled", "custom":
	default:
		req.Theme = "light"
	}
	switch req.ReaderMode {
	case "paginated", "scroll":
	default:
		req.ReaderMode = "paginated"
	}
	if req.UpdatedAt <= 0 {
		req.UpdatedAt = time.Now().UnixMilli()
	}

	// 向后兼容 0.3.0 / 1.0.1 旧客户端：若请求未携带新排版或 1.1.0 外观字段，则保留服务端既有值（或默认值）
	existing, _ := s.store.GetSettings(r.Context(), u.ID)
	firstLineIndent := true
	paragraphSpacing := 12
	horizontalMargin := 22
	fontFamily := "sans"
	accentColor := ""
	customBgColor := ""
	customTextColor := ""
	bgTexture := "none"
	bgApplyGlobal := true
	iconStyle := "outlined"
	buttonStyle := "soft"
	iconTintMode := "neutral"
	customThemesJson := "[]"
	if existing != nil {
		firstLineIndent = existing.FirstLineIndent
		if existing.ParagraphSpacing >= 4 && existing.ParagraphSpacing <= 28 {
			paragraphSpacing = existing.ParagraphSpacing
		}
		if existing.HorizontalMargin == 16 || existing.HorizontalMargin == 22 || existing.HorizontalMargin == 30 {
			horizontalMargin = existing.HorizontalMargin
		}
		if existing.FontFamily == "serif" {
			fontFamily = "serif"
		}
		accentColor = existing.AccentColor
		customBgColor = existing.CustomBgColor
		customTextColor = existing.CustomTextColor
		if existing.BgTexture != "" {
			bgTexture = existing.BgTexture
		}
		bgApplyGlobal = existing.BgApplyGlobal
		if existing.IconStyle != "" {
			iconStyle = existing.IconStyle
		}
		if existing.ButtonStyle != "" {
			buttonStyle = existing.ButtonStyle
		}
		if existing.IconTintMode != "" {
			iconTintMode = existing.IconTintMode
		}
		if existing.CustomThemesJson != "" {
			customThemesJson = existing.CustomThemesJson
		}
	}
	if req.FirstLineIndent != nil {
		firstLineIndent = *req.FirstLineIndent
	}
	if req.ParagraphSpacing != nil && *req.ParagraphSpacing >= 4 && *req.ParagraphSpacing <= 28 {
		paragraphSpacing = *req.ParagraphSpacing
	}
	if req.HorizontalMargin != nil && (*req.HorizontalMargin == 16 || *req.HorizontalMargin == 22 || *req.HorizontalMargin == 30) {
		horizontalMargin = *req.HorizontalMargin
	}
	if req.FontFamily != nil {
		if *req.FontFamily == "serif" {
			fontFamily = "serif"
		} else if *req.FontFamily == "sans" {
			fontFamily = "sans"
		}
	}
	if req.AccentColor != nil {
		accentColor = sanitizeOptionalHex(*req.AccentColor, accentColor)
	}
	if req.CustomBgColor != nil {
		customBgColor = sanitizeOptionalHex(*req.CustomBgColor, customBgColor)
	}
	if req.CustomTextColor != nil {
		customTextColor = sanitizeOptionalHex(*req.CustomTextColor, customTextColor)
	}
	if req.BgTexture != nil {
		switch *req.BgTexture {
		case "none", "paper", "parchment", "gradient":
			bgTexture = *req.BgTexture
		}
	}
	if req.BgApplyGlobal != nil {
		bgApplyGlobal = *req.BgApplyGlobal
	}
	if req.IconStyle != nil {
		switch *req.IconStyle {
		case "outlined", "rounded", "twotone":
			iconStyle = *req.IconStyle
		}
	}
	if req.ButtonStyle != nil {
		switch *req.ButtonStyle {
		case "soft", "pill", "minimal":
			buttonStyle = *req.ButtonStyle
		}
	}
	if req.IconTintMode != nil {
		switch *req.IconTintMode {
		case "neutral", "accent":
			iconTintMode = *req.IconTintMode
		}
	}
	if req.CustomThemesJson != nil {
		customThemesJson = sanitizeCustomThemesJSON(*req.CustomThemesJson, customThemesJson)
	}

	applied, saved, err := s.store.UpsertSettingsLWW(r.Context(), db.UserSettings{
		UserID:           u.ID,
		FontSize:         req.FontSize,
		LineSpacing:      req.LineSpacing,
		Theme:            req.Theme,
		ReaderMode:       req.ReaderMode,
		KeepAwake:        req.KeepAwake,
		FirstLineIndent:  firstLineIndent,
		ParagraphSpacing: paragraphSpacing,
		HorizontalMargin: horizontalMargin,
		FontFamily:       fontFamily,
		AccentColor:      accentColor,
		CustomBgColor:    customBgColor,
		CustomTextColor:  customTextColor,
		BgTexture:        bgTexture,
		BgApplyGlobal:    bgApplyGlobal,
		IconStyle:        iconStyle,
		ButtonStyle:      buttonStyle,
		IconTintMode:     iconTintMode,
		CustomThemesJson: customThemesJson,
		UpdatedAt:        req.UpdatedAt,
	})
	if err != nil {
		writeError(w, http.StatusInternalServerError, "save settings failed")
		return
	}
	writeJSON(w, http.StatusOK, map[string]any{
		"applied":  applied,
		"settings": saved,
	})
}

func publicUser(u db.User) map[string]any {
	return map[string]any{
		"id":            u.ID,
		"username":      u.Username,
		"role":          u.Role,
		"librarySubdir": u.LibrarySubdir,
	}
}

func decodeJSON(r *http.Request, dst any) error {
	dec := json.NewDecoder(http.MaxBytesReader(nil, r.Body, 1<<20))
	return dec.Decode(dst)
}

func writeJSON(w http.ResponseWriter, status int, payload any) {
	w.Header().Set("Content-Type", "application/json; charset=utf-8")
	w.WriteHeader(status)
	_ = json.NewEncoder(w).Encode(payload)
}

func writeError(w http.ResponseWriter, status int, msg string) {
	writeJSON(w, status, map[string]string{"error": msg})
}

func clientIP(r *http.Request) string {
	host, _, err := net.SplitHostPort(r.RemoteAddr)
	if err != nil {
		return r.RemoteAddr
	}
	return host
}

func mimeForFormat(format string) string {
	switch strings.ToUpper(format) {
	case "PDF":
		return "application/pdf"
	case "DOCX":
		return "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
	case "ZIP":
		return "application/zip"
	case "MARKDOWN":
		return "text/markdown; charset=utf-8"
	default:
		return "text/plain; charset=utf-8"
	}
}

func contentDisposition(fileName string) string {
	asciiFallback := strings.Map(func(r rune) rune {
		if r >= 0x20 && r <= 0x7e && r != '"' && r != '\\' && r != ';' {
			return r
		}
		return '_'
	}, fileName)
	if asciiFallback == "" {
		asciiFallback = "book"
	}
	return fmt.Sprintf(`attachment; filename="%s"; filename*=UTF-8''%s`, asciiFallback, url.PathEscape(fileName))
}
