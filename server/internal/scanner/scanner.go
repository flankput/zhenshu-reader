package scanner

import (
	"archive/zip"
	"context"
	"crypto/sha256"
	"encoding/hex"
	"errors"
	"fmt"
	"hash/fnv"
	"io"
	"io/fs"
	"os"
	"path/filepath"
	"sort"
	"strings"
	"sync"
	"time"

	"yueye-server/internal/db"
	"yueye-server/internal/series"
)

const (
	KindFile      = "FILE"
	KindFolderZip = "FOLDER_ZIP"
)

var (
	ErrPathUnsafe = errors.New("path outside library root")
	fixedZipTime  = time.Date(2000, 1, 1, 0, 0, 0, 0, time.UTC)
)

type ScanResult struct {
	Scanned    int   `json:"scanned"`
	Added      int   `json:"added"`
	Updated    int   `json:"updated"`
	Missing    int   `json:"missing"`
	Total      int   `json:"total"`
	DurationMs int64 `json:"durationMs"`
}

type Scanner struct {
	libraryDir string
	store      *db.Store

	mu         sync.Mutex
	lastScanAt int64
}

func New(libraryDir string, store *db.Store) *Scanner {
	return &Scanner{
		libraryDir: libraryDir,
		store:      store,
	}
}

func (s *Scanner) LastScanAt() int64 {
	s.mu.Lock()
	defer s.mu.Unlock()
	return s.lastScanAt
}

// SafeResolvePath verifies relPath resolves strictly inside rootDir without traversal or escaping symlinks.
func SafeResolvePath(rootDir, relPath string) (string, error) {
	if strings.TrimSpace(rootDir) == "" {
		return "", ErrPathUnsafe
	}
	cleanRel := strings.TrimSpace(strings.ReplaceAll(relPath, "\\", "/"))
	if cleanRel == "" || cleanRel == "." || strings.HasPrefix(cleanRel, "/") {
		return "", ErrPathUnsafe
	}
	// Reject Windows drive letters or .. segments
	if strings.Contains(cleanRel, ":") {
		return "", ErrPathUnsafe
	}
	for _, seg := range strings.Split(cleanRel, "/") {
		if seg == "" || seg == "." || seg == ".." {
			return "", ErrPathUnsafe
		}
	}

	absRoot, err := filepath.Abs(rootDir)
	if err != nil {
		return "", ErrPathUnsafe
	}
	realRoot, err := filepath.EvalSymlinks(absRoot)
	if err != nil {
		realRoot = absRoot
	}
	realRoot = filepath.Clean(realRoot)

	candidate := filepath.Clean(filepath.Join(realRoot, filepath.FromSlash(cleanRel)))
	if !isWithinRoot(realRoot, candidate) {
		return "", ErrPathUnsafe
	}

	// Verify symlink target (if any) also stays strictly inside realRoot.
	if _, err := os.Lstat(candidate); err != nil {
		return "", err
	}
	realTarget, err := filepath.EvalSymlinks(candidate)
	if err != nil {
		return "", ErrPathUnsafe
	}
	realTarget = filepath.Clean(realTarget)
	if !isWithinRoot(realRoot, realTarget) {
		return "", ErrPathUnsafe
	}
	return realTarget, nil
}

func isWithinRoot(root, target string) bool {
	rel, err := filepath.Rel(root, target)
	if err != nil {
		return false
	}
	if rel == "." || rel == ".." {
		return false
	}
	if strings.HasPrefix(rel, ".."+string(filepath.Separator)) {
		return false
	}
	return !filepath.IsAbs(rel)
}

func (s *Scanner) Scan(ctx context.Context) (ScanResult, error) {
	s.mu.Lock()
	defer s.mu.Unlock()

	start := time.Now()
	var res ScanResult

	if strings.TrimSpace(s.libraryDir) == "" {
		return res, nil
	}
	info, err := os.Stat(s.libraryDir)
	if err != nil {
		return res, fmt.Errorf("stat library dir: %w", err)
	}
	if !info.IsDir() {
		return res, fmt.Errorf("library path is not a directory: %s", s.libraryDir)
	}

	absRoot, err := filepath.Abs(s.libraryDir)
	if err != nil {
		return res, err
	}
	realRoot, err := filepath.EvalSymlinks(absRoot)
	if err != nil {
		realRoot = absRoot
	}
	realRoot = filepath.Clean(realRoot)

	existing, err := s.store.AllLibraryEntriesMap(ctx)
	if err != nil {
		return res, err
	}
	seen := map[string]bool{}
	nowMs := time.Now().UnixMilli()

	activeDirs := make(map[string]bool)
	var walkDir func(dirPath string, relPrefix string) error
	walkDir = func(dirPath string, relPrefix string) error {
		if ctx.Err() != nil {
			return ctx.Err()
		}
		if activeDirs[dirPath] {
			return nil
		}
		activeDirs[dirPath] = true
		defer delete(activeDirs, dirPath)
		dirEntries, err := os.ReadDir(dirPath)
		if err != nil {
			return err
		}

		// Check if this subdirectory (not the library root itself) qualifies as an illustrated novel FOLDER_ZIP
		if relPrefix != "" && isIllustratedBookDir(realRoot, dirPath, dirEntries) {
			res.Scanned++
			seen[relPrefix] = true
			if err := s.indexFolderZip(ctx, realRoot, relPrefix, existing, nowMs, &res); err != nil {
				return err
			}
			return nil
		}

		for _, de := range dirEntries {
			name := de.Name()
			if shouldSkipName(name) {
				continue
			}
			fullPath := filepath.Join(dirPath, name)
			rel := name
			if relPrefix != "" {
				rel = relPrefix + "/" + name
			}

			// Never follow symlinks escaping library root
			linfo, err := os.Lstat(fullPath)
			if err != nil {
				return err
			}
			if linfo.Mode()&os.ModeSymlink != 0 {
				target, err := filepath.EvalSymlinks(fullPath)
				if err != nil || !isWithinRoot(realRoot, filepath.Clean(target)) {
					continue
				}
				linfo, err = os.Stat(target)
				if err != nil {
					continue
				}
				fullPath = target
			}

			if linfo.IsDir() {
				if err := walkDir(fullPath, rel); err != nil {
					return err
				}
				continue
			}

			format, ok := detectFileFormat(name)
			if !ok || !linfo.Mode().IsRegular() {
				continue
			}
			res.Scanned++
			seen[rel] = true
			if err := s.indexSingleFile(ctx, fullPath, rel, name, format, linfo, existing, nowMs, &res); err != nil {
				return err
			}
		}
		return nil
	}

	if err := walkDir(realRoot, ""); err != nil {
		return res, err
	}

	// Mark entries no longer on disk as missing
	for rel, old := range existing {
		if !seen[rel] && !old.Missing {
			if err := s.store.MarkLibraryEntryMissing(ctx, rel, nowMs); err != nil {
				return res, err
			}
			res.Missing++
		}
	}

	if err := s.reconcileSeriesGroups(ctx); err != nil {
		return res, err
	}

	res.Total = len(seen)
	res.DurationMs = time.Since(start).Milliseconds()
	s.lastScanAt = nowMs
	return res, nil
}

func (s *Scanner) reconcileSeriesGroups(ctx context.Context) error {
	all, err := s.store.AllLibraryEntriesMap(ctx)
	if err != nil {
		return err
	}
	var inputs []series.GroupInput
	byID := make(map[string]db.LibraryEntry, len(all))
	for _, e := range all {
		if e.Missing {
			continue
		}
		inputs = append(inputs, series.GroupInput{
			ID:        e.ID,
			RelPath:   e.RelPath,
			EntryKind: e.EntryKind,
			Title:     e.Title,
		})
		byID[e.ID] = e
	}
	groups := series.ResolveDirectoryGroups(inputs)
	for id, g := range groups {
		old := byID[id]
		if old.SeriesKey != g.SeriesKey || old.SeriesTitle != g.SeriesTitle || old.SegmentLabel != g.SegmentLabel || old.SegmentOrder != g.SegmentOrder {
			if err := s.store.UpdateLibraryEntrySeries(ctx, id, g.SeriesKey, g.SeriesTitle, g.SegmentLabel, g.SegmentOrder); err != nil {
				return err
			}
		}
	}
	return nil
}

func (s *Scanner) indexSingleFile(
	ctx context.Context,
	fullPath, rel, fileName, format string,
	info fs.FileInfo,
	existing map[string]db.LibraryEntry,
	nowMs int64,
	res *ScanResult,
) error {
	size := info.Size()
	mtimeNs := info.ModTime().UnixNano()
	title := strings.TrimSuffix(fileName, filepath.Ext(fileName))

	if old, ok := existing[rel]; ok && !old.Missing && old.EntryKind == KindFile && old.SizeBytes == size && old.MtimeNs == mtimeNs && old.SHA256 != "" {
		return nil
	}

	hash, err := hashFileSHA256(fullPath)
	if err != nil {
		return err
	}

	id := entryID(rel)
	isNew := true
	if old, ok := existing[rel]; ok {
		id = old.ID
		isNew = false
	}

	entry := db.LibraryEntry{
		ID:        id,
		RelPath:   rel,
		Title:     title,
		Format:    format,
		EntryKind: KindFile,
		SizeBytes: size,
		MtimeNs:   mtimeNs,
		SHA256:    hash,
		Missing:   false,
		UpdatedAt: nowMs,
	}
	if err := s.store.UpsertLibraryEntry(ctx, entry); err != nil {
		return err
	}
	if isNew {
		res.Added++
	} else {
		res.Updated++
	}
	return nil
}

func (s *Scanner) indexFolderZip(
	ctx context.Context,
	realRoot, rel string,
	existing map[string]db.LibraryEntry,
	nowMs int64,
	res *ScanResult,
) error {
	files, fingerprint, err := collectFolderFiles(realRoot, rel)
	if err != nil {
		return err
	}
	if len(files) == 0 {
		return nil
	}

	if old, ok := existing[rel]; ok && !old.Missing && old.EntryKind == KindFolderZip && old.MtimeNs == fingerprint && old.SHA256 != "" && old.SizeBytes > 0 {
		return nil
	}

	h := sha256.New()
	cw := &countingWriter{w: h}
	if err := writeFilesAsDeterministicZip(files, cw); err != nil {
		return err
	}

	title := filepath.Base(filepath.FromSlash(rel))
	id := entryID(rel)
	isNew := true
	if old, ok := existing[rel]; ok {
		id = old.ID
		isNew = false
	}

	entry := db.LibraryEntry{
		ID:        id,
		RelPath:   rel,
		Title:     title,
		Format:    "ZIP",
		EntryKind: KindFolderZip,
		SizeBytes: cw.n,
		MtimeNs:   fingerprint,
		SHA256:    hex.EncodeToString(h.Sum(nil)),
		Missing:   false,
		UpdatedAt: nowMs,
	}
	if err := s.store.UpsertLibraryEntry(ctx, entry); err != nil {
		return err
	}
	if isNew {
		res.Added++
	} else {
		res.Updated++
	}
	return nil
}

type folderFile struct {
	zipRel   string
	fullPath string
	size     int64
	mtimeNs  int64
}

func collectFolderFiles(rootDir, folderRel string) ([]folderFile, int64, error) {
	absFolder, err := SafeResolvePath(rootDir, folderRel)
	if err != nil {
		return nil, 0, err
	}
	var files []folderFile
	err = filepath.WalkDir(absFolder, func(p string, d fs.DirEntry, walkErr error) error {
		if walkErr != nil {
			return walkErr
		}
		if p == absFolder {
			return nil
		}
		if shouldSkipName(d.Name()) {
			if d.IsDir() {
				return filepath.SkipDir
			}
			return nil
		}
		linfo, err := os.Lstat(p)
		if err != nil {
			return err
		}
		sourcePath := p
		if linfo.Mode()&os.ModeSymlink != 0 {
			target, err := filepath.EvalSymlinks(p)
			if err != nil || !isWithinRoot(absFolder, filepath.Clean(target)) {
				if d.IsDir() {
					return filepath.SkipDir
				}
				return nil
			}
			linfo, err = os.Stat(target)
			if err != nil {
				return nil
			}
			sourcePath = target
		}
		if !linfo.Mode().IsRegular() {
			return nil
		}
		relFromFolder, err := filepath.Rel(absFolder, p)
		if err != nil {
			return nil
		}
		zipRel := filepath.ToSlash(relFromFolder)
		files = append(files, folderFile{
			zipRel:   zipRel,
			fullPath: sourcePath,
			size:     linfo.Size(),
			mtimeNs:  linfo.ModTime().UnixNano(),
		})
		return nil
	})
	if err != nil {
		return nil, 0, err
	}

	sort.Slice(files, func(i, j int) bool {
		return files[i].zipRel < files[j].zipRel
	})

	hasher := fnv.New64a()
	for _, f := range files {
		_, _ = fmt.Fprintf(hasher, "%s|%d|%d\n", f.zipRel, f.size, f.mtimeNs)
	}
	// Mask to positive int64
	fingerprint := int64(hasher.Sum64() & 0x7fffffffffffffff)
	return files, fingerprint, nil
}

// WriteFolderZip streams a deterministic ZIP of relDir inside rootDir to dst.
func WriteFolderZip(rootDir, folderRel string, dst io.Writer) error {
	files, _, err := collectFolderFiles(rootDir, folderRel)
	if err != nil {
		return err
	}
	return writeFilesAsDeterministicZip(files, dst)
}

func writeFilesAsDeterministicZip(files []folderFile, dst io.Writer) error {
	zw := zip.NewWriter(dst)
	for _, f := range files {
		hdr := &zip.FileHeader{
			Name:     f.zipRel,
			Method:   zip.Deflate,
			Modified: fixedZipTime,
		}
		hdr.SetMode(0o644)
		w, err := zw.CreateHeader(hdr)
		if err != nil {
			zw.Close()
			return err
		}
		rc, err := os.Open(f.fullPath)
		if err != nil {
			zw.Close()
			return err
		}
		_, copyErr := io.Copy(w, rc)
		rc.Close()
		if copyErr != nil {
			zw.Close()
			return copyErr
		}
	}
	return zw.Close()
}

func isIllustratedBookDir(realRoot, dirPath string, entries []fs.DirEntry) bool {
	textCount := 0
	hasImageSubdir := false

	for _, de := range entries {
		name := de.Name()
		if shouldSkipName(name) {
			continue
		}
		fullPath := filepath.Join(dirPath, name)
		linfo, err := os.Lstat(fullPath)
		if err != nil {
			continue
		}
		if linfo.Mode()&os.ModeSymlink != 0 {
			target, err := filepath.EvalSymlinks(fullPath)
			if err != nil || !isWithinRoot(realRoot, filepath.Clean(target)) {
				continue
			}
			linfo, err = os.Stat(target)
			if err != nil {
				continue
			}
			fullPath = target
		}

		if linfo.IsDir() {
			if dirContainsImages(realRoot, fullPath) {
				hasImageSubdir = true
			}
			continue
		}

		ext := strings.ToLower(filepath.Ext(name))
		switch ext {
		case ".txt", ".md", ".markdown":
			textCount++
		case ".pdf", ".zip", ".docx":
			// Mixed directory containing other books — do not collapse into one FOLDER_ZIP
			return false
		}
	}
	return textCount == 1 && hasImageSubdir
}

func dirContainsImages(realRoot, dirPath string) bool {
	found := false
	_ = filepath.WalkDir(dirPath, func(p string, d fs.DirEntry, err error) error {
		if err != nil || found {
			return filepath.SkipDir
		}
		if p == dirPath {
			return nil
		}
		if shouldSkipName(d.Name()) {
			if d.IsDir() {
				return filepath.SkipDir
			}
			return nil
		}
		linfo, err := os.Lstat(p)
		if err != nil {
			return nil
		}
		if linfo.Mode()&os.ModeSymlink != 0 {
			target, err := filepath.EvalSymlinks(p)
			if err != nil || !isWithinRoot(realRoot, filepath.Clean(target)) {
				if d.IsDir() {
					return filepath.SkipDir
				}
				return nil
			}
		}
		if !d.IsDir() && isImageExt(filepath.Ext(d.Name())) {
			found = true
			return filepath.SkipAll
		}
		return nil
	})
	return found
}

func isImageExt(ext string) bool {
	switch strings.ToLower(ext) {
	case ".jpg", ".jpeg", ".png", ".webp", ".gif", ".bmp", ".svg":
		return true
	default:
		return false
	}
}

func detectFileFormat(name string) (string, bool) {
	switch strings.ToLower(filepath.Ext(name)) {
	case ".txt":
		return "TXT", true
	case ".md", ".markdown":
		return "MARKDOWN", true
	case ".pdf":
		return "PDF", true
	case ".docx":
		return "DOCX", true
	case ".zip":
		return "ZIP", true
	default:
		return "", false
	}
}

func shouldSkipName(name string) bool {
	if name == "" || strings.HasPrefix(name, ".") {
		return true
	}
	lower := strings.ToLower(name)
	if lower == "desktop.ini" || lower == "thumbs.db" {
		return true
	}
	for _, suf := range []string{".tmp", ".crdownload", ".part", ".partial"} {
		if strings.HasSuffix(lower, suf) {
			return true
		}
	}
	return false
}

func hashFileSHA256(path string) (string, error) {
	f, err := os.Open(path)
	if err != nil {
		return "", err
	}
	defer f.Close()
	h := sha256.New()
	if _, err := io.Copy(h, f); err != nil {
		return "", err
	}
	return hex.EncodeToString(h.Sum(nil)), nil
}

func entryID(relPath string) string {
	sum := sha256.Sum256([]byte("yueye-entry:" + relPath))
	return hex.EncodeToString(sum[:12])
}

type countingWriter struct {
	w io.Writer
	n int64
}

func (c *countingWriter) Write(p []byte) (int, error) {
	n, err := c.w.Write(p)
	c.n += int64(n)
	return n, err
}
