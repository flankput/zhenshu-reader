package db

import (
	"context"
	"path/filepath"
	"testing"
)

func TestOpenWALAndSchema(t *testing.T) {
	ctx := context.Background()
	dbPath := filepath.Join(t.TempDir(), "yueye.db")
	store, err := Open(dbPath)
	if err != nil {
		t.Fatalf("Open failed: %v", err)
	}
	defer store.Close()

	mode, err := store.JournalMode(ctx)
	if err != nil {
		t.Fatalf("JournalMode failed: %v", err)
	}
	if mode != "wal" {
		t.Fatalf("expected wal journal mode, got %q", mode)
	}

	tables := []string{
		"users",
		"invite_codes",
		"refresh_tokens",
		"library_entries",
		"reading_progress",
		"user_settings",
	}
	for _, tbl := range tables {
		exists, err := store.TableExists(ctx, tbl)
		if err != nil || !exists {
			t.Fatalf("expected table %q to exist (exists=%v, err=%v)", tbl, exists, err)
		}
	}
}

func TestProgressLWWAndMultiUserIsolation(t *testing.T) {
	ctx := context.Background()
	store, err := Open(filepath.Join(t.TempDir(), "yueye.db"))
	if err != nil {
		t.Fatalf("Open failed: %v", err)
	}
	defer store.Close()

	u1, err := store.CreateUser(ctx, User{
		ID:            "u1",
		Username:      "alice",
		PasswordHash:  "hash1",
		Role:          "admin",
		LibrarySubdir: "",
		Status:        "active",
		CreatedAt:     1000,
	})
	if err != nil {
		t.Fatalf("CreateUser u1: %v", err)
	}
	u2, err := store.CreateUser(ctx, User{
		ID:            "u2",
		Username:      "bob",
		PasswordHash:  "hash2",
		Role:          "member",
		LibrarySubdir: "bob",
		Status:        "active",
		CreatedAt:     1001,
	})
	if err != nil {
		t.Fatalf("CreateUser u2: %v", err)
	}

	// Alice writes progress at t=2000
	applied, saved, err := store.UpsertProgressLWW(ctx, ReadingProgress{
		UserID:       u1.ID,
		BookKey:      "sha-book-1",
		ChapterIndex: 16,
		ScrollBlock:  12,
		ScrollOffset: 40,
		Percent:      81.5,
		Anchor:       "ch17:12",
		DeviceName:   "xaga",
		UpdatedAt:    2000,
	})
	if err != nil || !applied || saved.ChapterIndex != 16 {
		t.Fatalf("initial upsert failed: applied=%v saved=%+v err=%v", applied, saved, err)
	}

	// Stale write from older device (t=1500) must NOT overwrite
	applied, saved, err = store.UpsertProgressLWW(ctx, ReadingProgress{
		UserID:       u1.ID,
		BookKey:      "sha-book-1",
		ChapterIndex: 3,
		Percent:      15.0,
		DeviceName:   "old-web",
		UpdatedAt:    1500,
	})
	if err != nil || applied || saved.ChapterIndex != 16 || saved.UpdatedAt != 2000 {
		t.Fatalf("expected stale write rejected and latest returned: applied=%v saved=%+v err=%v", applied, saved, err)
	}

	// Newer write (t=3000) must overwrite
	applied, saved, err = store.UpsertProgressLWW(ctx, ReadingProgress{
		UserID:       u1.ID,
		BookKey:      "sha-book-1",
		ChapterIndex: 17,
		Percent:      86.0,
		DeviceName:   "xaga",
		UpdatedAt:    3000,
	})
	if err != nil || !applied || saved.ChapterIndex != 17 {
		t.Fatalf("expected newer write applied: applied=%v saved=%+v err=%v", applied, saved, err)
	}

	// Bob must not see Alice's progress
	bobList, err := store.ListProgressSince(ctx, u2.ID, 0)
	if err != nil {
		t.Fatalf("ListProgressSince bob: %v", err)
	}
	if len(bobList) != 0 {
		t.Fatalf("expected Bob to see 0 progress rows, got %d", len(bobList))
	}

	// Settings LWW
	sApplied, sSaved, err := store.UpsertSettingsLWW(ctx, UserSettings{
		UserID:      u1.ID,
		FontSize:    20,
		LineSpacing: 1.9,
		Theme:       "eyecare",
		ReaderMode:  "scroll",
		KeepAwake:   true,
		UpdatedAt:   5000,
	})
	if err != nil || !sApplied || sSaved.Theme != "eyecare" {
		t.Fatalf("UpsertSettingsLWW failed: applied=%v saved=%+v err=%v", sApplied, sSaved, err)
	}
	sApplied, sSaved, err = store.UpsertSettingsLWW(ctx, UserSettings{
		UserID:      u1.ID,
		FontSize:    16,
		LineSpacing: 1.6,
		Theme:       "light",
		ReaderMode:  "paginated",
		KeepAwake:   false,
		UpdatedAt:   4000,
	})
	if err != nil || sApplied || sSaved.FontSize != 20 {
		t.Fatalf("expected stale settings rejected: applied=%v saved=%+v err=%v", sApplied, sSaved, err)
	}
}

func TestIdempotentSettingsColumnMigration(t *testing.T) {
	ctx := context.Background()
	dbPath := filepath.Join(t.TempDir(), "legacy.db")

	// 1. Open and create legacy 0.3.0 schema without the 4 new columns
	store, err := Open(dbPath)
	if err != nil {
		t.Fatalf("initial Open: %v", err)
	}
	if _, err := store.db.ExecContext(ctx, `DROP TABLE user_settings;`); err != nil {
		t.Fatalf("drop table: %v", err)
	}
	if _, err := store.db.ExecContext(ctx, `
		CREATE TABLE user_settings (
			user_id TEXT PRIMARY KEY,
			font_size INTEGER NOT NULL DEFAULT 18,
			line_spacing REAL NOT NULL DEFAULT 1.8,
			theme TEXT NOT NULL DEFAULT 'light',
			reader_mode TEXT NOT NULL DEFAULT 'paginated',
			keep_awake INTEGER NOT NULL DEFAULT 0,
			updated_at INTEGER NOT NULL
		);`); err != nil {
		t.Fatalf("create legacy table: %v", err)
	}
	if _, err := store.db.ExecContext(ctx, `
		INSERT INTO user_settings (user_id, font_size, line_spacing, theme, reader_mode, keep_awake, updated_at)
		VALUES ('u-legacy', 20, 1.9, 'eyecare', 'scroll', 1, 1000);`); err != nil {
		t.Fatalf("insert legacy row: %v", err)
	}
	store.Close()

	// 2. Re-open with 0.4.0 Store.migrate; columns must be added idempotently
	migrated, err := Open(dbPath)
	if err != nil {
		t.Fatalf("re-open migrated: %v", err)
	}
	defer migrated.Close()

	if err := migrated.migrate(ctx); err != nil {
		t.Fatalf("second idempotent migrate failed: %v", err)
	}
	st, err := migrated.GetSettings(ctx, "u-legacy")
	if err != nil || st == nil {
		t.Fatalf("GetSettings after migrate failed: st=%+v err=%v", st, err)
	}
	if st.FontSize != 20 || !st.FirstLineIndent || st.ParagraphSpacing != 12 || st.HorizontalMargin != 22 || st.FontFamily != "sans" {
		t.Fatalf("unexpected migrated settings: %+v", st)
	}
	if st.BgTexture != "none" || !st.BgApplyGlobal || st.IconStyle != "outlined" || st.ButtonStyle != "soft" || st.IconTintMode != "neutral" || st.CustomThemesJson != "[]" {
		t.Fatalf("unexpected migrated 1.1.0 appearance defaults: %+v", st)
	}
}

func TestAppearanceSettings110LWWAndPersistence(t *testing.T) {
	ctx := context.Background()
	store, err := Open(filepath.Join(t.TempDir(), "v110.db"))
	if err != nil {
		t.Fatalf("Open: %v", err)
	}
	defer store.Close()

	if _, err := store.CreateUser(ctx, User{
		ID:           "u110",
		Username:     "reader110",
		PasswordHash: "hash",
		Role:         "member",
		Status:       "active",
		CreatedAt:    100,
	}); err != nil {
		t.Fatal(err)
	}

	themesJSON := `[{"id":"ct_1","name":"夜海","bgHex":"#141A24","textHex":"","accentHex":"#8E6B32","texture":"parchment"}]`
	applied, saved, err := store.UpsertSettingsLWW(ctx, UserSettings{
		UserID:           "u110",
		FontSize:         19,
		LineSpacing:      1.9,
		Theme:            "custom",
		ReaderMode:       "scroll",
		KeepAwake:        true,
		FirstLineIndent:  true,
		ParagraphSpacing: 16,
		HorizontalMargin: 30,
		FontFamily:       "serif",
		AccentColor:      "#8E6B32",
		CustomBgColor:    "#141A24",
		CustomTextColor:  "#E4E9F0",
		BgTexture:        "parchment",
		BgApplyGlobal:    false,
		IconStyle:        "twotone",
		ButtonStyle:      "pill",
		IconTintMode:     "accent",
		CustomThemesJson: themesJSON,
		UpdatedAt:        5000,
	})
	if err != nil || !applied {
		t.Fatalf("UpsertSettingsLWW 1.1.0 failed: applied=%v err=%v", applied, err)
	}
	if saved.Theme != "custom" || saved.BgApplyGlobal != false || saved.IconStyle != "twotone" || saved.ButtonStyle != "pill" {
		t.Fatalf("unexpected saved 1.1.0 settings: %+v", saved)
	}

	got, err := store.GetSettings(ctx, "u110")
	if err != nil || got == nil {
		t.Fatalf("GetSettings: got=%+v err=%v", got, err)
	}
	if got.AccentColor != "#8E6B32" || got.CustomBgColor != "#141A24" || got.CustomTextColor != "#E4E9F0" ||
		got.BgTexture != "parchment" || got.BgApplyGlobal != false || got.IconStyle != "twotone" ||
		got.ButtonStyle != "pill" || got.IconTintMode != "accent" || got.CustomThemesJson != themesJSON {
		t.Fatalf("roundtrip mismatch: %+v", got)
	}
}

func TestIdempotentSeriesAndChapterTitleMigration(t *testing.T) {
	ctx := context.Background()
	dbPath := filepath.Join(t.TempDir(), "v040.db")

	store, err := Open(dbPath)
	if err != nil {
		t.Fatalf("Open: %v", err)
	}
	if _, err := store.db.ExecContext(ctx, `DROP TABLE library_entries;`); err != nil {
		t.Fatal(err)
	}
	if _, err := store.db.ExecContext(ctx, `
		CREATE TABLE library_entries (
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
		);`); err != nil {
		t.Fatal(err)
	}
	store.Close()

	migrated, err := Open(dbPath)
	if err != nil {
		t.Fatalf("re-open migrated: %v", err)
	}
	defer migrated.Close()
	if err := migrated.migrate(ctx); err != nil {
		t.Fatalf("second migrate: %v", err)
	}

	cols, err := migrated.tableColumns(ctx, "library_entries")
	if err != nil {
		t.Fatal(err)
	}
	for _, want := range []string{"series_key", "series_title", "segment_label", "segment_order"} {
		if !cols[want] {
			t.Fatalf("missing migrated column library_entries.%s", want)
		}
	}
	pCols, err := migrated.tableColumns(ctx, "reading_progress")
	if err != nil {
		t.Fatal(err)
	}
	if !pCols["chapter_title"] {
		t.Fatalf("missing migrated column reading_progress.chapter_title")
	}
}
