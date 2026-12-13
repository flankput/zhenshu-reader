import { useState } from 'react';
import { fireEvent, render, screen, within } from '@testing-library/react';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { ReaderView } from './ReaderView';
import { DEFAULT_READING_SETTINGS, type Book, type ReadingSettings } from '../types';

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

  it('supports drawer gallery tab, reverse/only-images filters, bottom bar, and lightbox jump/next', () => {
    const richBook: Book = {
      ...book,
      content: '# 第一章\n![雪景](images/fog-lamp.svg)\n第一段。\n\n# 第二章\n第二段。\n\n# 第三章\n![渡船](images/fog-lamp.svg)\n第三段。',
    };
    renderReader({ book: richBook });

    fireEvent.click(screen.getByRole('button', { name: '显示阅读工具栏' }));
    expect(screen.getByTestId('reader-bottom-bar')).toBeVisible();
    fireEvent.click(screen.getByTestId('reader-bar-toc'));

    expect(screen.getByTestId('drawer-tab-toc')).toHaveTextContent('目录（3 章）');
    expect(screen.getByTestId('drawer-tab-gallery')).toHaveTextContent('插图（2 张）');
    expect(screen.getByTestId('chapter-img-badge-chapter-1')).toHaveTextContent('1图');

    fireEvent.click(screen.getByTestId('toc-only-images-btn'));
    expect(screen.getAllByTestId(/^chapter-row-/)).toHaveLength(2);
    fireEvent.click(screen.getByTestId('toc-reverse-btn'));
    expect(screen.getAllByTestId(/^chapter-row-/)[0]).toHaveTextContent('第三章');

    fireEvent.click(screen.getByTestId('drawer-tab-gallery'));
    expect(screen.getByTestId('drawer-gallery-body')).toBeVisible();
    fireEvent.click(within(screen.getByTestId('drawer-gallery-body')).getByRole('button', { name: '查看插图：雪景' }));
    expect(screen.getByTestId('image-viewer-counter')).toHaveTextContent('第 1/2 张');
    fireEvent.click(screen.getByTestId('image-viewer-next'));
    expect(screen.getByTestId('image-viewer-counter')).toHaveTextContent('第 2/2 张 · 第三章');
    fireEvent.click(screen.getByTestId('image-viewer-jump'));
    expect(screen.queryByTestId('image-viewer')).not.toBeInTheDocument();
    expect(screen.getByTestId('reader-chapter-title')).toHaveTextContent('第三章');
  });

  it('opens bottom quick theme strip, toggles day/night, selects new presets and opens appearance sheet with live CSS vars', () => {
    const onSettingsChange = vi.fn();
    function AppearanceReader() {
      const [settings, setSettings] = useState<ReadingSettings>({
        ...DEFAULT_READING_SETTINGS,
        bgTexture: 'paper',
        iconStyle: 'twotone',
        buttonStyle: 'pill',
        iconTintMode: 'accent',
      });
      return (
        <ReaderView
          book={book}
          settings={settings}
          onSettingsChange={(next) => {
            onSettingsChange(next);
            setSettings(next);
          }}
          onBack={vi.fn()}
          onProgressChange={vi.fn()}
        />
      );
    }
    render(<AppearanceReader />);
    const main = screen.getByTestId('reader-screen');
    expect(main).toHaveAttribute('data-bg-texture', 'paper');
    expect(main).toHaveAttribute('data-icon-style', 'twotone');
    expect(main).toHaveAttribute('data-button-style', 'pill');
    expect(main).toHaveAttribute('data-icon-tint', 'accent');

    fireEvent.click(screen.getByRole('button', { name: '显示阅读工具栏' }));
    fireEvent.click(screen.getByTestId('reader-bar-theme'));
    expect(screen.getByTestId('reader-quick-theme-strip')).toBeVisible();

    fireEvent.click(screen.getByTestId('reader-quick-theme-pine_night'));
    expect(onSettingsChange).toHaveBeenLastCalledWith(expect.objectContaining({ theme: 'pine_night' }));
    expect(screen.getByTestId('reader-screen')).toHaveAttribute('data-is-dark', 'true');

    fireEvent.click(screen.getByTestId('reader-quick-daynight'));
    expect(onSettingsChange).toHaveBeenLastCalledWith(expect.objectContaining({ theme: 'day' }));

    fireEvent.click(screen.getByTestId('reader-more-appearance'));
    expect(screen.getByTestId('reader-appearance-sheet')).toBeVisible();
    const hexInput = screen.getByTestId('studio-bg-hex-input');
    hexInput.focus();
    fireEvent.change(hexInput, { target: { value: '#142236' } });
    expect(document.activeElement).toBe(hexInput);
    expect(screen.getByTestId('reader-screen').style.getPropertyValue('--reader-bg')).toBe('#142236');
  });

  it('preserves HSV hue slider position when adjusting hue on white (#FFFFFF) background', () => {
    function HueReader() {
      const [settings, setSettings] = useState<ReadingSettings>({ ...DEFAULT_READING_SETTINGS, theme: 'day' });
      return <ReaderView book={book} settings={settings} onSettingsChange={setSettings} onBack={vi.fn()} onProgressChange={vi.fn()} />;
    }
    render(<HueReader />);
    fireEvent.click(screen.getByRole('button', { name: '显示阅读工具栏' }));
    fireEvent.click(screen.getByTestId('reader-bar-theme'));
    fireEvent.click(screen.getByTestId('reader-more-appearance'));
    const hueSlider = screen.getByTestId('studio-bg-hue') as HTMLInputElement;
    fireEvent.change(hueSlider, { target: { value: '210' } });
    expect(hueSlider.value).toBe('210');
  });

  it('highlights only the exact matching saved custom theme when two slots share the same background', () => {
    const settings: ReadingSettings = {
      ...DEFAULT_READING_SETTINGS,
      theme: 'custom',
      customBgColor: '#141A24',
      customTextColor: '',
      accentColor: '#8E6B32',
      bgTexture: 'parchment',
      customThemes: [
        { id: 'ct_1', name: '靛夜琥珀', bgHex: '#141A24', textHex: '', accentHex: '#8E6B32', texture: 'parchment' },
        { id: 'ct_2', name: '靛夜素净', bgHex: '#141A24', textHex: '', accentHex: '#3B5F8A', texture: 'none' },
      ],
    };
    render(<ReaderView book={book} settings={settings} onSettingsChange={vi.fn()} onBack={vi.fn()} onProgressChange={vi.fn()} />);
    fireEvent.click(screen.getByRole('button', { name: '显示阅读工具栏' }));
    fireEvent.click(screen.getByTestId('reader-bar-theme'));

    expect(screen.getByTestId('reader-quick-custom-ct_1').className).toContain('is-active');
    expect(screen.getByTestId('reader-quick-custom-ct_2').className).not.toContain('is-active');
  });
});
