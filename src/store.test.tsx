import { act, renderHook, waitFor } from '@testing-library/react';
import { beforeEach, describe, expect, it } from 'vitest';
import type { ReactNode } from 'react';
import { LibraryProvider, useLibrary } from './store';
import type { Book } from './types';

const wrapper = ({ children }: { children: ReactNode }) => <LibraryProvider>{children}</LibraryProvider>;
const book = (id: string, progress = 0): Book => ({ id, title: `书${id}`, content: '第一章\n正文', source: 'drive', sourceId: `drive-${id}`, addedAt: 1, progress });

beforeEach(() => localStorage.clear());

describe('LibraryProvider', () => {
  it('persists books, settings and reader progress across reloads', async () => {
    const first = renderHook(() => useLibrary(), { wrapper });
    await waitFor(() => expect(first.result.current.loading).toBe(false));
    act(() => {
      first.result.current.mergeBooks([book('a')]);
      first.result.current.setSettings({ theme: 'night', fontSize: 22, lineHeight: 2.2, keepAwake: true, readerMode: 'scroll' });
      first.result.current.updateProgress('a', 42, 3);
    });
    first.unmount();

    const second = renderHook(() => useLibrary(), { wrapper });
    await waitFor(() => expect(second.result.current.loading).toBe(false));
    expect(second.result.current.books[0]).toMatchObject({ id: 'a', progress: 42, currentChapter: 3 });
    expect(second.result.current.settings).toEqual({ theme: 'night', fontSize: 22, lineHeight: 2.2, keepAwake: true, readerMode: 'scroll' });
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
    expect(result.current.settings).toEqual({ theme: 'day', fontSize: 18, lineHeight: 1.9, keepAwake: false, readerMode: 'paginated' });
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
});
