import { act, renderHook, waitFor } from '@testing-library/react';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import type { ReactNode } from 'react';
import { LibraryProvider, useLibrary, verifyDownload } from './store';
import type { Book } from './types';
import { deleteSegmentSnapshot } from './lib/segmentStore';

const wrapper = ({ children }: { children: ReactNode }) => <LibraryProvider>{children}</LibraryProvider>;
const book = (id: string, progress = 0): Book => ({ id, title: `书${id}`, content: '第一章\n正文', source: 'drive', sourceId: `drive-${id}`, addedAt: 1, progress });

beforeEach(() => localStorage.clear());

describe('LibraryProvider', () => {
  it('checks received bytes against both SHA-256 sources', async () => {
    const bytes = new Uint8Array([97, 98, 99]).buffer;
    const actual = 'ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad';
    expect(await verifyDownload(bytes, '', '')).toBe(actual);
    expect(await verifyDownload(bytes, actual.toUpperCase(), actual)).toBe(actual);
    await expect(verifyDownload(bytes, 'wrong', actual)).rejects.toThrow('下载校验失败');
    await expect(verifyDownload(bytes, actual, 'wrong')).rejects.toThrow('下载校验失败');
  });

  it('ignores a sync response that arrives after logout', async () => {
    localStorage.setItem('yueye:sync-session', JSON.stringify({
      serverUrl: 'http://localhost', userId: 'one', accessToken: 'access', refreshToken: 'refresh',
    }));
    let finish!: (response: Response) => void;
    const pending = new Promise<Response>(resolve => { finish = resolve; });
    const fetchSpy = vi.spyOn(globalThis, 'fetch').mockReturnValueOnce(pending).mockResolvedValue(new Response());
    try {
      const { result } = renderHook(() => useLibrary(), { wrapper });
      let sync!: Promise<boolean>;
      act(() => { sync = result.current.syncNow(); });
      await act(async () => { await result.current.logoutSync(); });
      await act(async () => {
        finish(Response.json({ progress: [], settings: { updatedAt: 999, theme: 'dark' } }));
        await sync;
      });
      expect(result.current.syncSession).toBeNull();
      expect(localStorage.getItem('yueye:sync-session')).toBeNull();
      expect(result.current.settings.theme).toBe('day');
    } finally {
      fetchSpy.mockRestore();
    }
  });

  it('can append immediately after creating a book in the same import', async () => {
    const { result } = renderHook(() => useLibrary(), { wrapper });
    const stage = async (n: number) => {
      const file = new File([], `卷${n}.txt`);
      Object.defineProperty(file, 'arrayBuffer', { value: async () => new TextEncoder().encode(`第${n}章\n正文${n}`).buffer });
      return result.current.stageLocalFile(file);
    };
    const first = await stage(1);
    const second = await stage(2);
    await act(async () => {
      const created = await result.current.createBookFromStaged(first);
      await result.current.appendSegmentToBook(created.id, second);
    });
    const joined = result.current.books[0];
    expect(joined.chapterCount).toBe(2);
    await deleteSegmentSnapshot(joined.id, first.segmentId);
    await expect(result.current.reorganizeBook(joined.id)).rejects.toThrow('分段快照');
    expect(result.current.books[0].content).toBe(joined.content);
  });

  it('hashes the original bytes even without Web Crypto and accepts literal replacement characters', async () => {
    const { result } = renderHook(() => useLibrary(), { wrapper });
    const file = new File([], '正文.txt');
    const bytes = new TextEncoder().encode('甲�乙');
    Object.defineProperty(file, 'arrayBuffer', { value: async () => bytes.buffer });
    const originalCrypto = globalThis.crypto;
    vi.stubGlobal('crypto', { randomUUID: () => originalCrypto.randomUUID() });
    try {
      const valid = await result.current.stageLocalFile(file);
      expect(valid.snapshot.chapters[0].content).toContain('甲�乙');
      const stageByte = async (byte: number) => {
        const other = new File([], '正文.txt');
        Object.defineProperty(other, 'arrayBuffer', { value: async () => Uint8Array.of(65, byte).buffer });
        return (await result.current.stageLocalFile(other)).snapshot.sha256;
      };
      expect(await stageByte(0x80)).not.toBe(await stageByte(0x81));
    } finally {
      vi.unstubAllGlobals();
    }
  });

  it('preserves the library and damaged settings independently', async () => {
    localStorage.setItem('yueye:books', JSON.stringify({ version: 1, books: [book('kept')] }));
    localStorage.setItem('yueye:settings', '{broken');
    const { result } = renderHook(() => useLibrary(), { wrapper });
    await waitFor(() => expect(result.current.loading).toBe(false));
    expect(result.current.books.map(b => b.id)).toEqual(['kept']);
    act(() => result.current.mergeBooks([book('new')]));
    expect(result.current.storageError).toContain('设置');
    expect(localStorage.getItem('yueye:settings')).toBe('{broken');
    expect(JSON.parse(localStorage.getItem('yueye:books')!).books).toHaveLength(2);
  });

  it('retains saved preferences when only the library is unreadable', async () => {
    localStorage.setItem('yueye:settings', JSON.stringify({ version: 1, settings: { theme: 'night' } }));
    localStorage.setItem('yueye:books', '{broken');
    const { result } = renderHook(() => useLibrary(), { wrapper });
    await waitFor(() => expect(result.current.loading).toBe(false));
    expect(result.current.settings.theme).toBe('night');
    act(() => result.current.setSettings({ ...result.current.settings, fontSize: 20 }));
    expect(localStorage.getItem('yueye:books')).toBe('{broken');
    expect(result.current.storageError).toContain('本地数据无法读取');
  });

  it('retains the series key and allows a removed first segment to be imported again', async () => {
    const { result } = renderHook(() => useLibrary(), { wrapper });
    const stage = (n: number) => {
      const file = new File([], `第${n}章.txt`);
      Object.defineProperty(file, 'arrayBuffer', { value: async () => new TextEncoder().encode(`第${n}章\n正文${n}`).buffer });
      return result.current.stageLocalFile(file);
    };
    const first = await stage(1);
    const second = await stage(2);
    let id = '';
    await act(async () => { id = (await result.current.createBookFromStaged(first, '显示名', 'remote-series')).id; });
    await act(async () => { await result.current.appendSegmentToBook(id, second); });
    expect(result.current.books[0].seriesKey).toBe('remote-series');
    await act(async () => { await result.current.removeSegmentFromBook(id, first.segmentId); });
    await act(async () => { expect((await result.current.appendSegmentToBook(id, first)).duplicate).toBe(false); });
    expect(result.current.books[0].segments).toHaveLength(2);
  });

  it('persists books, settings and reader progress across reloads', async () => {
    const first = renderHook(() => useLibrary(), { wrapper });
    await waitFor(() => expect(first.result.current.loading).toBe(false));
    act(() => {
      first.result.current.mergeBooks([book('a')]);
      first.result.current.setSettings({
        theme: 'night',
        fontSize: 22,
        lineHeight: 2.2,
        keepAwake: true,
        readerMode: 'scroll',
        firstLineIndent: true,
        paragraphSpacing: 12,
        horizontalMargin: 22,
        fontFamily: 'sans',
      });
      first.result.current.updateProgress('a', 42, 3);
    });
    first.unmount();

    const second = renderHook(() => useLibrary(), { wrapper });
    await waitFor(() => expect(second.result.current.loading).toBe(false));
    expect(second.result.current.books[0]).toMatchObject({ id: 'a', progress: 42, currentChapter: 3 });
    expect(second.result.current.settings).toEqual({
      theme: 'night',
      fontSize: 22,
      lineHeight: 2.2,
      keepAwake: true,
      readerMode: 'scroll',
      firstLineIndent: true,
      paragraphSpacing: 12,
      horizontalMargin: 22,
      fontFamily: 'sans',
    });
  });

  it('updates a duplicate source without losing its reading position', async () => {
    const { result } = renderHook(() => useLibrary(), { wrapper });
    await waitFor(() => expect(result.current.loading).toBe(false));
    act(() => {
      result.current.mergeBooks([book('a')]);
      result.current.updateProgress('a', 61, 4);
      result.current.mergeBooks([{ ...book('a'), title: '修订版', content: '第一章\n新正文' }]);
    });
    expect(result.current.books).toHaveLength(1);
    expect(result.current.books[0]).toMatchObject({ title: '修订版', content: '第一章\n新正文', progress: 61, currentChapter: 4 });
  });

  it('deletes the saved reader position and can reset all sample data', async () => {
    localStorage.setItem('yueye:reader:a', JSON.stringify({ chapterId: 'chapter-1', scrollRatio: 0.5 }));
    const { result } = renderHook(() => useLibrary(), { wrapper });
    await waitFor(() => expect(result.current.loading).toBe(false));
    act(() => result.current.mergeBooks([book('a')]));
    act(() => result.current.deleteBook('a'));
    expect(result.current.books).toEqual([]);
    expect(localStorage.getItem('yueye:reader:a')).toBeNull();
    act(() => result.current.clearData());
    expect(result.current.cleared).toBe(true);
    expect(result.current.settings).toEqual({
      theme: 'day',
      fontSize: 18,
      lineHeight: 1.9,
      keepAwake: false,
      readerMode: 'paginated',
      firstLineIndent: true,
      paragraphSpacing: 12,
      horizontalMargin: 22,
      fontFamily: 'sans',
    });
  });

  it('migrates legacy yueye:reader-mode into ReadingSettings on startup', async () => {
    localStorage.setItem('yueye:reader-mode', 'scroll');
    const { result } = renderHook(() => useLibrary(), { wrapper });
    await waitFor(() => expect(result.current.loading).toBe(false));
    expect(result.current.settings.readerMode).toBe('scroll');
  });

  it('falls back safely when stored JSON is corrupt', async () => {
    localStorage.setItem('yueye:books', '{broken');
    const { result } = renderHook(() => useLibrary(), { wrapper });
    await waitFor(() => expect(result.current.loading).toBe(false));
    expect(result.current.books).toEqual([]);
    expect(result.current.storageError).toContain('本地数据无法读取');
  });

  it('supports segmented import, out-of-order merge with blank protection, detach, remove, mergeBooks and rename', async () => {
    const { result } = renderHook(() => useLibrary(), { wrapper });
    await waitFor(() => expect(result.current.loading).toBe(false));

    const makeFile = (name: string, text: string) => {
      const f = new File([text], name, { type: 'text/plain' });
      Object.defineProperty(f, 'arrayBuffer', {
        value: async () => new TextEncoder().encode(text).buffer,
      });
      return f;
    };

    let bookId = '';
    await act(async () => {
      const s1 = await result.current.stageLocalFile(makeFile('星海纪元 第1-2章.txt', '第1章 启程\n\n第一章正文。\n\n第2章 暗流\n\n第二章原始完整正文。'));
      const created = await result.current.createBookFromStaged(s1);
      bookId = created.id;
    });
    expect(result.current.books).toHaveLength(1);
    expect(result.current.books[0].chapterCount).toBe(2);

    let seg3Id = '';
    await act(async () => {
      const s3 = await result.current.stageLocalFile(makeFile('星海纪元 第5-6章.md', '# 第5章 跃迁\n\n第五章正文。'));
      seg3Id = s3.segmentId;
      await result.current.appendSegmentToBook(bookId, s3);
    });
    expect(result.current.books[0].chapterCount).toBe(3);

    await act(async () => {
      const s2 = await result.current.stageLocalFile(makeFile('星海纪元 第3-4章.txt', '第2章 暗流\n\n---\n\n第3章 初遇\n\n第三章正文。'));
      await result.current.appendSegmentToBook(bookId, s2);
    });
    expect(result.current.books[0].chapterCount).toBe(4);
    expect(result.current.books[0].content).toContain('第二章原始完整正文');

    // Detach segment to new book
    let detachedId = '';
    await act(async () => {
      const { detached } = await result.current.detachSegmentToNewBook(bookId, seg3Id);
      detachedId = detached.id;
    });
    expect(result.current.books).toHaveLength(2);

    // Merge back and rename
    localStorage.setItem(`yueye:reader:${detachedId}`, 'original position');
    await act(async () => {
      await result.current.mergeTwoBooks(detachedId, bookId);
      result.current.renameBook(bookId, '星海新篇');
    });
    expect(result.current.books).toHaveLength(2);
    expect(localStorage.getItem(`yueye:reader:${detachedId}`)).toBe('original position');
    expect(await result.current.loadBookSegmentList(detachedId)).toHaveLength(1);
    expect(result.current.books.find(b => b.id === bookId)).toMatchObject({ title: '星海新篇', chapterCount: 4 });
  });

  it('migrates legacy 1.0.1 localStorage settings cleanly and persists 1.1.0 appearance fields', async () => {
    localStorage.setItem(
      'yueye:settings',
      JSON.stringify({
        version: 1,
        settings: {
          theme: 'sepia',
          fontSize: 20,
          lineHeight: 1.9,
          keepAwake: false,
          readerMode: 'paginated',
          firstLineIndent: true,
          paragraphSpacing: 12,
          horizontalMargin: 22,
          fontFamily: 'serif',
        },
      }),
    );
    const first = renderHook(() => useLibrary(), { wrapper });
    await waitFor(() => expect(first.result.current.loading).toBe(false));
    expect(first.result.current.settings.theme).toBe('sepia');

    act(() => {
      first.result.current.setSettings({
        ...first.result.current.settings,
        theme: 'custom',
        customBgColor: '#142236',
        accentColor: '#B3643E',
        bgTexture: 'paper',
        bgApplyGlobal: false,
        iconStyle: 'rounded',
        buttonStyle: 'pill',
        iconTintMode: 'accent',
      });
    });
    first.unmount();

    const second = renderHook(() => useLibrary(), { wrapper });
    await waitFor(() => expect(second.result.current.loading).toBe(false));
    expect(second.result.current.settings).toMatchObject({
      theme: 'custom',
      customBgColor: '#142236',
      accentColor: '#B3643E',
      bgTexture: 'paper',
      bgApplyGlobal: false,
      iconStyle: 'rounded',
      buttonStyle: 'pill',
      iconTintMode: 'accent',
    });
  });

  it('debounces rapid appearance changes by 600ms so dragging HSV sliders sends only 1 remote PUT', async () => {
    localStorage.setItem(
      'yueye:sync-session',
      JSON.stringify({
        serverUrl: 'http://127.0.0.1:8080',
        username: 'admin',
        userId: 'u1',
        role: 'admin',
        accessToken: 'tok-access',
        refreshToken: 'tok-refresh',
        lastSyncAt: 0,
      }),
    );

    const fetchSpy = vi.spyOn(globalThis, 'fetch').mockResolvedValue(
      new Response(JSON.stringify({ applied: true, settings: {} }), {
        status: 200,
        headers: { 'Content-Type': 'application/json' },
      }),
    );

    vi.useFakeTimers();
    try {
      const { result } = renderHook(() => useLibrary(), { wrapper });
      act(() => {
        vi.advanceTimersByTime(200);
      });
      expect(result.current.loading).toBe(false);

      const colors = ['#101820', '#121C26', '#14202C', '#162432', '#182838', '#1A2C3E', '#1C3044', '#1E344A', '#203850', '#142236'];
      for (const hex of colors) {
        act(() => {
          result.current.setSettings({
            ...result.current.settings,
            theme: 'custom',
            customBgColor: hex,
          });
          vi.advanceTimersByTime(40);
        });
      }

      // Still inside 600ms debounce window after final change -> 0 PUTs sent
      expect(fetchSpy).not.toHaveBeenCalled();

      await act(async () => {
        vi.advanceTimersByTime(620);
        await Promise.resolve();
      });

      expect(fetchSpy).toHaveBeenCalledTimes(1);
      const [url, init] = fetchSpy.mock.calls[0];
      expect(url).toBe('http://127.0.0.1:8080/api/v1/sync/settings');
      expect(init?.method).toBe('PUT');
      expect(JSON.parse(String(init?.body))).toMatchObject({
        theme: 'custom',
        customBgColor: '#142236',
      });
    } finally {
      vi.useRealTimers();
      fetchSpy.mockRestore();
    }
  });
});
