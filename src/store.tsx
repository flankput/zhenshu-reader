import { createContext, useCallback, useContext, useEffect, useMemo, useState, type ReactNode } from 'react';
import { deletePdfImages } from './lib/imageStore';
import { DEFAULT_READING_SETTINGS, type Book, type ReadingSettings } from './types';

const BOOKS_KEY = 'yueye:books';
const SETTINGS_KEY = 'yueye:settings';
const LEGACY_MODE_KEY = 'yueye:reader-mode';
const SCHEMA_VERSION = 1;

type StoredBooks = { version: number; books: Book[] };
type StoredSettings = { version: number; settings: ReadingSettings };

function readStoredBooks(): Book[] {
  const raw = localStorage.getItem(BOOKS_KEY);
  if (!raw) return [];
  const parsed = JSON.parse(raw) as StoredBooks;
  if (parsed.version !== SCHEMA_VERSION || !Array.isArray(parsed.books)) throw new Error('书库数据格式不兼容');
  return parsed.books.filter((book): book is Book => Boolean(book && typeof book.id === 'string' && typeof book.title === 'string' && typeof book.content === 'string'));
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
  const themes = ['day', 'sepia', 'night'];
  const sizes = [16, 17, 18, 19, 20, 21, 22, 23, 24];
  const spacing = [1.55, 1.9, 2.2];
  const modes = ['paginated', 'scroll'];
  return {
    theme: themes.includes(value.theme) ? value.theme : DEFAULT_READING_SETTINGS.theme,
    fontSize: sizes.includes(value.fontSize) ? value.fontSize : DEFAULT_READING_SETTINGS.fontSize,
    lineHeight: spacing.includes(value.lineHeight) ? value.lineHeight : DEFAULT_READING_SETTINGS.lineHeight,
    keepAwake: Boolean(value.keepAwake),
    readerMode: modes.includes(value.readerMode) ? value.readerMode : readLegacyReaderMode(),
  } as ReadingSettings;
}

function loadInitial() {
  try {
    return { books: readStoredBooks(), settings: readStoredSettings(), storageError: '' };
  } catch {
    return { books: [], settings: DEFAULT_READING_SETTINGS, storageError: '本地数据无法读取，已打开临时书库。请先导出需要的内容，再尝试清理浏览器数据。' };
  }
}

export type ImportedBook = Omit<Book, 'id' | 'addedAt' | 'progress'> & { id?: string; addedAt?: number };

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
};

const StoreContext = createContext<LibraryStore | null>(null);

export function LibraryProvider({ children }: { children: ReactNode }) {
  const [initial] = useState(loadInitial);
  const [books, setBooks] = useState<Book[]>(initial.books);
  const [settings, setSettingsState] = useState<ReadingSettings>(initial.settings);
  const [offline, setOffline] = useState(false);
  const [cleared, setCleared] = useState(false);
  const [loading, setLoading] = useState(true);
  const [storageError, setStorageError] = useState(initial.storageError);

  useEffect(() => {
    const timer = window.setTimeout(() => setLoading(false), 180);
    return () => window.clearTimeout(timer);
  }, []);

  useEffect(() => {
    // Keep unreadable data intact until the user changes or clears it.
    if (initial.storageError && books === initial.books) return;
    try {
      const value: StoredBooks = { version: SCHEMA_VERSION, books };
      localStorage.setItem(BOOKS_KEY, JSON.stringify(value));
      setStorageError('');
    } catch {
      setStorageError('浏览器存储空间不足或不可用。当前修改只保留在本页，刷新可能丢失；请删除部分书后重试。');
    }
  }, [books]);

  useEffect(() => {
    try {
      const value: StoredSettings = { version: SCHEMA_VERSION, settings };
      localStorage.setItem(SETTINGS_KEY, JSON.stringify(value));
      localStorage.setItem(LEGACY_MODE_KEY, settings.readerMode);
      if (!initial.storageError) setStorageError('');
    } catch {
      setStorageError('阅读设置无法保存到浏览器，本次修改只在当前页面有效。');
    }
  }, [settings]);

  useEffect(() => {
    document.documentElement.style.colorScheme = settings.theme === 'night' ? 'dark' : 'light';
  }, [settings.theme]);

  const setSettings = useCallback((next: ReadingSettings) => setSettingsState(next), []);
  const setOfflinePreference = useCallback((value: boolean) => setOffline(value), []);

  const mergeBooks = useCallback((incoming: ImportedBook[]) => {
    setCleared(false);
    setBooks(previous => {
      const next = [...previous];
      for (const item of incoming) {
        const id = item.id ?? `book-${crypto.randomUUID()}`;
        const sourceId = item.sourceId ?? id;
        const index = next.findIndex(book => book.id === id || (Boolean(book.sourceId) && book.sourceId === sourceId));
        const old = index >= 0 ? next[index] : undefined;
        const book: Book = {
          ...item,
          id: old?.id ?? id,
          sourceId,
          addedAt: old?.addedAt ?? item.addedAt ?? Date.now(),
          progress: old?.progress ?? 0,
          currentChapter: old?.currentChapter,
          lastChapterId: old?.lastChapterId,
          lastScrollRatio: old?.lastScrollRatio,
        };
        if (index >= 0) next[index] = book;
        else next.push(book);
      }
      return next;
    });
  }, []);

  const addSamples = useCallback(() => {
    setCleared(false);
    import('./data/sampleBooks').then(({ SAMPLE_BOOKS }) => mergeBooks(SAMPLE_BOOKS)).catch(() => {
      setStorageError('样例书籍加载失败，请刷新页面重试。');
    });
  }, [mergeBooks]);

  const updateProgress = useCallback((bookId: string, progress: number, currentChapter: number | string) => {
    setBooks(previous => previous.map(book => book.id === bookId ? { ...book, progress, currentChapter } : book));
  }, []);

  const deleteBook = useCallback((bookId: string) => {
    setBooks(previous => previous.filter(book => book.id !== bookId));
    localStorage.removeItem(`yueye:reader:${bookId}`);
    void deletePdfImages(bookId).catch(() => setStorageError('PDF 图片清理失败，请清理浏览器存储后重试。'));
  }, []);

  const clearData = useCallback(() => {
    books.forEach(book => { void deletePdfImages(book.id).catch(() => {}); });
    try {
      localStorage.removeItem(BOOKS_KEY);
      localStorage.removeItem(SETTINGS_KEY);
      localStorage.removeItem(LEGACY_MODE_KEY);
      Object.keys(localStorage).filter(key => key.startsWith('yueye:reader:')).forEach(key => localStorage.removeItem(key));
    } catch {
      // The in-memory reset still gives the user a way out of corrupted local data.
    }
    setBooks([]);
    setSettingsState(DEFAULT_READING_SETTINGS);
    setCleared(true);
    setStorageError('');
  }, []);

  const value = useMemo<LibraryStore>(() => ({
    books, settings, offline, cleared, loading, storageError, setSettings, mergeBooks, addSamples,
    updateProgress, deleteBook, clearData, setOffline: setOfflinePreference,
  }), [books, settings, offline, cleared, loading, storageError, setSettings, mergeBooks, addSamples, updateProgress, deleteBook, clearData, setOfflinePreference]);

  return <StoreContext.Provider value={value}>{children}</StoreContext.Provider>;
}

export function useLibrary() {
  const store = useContext(StoreContext);
  if (!store) throw new Error('useLibrary must be used inside LibraryProvider');
  return store;
}
