import { createContext, useCallback, useContext, useEffect, useMemo, useRef, useState, type ReactNode } from 'react';
import { splitChapters } from './lib/chapters';
import { sampleBooks } from './data/sampleBooks';
import { extractDocxBook } from './lib/docx';
import { deletePdfImages } from './lib/imageStore';
import { extractPdfBook } from './lib/pdf';
import {
  extractSegmentChapters,
  mergeSegmentSnapshots,
  realignWebProgressAfterMerge,
  reorganizeSnapshotChapters,
} from './lib/segmentMerger';
import {
  deleteBookSegments,
  deleteSegmentSnapshot,
  loadBookSegments,
  saveSegmentSnapshot,
} from './lib/segmentStore';
import {
  computeSeriesKey,
  parseSeriesFileName,
  sha256HexSync,
  type ParsedSeriesName,
} from './lib/series';
import {
  checkHealth,
  clearSyncSession,
  downloadRemoteBook,
  fromRemoteSettings,
  getSyncState,
  listRemoteBooks,
  loadSyncSession,
  loginSync,
  logoutSyncApi,
  putRemoteProgress,
  putRemoteSettings,
  rescanRemoteBooks,
  resolveWebChapterFromRemote,
  saveSyncSession,
  toRemoteSettings,
  type RemoteBook,
  type RemoteBookListResponse,
  type RemoteSeries,
  type RescanResponse,
  type SyncSession,
} from './lib/syncClient';
import {
  ALL_THEME_KEYS,
  normalizeBgTexture,
  normalizeButtonStyle,
  normalizeHex,
  normalizeIconStyle,
  normalizeIconTintMode,
  resolvePalette,
  sanitizeCustomThemes,
} from './lib/themeEngine';
import {
  DEFAULT_READING_SETTINGS,
  type Book,
  type BookFormat,
  type BookSegmentMeta,
  type BookSegmentSnapshot,
  type MergeStats,
  type ReadingSettings,
} from './types';

const BOOKS_KEY = 'yueye:books';
const SETTINGS_KEY = 'yueye:settings';
const SETTINGS_TS_KEY = 'yueye:settings-updated-at';
const LEGACY_MODE_KEY = 'yueye:reader-mode';
const SCHEMA_VERSION = 1;

type StoredBooks = { version: number; books: Book[] };
type StoredSettings = { version: number; settings: ReadingSettings };

export type StagedWebSegment = {
  segmentId: string;
  snapshot: BookSegmentSnapshot;
  parsedSeries: ParsedSeriesName;
  rawTitle: string;
};

function readStoredBooks(): Book[] {
  const raw = localStorage.getItem(BOOKS_KEY);
  if (!raw) return [];
  const parsed = JSON.parse(raw) as StoredBooks;
  if (parsed.version !== SCHEMA_VERSION || !Array.isArray(parsed.books)) throw new Error('书库数据格式不兼容');
  return parsed.books
    .filter((book): book is Book => Boolean(book && typeof book.id === 'string' && typeof book.title === 'string' && typeof book.content === 'string'))
    .map(book => ({
      ...book,
      seriesKey: book.seriesKey || computeSeriesKey(book.title),
    }));
}

function readLegacyReaderMode(): ReadingSettings['readerMode'] {
  try {
    return localStorage.getItem(LEGACY_MODE_KEY) === 'scroll' ? 'scroll' : 'paginated';
  } catch {
    return DEFAULT_READING_SETTINGS.readerMode;
  }
}

function readStoredSettings(): ReadingSettings {
  const raw = localStorage.getItem(SETTINGS_KEY);
  if (!raw) {
    return { ...DEFAULT_READING_SETTINGS, readerMode: readLegacyReaderMode() };
  }
  const parsed = JSON.parse(raw) as StoredSettings;
  const value = parsed.settings;
  if (parsed.version !== SCHEMA_VERSION || !value) throw new Error('阅读设置格式不兼容');
  const sizes = [16, 17, 18, 19, 20, 21, 22, 23, 24];
  const spacing = [1.55, 1.9, 2.2];
  const modes = ['paginated', 'scroll'];
  const margins = [16, 22, 30];
  const rawParaGap = Number(value.paragraphSpacing);
  const paragraphSpacing = Number.isFinite(rawParaGap) && rawParaGap >= 4 && rawParaGap <= 28
    ? Math.round(rawParaGap / 4) * 4
    : DEFAULT_READING_SETTINGS.paragraphSpacing;
  const rawMargin = Number(value.horizontalMargin);
  const horizontalMargin = margins.includes(rawMargin) ? rawMargin : DEFAULT_READING_SETTINGS.horizontalMargin;
  const result: ReadingSettings = {
    theme: ALL_THEME_KEYS.includes(value.theme) ? value.theme : DEFAULT_READING_SETTINGS.theme,
    fontSize: sizes.includes(value.fontSize) ? value.fontSize : DEFAULT_READING_SETTINGS.fontSize,
    lineHeight: spacing.includes(value.lineHeight) ? value.lineHeight : DEFAULT_READING_SETTINGS.lineHeight,
    keepAwake: Boolean(value.keepAwake),
    readerMode: modes.includes(value.readerMode) ? value.readerMode : readLegacyReaderMode(),
    firstLineIndent: typeof value.firstLineIndent === 'boolean' ? value.firstLineIndent : DEFAULT_READING_SETTINGS.firstLineIndent,
    paragraphSpacing,
    horizontalMargin,
    fontFamily: value.fontFamily === 'serif' ? 'serif' : 'sans',
  };
  if (value.accentColor !== undefined) result.accentColor = normalizeHex(value.accentColor) ?? '';
  if (value.customBgColor !== undefined) result.customBgColor = normalizeHex(value.customBgColor) ?? '';
  if (value.customTextColor !== undefined) result.customTextColor = normalizeHex(value.customTextColor) ?? '';
  if (value.bgTexture !== undefined) result.bgTexture = normalizeBgTexture(value.bgTexture);
  if (value.bgApplyGlobal !== undefined) result.bgApplyGlobal = Boolean(value.bgApplyGlobal);
  if (value.iconStyle !== undefined) result.iconStyle = normalizeIconStyle(value.iconStyle);
  if (value.buttonStyle !== undefined) result.buttonStyle = normalizeButtonStyle(value.buttonStyle);
  if (value.iconTintMode !== undefined) result.iconTintMode = normalizeIconTintMode(value.iconTintMode);
  if (value.customThemes !== undefined) result.customThemes = sanitizeCustomThemes(value.customThemes);
  return result;
}

function readSettingsUpdatedAt(): number {
  try {
    return Number(localStorage.getItem(SETTINGS_TS_KEY)) || 0;
  } catch {
    return 0;
  }
}

function writeSettingsUpdatedAt(ts: number): void {
  try {
    localStorage.setItem(SETTINGS_TS_KEY, String(ts));
  } catch {
    // Ignore
  }
}

function loadInitial() {
  let books: Book[] = [];
  let settings = DEFAULT_READING_SETTINGS;
  let booksError = '';
  let settingsError = '';
  try {
    books = readStoredBooks();
  } catch {
    booksError = '本地数据无法读取，已打开临时书库。原书库保留在浏览器中，本次新增书籍仅在当前页面有效。';
  }
  try {
    settings = readStoredSettings();
  } catch {
    settingsError = '阅读设置无法读取，暂用默认值。重新设置后将保存新偏好。';
  }
  return { books, settings, booksError, settingsError };
}

function snapshotToMeta(snap: BookSegmentSnapshot): BookSegmentMeta {
  return {
    id: snap.segmentId,
    sourceName: snap.sourceName,
    format: snap.format,
    sha256: snap.sha256,
    remoteBookId: snap.remoteBookId,
    importedAt: snap.importedAt,
    chapterCount: snap.chapters.length,
    firstChapterTitle: snap.chapters[0]?.title ?? '',
    lastChapterTitle: snap.chapters[snap.chapters.length - 1]?.title ?? '',
  };
}

async function computeSha256FromBuffer(buffer: ArrayBuffer): Promise<string> {
  if (typeof crypto !== 'undefined' && crypto.subtle) {
    try {
      const digest = await crypto.subtle.digest('SHA-256', buffer);
      return Array.from(new Uint8Array(digest)).map(b => b.toString(16).padStart(2, '0')).join('');
    } catch {
      // Fallback below
    }
  }
  return sha256HexSync(new Uint8Array(buffer));
}

export async function verifyDownload(buffer: ArrayBuffer, catalog: string, header: string) {
  const actual = await computeSha256FromBuffer(buffer);
  if ([catalog, header].some(value => value?.trim() && value.trim().toLowerCase() !== actual)) {
    throw new Error('下载校验失败，请刷新电脑书库后重试');
  }
  return actual;
}

export type ImportedBook = Omit<Book, 'id' | 'addedAt' | 'progress'> & { id?: string; addedAt?: number; progress?: number };

export type LibraryStore = {
  books: Book[];
  settings: ReadingSettings;
  offline: boolean;
  cleared: boolean;
  loading: boolean;
  storageError: string;
  setSettings: (settings: ReadingSettings) => void;
  mergeBooks: (incoming: ImportedBook[]) => void;
  addSamples: () => void;
  updateProgress: (bookId: string, progress: number, currentChapter: number | string) => void;
  deleteBook: (bookId: string) => void;
  clearData: () => void;
  setOffline: (offline: boolean) => void;
  syncSession: SyncSession | null;
  syncing: boolean;
  syncStatus: string;
  syncError: string;
  connectSync: (serverUrl: string, username: string, password: string) => Promise<boolean>;
  logoutSync: () => Promise<void>;
  syncNow: () => Promise<boolean>;
  fetchRemoteBooks: (q?: string, format?: string) => Promise<RemoteBookListResponse>;
  triggerRemoteRescan: () => Promise<RescanResponse>;
  importRemoteBook: (remoteBook: RemoteBook) => Promise<Book>;
  importRemoteSeries: (series: RemoteSeries) => Promise<{ book: Book; downloadedCount: number; stats: MergeStats }>;
  stageLocalFile: (file: File) => Promise<StagedWebSegment>;
  createBookFromStaged: (staged: StagedWebSegment, customTitle?: string, customSeriesKey?: string) => Promise<Book>;
  appendSegmentToBook: (targetBookId: string, staged: StagedWebSegment) => Promise<{ book: Book; stats: MergeStats; duplicate: boolean }>;
  removeSegmentFromBook: (bookId: string, segmentId: string) => Promise<Book | null>;
  detachSegmentToNewBook: (bookId: string, segmentId: string) => Promise<{ original: Book; detached: Book }>;
  mergeTwoBooks: (sourceBookId: string, targetBookId: string) => Promise<Book>;
  renameBook: (bookId: string, newTitle: string) => void;
  loadBookSegmentList: (bookId: string) => Promise<BookSegmentMeta[]>;
  reorganizeBook: (bookId: string) => Promise<{ book: Book; beforeChapters: number; afterChapters: number; absorbedChapters: number }>;
};

const StoreContext = createContext<LibraryStore | null>(null);

export function LibraryProvider({ children }: { children: ReactNode }) {
  const [initial] = useState(loadInitial);
  const [books, renderBooks] = useState<Book[]>(initial.books);
  const [settings, setSettingsState] = useState<ReadingSettings>(initial.settings);
  const [offline, setOffline] = useState(false);
  const [cleared, setCleared] = useState(false);
  const [loading, setLoading] = useState(true);
  const [booksError, setBooksError] = useState(initial.booksError);
  const [settingsError, setSettingsError] = useState(initial.settingsError);
  const temporaryLibrary = useRef(Boolean(initial.booksError));
  const storageError = [booksError, settingsError].filter(Boolean).join(' ');

  const [syncSession, setSyncSession] = useState<SyncSession | null>(() => loadSyncSession());
  const [syncing, setSyncing] = useState(false);
  const [syncStatus, setSyncStatus] = useState('');
  const [syncError, setSyncError] = useState('');

  const booksRef = useRef(books);
  // A batch import can create and append before React renders the new library.
  const setBooks = useCallback((change: Book[] | ((previous: Book[]) => Book[])) => {
    const next = typeof change === 'function' ? change(booksRef.current) : change;
    booksRef.current = next;
    renderBooks(next);
  }, []);
  const settingsRef = useRef(settings);
  settingsRef.current = settings;
  const syncSessionRef = useRef(syncSession);
  const sessionGeneration = useRef(0);
  const settingsUpdatedAtRef = useRef<number>(readSettingsUpdatedAt());
  const settingsPushTimerRef = useRef<number | null>(null);

  useEffect(() => {
    return () => {
      if (settingsPushTimerRef.current !== null) {
        window.clearTimeout(settingsPushTimerRef.current);
        settingsPushTimerRef.current = null;
      }
    };
  }, []);

  useEffect(() => {
    const timer = window.setTimeout(() => setLoading(false), 180);
    return () => window.clearTimeout(timer);
  }, []);

  useEffect(() => {
    if (temporaryLibrary.current) return;
    try {
      const value: StoredBooks = { version: SCHEMA_VERSION, books };
      localStorage.setItem(BOOKS_KEY, JSON.stringify(value));
      setBooksError('');
    } catch {
      setBooksError('浏览器存储空间不足或不可用。当前修改只保留在本页，刷新可能丢失；请删除部分书后重试。');
    }
  }, [books]);

  useEffect(() => {
    if (initial.settingsError && settings === initial.settings) return;
    try {
      const value: StoredSettings = { version: SCHEMA_VERSION, settings };
      localStorage.setItem(SETTINGS_KEY, JSON.stringify(value));
      localStorage.setItem(LEGACY_MODE_KEY, settings.readerMode);
      setSettingsError('');
    } catch {
      setSettingsError('阅读设置无法保存到浏览器，本次修改只在当前页面有效。');
    }
  }, [settings]);

  useEffect(() => {
    const palette = resolvePalette(settings, false);
    document.documentElement.style.colorScheme = palette.isDark ? 'dark' : 'light';
  }, [settings.theme, settings.customBgColor, settings.bgApplyGlobal]);

  const persistSession = useCallback((next: SyncSession, previous?: SyncSession) => {
    if (previous && previous.refreshToken !== syncSessionRef.current?.refreshToken) return;
    saveSyncSession(next);
    syncSessionRef.current = next;
    setSyncSession(next);
  }, []);

  const setSettings = useCallback((next: ReadingSettings) => {
    setSettingsState(next);
    const now = Date.now();
    settingsUpdatedAtRef.current = now;
    writeSettingsUpdatedAt(now);
    // 600ms debounce 推送至服务端，防止拖动 HSV 取色滑块触发请求风暴
    if (settingsPushTimerRef.current !== null) {
      window.clearTimeout(settingsPushTimerRef.current);
      settingsPushTimerRef.current = null;
    }
    const active = syncSessionRef.current;
    if (active) {
      const generation = sessionGeneration.current;
      settingsPushTimerRef.current = window.setTimeout(() => {
        settingsPushTimerRef.current = null;
        const latestSession = syncSessionRef.current;
        if (!latestSession || generation !== sessionGeneration.current) return;
        void putRemoteSettings(
          latestSession,
          toRemoteSettings(settingsRef.current, settingsUpdatedAtRef.current),
          persistSession,
        ).catch(() => {
          // Silent fallback when computer server is temporarily offline.
        });
      }, 600);
    }
  }, [persistSession]);

  const setOfflinePreference = useCallback((value: boolean) => setOffline(value), []);

  const mergeBooks = useCallback((incoming: ImportedBook[]) => {
    setCleared(false);
    setBooks(previous => {
      const next = [...previous];
      for (const item of incoming) {
        const id = item.id ?? `book-${crypto.randomUUID()}`;
        const sourceId = item.sourceId ?? id;
        const index = next.findIndex(
          book =>
            book.id === id ||
            (Boolean(item.contentSha256) && book.contentSha256 === item.contentSha256) ||
            (Boolean(book.sourceId) && book.sourceId === sourceId)
        );
        const old = index >= 0 ? next[index] : undefined;
        const incomingTs = item.progressUpdatedAt ?? 0;
        const oldTs = old?.progressUpdatedAt ?? 0;
        const useIncomingProgress = incomingTs > oldTs;
        const book: Book = {
          ...item,
          id: old?.id ?? id,
          sourceId,
          seriesKey: item.seriesKey || old?.seriesKey || computeSeriesKey(item.title),
          addedAt: old?.addedAt ?? item.addedAt ?? Date.now(),
          progress: useIncomingProgress ? (item.progress ?? 0) : (old?.progress ?? item.progress ?? 0),
          currentChapter: useIncomingProgress ? item.currentChapter : (old?.currentChapter ?? item.currentChapter),
          lastChapterId: useIncomingProgress ? item.lastChapterId : (old?.lastChapterId ?? item.lastChapterId),
          lastScrollRatio: useIncomingProgress ? item.lastScrollRatio : (old?.lastScrollRatio ?? item.lastScrollRatio),
          progressUpdatedAt: Math.max(oldTs, incomingTs) || undefined,
        };
        if (index >= 0) next[index] = book;
        else next.push(book);
      }
      return next;
    });
  }, []);

  const addSamples = useCallback(() => {
    setCleared(false);
    mergeBooks(sampleBooks);
  }, [mergeBooks]);

  const updateProgress = useCallback((bookId: string, progress: number, currentChapter: number | string) => {
    const now = Date.now();
    const targetBook = booksRef.current.find(book => book.id === bookId);
    setBooks(previous =>
      previous.map(book =>
        book.id === bookId ? { ...book, progress, currentChapter, progressUpdatedAt: now } : book
      )
    );
    const active = syncSessionRef.current;
    const syncKey = targetBook?.seriesKey || targetBook?.contentSha256;
    if (active && targetBook && syncKey) {
      const chNum = Math.max(1, Number(currentChapter) || 1);
      const chapters = splitChapters(targetBook.content, targetBook.format ?? 'md');
      const chObj = chapters[chNum - 1];
      const chapterTitle = chObj?.title ?? '';
      const anchor = chapterTitle.slice(0, 120);
      void putRemoteProgress(
        active,
        {
          bookKey: syncKey,
          chapterIndex: Math.max(0, chNum - 1),
          chapterTitle,
          scrollBlock: 0,
          scrollOffset: 0,
          percent: Math.min(100, Math.max(0, Number(progress) || 0)),
          anchor,
          deviceName: 'Web Browser',
          updatedAt: now,
        },
        persistSession
      ).catch(() => {
        // Silent fallback when offline
      });
    }
  }, [persistSession]);

  const deleteBook = useCallback((bookId: string) => {
    const target = booksRef.current.find(b => b.id === bookId);
    setBooks(previous => previous.filter(book => book.id !== bookId));
    localStorage.removeItem(`yueye:reader:${bookId}`);
    void deletePdfImages(bookId).catch(() => {});
    target?.segments?.forEach(seg => {
      void deletePdfImages(`seg_${seg.id}`).catch(() => {});
    });
    void deleteBookSegments(bookId).catch(() => {});
  }, []);

  const clearData = useCallback(() => {
    if (settingsPushTimerRef.current !== null) {
      window.clearTimeout(settingsPushTimerRef.current);
      settingsPushTimerRef.current = null;
    }
    booksRef.current.forEach(book => {
      void deletePdfImages(book.id).catch(() => {});
      book.segments?.forEach(seg => { void deletePdfImages(`seg_${seg.id}`).catch(() => {}); });
      void deleteBookSegments(book.id).catch(() => {});
    });
    try {
      localStorage.removeItem(BOOKS_KEY);
      localStorage.removeItem(SETTINGS_KEY);
      localStorage.removeItem(SETTINGS_TS_KEY);
      localStorage.removeItem(LEGACY_MODE_KEY);
      Object.keys(localStorage).filter(key => key.startsWith('yueye:reader:')).forEach(key => localStorage.removeItem(key));
    } catch {
      // Ignore
    }
    setBooks([]);
    setSettingsState(DEFAULT_READING_SETTINGS);
    settingsUpdatedAtRef.current = 0;
    setCleared(true);
    temporaryLibrary.current = false;
    setBooksError('');
    setSettingsError('');
  }, []);

  const ensureBookSnapshots = useCallback(async (book: Book): Promise<BookSegmentSnapshot[]> => {
    const existing = await loadBookSegments(book.id);
    if (book.segments?.length) {
      const byId = new Map(existing.map(snap => [snap.segmentId, snap]));
      return book.segments.map(meta => {
        const snap = byId.get(meta.id);
        if (!snap) throw new Error(`分段快照缺失，无法编辑《${meta.sourceName}》`);
        return snap;
      });
    }
    if (existing.length > 0) return existing;
    const fmt: BookFormat = book.format ?? 'md';
    const chapters = splitChapters(book.content, fmt).map(c => ({
      title: c.title,
      content: c.content,
    }));
    const legacySnap: BookSegmentSnapshot = {
      segmentId: 'legacy',
      sourceName: `${book.title}.${fmt}`,
      format: fmt,
      sha256: book.contentSha256 ?? '',
      remoteBookId: book.remoteBookId,
      importedAt: book.addedAt || Date.now(),
      segmentLabel: '',
      chapters,
    };
    await saveSegmentSnapshot(book.id, legacySnap);
    return [legacySnap];
  }, []);

  const rematerializeBook = useCallback(async (
    book: Book,
    snapshots: BookSegmentSnapshot[],
    titleOverride?: string
  ): Promise<{ book: Book; stats: MergeStats }> => {
    const title = (titleOverride ?? book.title).trim() || book.title;
    const merged = mergeSegmentSnapshots(snapshots, title);
    const oldChapters = splitChapters(book.content, book.format ?? 'md');
    const oldChNum = Math.max(1, Number(book.currentChapter) || 1);
    const oldTitle = oldChapters[oldChNum - 1]?.title;
    const realigned = realignWebProgressAfterMerge(merged.chapters, oldTitle, oldChNum, book.progress);
    const metas = [...snapshots].sort((a, b) => a.importedAt - b.importedAt).map(snapshotToMeta);

    const updated: Book = {
      ...book,
      title,
      seriesKey: book.seriesKey || computeSeriesKey(title),
      contentSha256: metas[0]?.sha256 || undefined,
      remoteBookId: metas[0]?.remoteBookId,
      content: merged.markdownContent,
      format: 'md',
      chapterCount: merged.chapters.length,
      segments: metas,
      currentChapter: realigned.currentChapter,
      lastChapterId: realigned.lastChapterId,
      progress: realigned.progress,
    };

    try {
      localStorage.setItem(
        `yueye:reader:${book.id}`,
        JSON.stringify({ chapterId: `chapter-${realigned.currentChapter}`, scrollRatio: book.lastScrollRatio ?? 0 })
      );
    } catch {
      // Ignore
    }

    setBooks(prev => prev.map(b => (b.id === book.id ? updated : b)));
    return { book: updated, stats: merged.stats };
  }, []);

  const stageFromBuffer = useCallback(async (
    buffer: ArrayBuffer,
    fileName: string,
    preferredFormat?: string,
    providedSha?: string,
    remoteBookId?: string
  ): Promise<StagedWebSegment> => {
    const segmentId = crypto.randomUUID().replace(/-/g, '').slice(0, 12);
    const imageOwnerId = `seg_${segmentId}`;
    const sha256 = providedSha || (await computeSha256FromBuffer(buffer));
    const parsedSeries = parseSeriesFileName(fileName);
    const rawTitle = fileName.replace(/\.(txt|md|markdown|pdf|docx|zip)$/i, '');
    const lower = fileName.toLowerCase();
    const fmtUpper = (preferredFormat ?? '').toUpperCase();

    let format: BookFormat = 'txt';
    let rawContent = '';
    if (fmtUpper === 'PDF' || lower.endsWith('.pdf')) {
      const extracted = await extractPdfBook(buffer, fileName, imageOwnerId);
      format = 'pdf';
      rawContent = extracted.content;
    } else if (fmtUpper === 'DOCX' || lower.endsWith('.docx')) {
      const extracted = await extractDocxBook(buffer, fileName, imageOwnerId);
      format = 'docx';
      rawContent = extracted.content;
    } else {
      try {
        rawContent = new TextDecoder('utf-8', { fatal: true }).decode(buffer);
      } catch {
        rawContent = new TextDecoder('gb18030').decode(buffer);
      }
      format = fmtUpper === 'MARKDOWN' || lower.endsWith('.md') || lower.endsWith('.markdown') ? 'md' : 'txt';
    }

    const chapters = extractSegmentChapters(rawContent, format, rawTitle, parsedSeries.segmentLabel);
    const snapshot: BookSegmentSnapshot = {
      segmentId,
      sourceName: fileName,
      format,
      sha256,
      remoteBookId,
      importedAt: Date.now(),
      segmentLabel: parsedSeries.segmentLabel,
      chapters,
    };

    return { segmentId, snapshot, parsedSeries, rawTitle };
  }, []);

  const stageLocalFile = useCallback(async (file: File): Promise<StagedWebSegment> => {
    const buffer = await file.arrayBuffer();
    return stageFromBuffer(buffer, file.name);
  }, [stageFromBuffer]);

  const createBookFromStaged = useCallback(async (
    staged: StagedWebSegment,
    customTitle?: string,
    customSeriesKey?: string
  ): Promise<Book> => {
    const generation = sessionGeneration.current;
    setCleared(false);
    const title = (customTitle?.trim() || staged.parsedSeries.baseTitle || staged.rawTitle || '未命名').trim();
    const seriesKey = customSeriesKey?.trim() || computeSeriesKey(title);
    const bookId = `book-${crypto.randomUUID()}`;
    const merged = mergeSegmentSnapshots([staged.snapshot], title);

    await saveSegmentSnapshot(bookId, staged.snapshot);
    if (generation !== sessionGeneration.current && staged.snapshot.remoteBookId) {
      await deleteBookSegments(bookId);
      throw new Error('同步账号已变更，已停止下载');
    }
    const created: Book = {
      id: bookId,
      title,
      content: merged.markdownContent,
      format: 'md',
      source: 'drive',
      sourceId: bookId,
      addedAt: Date.now(),
      chapterCount: merged.chapters.length,
      progress: 0,
      status: 'saved',
      contentSha256: staged.snapshot.sha256,
      remoteBookId: staged.snapshot.remoteBookId,
      seriesKey,
      segments: [snapshotToMeta(staged.snapshot)],
      description: '已分段导入并保存在本机浏览器，支持自动归类与续章合并。',
    };
    setBooks(prev => [created, ...prev]);
    return created;
  }, []);

  const appendSegmentToBook = useCallback(async (
    targetBookId: string,
    staged: StagedWebSegment
  ): Promise<{ book: Book; stats: MergeStats; duplicate: boolean }> => {
    const target = booksRef.current.find(b => b.id === targetBookId);
    if (!target) throw new Error('目标书籍不存在');
    const generation = sessionGeneration.current;
    const existingSnaps = await ensureBookSnapshots(target);
    if (staged.snapshot.sha256 && (target.contentSha256 === staged.snapshot.sha256 || existingSnaps.some(s => s.sha256 === staged.snapshot.sha256))) {
      return { book: target, stats: { added: 0, updated: 0, skipped: 1, skippedBlank: 0 }, duplicate: true };
    }
    await saveSegmentSnapshot(targetBookId, staged.snapshot);
    if (generation !== sessionGeneration.current && staged.snapshot.remoteBookId) {
      await deleteSegmentSnapshot(targetBookId, staged.snapshot.segmentId);
      throw new Error('同步账号已变更，已停止下载');
    }
    const res = await rematerializeBook(target, [...existingSnaps, staged.snapshot]);
    return { ...res, duplicate: false };
  }, [ensureBookSnapshots, rematerializeBook]);

  const removeSegmentFromBook = useCallback(async (bookId: string, segmentId: string): Promise<Book | null> => {
    const target = booksRef.current.find(b => b.id === bookId);
    if (!target) return null;
    const snaps = await ensureBookSnapshots(target);
    if (snaps.length <= 1) return null;
    const remaining = snaps.filter(s => s.segmentId !== segmentId);
    if (remaining.length === snaps.length) return null;
    await deleteSegmentSnapshot(bookId, segmentId);
    void deletePdfImages(`seg_${segmentId}`).catch(() => {});
    const res = await rematerializeBook(target, remaining);
    return res.book;
  }, [ensureBookSnapshots, rematerializeBook]);

  const detachSegmentToNewBook = useCallback(async (bookId: string, segmentId: string): Promise<{ original: Book; detached: Book }> => {
    const target = booksRef.current.find(b => b.id === bookId);
    if (!target) throw new Error('原书籍不存在');
    const snaps = await ensureBookSnapshots(target);
    if (snaps.length <= 1) throw new Error('仅剩 1 个分段时无法拆出');
    const detachedSnap = snaps.find(s => s.segmentId === segmentId);
    if (!detachedSnap) throw new Error('目标分段不存在');
    const remaining = snaps.filter(s => s.segmentId !== segmentId);

    const parsed = parseSeriesFileName(detachedSnap.sourceName);
    const newTitle = parsed.baseTitle || detachedSnap.sourceName.replace(/\.(txt|md|markdown|pdf|docx|zip)$/i, '') || `${target.title} - 分段`;
    const newBookId = `book-${crypto.randomUUID()}`;
    await saveSegmentSnapshot(newBookId, detachedSnap);
    const detachedMerged = mergeSegmentSnapshots([detachedSnap], newTitle);
    const detached: Book = {
      id: newBookId,
      title: newTitle,
      content: detachedMerged.markdownContent,
      format: 'md',
      source: 'drive',
      sourceId: newBookId,
      addedAt: Date.now(),
      chapterCount: detachedMerged.chapters.length,
      progress: 0,
      status: 'saved',
      contentSha256: detachedSnap.sha256,
      seriesKey: computeSeriesKey(newTitle),
      segments: [snapshotToMeta(detachedSnap)],
    };

    await deleteSegmentSnapshot(bookId, segmentId);
    const originalRes = await rematerializeBook(target, remaining);
    setBooks(prev => [detached, ...prev.map(b => (b.id === bookId ? originalRes.book : b))]);
    return { original: originalRes.book, detached };
  }, [ensureBookSnapshots, rematerializeBook]);

  const mergeTwoBooks = useCallback(async (sourceBookId: string, targetBookId: string): Promise<Book> => {
    if (sourceBookId === targetBookId) throw new Error('不能合并同一本书');
    const src = booksRef.current.find(b => b.id === sourceBookId);
    const dst = booksRef.current.find(b => b.id === targetBookId);
    if (!src || !dst) throw new Error('书籍不存在');

    const srcSnaps = await ensureBookSnapshots(src);
    const dstSnaps = await ensureBookSnapshots(dst);
    const knownShas = new Set(dstSnaps.map(s => s.sha256).filter(Boolean));
    const addedSnaps: BookSegmentSnapshot[] = [];

    for (const snap of srcSnaps) {
      if (snap.sha256 && knownShas.has(snap.sha256)) continue;
      const newSegId = snap.segmentId === 'legacy' || dstSnaps.some(d => d.segmentId === snap.segmentId)
        ? crypto.randomUUID().replace(/-/g, '').slice(0, 12)
        : snap.segmentId;
      const copied = { ...snap, segmentId: newSegId };
      await saveSegmentSnapshot(dst.id, copied);
      addedSnaps.push(copied);
      if (snap.sha256) knownShas.add(snap.sha256);
    }

    const res = await rematerializeBook(dst, [...dstSnaps, ...addedSnaps]);
    setBooks(prev => prev.map(b => (b.id === dst.id ? res.book : b)));
    return res.book;
  }, [ensureBookSnapshots, rematerializeBook]);

  const renameBook = useCallback((bookId: string, newTitle: string) => {
    const clean = newTitle.trim();
    if (!clean) return;
    setBooks(prev => prev.map(b => (b.id === bookId ? { ...b, title: clean, seriesKey: computeSeriesKey(clean) } : b)));
  }, []);

  const loadBookSegmentList = useCallback(async (bookId: string): Promise<BookSegmentMeta[]> => {
    const target = booksRef.current.find(b => b.id === bookId);
    if (!target) return [];
    const snaps = await ensureBookSnapshots(target);
    return snaps.map(snapshotToMeta);
  }, [ensureBookSnapshots]);

  const reorganizeBook = useCallback(async (bookId: string): Promise<{ book: Book; beforeChapters: number; afterChapters: number; absorbedChapters: number }> => {
    const target = booksRef.current.find(b => b.id === bookId);
    if (!target) throw new Error('书籍不存在');
    const beforeChapters = target.chapterCount ?? splitChapters(target.content, target.format ?? 'md').length;
    const snaps = await ensureBookSnapshots(target);
    const updatedSnaps: BookSegmentSnapshot[] = [];
    for (const snap of snaps) {
      const reorganized = reorganizeSnapshotChapters(snap.chapters);
      const nextSnap = { ...snap, chapters: reorganized };
      await saveSegmentSnapshot(bookId, nextSnap);
      updatedSnaps.push(nextSnap);
    }
    const res = await rematerializeBook(target, updatedSnaps);
    const afterChapters = res.book.chapterCount ?? 0;
    return {
      book: res.book,
      beforeChapters,
      afterChapters,
      absorbedChapters: Math.max(0, beforeChapters - afterChapters),
    };
  }, [ensureBookSnapshots, rematerializeBook]);

  const runSyncWithSession = useCallback(async (active: SyncSession): Promise<boolean> => {
    const generation = sessionGeneration.current;
    setSyncing(true);
    setSyncError('');
    try {
      let current = active;
      const onUpdate = (updated: SyncSession) => {
        if (generation !== sessionGeneration.current) return;
        persistSession(updated, current);
        current = updated;
      };

      const state = await getSyncState(current, 0, onUpdate);
      if (generation !== sessionGeneration.current) return false;
      let pulled = 0;
      let pushed = 0;

      const localSetTs = settingsUpdatedAtRef.current;
      if (state.settings && state.settings.updatedAt > localSetTs) {
        const mapped = fromRemoteSettings(state.settings);
        setSettingsState(mapped);
        settingsUpdatedAtRef.current = state.settings.updatedAt;
        writeSettingsUpdatedAt(state.settings.updatedAt);
      } else if (localSetTs > (state.settings?.updatedAt ?? 0)) {
        await putRemoteSettings(current, toRemoteSettings(settingsRef.current, localSetTs), onUpdate);
        if (generation !== sessionGeneration.current) return false;
      }

      const remoteByKey = new Map(state.progress.map(item => [item.bookKey, item]));
      const currentBooks = booksRef.current;
      const updates = new Map<string, { progress: number; currentChapter: number; lastChapterId: string; lastScrollRatio: number; progressUpdatedAt: number }>();

      for (const book of currentBooks) {
        const syncKey = book.seriesKey || book.contentSha256;
        if (!syncKey) continue;
        const remote = (book.seriesKey ? remoteByKey.get(book.seriesKey) : undefined)
          ?? (book.contentSha256 ? remoteByKey.get(book.contentSha256) : undefined);
        const localTs = book.progressUpdatedAt ?? 0;
        if (remote && remote.updatedAt > localTs) {
          const resolved = resolveWebChapterFromRemote(book, remote);
          updates.set(book.id, {
            progress: resolved.percent,
            currentChapter: resolved.chapterNumber,
            lastChapterId: String(resolved.chapterNumber),
            lastScrollRatio: resolved.scrollRatio,
            progressUpdatedAt: remote.updatedAt,
          });
          try {
            localStorage.setItem(
              `yueye:reader:${book.id}`,
              JSON.stringify({ chapterId: `chapter-${resolved.chapterNumber}`, scrollRatio: resolved.scrollRatio })
            );
          } catch {
            // Ignore
          }
          pulled++;
        } else if (localTs > 0 && (!remote || localTs > remote.updatedAt)) {
          const chNum = Math.max(1, Number(book.currentChapter) || 1);
          const chapters = splitChapters(book.content, book.format ?? 'md');
          const chTitle = chapters[chNum - 1]?.title ?? '';
          await putRemoteProgress(
            current,
            {
              bookKey: syncKey,
              chapterIndex: Math.max(0, chNum - 1),
              chapterTitle: chTitle,
              scrollBlock: 0,
              scrollOffset: 0,
              percent: Math.min(100, Math.max(0, Number(book.progress) || 0)),
              anchor: chTitle.slice(0, 120),
              deviceName: 'Web Browser',
              updatedAt: localTs,
            },
            onUpdate
          );
          if (generation !== sessionGeneration.current) return false;
          pushed++;
        }
      }

      if (updates.size > 0) {
        setBooks(previous =>
          previous.map(book => {
            const patch = updates.get(book.id);
            return patch ? { ...book, ...patch } : book;
          })
        );
      }

      const stamped = { ...(syncSessionRef.current ?? current), lastSyncAt: Date.now() };
      persistSession(stamped);
      setSyncStatus(`同步完成（拉取 ${pulled} 条进度，上报 ${pushed} 条）`);
      return true;
    } catch (err) {
      if (generation === sessionGeneration.current) setSyncError(err instanceof Error ? err.message : '同步失败，请检查电脑服务是否运行');
      return false;
    } finally {
      if (generation === sessionGeneration.current) setSyncing(false);
    }
  }, [persistSession]);

  const connectSync = useCallback(async (serverUrl: string, username: string, password: string): Promise<boolean> => {
    const generation = ++sessionGeneration.current;
    setSyncing(true);
    setSyncError('');
    setSyncStatus('正在测试电脑服务连通性…');
    try {
      const health = await checkHealth(serverUrl);
      if (generation !== sessionGeneration.current) return false;
      setSyncStatus(`已连接 v${health.version}，正在登录…`);
      const loggedIn = await loginSync(serverUrl, username, password, 'Web Browser');
      if (generation !== sessionGeneration.current) return false;
      sessionGeneration.current++;
      persistSession(loggedIn);
      return await runSyncWithSession(loggedIn);
    } catch (err) {
      if (generation !== sessionGeneration.current) return false;
      setSyncError(err instanceof Error ? err.message : '连接或登录失败');
      setSyncStatus('');
      setSyncing(false);
      return false;
    }
  }, [persistSession, runSyncWithSession]);

  const logoutSync = useCallback(async () => {
    sessionGeneration.current++;
    setSyncing(false);
    const active = syncSessionRef.current;
    clearSyncSession();
    syncSessionRef.current = null;
    setSyncSession(null);
    setSyncError('');
    setSyncStatus('已退出电脑书库同步（本地书籍不受影响）');
    if (active) {
      await logoutSyncApi(active);
    }
  }, []);

  const syncNow = useCallback(async (): Promise<boolean> => {
    const active = syncSessionRef.current;
    if (!active) return false;
    return runSyncWithSession(active);
  }, [runSyncWithSession]);

  const fetchRemoteBooks = useCallback(async (q?: string, format?: string): Promise<RemoteBookListResponse> => {
    const active = syncSessionRef.current;
    if (!active) throw new Error('请先在设置页登录电脑书库');
    const generation = sessionGeneration.current;
    const result = await listRemoteBooks(active, { q, format, onSessionUpdated: persistSession });
    if (generation !== sessionGeneration.current) throw new Error('同步账号已变更，请刷新书库');
    return result;
  }, [persistSession]);

  const triggerRemoteRescan = useCallback(async (): Promise<RescanResponse> => {
    const active = syncSessionRef.current;
    if (!active) throw new Error('请先在设置页登录电脑书库');
    const generation = sessionGeneration.current;
    const result = await rescanRemoteBooks(active, persistSession);
    if (generation !== sessionGeneration.current) throw new Error('同步账号已变更，请刷新书库');
    return result;
  }, [persistSession]);

  const importRemoteBook = useCallback(async (remoteBook: RemoteBook): Promise<Book> => {
    const active = syncSessionRef.current;
    if (!active) throw new Error('请先在设置页登录电脑书库');
    if (remoteBook.format.toUpperCase() === 'ZIP' || remoteBook.entryKind === 'FOLDER_ZIP') {
      throw new Error('Web 端暂不支持直接解压 ZIP 图文包，请在 Android 端直接下载阅读');
    }

    const generation = sessionGeneration.current;
    const { buffer, sha256 } = await downloadRemoteBook(active, remoteBook.id, persistSession);
    const effectiveSha = await verifyDownload(buffer, remoteBook.sha256, sha256);
    const staged = await stageFromBuffer(buffer, remoteBook.fileName, remoteBook.format, effectiveSha, remoteBook.id);
    if (generation !== sessionGeneration.current) throw new Error('同步账号已变更，已停止下载');
    const targetSeriesKey = remoteBook.seriesKey || staged.parsedSeries.seriesKey;
    const existing = targetSeriesKey
      ? booksRef.current.find(b => b.seriesKey === targetSeriesKey)
      : booksRef.current.find(b => b.contentSha256 === effectiveSha);

    let resultBook: Book;
    if (existing) {
      resultBook = (await appendSegmentToBook(existing.id, staged)).book;
    } else {
      resultBook = await createBookFromStaged(staged, remoteBook.seriesTitle || remoteBook.title, targetSeriesKey);
    }

    if (generation !== sessionGeneration.current) throw new Error('同步账号已变更，已停止下载');
    if (remoteBook.progress && remoteBook.progress.updatedAt > (resultBook.progressUpdatedAt ?? 0)) {
      const resolved = resolveWebChapterFromRemote(resultBook, remoteBook.progress);
      resultBook = {
        ...resultBook,
        progress: resolved.percent,
        currentChapter: resolved.chapterNumber,
        lastChapterId: String(resolved.chapterNumber),
        lastScrollRatio: resolved.scrollRatio,
        progressUpdatedAt: remoteBook.progress.updatedAt,
      };
      setBooks(prev => prev.map(b => (b.id === resultBook.id ? resultBook : b)));
    }
    return resultBook;
  }, [appendSegmentToBook, createBookFromStaged, persistSession, stageFromBuffer]);

  const importRemoteSeries = useCallback(async (
    series: RemoteSeries
  ): Promise<{ book: Book; downloadedCount: number; stats: MergeStats }> => {
    const active = syncSessionRef.current;
    if (!active) throw new Error('请先在设置页登录电脑书库');

    let currentBook = booksRef.current.find(b => b.seriesKey === series.seriesKey);
    const generation = sessionGeneration.current;
    const knownShas = new Set<string>();
    if (currentBook) {
      if (currentBook.contentSha256) knownShas.add(currentBook.contentSha256);
      currentBook.segments?.forEach(s => { if (s.sha256) knownShas.add(s.sha256); });
    }

    const ordered = [...series.segments].sort((a, b) => (a.segmentOrder ?? 0) - (b.segmentOrder ?? 0));
    const toDownload = ordered.filter(seg => seg.format.toUpperCase() !== 'ZIP' && (!seg.sha256 || !knownShas.has(seg.sha256)));
    if (toDownload.length === 0 && currentBook) {
      return { book: currentBook, downloadedCount: 0, stats: { added: 0, updated: 0, skipped: 0, skippedBlank: 0 } };
    }

    let downloadedCount = 0;
    const totalStats: MergeStats = { added: 0, updated: 0, skipped: 0, skippedBlank: 0 };

    for (const seg of toDownload) {
      const session = syncSessionRef.current;
      if (!session || generation !== sessionGeneration.current) throw new Error('同步账号已变更，已停止下载');
      const { buffer, sha256 } = await downloadRemoteBook(session, seg.id, persistSession);
      if (generation !== sessionGeneration.current) throw new Error('同步账号已变更，已停止下载');
      const effectiveSha = await verifyDownload(buffer, seg.sha256, sha256);
      const staged = await stageFromBuffer(buffer, seg.fileName, seg.format, effectiveSha, seg.id);
      if (generation !== sessionGeneration.current) throw new Error('同步账号已变更，已停止下载');
      if (!currentBook) {
        currentBook = await createBookFromStaged(staged, series.title, series.seriesKey);
        totalStats.added += staged.snapshot.chapters.length;
      } else {
        const res = await appendSegmentToBook(currentBook.id, staged);
        currentBook = res.book;
        totalStats.added += res.stats.added;
        totalStats.updated += res.stats.updated;
        totalStats.skipped += res.stats.skipped;
        totalStats.skippedBlank += res.stats.skippedBlank;
      }
      downloadedCount += 1;
    }

    if (!currentBook) throw new Error('未找到可拉取的分段');

    if (generation !== sessionGeneration.current) throw new Error('同步账号已变更，已停止下载');
    if (series.progress && series.progress.updatedAt > (currentBook.progressUpdatedAt ?? 0)) {
      const resolved = resolveWebChapterFromRemote(currentBook, series.progress);
      currentBook = {
        ...currentBook,
        progress: resolved.percent,
        currentChapter: resolved.chapterNumber,
        lastChapterId: String(resolved.chapterNumber),
        lastScrollRatio: resolved.scrollRatio,
        progressUpdatedAt: series.progress.updatedAt,
      };
      setBooks(prev => prev.map(b => (b.id === currentBook!.id ? currentBook! : b)));
    }

    return { book: currentBook, downloadedCount, stats: totalStats };
  }, [appendSegmentToBook, createBookFromStaged, persistSession, stageFromBuffer]);

  const value = useMemo<LibraryStore>(() => ({
    books, settings, offline, cleared, loading, storageError, setSettings, mergeBooks, addSamples,
    updateProgress, deleteBook, clearData, setOffline: setOfflinePreference,
    syncSession, syncing, syncStatus, syncError, connectSync, logoutSync, syncNow,
    fetchRemoteBooks, triggerRemoteRescan, importRemoteBook, importRemoteSeries,
    stageLocalFile, createBookFromStaged, appendSegmentToBook, removeSegmentFromBook,
    detachSegmentToNewBook, mergeTwoBooks, renameBook, loadBookSegmentList, reorganizeBook,
  }), [
    books, settings, offline, cleared, loading, storageError, setSettings, mergeBooks, addSamples,
    updateProgress, deleteBook, clearData, setOfflinePreference,
    syncSession, syncing, syncStatus, syncError, connectSync, logoutSync, syncNow,
    fetchRemoteBooks, triggerRemoteRescan, importRemoteBook, importRemoteSeries,
    stageLocalFile, createBookFromStaged, appendSegmentToBook, removeSegmentFromBook,
    detachSegmentToNewBook, mergeTwoBooks, renameBook, loadBookSegmentList, reorganizeBook,
  ]);

  return <StoreContext.Provider value={value}>{children}</StoreContext.Provider>;
}

export function useLibrary() {
  const store = useContext(StoreContext);
  if (!store) throw new Error('useLibrary must be used inside LibraryProvider');
  return store;
}
