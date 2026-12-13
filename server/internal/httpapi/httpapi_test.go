package httpapi

import (
	"archive/zip"
	"bytes"
	"context"
	"encoding/json"
	"io"
	"net/http"
	"net/http/httptest"
	"net/url"
	"os"
	"path/filepath"
	"testing"
	"time"

	"yueye-server/internal/auth"
	"yueye-server/internal/config"
	"yueye-server/internal/db"
	"yueye-server/internal/scanner"
)

func setupTestServer(t *testing.T) (*httptest.Server, *db.Store, *scanner.Scanner, string) {
	t.Helper()
	libDir := t.TempDir()
	// Admin root book
	if err := os.WriteFile(filepath.Join(libDir, "root-novel.txt"), []byte("0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ"), 0o644); err != nil {
		t.Fatal(err)
	}
	// Member subdir book
	bobDir := filepath.Join(libDir, "bob")
	if err := os.MkdirAll(bobDir, 0o755); err != nil {
		t.Fatal(err)
	}
	if err := os.WriteFile(filepath.Join(bobDir, "bob-book.md"), []byte("# Bob Book\nhello bob"), 0o644); err != nil {
		t.Fatal(err)
	}
	// Illustrated folder novel
	illusDir := filepath.Join(libDir, "illus-novel")
	if err := os.MkdirAll(filepath.Join(illusDir, "images"), 0o755); err != nil {
		t.Fatal(err)
	}
	if err := os.WriteFile(filepath.Join(illusDir, "main.md"), []byte("# 第一章\n![p](images/1.png)"), 0o644); err != nil {
		t.Fatal(err)
	}
	if err := os.WriteFile(filepath.Join(illusDir, "images", "1.png"), []byte("PNGDATA"), 0o644); err != nil {
		t.Fatal(err)
	}

	store, err := db.Open(filepath.Join(t.TempDir(), "test.db"))
	if err != nil {
		t.Fatalf("db.Open: %v", err)
	}
	t.Cleanup(func() { store.Close() })

	hash, err := auth.HashPassword("adminpass123")
	if err != nil {
		t.Fatal(err)
	}
	if _, err := store.CreateUser(context.Background(), db.User{
		ID:            "admin-1",
		Username:      "admin",
		PasswordHash:  hash,
		Role:          "admin",
		LibrarySubdir: "",
		Status:        "active",
		CreatedAt:     time.Now().UnixMilli(),
	}); err != nil {
		t.Fatal(err)
	}
	if err := store.CreateInviteCode(context.Background(), db.InviteCode{
		Code:          "INVITE-BOB",
		CreatedBy:     "admin-1",
		LibrarySubdir: "bob",
		MaxUses:       1,
		ExpiresAt:     time.Now().Add(24 * time.Hour).UnixMilli(),
		CreatedAt:     time.Now().UnixMilli(),
	}); err != nil {
		t.Fatal(err)
	}

	sc := scanner.New(libDir, store)
	if _, err := sc.Scan(context.Background()); err != nil {
		t.Fatal(err)
	}

	cfg := config.Config{
		Version:      "0.4.0",
		LibraryDir:   libDir,
		Registration: "invite_only",
		JWTSecret:    "test-secret-0123456789",
	}
	authSvc := auth.NewService(store, cfg.JWTSecret)
	handler := NewHandler(cfg, store, authSvc, sc)
	ts := httptest.NewServer(handler)
	t.Cleanup(ts.Close)
	return ts, store, sc, libDir
}

func doJSON(t *testing.T, method, url, token string, body any) *http.Response {
	t.Helper()
	var r io.Reader
	if body != nil {
		b, err := json.Marshal(body)
		if err != nil {
			t.Fatal(err)
		}
		r = bytes.NewReader(b)
	}
	req, err := http.NewRequest(method, url, r)
	if err != nil {
		t.Fatal(err)
	}
	if body != nil {
		req.Header.Set("Content-Type", "application/json")
	}
	if token != "" {
		req.Header.Set("Authorization", "Bearer "+token)
	}
	resp, err := http.DefaultClient.Do(req)
	if err != nil {
		t.Fatal(err)
	}
	return resp
}

func TestEndToEndAPI_AuthIsolationDownloadAndSync(t *testing.T) {
	ts, _, _, _ := setupTestServer(t)

	// 1. Health endpoint
	resp := doJSON(t, "GET", ts.URL+"/api/v1/health", "", nil)
	if resp.StatusCode != 200 {
		t.Fatalf("health status = %d", resp.StatusCode)
	}
	var health map[string]any
	_ = json.NewDecoder(resp.Body).Decode(&health)
	resp.Body.Close()
	if health["version"] != "0.4.0" || health["mode"] != "local_folder" || health["registration"] != "invite_only" {
		t.Fatalf("unexpected health payload: %+v", health)
	}

	// 2. Unauthenticated books access rejected
	resp = doJSON(t, "GET", ts.URL+"/api/v1/books", "", nil)
	resp.Body.Close()
	if resp.StatusCode != 401 {
		t.Fatalf("expected 401 without token, got %d", resp.StatusCode)
	}

	// 3. Admin login
	resp = doJSON(t, "POST", ts.URL+"/api/v1/auth/login", "", map[string]string{
		"username":   "admin",
		"password":   "adminpass123",
		"deviceName": "xaga",
	})
	if resp.StatusCode != 200 {
		t.Fatalf("admin login status = %d", resp.StatusCode)
	}
	var adminAuth struct {
		AccessToken  string `json:"accessToken"`
		RefreshToken string `json:"refreshToken"`
	}
	_ = json.NewDecoder(resp.Body).Decode(&adminAuth)
	resp.Body.Close()

	// 4. Register bob with invite code (scoped to library_subdir = "bob")
	resp = doJSON(t, "POST", ts.URL+"/api/v1/auth/register", "", map[string]string{
		"username":   "bob",
		"password":   "bobpass123",
		"inviteCode": "INVITE-BOB",
		"deviceName": "web",
	})
	if resp.StatusCode != 201 {
		b, _ := io.ReadAll(resp.Body)
		t.Fatalf("bob register status = %d, body = %s", resp.StatusCode, string(b))
	}
	var bobAuth struct {
		AccessToken  string `json:"accessToken"`
		RefreshToken string `json:"refreshToken"`
	}
	_ = json.NewDecoder(resp.Body).Decode(&bobAuth)
	resp.Body.Close()

	// Reusing exhausted invite code must fail
	resp = doJSON(t, "POST", ts.URL+"/api/v1/auth/register", "", map[string]string{
		"username":   "charlie",
		"password":   "charlie123",
		"inviteCode": "INVITE-BOB",
	})
	resp.Body.Close()
	if resp.StatusCode != 400 && resp.StatusCode != 403 {
		t.Fatalf("expected exhausted invite code rejection, got %d", resp.StatusCode)
	}

	// 5. Admin sees all 3 books; Bob sees only 1 book inside bob/
	resp = doJSON(t, "GET", ts.URL+"/api/v1/books", adminAuth.AccessToken, nil)
	var adminBooks struct {
		Books []struct {
			ID        string `json:"id"`
			RelPath   string `json:"relPath"`
			Format    string `json:"format"`
			EntryKind string `json:"entryKind"`
			SHA256    string `json:"sha256"`
		} `json:"books"`
	}
	_ = json.NewDecoder(resp.Body).Decode(&adminBooks)
	resp.Body.Close()
	if len(adminBooks.Books) != 3 {
		t.Fatalf("expected admin to see 3 books, got %d: %+v", len(adminBooks.Books), adminBooks.Books)
	}

	resp = doJSON(t, "GET", ts.URL+"/api/v1/books", bobAuth.AccessToken, nil)
	var bobBooks struct {
		Books []struct {
			ID      string `json:"id"`
			RelPath string `json:"relPath"`
		} `json:"books"`
	}
	_ = json.NewDecoder(resp.Body).Decode(&bobBooks)
	resp.Body.Close()
	if len(bobBooks.Books) != 1 || bobBooks.Books[0].RelPath != "bob/bob-book.md" {
		t.Fatalf("expected bob to only see bob/bob-book.md, got %+v", bobBooks.Books)
	}
	resp = doJSON(t, "GET", ts.URL+"/api/v1/books/"+bobBooks.Books[0].ID+"/download", bobAuth.AccessToken, nil)
	bobContent, err := io.ReadAll(resp.Body)
	resp.Body.Close()
	if err != nil || resp.StatusCode != 200 || string(bobContent) != "# Bob Book\nhello bob" {
		t.Fatalf("member could not read own book: status=%d err=%v", resp.StatusCode, err)
	}

	// Find root-novel.txt ID & illus-novel ID
	var rootBookID, rootBookSHA, illusBookID string
	for _, b := range adminBooks.Books {
		if b.RelPath == "root-novel.txt" {
			rootBookID = b.ID
			rootBookSHA = b.SHA256
		}
		if b.RelPath == "illus-novel" {
			illusBookID = b.ID
		}
	}

	// Bob must be forbidden from downloading admin's root-novel.txt!
	resp = doJSON(t, "GET", ts.URL+"/api/v1/books/"+rootBookID+"/download", bobAuth.AccessToken, nil)
	resp.Body.Close()
	if resp.StatusCode != 403 && resp.StatusCode != 404 {
		t.Fatalf("expected bob forbidden from downloading admin book, got %d", resp.StatusCode)
	}

	// 6. Range download + ETag 304 for FILE
	req, _ := http.NewRequest("GET", ts.URL+"/api/v1/books/"+rootBookID+"/download", nil)
	req.Header.Set("Authorization", "Bearer "+adminAuth.AccessToken)
	req.Header.Set("Range", "bytes=0-9")
	resp, err = http.DefaultClient.Do(req)
	if err != nil {
		t.Fatal(err)
	}
	partial, _ := io.ReadAll(resp.Body)
	etag := resp.Header.Get("ETag")
	resp.Body.Close()
	if resp.StatusCode != 206 || string(partial) != "0123456789" {
		t.Fatalf("expected 206 '0123456789', got status=%d body=%q", resp.StatusCode, string(partial))
	}
	if etag == "" {
		t.Fatalf("expected ETag header on download")
	}

	req2, _ := http.NewRequest("GET", ts.URL+"/api/v1/books/"+rootBookID+"/download", nil)
	req2.Header.Set("Authorization", "Bearer "+adminAuth.AccessToken)
	req2.Header.Set("If-None-Match", etag)
	resp2, err := http.DefaultClient.Do(req2)
	if err != nil {
		t.Fatal(err)
	}
	resp2.Body.Close()
	if resp2.StatusCode != 304 {
		t.Fatalf("expected 304 Not Modified for matching ETag, got %d", resp2.StatusCode)
	}

	// 7. FOLDER_ZIP streaming download produces valid ZIP
	resp = doJSON(t, "GET", ts.URL+"/api/v1/books/"+illusBookID+"/download", adminAuth.AccessToken, nil)
	zipBytes, _ := io.ReadAll(resp.Body)
	resp.Body.Close()
	if resp.StatusCode != 200 {
		t.Fatalf("folder zip download status = %d", resp.StatusCode)
	}
	zr, err := zip.NewReader(bytes.NewReader(zipBytes), int64(len(zipBytes)))
	if err != nil || len(zr.File) != 2 {
		t.Fatalf("expected valid zip with 2 entries, err=%v count=%d", err, len(zr.File))
	}

	// 8. Sync progress LWW + isolation + settings LWW
	resp = doJSON(t, "PUT", ts.URL+"/api/v1/sync/progress/"+rootBookSHA, adminAuth.AccessToken, map[string]any{
		"chapterIndex": 16,
		"scrollBlock":  5,
		"scrollOffset": 120,
		"percent":      80.5,
		"anchor":       "ch17",
		"deviceName":   "xaga",
		"updatedAt":    20000,
	})
	if resp.StatusCode != 200 {
		t.Fatalf("put progress status = %d", resp.StatusCode)
	}
	resp.Body.Close()

	// Stale progress rejected
	resp = doJSON(t, "PUT", ts.URL+"/api/v1/sync/progress/"+rootBookSHA, adminAuth.AccessToken, map[string]any{
		"chapterIndex": 2,
		"percent":      10.0,
		"deviceName":   "web",
		"updatedAt":    10000,
	})
	var lwwResp struct {
		Applied  bool `json:"applied"`
		Progress struct {
			ChapterIndex int `json:"chapterIndex"`
		} `json:"progress"`
	}
	_ = json.NewDecoder(resp.Body).Decode(&lwwResp)
	resp.Body.Close()
	if lwwResp.Applied || lwwResp.Progress.ChapterIndex != 16 {
		t.Fatalf("expected stale progress rejected with ch 16 returned, got %+v", lwwResp)
	}

	// Settings sync
	resp = doJSON(t, "PUT", ts.URL+"/api/v1/sync/settings", adminAuth.AccessToken, map[string]any{
		"fontSize":    19,
		"lineSpacing": 1.85,
		"theme":       "dark",
		"readerMode":  "scroll",
		"keepAwake":   true,
		"updatedAt":   25000,
	})
	if resp.StatusCode != 200 {
		t.Fatalf("put settings status = %d", resp.StatusCode)
	}
	resp.Body.Close()

	// Bob's sync state must NOT include admin's progress or settings
	resp = doJSON(t, "GET", ts.URL+"/api/v1/sync/state?since=0", bobAuth.AccessToken, nil)
	var bobState struct {
		Progress []any          `json:"progress"`
		Settings map[string]any `json:"settings"`
	}
	_ = json.NewDecoder(resp.Body).Decode(&bobState)
	resp.Body.Close()
	if len(bobState.Progress) != 0 || bobState.Settings != nil {
		t.Fatalf("expected bob sync state empty, got %+v", bobState)
	}

	// 9. Refresh token rotation & logout
	resp = doJSON(t, "POST", ts.URL+"/api/v1/auth/refresh", "", map[string]string{
		"refreshToken": adminAuth.RefreshToken,
		"deviceName":   "xaga",
	})
	if resp.StatusCode != 200 {
		t.Fatalf("refresh status = %d", resp.StatusCode)
	}
	var refreshed struct {
		AccessToken  string `json:"accessToken"`
		RefreshToken string `json:"refreshToken"`
	}
	_ = json.NewDecoder(resp.Body).Decode(&refreshed)
	resp.Body.Close()

	resp = doJSON(t, "POST", ts.URL+"/api/v1/auth/logout", refreshed.AccessToken, map[string]string{
		"refreshToken": refreshed.RefreshToken,
	})
	resp.Body.Close()
	if resp.StatusCode != 200 {
		t.Fatalf("logout status = %d", resp.StatusCode)
	}

	resp = doJSON(t, "POST", ts.URL+"/api/v1/auth/refresh", "", map[string]string{
		"refreshToken": refreshed.RefreshToken,
	})
	resp.Body.Close()
	if resp.StatusCode != 401 {
		t.Fatalf("expected 401 after logout revoke, got %d", resp.StatusCode)
	}
}

func TestSearchFilterRescanAndLoginRateLimit(t *testing.T) {
	ts, _, _, libDir := setupTestServer(t)

	// Login as admin
	resp := doJSON(t, "POST", ts.URL+"/api/v1/auth/login", "", map[string]string{
		"username": "admin",
		"password": "adminpass123",
	})
	var authRes struct {
		AccessToken string `json:"accessToken"`
	}
	_ = json.NewDecoder(resp.Body).Decode(&authRes)
	resp.Body.Close()

	// Search & format filter
	resp = doJSON(t, "GET", ts.URL+"/api/v1/books?q=bob&format=MARKDOWN", authRes.AccessToken, nil)
	var listRes struct {
		Books []struct {
			Title string `json:"title"`
		} `json:"books"`
	}
	_ = json.NewDecoder(resp.Body).Decode(&listRes)
	resp.Body.Close()
	if len(listRes.Books) != 1 || listRes.Books[0].Title != "bob-book" {
		t.Fatalf("expected 1 filtered book 'bob-book', got %+v", listRes.Books)
	}

	// Add a new PDF file and call POST /api/v1/books/rescan
	if err := os.WriteFile(filepath.Join(libDir, "new-story.pdf"), []byte("%PDF-1.4\n"), 0o644); err != nil {
		t.Fatal(err)
	}
	resp = doJSON(t, "POST", ts.URL+"/api/v1/books/rescan", authRes.AccessToken, nil)
	var scanRes struct {
		Added int `json:"added"`
		Total int `json:"total"`
	}
	_ = json.NewDecoder(resp.Body).Decode(&scanRes)
	resp.Body.Close()
	if resp.StatusCode != 200 || scanRes.Added != 1 || scanRes.Total != 4 {
		t.Fatalf("expected rescan added=1 total=4, got status=%d res=%+v", resp.StatusCode, scanRes)
	}

	// Login rate limit: 10 failed attempts -> 11th returns 429
	for i := 0; i < 10; i++ {
		r := doJSON(t, "POST", ts.URL+"/api/v1/auth/login", "", map[string]string{
			"username": "admin",
			"password": "wrong-password",
		})
		r.Body.Close()
		if r.StatusCode != 401 {
			t.Fatalf("attempt %d expected 401, got %d", i+1, r.StatusCode)
		}
	}
	r429 := doJSON(t, "POST", ts.URL+"/api/v1/auth/login", "", map[string]string{
		"username": "admin",
		"password": "wrong-password",
	})
	r429.Body.Close()
	if r429.StatusCode != 429 {
		t.Fatalf("expected 429 after 10 failures, got %d", r429.StatusCode)
	}
}

func TestSettingsSyncBackwardCompatibility(t *testing.T) {
	ts, _, _, _ := setupTestServer(t)

	resp := doJSON(t, "POST", ts.URL+"/api/v1/auth/login", "", map[string]string{
		"username": "admin",
		"password": "adminpass123",
	})
	var authRes struct {
		AccessToken string `json:"accessToken"`
	}
	_ = json.NewDecoder(resp.Body).Decode(&authRes)
	resp.Body.Close()

	// 1. 0.4.0 client writes all 4 new typography settings
	resp = doJSON(t, "PUT", ts.URL+"/api/v1/sync/settings", authRes.AccessToken, map[string]any{
		"fontSize":         20,
		"lineSpacing":      1.9,
		"theme":            "eyecare",
		"readerMode":       "scroll",
		"keepAwake":        true,
		"firstLineIndent":  false,
		"paragraphSpacing": 20,
		"horizontalMargin": 30,
		"fontFamily":       "serif",
		"updatedAt":        5000,
	})
	if resp.StatusCode != 200 {
		t.Fatalf("put 0.4.0 settings status = %d", resp.StatusCode)
	}
	resp.Body.Close()

	// 2. Legacy 0.3.0 client sends a newer update WITHOUT the 4 new fields
	resp = doJSON(t, "PUT", ts.URL+"/api/v1/sync/settings", authRes.AccessToken, map[string]any{
		"fontSize":    22,
		"lineSpacing": 2.0,
		"theme":       "dark",
		"readerMode":  "paginated",
		"keepAwake":   false,
		"updatedAt":   6000,
	})
	if resp.StatusCode != 200 {
		t.Fatalf("put legacy 0.3.0 settings status = %d", resp.StatusCode)
	}
	var putOut struct {
		Applied  bool `json:"applied"`
		Settings struct {
			FontSize         int    `json:"fontSize"`
			FirstLineIndent  bool   `json:"firstLineIndent"`
			ParagraphSpacing int    `json:"paragraphSpacing"`
			HorizontalMargin int    `json:"horizontalMargin"`
			FontFamily       string `json:"fontFamily"`
		} `json:"settings"`
	}
	_ = json.NewDecoder(resp.Body).Decode(&putOut)
	resp.Body.Close()

	if !putOut.Applied || putOut.Settings.FontSize != 22 {
		t.Fatalf("expected legacy update applied with fontSize=22, got %+v", putOut)
	}
	if putOut.Settings.FirstLineIndent != false || putOut.Settings.ParagraphSpacing != 20 || putOut.Settings.HorizontalMargin != 30 || putOut.Settings.FontFamily != "serif" {
		t.Fatalf("expected legacy client not to clobber 0.4.0 fields, got %+v", putOut.Settings)
	}
}

func TestAppearance110SyncValidationAnd101Compatibility(t *testing.T) {
	ts, _, _, _ := setupTestServer(t)

	resp := doJSON(t, "POST", ts.URL+"/api/v1/auth/login", "", map[string]string{
		"username": "admin",
		"password": "adminpass123",
	})
	var authRes struct {
		AccessToken string `json:"accessToken"`
	}
	_ = json.NewDecoder(resp.Body).Decode(&authRes)
	resp.Body.Close()

	// 1. All 9 theme presets accepted + full 1.1.0 appearance fields saved
	themes := []string{"light", "eyecare", "dark", "bamboo", "blossom", "slate", "pine_night", "oled", "custom"}
	tsNow := int64(10000)
	for _, th := range themes {
		tsNow += 100
		r := doJSON(t, "PUT", ts.URL+"/api/v1/sync/settings", authRes.AccessToken, map[string]any{
			"fontSize":    18,
			"lineSpacing": 1.8,
			"theme":       th,
			"readerMode":  "paginated",
			"keepAwake":   true,
			"updatedAt":   tsNow,
		})
		var out struct {
			Applied  bool            `json:"applied"`
			Settings db.UserSettings `json:"settings"`
		}
		_ = json.NewDecoder(r.Body).Decode(&out)
		r.Body.Close()
		if r.StatusCode != 200 || !out.Applied || out.Settings.Theme != th {
			t.Fatalf("theme %q failed: status=%d out=%+v", th, r.StatusCode, out)
		}
	}

	// 2. Write complete 1.1.0 custom appearance settings
	customJSON := `[{"id":"ct_1","name":"深海蓝","bgHex":"#142236","textHex":"","accentHex":"#B3643E","texture":"paper"}]`
	tsNow += 100
	resp = doJSON(t, "PUT", ts.URL+"/api/v1/sync/settings", authRes.AccessToken, map[string]any{
		"fontSize":         20,
		"lineSpacing":      1.9,
		"theme":            "custom",
		"readerMode":       "scroll",
		"keepAwake":        true,
		"firstLineIndent":  true,
		"paragraphSpacing": 16,
		"horizontalMargin": 30,
		"fontFamily":       "serif",
		"accentColor":      "#b3643e",
		"customBgColor":    "#142236",
		"customTextColor":  "#e0e6ee",
		"bgTexture":        "paper",
		"bgApplyGlobal":    false,
		"iconStyle":        "twotone",
		"buttonStyle":      "minimal",
		"iconTintMode":     "accent",
		"customThemesJson": customJSON,
		"updatedAt":        tsNow,
	})
	var v110Out struct {
		Applied  bool            `json:"applied"`
		Settings db.UserSettings `json:"settings"`
	}
	_ = json.NewDecoder(resp.Body).Decode(&v110Out)
	resp.Body.Close()
	if resp.StatusCode != 200 || !v110Out.Applied {
		t.Fatalf("put 1.1.0 appearance failed: status=%d out=%+v", resp.StatusCode, v110Out)
	}
	if v110Out.Settings.AccentColor != "#B3643E" || v110Out.Settings.CustomBgColor != "#142236" ||
		v110Out.Settings.BgTexture != "paper" || v110Out.Settings.BgApplyGlobal != false ||
		v110Out.Settings.IconStyle != "twotone" || v110Out.Settings.ButtonStyle != "minimal" ||
		v110Out.Settings.IconTintMode != "accent" || v110Out.Settings.CustomThemesJson != customJSON {
		t.Fatalf("unexpected 1.1.0 settings stored: %+v", v110Out.Settings)
	}

	// 3. Invalid HEX, invalid enum, and oversized (> 8 KiB) customThemesJson must be safely rejected/fallback to existing
	oversized := `[{"name":"` + string(bytes.Repeat([]byte("a"), 9000)) + `"}]`
	tsNow += 100
	resp = doJSON(t, "PUT", ts.URL+"/api/v1/sync/settings", authRes.AccessToken, map[string]any{
		"fontSize":         20,
		"lineSpacing":      1.9,
		"theme":            "custom",
		"readerMode":       "scroll",
		"keepAwake":        true,
		"accentColor":      "not-a-hex",
		"customBgColor":    "#12345",
		"bgTexture":        "glitter",
		"iconStyle":        "neon",
		"buttonStyle":      "triangle",
		"iconTintMode":     "rainbow",
		"customThemesJson": oversized,
		"updatedAt":        tsNow,
	})
	var badOut struct {
		Settings db.UserSettings `json:"settings"`
	}
	_ = json.NewDecoder(resp.Body).Decode(&badOut)
	resp.Body.Close()
	if badOut.Settings.AccentColor != "#B3643E" || badOut.Settings.CustomBgColor != "#142236" ||
		badOut.Settings.BgTexture != "paper" || badOut.Settings.IconStyle != "twotone" ||
		badOut.Settings.ButtonStyle != "minimal" || badOut.Settings.IconTintMode != "accent" ||
		badOut.Settings.CustomThemesJson != customJSON {
		t.Fatalf("invalid values must fall back to existing valid settings, got: %+v", badOut.Settings)
	}

	// 3b. JSON "null" for customThemesJson must NOT overwrite existing valid array
	tsNow += 100
	resp = doJSON(t, "PUT", ts.URL+"/api/v1/sync/settings", authRes.AccessToken, map[string]any{
		"fontSize":         20,
		"lineSpacing":      1.9,
		"theme":            "custom",
		"readerMode":       "scroll",
		"keepAwake":        true,
		"customThemesJson": "null",
		"updatedAt":        tsNow,
	})
	var nullOut struct {
		Settings db.UserSettings `json:"settings"`
	}
	_ = json.NewDecoder(resp.Body).Decode(&nullOut)
	resp.Body.Close()
	if nullOut.Settings.CustomThemesJson != customJSON {
		t.Fatalf("JSON null customThemesJson must fall back to existing valid array, got: %q", nullOut.Settings.CustomThemesJson)
	}

	// 4. Legacy 1.0.1 client (sends old 9 fields without 1.1.0 appearance fields) MUST preserve all 9 appearance fields!
	tsNow += 100
	resp = doJSON(t, "PUT", ts.URL+"/api/v1/sync/settings", authRes.AccessToken, map[string]any{
		"fontSize":         22,
		"lineSpacing":      2.0,
		"theme":            "dark",
		"readerMode":       "paginated",
		"keepAwake":        false,
		"firstLineIndent":  false,
		"paragraphSpacing": 12,
		"horizontalMargin": 22,
		"fontFamily":       "sans",
		"updatedAt":        tsNow,
	})
	var legacyOut struct {
		Applied  bool            `json:"applied"`
		Settings db.UserSettings `json:"settings"`
	}
	_ = json.NewDecoder(resp.Body).Decode(&legacyOut)
	resp.Body.Close()
	if resp.StatusCode != 200 || !legacyOut.Applied || legacyOut.Settings.FontSize != 22 {
		t.Fatalf("1.0.1 legacy update failed: %+v", legacyOut)
	}
	if legacyOut.Settings.AccentColor != "#B3643E" || legacyOut.Settings.CustomBgColor != "#142236" ||
		legacyOut.Settings.CustomTextColor != "#E0E6EE" || legacyOut.Settings.BgTexture != "paper" ||
		legacyOut.Settings.BgApplyGlobal != false || legacyOut.Settings.IconStyle != "twotone" ||
		legacyOut.Settings.ButtonStyle != "minimal" || legacyOut.Settings.IconTintMode != "accent" ||
		legacyOut.Settings.CustomThemesJson != customJSON {
		t.Fatalf("1.0.1 legacy client clobbered 1.1.0 appearance fields! got: %+v", legacyOut.Settings)
	}
}

func TestBooksSeriesAggregationAndChapterTitleProgress(t *testing.T) {
	ctx := context.Background()
	libDir := t.TempDir()
	if err := os.MkdirAll(filepath.Join(libDir, "云端纪事"), 0o755); err != nil {
		t.Fatal(err)
	}
	if err := os.WriteFile(filepath.Join(libDir, "云端纪事", "第1-2章.txt"), []byte("第1章\n正文"), 0o644); err != nil {
		t.Fatal(err)
	}
	if err := os.WriteFile(filepath.Join(libDir, "云端纪事", "第3-4章.md"), []byte("# 第3章\n正文"), 0o644); err != nil {
		t.Fatal(err)
	}
	if err := os.MkdirAll(filepath.Join(libDir, "科幻"), 0o755); err != nil {
		t.Fatal(err)
	}
	if err := os.WriteFile(filepath.Join(libDir, "科幻", "alpha_a.txt"), []byte("a"), 0o644); err != nil {
		t.Fatal(err)
	}
	if err := os.WriteFile(filepath.Join(libDir, "科幻", "alpha_b.txt"), []byte("b"), 0o644); err != nil {
		t.Fatal(err)
	}

	store, err := db.Open(filepath.Join(t.TempDir(), "series_api.db"))
	if err != nil {
		t.Fatal(err)
	}
	defer store.Close()

	hash, err := auth.HashPassword("pass12345")
	if err != nil {
		t.Fatal(err)
	}
	_, err = store.CreateUser(ctx, db.User{
		ID:           "u1",
		Username:     "admin",
		PasswordHash: hash,
		Role:         "admin",
		Status:       "active",
		CreatedAt:    1,
	})
	if err != nil {
		t.Fatal(err)
	}
	sc := scanner.New(libDir, store)
	if _, err := sc.Scan(ctx); err != nil {
		t.Fatal(err)
	}

	cfg := config.Default()
	cfg.JWTSecret = "0123456789abcdef0123456789abcdef"
	cfg.LibraryDir = libDir
	authSvc := auth.NewService(store, cfg.JWTSecret)
	ts := httptest.NewServer(NewHandler(cfg, store, authSvc, sc))
	defer ts.Close()

	resp := doJSON(t, "POST", ts.URL+"/api/v1/auth/login", "", map[string]string{
		"username": "admin", "password": "pass12345", "deviceName": "test",
	})
	var loginRes struct {
		AccessToken string `json:"accessToken"`
	}
	_ = json.NewDecoder(resp.Body).Decode(&loginRes)
	resp.Body.Close()

	resp = doJSON(t, "GET", ts.URL+"/api/v1/books", loginRes.AccessToken, nil)
	var listRes struct {
		Books  []bookListItem   `json:"books"`
		Series []seriesListItem `json:"series"`
	}
	_ = json.NewDecoder(resp.Body).Decode(&listRes)
	resp.Body.Close()

	if len(listRes.Books) != 4 {
		t.Fatalf("expected 4 books, got %d", len(listRes.Books))
	}
	if len(listRes.Series) != 3 {
		t.Fatalf("expected 3 series (云端纪事 + alpha_a + alpha_b), got %d", len(listRes.Series))
	}

	var cloudSeries *seriesListItem
	for i := range listRes.Series {
		if listRes.Series[i].Title == "云端纪事" {
			cloudSeries = &listRes.Series[i]
		}
	}
	if cloudSeries == nil || cloudSeries.SegmentCount != 2 {
		t.Fatalf("expected 云端纪事 with 2 segments, got %+v", cloudSeries)
	}

	resp = doJSON(t, "PUT", ts.URL+"/api/v1/sync/progress/"+url.PathEscape(cloudSeries.SeriesKey), loginRes.AccessToken, map[string]any{
		"chapterIndex": 2,
		"chapterTitle": "第3章 远航",
		"percent":      45.0,
		"anchor":       "远航正文",
		"deviceName":   "xaga",
		"updatedAt":    9000,
	})
	resp.Body.Close()
	if resp.StatusCode != 200 {
		t.Fatalf("put progress status = %d", resp.StatusCode)
	}

	resp = doJSON(t, "GET", ts.URL+"/api/v1/books", loginRes.AccessToken, nil)
	_ = json.NewDecoder(resp.Body).Decode(&listRes)
	resp.Body.Close()
	for _, s := range listRes.Series {
		if s.Title == "云端纪事" {
			if s.Progress == nil || s.Progress.ChapterTitle != "第3章 远航" {
				t.Fatalf("expected chapterTitle 第3章 远航, got %+v", s.Progress)
			}
		}
	}
}
