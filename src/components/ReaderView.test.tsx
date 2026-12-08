import { useState } from 'react';
import { fireEvent, render, screen, within } from '@testing-library/react';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { ReaderView } from './ReaderView';
import { DEFAULT_READING_SETTINGS, type Book } from '../types';

const book: Book = {
  id: 'test-reader', title: '测试书', content: '# 第一章\n第一段正文。\n\n# 第二章\n第二段正文。', format: 'md', source: 'sample', isSample: true, addedAt: 0, progress: 0,
};
function renderReader(overrides: Partial<Parameters<typeof ReaderView>[0]> = {}) {
  const onProgressChange = overrides.onProgressChange ?? vi.fn();
  const result = render(<ReaderView book={book} settings={DEFAULT_READING_SETTINGS} onSettingsChange={vi.fn()} onBack={vi.fn()} onProgressChange={onProgressChange} {...overrides} />);
  return { ...result, onProgressChange };
}

beforeEach(() => localStorage.clear());

describe('ReaderView', () => {
  it('renders a chapter, hides the toolbar initially and navigates without looping', () => {
    renderReader();
    expect(screen.getByTestId('reader-chapter-title')).toHaveTextContent('第一章');
    expect(screen.getByTestId('reader-toolbar')).not.toBeVisible();
    expect(screen.getByTestId('reader-prev-chapter')).toBeDisabled();
    fireEvent.click(screen.getByRole('button', { name: '显示阅读工具栏' }));
    expect(screen.getByTestId('reader-toolbar')).toBeVisible();
    fireEvent.click(screen.getByTestId('reader-next-chapter'));
    expect(screen.getByTestId('reader-chapter-title')).toHaveTextContent('第二章');
    expect(screen.getByTestId('reader-next-chapter')).toBeDisabled();
    fireEvent.click(screen.getByRole('button', { name: '显示阅读工具栏' }));
    fireEvent.click(screen.getByTestId('reader-prev-chapter'));
    expect(screen.getByTestId('reader-chapter-title')).toHaveTextContent('第一章');
  });

  it('opens the directory, filters chapters and jumps to a chapter', () => {
    renderReader();
    fireEvent.click(screen.getByRole('button', { name: '显示阅读工具栏' }));
    fireEvent.click(screen.getByTestId('reader-toc-button'));
    expect(screen.getByTestId('toc-sheet')).toBeVisible();
    expect(within(screen.getByTestId('toc-list')).getAllByRole('button')).toHaveLength(2);
    fireEvent.change(screen.getByTestId('toc-search-input'), { target: { value: '第二' } });
    expect(screen.getAllByTestId(/^chapter-row-/)).toHaveLength(1);
    fireEvent.click(screen.getByTestId('chapter-row-chapter-2'));
    expect(screen.queryByTestId('toc-sheet')).not.toBeInTheDocument();
    expect(screen.getByTestId('reader-chapter-title')).toHaveTextContent('第二章');
  });

  it('shows an empty-directory state and supports clearing the query', () => {
    renderReader();
    fireEvent.click(screen.getByRole('button', { name: '显示阅读工具栏' }));
    fireEvent.click(screen.getByTestId('reader-toc-button'));
    fireEvent.change(screen.getByTestId('toc-search-input'), { target: { value: '不存在' } });
    expect(screen.getByTestId('toc-empty')).toHaveTextContent('没有匹配');
    fireEvent.click(within(screen.getByTestId('toc-empty')).getByRole('button', { name: '清除搜索' }));
    expect(screen.getAllByTestId(/^chapter-row-/)).toHaveLength(2);
  });

  it('persists the chapter position and restores it on remount', () => {
    const first = renderReader();
    fireEvent.click(screen.getByTestId('reader-next-chapter'));
    expect(JSON.parse(localStorage.getItem('yueye:reader:test-reader') ?? '{}').chapterId).toBe('chapter-2');
    first.unmount();
    renderReader();
    expect(screen.getByTestId('reader-chapter-title')).toHaveTextContent('第二章');
  });

  it('starts a manually selected chapter at the top instead of restoring its old ratio', async () => {
    const { unmount } = renderReader({ book: { ...book, content: `# 第一章\n${'一'.repeat(400)}\n# 第二章\n${'二'.repeat(400)}` } });
    const content = screen.getByTestId('reader-content');
    Object.defineProperty(content, 'scrollHeight', { configurable: true, value: 2000 });
    Object.defineProperty(content, 'clientHeight', { configurable: true, value: 500 });
    fireEvent.scroll(content, { target: { scrollTop: 500 } });
    Object.defineProperty(content, 'scrollHeight', { configurable: true, value: 2000 });
    Object.defineProperty(content, 'clientHeight', { configurable: true, value: 500 });
    fireEvent.click(screen.getByTestId('reader-next-chapter'));
    expect(screen.getByTestId('reader-content').scrollTop).toBe(0);
    expect(JSON.parse(localStorage.getItem('yueye:reader:test-reader') ?? '{}')).toEqual({ chapterId: 'chapter-2', scrollRatio: 0 });
    unmount();
    renderReader();
    expect(screen.getByTestId('reader-chapter-title')).toHaveTextContent('第二章');
    await Promise.resolve();
  });

  it('changes display settings through the shared callback and marks keep-awake as simulated', () => {
    const onSettingsChange = vi.fn();
    function SettingsReader() {
      const [settings, setSettings] = useState(DEFAULT_READING_SETTINGS);
      return <ReaderView book={book} settings={settings} onSettingsChange={(next) => { onSettingsChange(next); setSettings(next); }} onBack={vi.fn()} onProgressChange={vi.fn()} />;
    }
    render(<SettingsReader />);
    fireEvent.click(screen.getByRole('button', { name: '显示阅读工具栏' }));
    fireEvent.click(screen.getByTestId('reader-settings-button'));
    fireEvent.click(screen.getByTestId('reader-font-increase'));
    expect(screen.getByTestId('reader-font-size-value')).toHaveTextContent('19');
    expect(onSettingsChange).toHaveBeenLastCalledWith({ ...DEFAULT_READING_SETTINGS, fontSize: 19 });
    fireEvent.click(screen.getByTestId('reader-theme-night'));
    expect(screen.getByTestId('reader-theme-night')).toHaveAttribute('aria-pressed', 'true');
    expect(onSettingsChange).toHaveBeenLastCalledWith({ ...DEFAULT_READING_SETTINGS, fontSize: 19, theme: 'night' });
    fireEvent.click(screen.getByTestId('reader-keep-awake-switch'));
    expect(onSettingsChange).toHaveBeenLastCalledWith({ ...DEFAULT_READING_SETTINGS, fontSize: 19, theme: 'night', keepAwake: true });
    expect(screen.getByText(/不会真正阻止屏幕熄灭/)).toBeVisible();
  });

  it('renders a recoverable image error and opens an image viewer with a caption', () => {
    renderReader({ book: { ...book, content: '# 第一章\n![灯](images/missing.svg)' } });
    const image = screen.getByTestId('reader-image');
    fireEvent.error(image);
    expect(screen.getByTestId('reader-image-error')).toHaveTextContent('图片加载失败');
    fireEvent.click(screen.getByTestId('reader-image-retry'));
    expect(screen.queryByTestId('reader-image-error')).not.toBeInTheDocument();
    expect(screen.getByTestId('reader-image')).not.toBe(image);
    fireEvent.click(screen.getByRole('button', { name: '查看插图：灯' }));
    expect(screen.getByTestId('image-viewer-caption')).toHaveTextContent('灯');
    fireEvent.click(screen.getByTestId('image-viewer-close'));
    expect(screen.queryByTestId('image-viewer')).not.toBeInTheDocument();
  });
});
