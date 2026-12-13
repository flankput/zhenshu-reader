import type { BookSegmentSnapshot } from '../types';

const DB_NAME = 'yueye-segments';
const STORE_NAME = 'snapshots';
const memoryFallback = new Map<string, BookSegmentSnapshot>();

function hasIndexedDb(): boolean {
  return typeof indexedDB !== 'undefined';
}

function openSegmentDb(): Promise<IDBDatabase> {
  return new Promise((resolve, reject) => {
    const req = indexedDB.open(DB_NAME, 1);
    req.onupgradeneeded = () => {
      const db = req.result;
      if (!db.objectStoreNames.contains(STORE_NAME)) {
        db.createObjectStore(STORE_NAME, { keyPath: 'storageKey' });
      }
    };
    req.onsuccess = () => resolve(req.result);
    req.onerror = () => reject(req.error ?? new Error('无法打开分段快照数据库'));
  });
}

function keyFor(bookId: string, segmentId: string): string {
  return `${bookId}:${segmentId}`;
}

function bookKeyRange(bookId: string): IDBKeyRange {
  // ';' is the next code point after the ':' separator in the primary key.
  return IDBKeyRange.bound(`${bookId}:`, `${bookId};`, false, true);
}

export async function saveSegmentSnapshot(bookId: string, snapshot: BookSegmentSnapshot): Promise<void> {
  const storageKey = keyFor(bookId, snapshot.segmentId);
  if (!hasIndexedDb()) {
    memoryFallback.set(storageKey, snapshot);
    return;
  }
  const db = await openSegmentDb();
  try {
    await new Promise<void>((resolve, reject) => {
      const tx = db.transaction(STORE_NAME, 'readwrite');
      tx.objectStore(STORE_NAME).put({ storageKey, bookId, snapshot });
      tx.oncomplete = () => resolve();
      tx.onerror = () => reject(tx.error ?? new Error('保存分段快照失败'));
    });
  } finally {
    db.close();
  }
}

export async function loadBookSegments(bookId: string): Promise<BookSegmentSnapshot[]> {
  if (!hasIndexedDb()) {
    const out: BookSegmentSnapshot[] = [];
    for (const [k, v] of memoryFallback.entries()) {
      if (k === keyFor(bookId, v.segmentId)) out.push(v);
    }
    return out.sort((a, b) => a.importedAt - b.importedAt);
  }
  const db = await openSegmentDb();
  try {
    const rows = await new Promise<BookSegmentSnapshot[]>((resolve, reject) => {
      const tx = db.transaction(STORE_NAME, 'readonly');
      const req = tx.objectStore(STORE_NAME).openCursor(bookKeyRange(bookId));
      const list: BookSegmentSnapshot[] = [];
      req.onsuccess = () => {
        const cursor = req.result;
        if (!cursor) {
          resolve(list);
          return;
        }
        const val = cursor.value as { bookId?: string; snapshot?: BookSegmentSnapshot };
        if (val?.bookId === bookId && val.snapshot) {
          list.push(val.snapshot);
        }
        cursor.continue();
      };
      req.onerror = () => reject(req.error ?? new Error('读取分段快照失败'));
    });
    return rows.sort((a, b) => a.importedAt - b.importedAt);
  } finally {
    db.close();
  }
}

export async function deleteSegmentSnapshot(bookId: string, segmentId: string): Promise<void> {
  const storageKey = keyFor(bookId, segmentId);
  memoryFallback.delete(storageKey);
  if (!hasIndexedDb()) return;
  const db = await openSegmentDb();
  try {
    await new Promise<void>((resolve, reject) => {
      const tx = db.transaction(STORE_NAME, 'readwrite');
      tx.objectStore(STORE_NAME).delete(storageKey);
      tx.oncomplete = () => resolve();
      tx.onerror = () => reject(tx.error ?? new Error('删除分段快照失败'));
    });
  } finally {
    db.close();
  }
}

export async function deleteBookSegments(bookId: string): Promise<void> {
  for (const [key, snapshot] of memoryFallback) {
    if (key === keyFor(bookId, snapshot.segmentId)) memoryFallback.delete(key);
  }
  if (!hasIndexedDb()) return;
  const db = await openSegmentDb();
  try {
    await new Promise<void>((resolve, reject) => {
      const tx = db.transaction(STORE_NAME, 'readwrite');
      const req = tx.objectStore(STORE_NAME).openCursor(bookKeyRange(bookId));
      req.onsuccess = () => {
        const cursor = req.result;
        if (!cursor) return;
        if (cursor.value.bookId === bookId) cursor.delete();
        cursor.continue();
      };
      tx.oncomplete = () => resolve();
      tx.onerror = () => reject(tx.error ?? new Error('清理书籍分段失败'));
    });
  } finally {
    db.close();
  }
}
