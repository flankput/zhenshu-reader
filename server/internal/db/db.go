package db

import (
	"context"
	"database/sql"
	"errors"
	"fmt"
	"os"
	"path/filepath"
	"strings"

	_ "modernc.org/sqlite"
)

var (
	ErrNotFound = errors.New("record not found")
)

type User struct {
	ID            string `json:"id"`
	Username      string `json:"username"`
	PasswordHash  string `json:"-"`
	Role          string `json:"role"`
	LibrarySubdir string `json:"librarySubdir"`
	Status        string `json:"status"`
	CreatedAt     int64  `json:"createdAt"`
}

type InviteCode struct {
	Code          string `json:"code"`
	CreatedBy     string `json:"createdBy"`
	LibrarySubdir string `json:"librarySubdir"`
	MaxUses       int    `json:"maxUses"`
	UsedCount     int    `json:"usedCount"`
	ExpiresAt     int64  `json:"expiresAt"`
	CreatedAt     int64  `json:"createdAt"`
}

type RefreshToken struct {
	ID         string
	UserID     string
	TokenHash  string
	DeviceName string
	ExpiresAt  int64
	RevokedAt  int64
	CreatedAt  int64
}

type LibraryEntry struct {
	ID           string `json:"id"`
	RelPath      string `json:"relPath"`
	Title        string `json:"title"`
	Format       string `json:"format"`
	EntryKind    string `json:"entryKind"`
	SizeBytes    int64  `json:"sizeBytes"`
	MtimeNs      int64  `json:"mtimeNs"`
	SHA256       string `json:"sha256"`
	Missing      bool   `json:"missing"`
	UpdatedAt    int64  `json:"updatedAt"`
	SeriesKey    string `json:"seriesKey"`
	SeriesTitle  string `json:"seriesTitle"`
	SegmentLabel string `json:"segmentLabel"`
	SegmentOrder int    `json:"segmentOrder"`
}

type ReadingProgress struct {
	UserID       string  `json:"-"`
	BookKey      string  `json:"bookKey"`
	ChapterIndex int     `json:"chapterIndex"`
	ChapterTitle string  `json:"chapterTitle,omitempty"`
	ScrollBlock  int     `json:"scrollBlock"`
	ScrollOffset int     `json:"scrollOffset"`
	Percent      float64 `json:"percent"`
	Anchor       string  `json:"anchor"`
	DeviceName   string  `json:"deviceName"`
	UpdatedAt    int64   `json:"updatedAt"`
}

type UserSettings struct {
	UserID           string  `json:"-"`
	FontSize         int     `json:"fontSize"`
	LineSpacing      float64 `json:"lineSpacing"`
	Theme            string  `json:"theme"`
	ReaderMode       string  `json:"readerMode"`
	KeepAwake        bool    `json:"keepAwake"`
	FirstLineIndent  bool    `json:"firstLineIndent"`
	ParagraphSpacing int     `json:"paragraphSpacing"`
	HorizontalMargin int     `json:"horizontalMargin"`
	FontFamily       string  `json:"fontFamily"`
	AccentColor      string  `json:"accentColor"`
	CustomBgColor    string  `json:"customBgColor"`
	CustomTextColor  string  `json:"customTextColor"`
	BgTexture        string  `json:"bgTexture"`
	BgApplyGlobal    bool    `json:"bgApplyGlobal"`
	IconStyle        string  `json:"iconStyle"`
	ButtonStyle      string  `json:"buttonStyle"`
	IconTintMode     string  `json:"iconTintMode"`
	CustomThemesJson string  `json:"customThemesJson"`
	UpdatedAt        int64   `json:"updatedAt"`
}

type Store struct {
	db *sql.DB
}

func Open(path string) (*Store, error) {
	if dir := filepath.Dir(path); dir != "" && dir != "." {
		if err := os.MkdirAll(dir, 0o700); err != nil {
			return nil, fmt.Errorf("create db dir: %w", err)
		}
	}
	conn, err := sql.Open("sqlite", path)
	if err != nil {
		return nil, fmt.Errorf("open sqlite: %w", err)
	}
	// SQLite works best with a single writer connection in WAL mode for zero SQLITE_BUSY flakiness.
	conn.SetMaxOpenConns(1)

	pragmas := []string{
		"PRAGMA journal_mode = WAL;",
		"PRAGMA foreign_keys = ON;",
		"PRAGMA busy_timeout = 5000;",
		"PRAGMA synchronous = NORMAL;",
	}
	for _, p := range pragmas {
		if _, err := conn.Exec(p); err != nil {
			conn.Close()
			return nil, fmt.Errorf("exec %s: %w", p, err)
		}
	}

	s := &Store{db: conn}
	if err := s.migrate(context.Background()); err != nil {
		conn.Close()
		return nil, err
	}
	return s, nil
}

func (s *Store) Close() error {
	if s == nil || s.db == nil {
		return nil
	}
	return s.db.Close()
}

func (s *Store) migrate(ctx context.Context) error {
	stmts := []string{
		`CREATE TABLE IF NOT EXISTS users (
			id TEXT PRIMARY KEY,
			username TEXT NOT NULL UNIQUE,
			password_hash TEXT NOT NULL,
			role TEXT NOT NULL DEFAULT 'member',
			library_subdir TEXT NOT NULL DEFAULT '',
			status TEXT NOT NULL DEFAULT 'active',
			created_at INTEGER NOT NULL
		);`,
		`CREATE TABLE IF NOT EXISTS invite_codes (
			code TEXT PRIMARY KEY,
			created_by TEXT NOT NULL,
			library_subdir TEXT NOT NULL DEFAULT '',
			max_uses INTEGER NOT NULL DEFAULT 1,
			used_count INTEGER NOT NULL DEFAULT 0,
			expires_at INTEGER NOT NULL,
			created_at INTEGER NOT NULL
		);`,
		`CREATE TABLE IF NOT EXISTS refresh_tokens (
			id TEXT PRIMARY KEY,
			user_id TEXT NOT NULL,
			token_hash TEXT NOT NULL UNIQUE,
			device_name TEXT NOT NULL DEFAULT '',
			expires_at INTEGER NOT NULL,
			revoked_at INTEGER NOT NULL DEFAULT 0,
			created_at INTEGER NOT NULL,
			FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
		);`,
		`CREATE INDEX IF NOT EXISTS idx_refresh_tokens_user ON refresh_tokens(user_id);`,
		`CREATE TABLE IF NOT EXISTS library_entries (
			id TEXT PRIMARY KEY,
			rel_path TEXT NOT NULL UNIQUE,
			title TEXT NOT NULL,
			format TEXT NOT NULL,
			entry_kind TEXT NOT NULL,
			size_bytes INTEGER NOT NULL,
			mtime_ns INTEGER NOT NULL,
			sha256 TEXT NOT NULL,
			missing INTEGER NOT NULL DEFAULT 0,
			updated_at INTEGER NOT NULL
		);`,
		`CREATE INDEX IF NOT EXISTS idx_library_entries_sha ON library_entries(sha256);`,
		`CREATE TABLE IF NOT EXISTS reading_progress (
			user_id TEXT NOT NULL,
			book_key TEXT NOT NULL,
			chapter_index INTEGER NOT NULL DEFAULT 0,
			scroll_block INTEGER NOT NULL DEFAULT 0,
			scroll_offset INTEGER NOT NULL DEFAULT 0,
			percent REAL NOT NULL DEFAULT 0,
			anchor TEXT NOT NULL DEFAULT '',
			device_name TEXT NOT NULL DEFAULT '',
			updated_at INTEGER NOT NULL,
			PRIMARY KEY (user_id, book_key),
			FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
		);`,
		`CREATE TABLE IF NOT EXISTS user_settings (
			user_id TEXT PRIMARY KEY,
			font_size INTEGER NOT NULL DEFAULT 18,
			line_spacing REAL NOT NULL DEFAULT 1.8,
			theme TEXT NOT NULL DEFAULT 'light',
			reader_mode TEXT NOT NULL DEFAULT 'paginated',
			keep_awake INTEGER NOT NULL DEFAULT 0,
			first_line_indent INTEGER NOT NULL DEFAULT 1,
			paragraph_spacing INTEGER NOT NULL DEFAULT 12,
			horizontal_margin INTEGER NOT NULL DEFAULT 22,
			font_family TEXT NOT NULL DEFAULT 'sans',
			accent_color TEXT NOT NULL DEFAULT '',
			custom_bg_color TEXT NOT NULL DEFAULT '',
			custom_text_color TEXT NOT NULL DEFAULT '',
			bg_texture TEXT NOT NULL DEFAULT 'none',
			bg_apply_global INTEGER NOT NULL DEFAULT 1,
			icon_style TEXT NOT NULL DEFAULT 'outlined',
			button_style TEXT NOT NULL DEFAULT 'soft',
			icon_tint_mode TEXT NOT NULL DEFAULT 'neutral',
			custom_themes_json TEXT NOT NULL DEFAULT '[]',
			updated_at INTEGER NOT NULL,
			FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
		);`,
	}
	for _, stmt := range stmts {
		if _, err := s.db.ExecContext(ctx, stmt); err != nil {
			return fmt.Errorf("migrate: %w", err)
		}
	}
	if err := s.migrateUserSettingsColumns(ctx); err != nil {
		return err
	}
	if err := s.migrateLibraryEntriesColumns(ctx); err != nil {
		return err
	}
	return s.migrateReadingProgressColumns(ctx)
}

func (s *Store) tableColumns(ctx context.Context, table string) (map[string]bool, error) {
	rows, err := s.db.QueryContext(ctx, fmt.Sprintf("PRAGMA table_info(%s);", table))
	if err != nil {
		return nil, fmt.Errorf("pragma table_info(%s): %w", table, err)
	}
	defer rows.Close()
	existing := map[string]bool{}
	for rows.Next() {
		var cid int
		var name, colType string
		var notNull, pk int
		var dflt sql.NullString
		if err := rows.Scan(&cid, &name, &colType, &notNull, &dflt, &pk); err != nil {
			return nil, fmt.Errorf("scan table_info(%s): %w", table, err)
		}
		existing[name] = true
	}
	return existing, rows.Err()
}

func (s *Store) migrateLibraryEntriesColumns(ctx context.Context) error {
	existing, err := s.tableColumns(ctx, "library_entries")
	if err != nil {
		return err
	}
	alterCols := []struct {
		name string
		ddl  string
	}{
		{"series_key", "ALTER TABLE library_entries ADD COLUMN series_key TEXT NOT NULL DEFAULT '';"},
		{"series_title", "ALTER TABLE library_entries ADD COLUMN series_title TEXT NOT NULL DEFAULT '';"},
		{"segment_label", "ALTER TABLE library_entries ADD COLUMN segment_label TEXT NOT NULL DEFAULT '';"},
		{"segment_order", "ALTER TABLE library_entries ADD COLUMN segment_order INTEGER NOT NULL DEFAULT 0;"},
	}
	for _, col := range alterCols {
		if !existing[col.name] {
			if _, err := s.db.ExecContext(ctx, col.ddl); err != nil {
				return fmt.Errorf("add column library_entries.%s: %w", col.name, err)
			}
		}
	}
	return nil
}

func (s *Store) migrateReadingProgressColumns(ctx context.Context) error {
	existing, err := s.tableColumns(ctx, "reading_progress")
	if err != nil {
		return err
	}
	if !existing["chapter_title"] {
		if _, err := s.db.ExecContext(ctx, "ALTER TABLE reading_progress ADD COLUMN chapter_title TEXT NOT NULL DEFAULT '';"); err != nil {
			return fmt.Errorf("add column reading_progress.chapter_title: %w", err)
		}
	}
	return nil
}

func (s *Store) migrateUserSettingsColumns(ctx context.Context) error {
	rows, err := s.db.QueryContext(ctx, "PRAGMA table_info(user_settings);")
	if err != nil {
		return fmt.Errorf("pragma table_info(user_settings): %w", err)
	}
	existing := map[string]bool{}
	for rows.Next() {
		var cid int
		var name, colType string
		var notNull, pk int
		var dflt sql.NullString
		if err := rows.Scan(&cid, &name, &colType, &notNull, &dflt, &pk); err != nil {
			rows.Close()
			return fmt.Errorf("scan table_info: %w", err)
		}
		existing[name] = true
	}
	if err := rows.Err(); err != nil {
		rows.Close()
		return err
	}
	rows.Close()

	alterCols := []struct {
		name string
		ddl  string
	}{
		{"first_line_indent", "ALTER TABLE user_settings ADD COLUMN first_line_indent INTEGER NOT NULL DEFAULT 1;"},
		{"paragraph_spacing", "ALTER TABLE user_settings ADD COLUMN paragraph_spacing INTEGER NOT NULL DEFAULT 12;"},
		{"horizontal_margin", "ALTER TABLE user_settings ADD COLUMN horizontal_margin INTEGER NOT NULL DEFAULT 22;"},
		{"font_family", "ALTER TABLE user_settings ADD COLUMN font_family TEXT NOT NULL DEFAULT 'sans';"},
		{"accent_color", "ALTER TABLE user_settings ADD COLUMN accent_color TEXT NOT NULL DEFAULT '';"},
		{"custom_bg_color", "ALTER TABLE user_settings ADD COLUMN custom_bg_color TEXT NOT NULL DEFAULT '';"},
		{"custom_text_color", "ALTER TABLE user_settings ADD COLUMN custom_text_color TEXT NOT NULL DEFAULT '';"},
		{"bg_texture", "ALTER TABLE user_settings ADD COLUMN bg_texture TEXT NOT NULL DEFAULT 'none';"},
		{"bg_apply_global", "ALTER TABLE user_settings ADD COLUMN bg_apply_global INTEGER NOT NULL DEFAULT 1;"},
		{"icon_style", "ALTER TABLE user_settings ADD COLUMN icon_style TEXT NOT NULL DEFAULT 'outlined';"},
		{"button_style", "ALTER TABLE user_settings ADD COLUMN button_style TEXT NOT NULL DEFAULT 'soft';"},
		{"icon_tint_mode", "ALTER TABLE user_settings ADD COLUMN icon_tint_mode TEXT NOT NULL DEFAULT 'neutral';"},
		{"custom_themes_json", "ALTER TABLE user_settings ADD COLUMN custom_themes_json TEXT NOT NULL DEFAULT '[]';"},
	}
	for _, col := range alterCols {
		if !existing[col.name] {
			if _, err := s.db.ExecContext(ctx, col.ddl); err != nil {
				return fmt.Errorf("add column %s: %w", col.name, err)
			}
		}
	}
	return nil
}

func (s *Store) JournalMode(ctx context.Context) (string, error) {
	var mode string
	err := s.db.QueryRowContext(ctx, "PRAGMA journal_mode;").Scan(&mode)
	return strings.ToLower(mode), err
}

func (s *Store) TableExists(ctx context.Context, name string) (bool, error) {
	var found string
	err := s.db.QueryRowContext(ctx, "SELECT name FROM sqlite_master WHERE type='table' AND name=?;", name).Scan(&found)
	if errors.Is(err, sql.ErrNoRows) {
		return false, nil
	}
	return found == name, err
}

// --- Users ---

func (s *Store) CreateUser(ctx context.Context, u User) (User, error) {
	if u.Status == "" {
		u.Status = "active"
	}
	if u.Role == "" {
		u.Role = "member"
	}
	u.LibrarySubdir = CleanSubdir(u.LibrarySubdir)
	_, err := s.db.ExecContext(ctx, `
		INSERT INTO users (id, username, password_hash, role, library_subdir, status, created_at)
		VALUES (?, ?, ?, ?, ?, ?, ?);`,
		u.ID, u.Username, u.PasswordHash, u.Role, u.LibrarySubdir, u.Status, u.CreatedAt,
	)
	return u, err
}

func (s *Store) GetUserByUsername(ctx context.Context, username string) (User, error) {
	var u User
	err := s.db.QueryRowContext(ctx, `
		SELECT id, username, password_hash, role, library_subdir, status, created_at
		FROM users WHERE username = ?;`, username).
		Scan(&u.ID, &u.Username, &u.PasswordHash, &u.Role, &u.LibrarySubdir, &u.Status, &u.CreatedAt)
	if errors.Is(err, sql.ErrNoRows) {
		return u, ErrNotFound
	}
	return u, err
}

func (s *Store) GetUserByID(ctx context.Context, id string) (User, error) {
	var u User
	err := s.db.QueryRowContext(ctx, `
		SELECT id, username, password_hash, role, library_subdir, status, created_at
		FROM users WHERE id = ?;`, id).
		Scan(&u.ID, &u.Username, &u.PasswordHash, &u.Role, &u.LibrarySubdir, &u.Status, &u.CreatedAt)
	if errors.Is(err, sql.ErrNoRows) {
		return u, ErrNotFound
	}
	return u, err
}

func (s *Store) UpdateUserPassword(ctx context.Context, username, passwordHash string) error {
	res, err := s.db.ExecContext(ctx, `UPDATE users SET password_hash = ? WHERE username = ?;`, passwordHash, username)
	if err != nil {
		return err
	}
	n, _ := res.RowsAffected()
	if n == 0 {
		return ErrNotFound
	}
	return nil
}

// --- Invite codes ---

func (s *Store) CreateInviteCode(ctx context.Context, ic InviteCode) error {
	ic.LibrarySubdir = CleanSubdir(ic.LibrarySubdir)
	_, err := s.db.ExecContext(ctx, `
		INSERT INTO invite_codes (code, created_by, library_subdir, max_uses, used_count, expires_at, created_at)
		VALUES (?, ?, ?, ?, ?, ?, ?);`,
		ic.Code, ic.CreatedBy, ic.LibrarySubdir, ic.MaxUses, ic.UsedCount, ic.ExpiresAt, ic.CreatedAt,
	)
	return err
}

func (s *Store) ConsumeInviteCodeAndCreateUser(ctx context.Context, code string, nowMs int64, u User) (User, error) {
	tx, err := s.db.BeginTx(ctx, nil)
	if err != nil {
		return u, err
	}
	defer tx.Rollback()

	var ic InviteCode
	err = tx.QueryRowContext(ctx, `
		SELECT code, created_by, library_subdir, max_uses, used_count, expires_at, created_at
		FROM invite_codes WHERE code = ?;`, code).
		Scan(&ic.Code, &ic.CreatedBy, &ic.LibrarySubdir, &ic.MaxUses, &ic.UsedCount, &ic.ExpiresAt, &ic.CreatedAt)
	if errors.Is(err, sql.ErrNoRows) {
		return u, ErrNotFound
	}
	if err != nil {
		return u, err
	}
	if ic.ExpiresAt > 0 && nowMs > ic.ExpiresAt {
		return u, errors.New("invite code expired")
	}
	if ic.MaxUses > 0 && ic.UsedCount >= ic.MaxUses {
		return u, errors.New("invite code exhausted")
	}

	u.LibrarySubdir = CleanSubdir(ic.LibrarySubdir)
	if u.Status == "" {
		u.Status = "active"
	}
	if u.Role == "" {
		u.Role = "member"
	}

	if _, err := tx.ExecContext(ctx, `
		INSERT INTO users (id, username, password_hash, role, library_subdir, status, created_at)
		VALUES (?, ?, ?, ?, ?, ?, ?);`,
		u.ID, u.Username, u.PasswordHash, u.Role, u.LibrarySubdir, u.Status, u.CreatedAt,
	); err != nil {
		return u, err
	}

	if _, err := tx.ExecContext(ctx, `UPDATE invite_codes SET used_count = used_count + 1 WHERE code = ?;`, code); err != nil {
		return u, err
	}
	if err := tx.Commit(); err != nil {
		return u, err
	}
	return u, nil
}

// --- Refresh tokens ---

func (s *Store) InsertRefreshToken(ctx context.Context, rt RefreshToken) error {
	_, err := s.db.ExecContext(ctx, `
		INSERT INTO refresh_tokens (id, user_id, token_hash, device_name, expires_at, revoked_at, created_at)
		VALUES (?, ?, ?, ?, ?, ?, ?);`,
		rt.ID, rt.UserID, rt.TokenHash, rt.DeviceName, rt.ExpiresAt, rt.RevokedAt, rt.CreatedAt,
	)
	return err
}

func (s *Store) GetRefreshTokenByHash(ctx context.Context, tokenHash string) (RefreshToken, error) {
	var rt RefreshToken
	err := s.db.QueryRowContext(ctx, `
		SELECT id, user_id, token_hash, device_name, expires_at, revoked_at, created_at
		FROM refresh_tokens WHERE token_hash = ?;`, tokenHash).
		Scan(&rt.ID, &rt.UserID, &rt.TokenHash, &rt.DeviceName, &rt.ExpiresAt, &rt.RevokedAt, &rt.CreatedAt)
	if errors.Is(err, sql.ErrNoRows) {
		return rt, ErrNotFound
	}
	return rt, err
}

func (s *Store) RevokeRefreshTokenByHash(ctx context.Context, tokenHash string, nowMs int64) error {
	_, err := s.db.ExecContext(ctx, `UPDATE refresh_tokens SET revoked_at = ? WHERE token_hash = ? AND revoked_at = 0;`, nowMs, tokenHash)
	return err
}

// --- Library entries ---

func (s *Store) AllLibraryEntriesMap(ctx context.Context) (map[string]LibraryEntry, error) {
	rows, err := s.db.QueryContext(ctx, `
		SELECT id, rel_path, title, format, entry_kind, size_bytes, mtime_ns, sha256, missing, updated_at,
		       series_key, series_title, segment_label, segment_order
		FROM library_entries;`)
	if err != nil {
		return nil, err
	}
	defer rows.Close()

	out := map[string]LibraryEntry{}
	for rows.Next() {
		var e LibraryEntry
		var missing int
		if err := rows.Scan(&e.ID, &e.RelPath, &e.Title, &e.Format, &e.EntryKind, &e.SizeBytes, &e.MtimeNs, &e.SHA256, &missing, &e.UpdatedAt, &e.SeriesKey, &e.SeriesTitle, &e.SegmentLabel, &e.SegmentOrder); err != nil {
			return nil, err
		}
		e.Missing = missing != 0
		out[e.RelPath] = e
	}
	return out, rows.Err()
}

func (s *Store) UpsertLibraryEntry(ctx context.Context, e LibraryEntry) error {
	missingInt := 0
	if e.Missing {
		missingInt = 1
	}
	_, err := s.db.ExecContext(ctx, `
		INSERT INTO library_entries (id, rel_path, title, format, entry_kind, size_bytes, mtime_ns, sha256, missing, updated_at, series_key, series_title, segment_label, segment_order)
		VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
		ON CONFLICT(rel_path) DO UPDATE SET
			title = excluded.title,
			format = excluded.format,
			entry_kind = excluded.entry_kind,
			size_bytes = excluded.size_bytes,
			mtime_ns = excluded.mtime_ns,
			sha256 = excluded.sha256,
			missing = excluded.missing,
			updated_at = excluded.updated_at,
			series_key = excluded.series_key,
			series_title = excluded.series_title,
			segment_label = excluded.segment_label,
			segment_order = excluded.segment_order;`,
		e.ID, e.RelPath, e.Title, e.Format, e.EntryKind, e.SizeBytes, e.MtimeNs, e.SHA256, missingInt, e.UpdatedAt,
		e.SeriesKey, e.SeriesTitle, e.SegmentLabel, e.SegmentOrder,
	)
	return err
}

func (s *Store) UpdateLibraryEntrySeries(ctx context.Context, id, seriesKey, seriesTitle, segmentLabel string, segmentOrder int) error {
	_, err := s.db.ExecContext(ctx, `
		UPDATE library_entries
		SET series_key = ?, series_title = ?, segment_label = ?, segment_order = ?
		WHERE id = ?;`,
		seriesKey, seriesTitle, segmentLabel, segmentOrder, id,
	)
	return err
}

func (s *Store) MarkLibraryEntryMissing(ctx context.Context, relPath string, nowMs int64) error {
	_, err := s.db.ExecContext(ctx, `UPDATE library_entries SET missing = 1, updated_at = ? WHERE rel_path = ?;`, nowMs, relPath)
	return err
}

func (s *Store) ListLibraryEntries(ctx context.Context, subdir, query, format string) ([]LibraryEntry, error) {
	rows, err := s.db.QueryContext(ctx, `
		SELECT id, rel_path, title, format, entry_kind, size_bytes, mtime_ns, sha256, missing, updated_at,
		       series_key, series_title, segment_label, segment_order
		FROM library_entries
		WHERE missing = 0
		ORDER BY updated_at DESC, title ASC;`)
	if err != nil {
		return nil, err
	}
	defer rows.Close()

	cleanSub := CleanSubdir(subdir)
	qLower := strings.ToLower(strings.TrimSpace(query))
	fmtUpper := strings.ToUpper(strings.TrimSpace(format))

	var res []LibraryEntry
	for rows.Next() {
		var e LibraryEntry
		var missing int
		if err := rows.Scan(&e.ID, &e.RelPath, &e.Title, &e.Format, &e.EntryKind, &e.SizeBytes, &e.MtimeNs, &e.SHA256, &missing, &e.UpdatedAt, &e.SeriesKey, &e.SeriesTitle, &e.SegmentLabel, &e.SegmentOrder); err != nil {
			return nil, err
		}
		e.Missing = missing != 0
		if !MatchesSubdir(e.RelPath, cleanSub) {
			continue
		}
		if fmtUpper != "" && fmtUpper != "ALL" && strings.ToUpper(e.Format) != fmtUpper {
			continue
		}
		if qLower != "" {
			if !strings.Contains(strings.ToLower(e.Title), qLower) &&
				!strings.Contains(strings.ToLower(e.RelPath), qLower) &&
				!strings.Contains(strings.ToLower(e.SeriesTitle), qLower) {
				continue
			}
		}
		res = append(res, e)
	}
	return res, rows.Err()
}

func (s *Store) GetLibraryEntryByID(ctx context.Context, id string) (LibraryEntry, error) {
	var e LibraryEntry
	var missing int
	err := s.db.QueryRowContext(ctx, `
		SELECT id, rel_path, title, format, entry_kind, size_bytes, mtime_ns, sha256, missing, updated_at,
		       series_key, series_title, segment_label, segment_order
		FROM library_entries WHERE id = ?;`, id).
		Scan(&e.ID, &e.RelPath, &e.Title, &e.Format, &e.EntryKind, &e.SizeBytes, &e.MtimeNs, &e.SHA256, &missing, &e.UpdatedAt, &e.SeriesKey, &e.SeriesTitle, &e.SegmentLabel, &e.SegmentOrder)
	if errors.Is(err, sql.ErrNoRows) {
		return e, ErrNotFound
	}
	e.Missing = missing != 0
	return e, err
}

func CleanSubdir(subdir string) string {
	s := strings.TrimSpace(strings.ReplaceAll(subdir, "\\", "/"))
	s = strings.Trim(s, "/")
	if s == "" || s == "." {
		return ""
	}
	parts := strings.Split(s, "/")
	var clean []string
	for _, p := range parts {
		if p == "" || p == "." || p == ".." {
			continue
		}
		clean = append(clean, p)
	}
	return strings.Join(clean, "/")
}

func MatchesSubdir(relPath, subdir string) bool {
	cleanSub := CleanSubdir(subdir)
	if cleanSub == "" {
		return true
	}
	rel := strings.Trim(strings.ReplaceAll(relPath, "\\", "/"), "/")
	return rel == cleanSub || strings.HasPrefix(rel, cleanSub+"/")
}

// --- Reading progress & user settings ---

func (s *Store) UpsertProgressLWW(ctx context.Context, p ReadingProgress) (bool, ReadingProgress, error) {
	tx, err := s.db.BeginTx(ctx, nil)
	if err != nil {
		return false, p, err
	}
	defer tx.Rollback()

	var existing ReadingProgress
	err = tx.QueryRowContext(ctx, `
		SELECT user_id, book_key, chapter_index, chapter_title, scroll_block, scroll_offset, percent, anchor, device_name, updated_at
		FROM reading_progress WHERE user_id = ? AND book_key = ?;`, p.UserID, p.BookKey).
		Scan(&existing.UserID, &existing.BookKey, &existing.ChapterIndex, &existing.ChapterTitle, &existing.ScrollBlock, &existing.ScrollOffset, &existing.Percent, &existing.Anchor, &existing.DeviceName, &existing.UpdatedAt)

	if err == nil && existing.UpdatedAt > p.UpdatedAt {
		return false, existing, nil
	}
	if err != nil && !errors.Is(err, sql.ErrNoRows) {
		return false, p, err
	}

	_, err = tx.ExecContext(ctx, `
		INSERT INTO reading_progress (user_id, book_key, chapter_index, chapter_title, scroll_block, scroll_offset, percent, anchor, device_name, updated_at)
		VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
		ON CONFLICT(user_id, book_key) DO UPDATE SET
			chapter_index = excluded.chapter_index,
			chapter_title = excluded.chapter_title,
			scroll_block = excluded.scroll_block,
			scroll_offset = excluded.scroll_offset,
			percent = excluded.percent,
			anchor = excluded.anchor,
			device_name = excluded.device_name,
			updated_at = excluded.updated_at;`,
		p.UserID, p.BookKey, p.ChapterIndex, p.ChapterTitle, p.ScrollBlock, p.ScrollOffset, p.Percent, p.Anchor, p.DeviceName, p.UpdatedAt,
	)
	if err != nil {
		return false, p, err
	}
	if err := tx.Commit(); err != nil {
		return false, p, err
	}
	return true, p, nil
}

func (s *Store) ListProgressSince(ctx context.Context, userID string, sinceMs int64) ([]ReadingProgress, error) {
	rows, err := s.db.QueryContext(ctx, `
		SELECT user_id, book_key, chapter_index, chapter_title, scroll_block, scroll_offset, percent, anchor, device_name, updated_at
		FROM reading_progress
		WHERE user_id = ? AND updated_at > ?
		ORDER BY updated_at DESC;`, userID, sinceMs)
	if err != nil {
		return nil, err
	}
	defer rows.Close()

	var out []ReadingProgress
	for rows.Next() {
		var p ReadingProgress
		if err := rows.Scan(&p.UserID, &p.BookKey, &p.ChapterIndex, &p.ChapterTitle, &p.ScrollBlock, &p.ScrollOffset, &p.Percent, &p.Anchor, &p.DeviceName, &p.UpdatedAt); err != nil {
			return nil, err
		}
		out = append(out, p)
	}
	return out, rows.Err()
}

func (s *Store) UpsertSettingsLWW(ctx context.Context, st UserSettings) (bool, UserSettings, error) {
	tx, err := s.db.BeginTx(ctx, nil)
	if err != nil {
		return false, st, err
	}
	defer tx.Rollback()

	var existing UserSettings
	var keepInt, indentInt, bgGlobalInt int
	err = tx.QueryRowContext(ctx, `
		SELECT user_id, font_size, line_spacing, theme, reader_mode, keep_awake,
		       first_line_indent, paragraph_spacing, horizontal_margin, font_family,
		       accent_color, custom_bg_color, custom_text_color, bg_texture,
		       bg_apply_global, icon_style, button_style, icon_tint_mode,
		       custom_themes_json, updated_at
		FROM user_settings WHERE user_id = ?;`, st.UserID).
		Scan(
			&existing.UserID, &existing.FontSize, &existing.LineSpacing, &existing.Theme,
			&existing.ReaderMode, &keepInt, &indentInt, &existing.ParagraphSpacing,
			&existing.HorizontalMargin, &existing.FontFamily,
			&existing.AccentColor, &existing.CustomBgColor, &existing.CustomTextColor, &existing.BgTexture,
			&bgGlobalInt, &existing.IconStyle, &existing.ButtonStyle, &existing.IconTintMode,
			&existing.CustomThemesJson, &existing.UpdatedAt,
		)
	existing.KeepAwake = keepInt != 0
	existing.FirstLineIndent = indentInt != 0
	existing.BgApplyGlobal = bgGlobalInt != 0

	if err == nil && existing.UpdatedAt > st.UpdatedAt {
		return false, existing, nil
	}
	if err != nil && !errors.Is(err, sql.ErrNoRows) {
		return false, st, err
	}

	inKeep := 0
	if st.KeepAwake {
		inKeep = 1
	}
	inIndent := 0
	if st.FirstLineIndent {
		inIndent = 1
	}
	inBgGlobal := 0
	if st.BgApplyGlobal {
		inBgGlobal = 1
	}
	if st.ParagraphSpacing < 4 || st.ParagraphSpacing > 28 {
		st.ParagraphSpacing = 12
	}
	if st.HorizontalMargin != 16 && st.HorizontalMargin != 22 && st.HorizontalMargin != 30 {
		st.HorizontalMargin = 22
	}
	if st.FontFamily != "serif" {
		st.FontFamily = "sans"
	}
	if st.BgTexture == "" {
		st.BgTexture = "none"
	}
	if st.IconStyle == "" {
		st.IconStyle = "outlined"
	}
	if st.ButtonStyle == "" {
		st.ButtonStyle = "soft"
	}
	if st.IconTintMode == "" {
		st.IconTintMode = "neutral"
	}
	if st.CustomThemesJson == "" {
		st.CustomThemesJson = "[]"
	}
	_, err = tx.ExecContext(ctx, `
		INSERT INTO user_settings (
			user_id, font_size, line_spacing, theme, reader_mode, keep_awake,
			first_line_indent, paragraph_spacing, horizontal_margin, font_family,
			accent_color, custom_bg_color, custom_text_color, bg_texture,
			bg_apply_global, icon_style, button_style, icon_tint_mode,
			custom_themes_json, updated_at
		)
		VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
		ON CONFLICT(user_id) DO UPDATE SET
			font_size = excluded.font_size,
			line_spacing = excluded.line_spacing,
			theme = excluded.theme,
			reader_mode = excluded.reader_mode,
			keep_awake = excluded.keep_awake,
			first_line_indent = excluded.first_line_indent,
			paragraph_spacing = excluded.paragraph_spacing,
			horizontal_margin = excluded.horizontal_margin,
			font_family = excluded.font_family,
			accent_color = excluded.accent_color,
			custom_bg_color = excluded.custom_bg_color,
			custom_text_color = excluded.custom_text_color,
			bg_texture = excluded.bg_texture,
			bg_apply_global = excluded.bg_apply_global,
			icon_style = excluded.icon_style,
			button_style = excluded.button_style,
			icon_tint_mode = excluded.icon_tint_mode,
			custom_themes_json = excluded.custom_themes_json,
			updated_at = excluded.updated_at;`,
		st.UserID, st.FontSize, st.LineSpacing, st.Theme, st.ReaderMode, inKeep,
		inIndent, st.ParagraphSpacing, st.HorizontalMargin, st.FontFamily,
		st.AccentColor, st.CustomBgColor, st.CustomTextColor, st.BgTexture,
		inBgGlobal, st.IconStyle, st.ButtonStyle, st.IconTintMode,
		st.CustomThemesJson, st.UpdatedAt,
	)
	if err != nil {
		return false, st, err
	}
	if err := tx.Commit(); err != nil {
		return false, st, err
	}
	return true, st, nil
}

func (s *Store) GetSettings(ctx context.Context, userID string) (*UserSettings, error) {
	var st UserSettings
	var keepInt, indentInt, bgGlobalInt int
	err := s.db.QueryRowContext(ctx, `
		SELECT user_id, font_size, line_spacing, theme, reader_mode, keep_awake,
		       first_line_indent, paragraph_spacing, horizontal_margin, font_family,
		       accent_color, custom_bg_color, custom_text_color, bg_texture,
		       bg_apply_global, icon_style, button_style, icon_tint_mode,
		       custom_themes_json, updated_at
		FROM user_settings WHERE user_id = ?;`, userID).
		Scan(
			&st.UserID, &st.FontSize, &st.LineSpacing, &st.Theme,
			&st.ReaderMode, &keepInt, &indentInt, &st.ParagraphSpacing,
			&st.HorizontalMargin, &st.FontFamily,
			&st.AccentColor, &st.CustomBgColor, &st.CustomTextColor, &st.BgTexture,
			&bgGlobalInt, &st.IconStyle, &st.ButtonStyle, &st.IconTintMode,
			&st.CustomThemesJson, &st.UpdatedAt,
		)
	if errors.Is(err, sql.ErrNoRows) {
		return nil, nil
	}
	if err != nil {
		return nil, err
	}
	st.KeepAwake = keepInt != 0
	st.FirstLineIndent = indentInt != 0
	st.BgApplyGlobal = bgGlobalInt != 0
	return &st, nil
}
