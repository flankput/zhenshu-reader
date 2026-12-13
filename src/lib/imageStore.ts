export type StoredPdfImage = { key: string; name: string; blob: Blob };

const DB_NAME = 'yueye-reader';
const STORE = 'pdf-images';
const objectUrls = new Map<string, string>();

function openDatabase(): Promise<IDBDatabase> {
  return new Promise((resolve, reject) => {
    const request = indexedDB.open(DB_NAME, 1);
    request.onupgradeneeded = () => request.result.createObjectStore(STORE, { keyPath: 'key' });
    request.onsuccess = () => resolve(request.result);
    request.onerror = () => reject(request.error ?? new Error('无法打开本地图片数据库'));
  });
}

export async function savePdfImages(bookId: string, assets: StoredPdfImage[]) {
  if (!assets.length) return;
  const db = await openDatabase();
  try {
    await new Promise<void>((resolve, reject) => {
      const transaction = db.transaction(STORE, 'readwrite');
      const store = transaction.objectStore(STORE);
      for (const asset of assets) store.put({ ...asset, key: `${bookId}:${asset.key}` });
      transaction.oncomplete = () => resolve();
      transaction.onerror = () => reject(transaction.error ?? new Error('PDF 图片保存失败'));
    });
  } finally { db.close(); }
}

export async function resolvePdfImage(reference: string, signal?: AbortSignal): Promise<string | undefined> {
  if (objectUrls.has(reference)) return objectUrls.get(reference);
  const match = /^pdf-image:\/\/([^/]+)\/(\d+)\/(.+)$/.exec(reference);
  if (!match) return undefined;
  const key = `${decodeURIComponent(match[1])}:${match[2]}:${decodeURIComponent(match[3])}`;
  const db = await openDatabase();
  try {
    const blob = await new Promise<Blob | undefined>((resolve, reject) => {
      const request = db.transaction(STORE, 'readonly').objectStore(STORE).get(key);
      request.onsuccess = () => resolve(request.result?.blob);
      request.onerror = () => reject(request.error ?? new Error('PDF 图片读取失败'));
    });
    if (!blob || signal?.aborted) return undefined;
    const url = URL.createObjectURL(blob);
    objectUrls.set(reference, url);
    return url;
  } finally { db.close(); }
}

export async function deletePdfImages(bookId: string) {
  const prefixes = [`${bookId}:`, `${bookId}__seg_`];
  if (typeof indexedDB !== 'undefined') {
    const db = await openDatabase();
    try {
      await new Promise<void>((resolve, reject) => {
        const transaction = db.transaction(STORE, 'readwrite');
        const request = transaction.objectStore(STORE).openCursor();
        request.onsuccess = () => {
          const cursor = request.result;
          if (!cursor) return;
          const k = String(cursor.key);
          if (prefixes.some(p => k.startsWith(p))) cursor.delete();
          cursor.continue();
        };
        transaction.oncomplete = () => resolve();
        transaction.onerror = () => reject(transaction.error ?? new Error('PDF 图片删除失败'));
      });
    } finally { db.close(); }
  }
  const encBook = encodeURIComponent(bookId);
  for (const [reference, url] of objectUrls) {
    if (reference.startsWith(`pdf-image://${encBook}/`) || reference.startsWith(`pdf-image://${encBook}__seg_`)) {
      URL.revokeObjectURL(url); objectUrls.delete(reference);
    }
  }
}
