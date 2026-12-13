package scanner

import (
	"archive/zip"
	"bytes"
	"context"
	"crypto/sha256"
	"encoding/hex"
	"os"
	"path/filepath"
	"testing"

	"yueye-server/internal/db"
)

func TestScanFilesFolderZipAndDeterministicHash(t *testing.T) {
	ctx := context.Background()
	libDir := t.TempDir()
	dbPath := filepath.Join(t.TempDir(), "scan.db")
	store, err := db.Open(dbPath)
	if err != nil {
		t.Fatalf("open db: %v", err)
	}
	defer store.Close()

	// Single files
	if err := os.WriteFile(filepath.Join(libDir, "novel.txt"), []byte("第一章 起点\n正文内容"), 0o644); err != nil {
		t.Fatal(err)
	}
	if err := os.WriteFile(filepath.Join(libDir, "guide.md"), []byte("# 指南\n你好"), 0o644); err != nil {
		t.Fatal(err)
	}
	if err := os.WriteFile(filepath.Join(libDir, "sample.pdf"), []byte("%PDF-1.4\n%fake"), 0o644); err != nil {
		t.Fatal(err)
	}
	// Hidden file should be ignored
	if err := os.WriteFile(filepath.Join(libDir, ".hidden.txt"), []byte("skip"), 0o644); err != nil {
		t.Fatal(err)
	}

	// Illustrated folder novel: 1 root md + images/ subdir
	folderDir := filepath.Join(libDir, "长夜行舟")
	imgDir := filepath.Join(folderDir, "images")
	if err := os.MkdirAll(imgDir, 0o755); err != nil {
		t.Fatal(err)
	}
	if err := os.WriteFile(filepath.Join(folderDir, "story.md"), []byte("# 第一章\n![图1](images/a.png)"), 0o644); err != nil {
		t.Fatal(err)
	}
	if err := os.WriteFile(filepath.Join(imgDir, "b.png"), []byte("PNG_B"), 0o644); err != nil {
		t.Fatal(err)
	}
	if err := os.WriteFile(filepath.Join(imgDir, "a.png"), []byte("PNG_A"), 0o644); err != nil {
		t.Fatal(err)
	}

	sc := New(libDir, store)
	res, err := sc.Scan(ctx)
	if err != nil {
		t.Fatalf("Scan failed: %v", err)
	}
	if res.Total != 4 {
		t.Fatalf("expected 4 entries (txt, md, pdf, folder_zip), got %+v", res)
	}

	entries, err := store.ListLibraryEntries(ctx, "", "", "")
	if err != nil {
		t.Fatalf("ListLibraryEntries: %v", err)
	}
	byRel := map[string]db.LibraryEntry{}
	for _, e := range entries {
		byRel[e.RelPath] = e
	}

	fz, ok := byRel["长夜行舟"]
	if !ok {
		t.Fatalf("expected FOLDER_ZIP entry '长夜行舟', got keys: %v", byRel)
	}
	if fz.EntryKind != KindFolderZip || fz.Format != "ZIP" {
		t.Fatalf("unexpected folder zip metadata: %+v", fz)
	}
	// Ensure story.md inside folder was NOT indexed separately
	if _, dup := byRel["长夜行舟/story.md"]; dup {
		t.Fatalf("story.md inside FOLDER_ZIP must not be indexed separately")
	}

	// Stream deterministic ZIP twice and verify byte-for-byte equality & SHA-256 match
	var buf1, buf2 bytes.Buffer
	if err := WriteFolderZip(libDir, fz.RelPath, &buf1); err != nil {
		t.Fatalf("WriteFolderZip #1: %v", err)
	}
	if err := WriteFolderZip(libDir, fz.RelPath, &buf2); err != nil {
		t.Fatalf("WriteFolderZip #2: %v", err)
	}
	if !bytes.Equal(buf1.Bytes(), buf2.Bytes()) {
		t.Fatalf("expected deterministic ZIP bytes across calls")
	}
	sum := sha256.Sum256(buf1.Bytes())
	hexSum := hex.EncodeToString(sum[:])
	if hexSum != fz.SHA256 {
		t.Fatalf("ZIP stream sha256 %s != indexed sha256 %s", hexSum, fz.SHA256)
	}
	if int64(buf1.Len()) != fz.SizeBytes {
		t.Fatalf("ZIP stream size %d != indexed size %d", buf1.Len(), fz.SizeBytes)
	}

	// Verify ZIP entries are sorted and contain story.md + images/a.png + images/b.png
	zr, err := zip.NewReader(bytes.NewReader(buf1.Bytes()), int64(buf1.Len()))
	if err != nil {
		t.Fatalf("zip.NewReader: %v", err)
	}
	var names []string
	for _, f := range zr.File {
		names = append(names, f.Name)
	}
	wantNames := []string{"images/a.png", "images/b.png", "story.md"}
	if len(names) != len(wantNames) {
		t.Fatalf("zip names = %v, want %v", names, wantNames)
	}
	for i := range wantNames {
		if names[i] != wantNames[i] {
			t.Fatalf("zip entry[%d] = %q, want %q", i, names[i], wantNames[i])
		}
	}

	// Second scan without changes should reuse cache (0 added, 0 updated)
	res2, err := sc.Scan(ctx)
	if err != nil {
		t.Fatalf("second Scan: %v", err)
	}
	if res2.Added != 0 || res2.Updated != 0 || res2.Total != 4 {
		t.Fatalf("expected incremental cache hit on unchanged library, got %+v", res2)
	}

	// Removing a file marks it missing instead of deleting history
	if err := os.Remove(filepath.Join(libDir, "guide.md")); err != nil {
		t.Fatal(err)
	}
	res3, err := sc.Scan(ctx)
	if err != nil {
		t.Fatalf("third Scan: %v", err)
	}
	if res3.Missing != 1 || res3.Total != 3 {
		t.Fatalf("expected 1 missing and 3 active entries, got %+v", res3)
	}
}

func TestSafeResolvePathBlocksTraversal(t *testing.T) {
	libDir := t.TempDir()
	outsideDir := t.TempDir()
	outsideFile := filepath.Join(outsideDir, "secret.txt")
	if err := os.WriteFile(outsideFile, []byte("top-secret"), 0o644); err != nil {
		t.Fatal(err)
	}
	insideFile := filepath.Join(libDir, "ok.txt")
	if err := os.WriteFile(insideFile, []byte("ok"), 0o644); err != nil {
		t.Fatal(err)
	}

	if _, err := SafeResolvePath(libDir, "ok.txt"); err != nil {
		t.Fatalf("expected ok.txt to resolve safely: %v", err)
	}
	for _, bad := range []string{
		"../secret.txt",
		"..\\secret.txt",
		"/etc/passwd",
		"sub/../../secret.txt",
		"",
		".",
	} {
		if got, err := SafeResolvePath(libDir, bad); err == nil {
			t.Fatalf("expected traversal path %q to be rejected, got %q", bad, got)
		}
	}

	// If symlink creation is permitted on this Windows environment, verify symlink escape is also blocked.
	linkPath := filepath.Join(libDir, "escape.txt")
	if err := os.Symlink(outsideFile, linkPath); err == nil {
		if got, err := SafeResolvePath(libDir, "escape.txt"); err == nil {
			t.Fatalf("expected symlink escaping root to be rejected, got %q", got)
		}
	}
}

func TestScanDetectsDocxAndDoesNotCollapseMixedFolder(t *testing.T) {
	ctx := context.Background()
	libDir := t.TempDir()
	store, err := db.Open(filepath.Join(t.TempDir(), "docx.db"))
	if err != nil {
		t.Fatalf("open db: %v", err)
	}
	defer store.Close()

	// Root docx file
	if err := os.WriteFile(filepath.Join(libDir, "notes.docx"), []byte("PK\x03\x04fake-docx"), 0o644); err != nil {
		t.Fatal(err)
	}
	// Mixed dir with md + images/ + .docx must NOT collapse to FOLDER_ZIP
	mixed := filepath.Join(libDir, "mixed")
	if err := os.MkdirAll(filepath.Join(mixed, "images"), 0o755); err != nil {
		t.Fatal(err)
	}
	if err := os.WriteFile(filepath.Join(mixed, "main.md"), []byte("# Title"), 0o644); err != nil {
		t.Fatal(err)
	}
	if err := os.WriteFile(filepath.Join(mixed, "extra.docx"), []byte("PK\x03\x04fake"), 0o644); err != nil {
		t.Fatal(err)
	}
	if err := os.WriteFile(filepath.Join(mixed, "images", "1.png"), []byte("PNG"), 0o644); err != nil {
		t.Fatal(err)
	}

	sc := New(libDir, store)
	res, err := sc.Scan(ctx)
	if err != nil {
		t.Fatalf("Scan: %v", err)
	}
	if res.Total != 3 {
		t.Fatalf("expected 3 entries (notes.docx, mixed/main.md, mixed/extra.docx), got %+v", res)
	}
	docxEntries, err := store.ListLibraryEntries(ctx, "", "", "DOCX")
	if err != nil {
		t.Fatalf("ListLibraryEntries DOCX: %v", err)
	}
	if len(docxEntries) != 2 {
		t.Fatalf("expected 2 DOCX entries, got %d", len(docxEntries))
	}
}

func TestScanCategoryGuardAndSameBookSeries(t *testing.T) {
	ctx := context.Background()
	libDir := t.TempDir()
	store, err := db.Open(filepath.Join(t.TempDir(), "series.db"))
	if err != nil {
		t.Fatal(err)
	}
	defer store.Close()

	if err := os.MkdirAll(filepath.Join(libDir, "科幻"), 0o755); err != nil {
		t.Fatal(err)
	}
	if err := os.WriteFile(filepath.Join(libDir, "科幻", "alpha_a.txt"), []byte("a"), 0o644); err != nil {
		t.Fatal(err)
	}
	if err := os.WriteFile(filepath.Join(libDir, "科幻", "alpha_b.txt"), []byte("b"), 0o644); err != nil {
		t.Fatal(err)
	}
	if err := os.MkdirAll(filepath.Join(libDir, "云端纪事"), 0o755); err != nil {
		t.Fatal(err)
	}
	if err := os.WriteFile(filepath.Join(libDir, "云端纪事", "第1-2章.docx"), []byte("PK1"), 0o644); err != nil {
		t.Fatal(err)
	}
	if err := os.WriteFile(filepath.Join(libDir, "云端纪事", "第3-4章.md"), []byte("# 第3章"), 0o644); err != nil {
		t.Fatal(err)
	}

	sc := New(libDir, store)
	if _, err := sc.Scan(ctx); err != nil {
		t.Fatal(err)
	}
	entries, err := store.ListLibraryEntries(ctx, "", "", "")
	if err != nil {
		t.Fatal(err)
	}
	byRel := map[string]db.LibraryEntry{}
	for _, e := range entries {
		byRel[e.RelPath] = e
	}
	if byRel["科幻/alpha_a.txt"].SeriesKey == byRel["科幻/alpha_b.txt"].SeriesKey {
		t.Fatalf("category dir files must not share seriesKey")
	}
	if byRel["云端纪事/第1-2章.docx"].SeriesKey != byRel["云端纪事/第3-4章.md"].SeriesKey {
		t.Fatalf("same-book dir files must share seriesKey")
	}
	if byRel["云端纪事/第1-2章.docx"].SeriesTitle != "云端纪事" {
		t.Fatalf("expected seriesTitle 云端纪事, got %q", byRel["云端纪事/第1-2章.docx"].SeriesTitle)
	}
}
