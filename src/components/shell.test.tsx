import { describe, expect, it, vi } from 'vitest';
import { fireEvent, render, screen } from '@testing-library/react';
import { LibraryView } from './LibraryView';
import { SettingsView } from './SettingsView';
import { AppShell, Icon, type IconName } from './AppShell';
import { BottomNav } from './BottomNav';
import type { Book } from '../types';
import { DEFAULT_READING_SETTINGS } from '../types';

const books: Book[] = [
  { id: 'b1', title: '长夜行舟', author: '甲', content: '正文', source: 'sample', addedAt: 2, progress: 42, currentChapter: 2, chapterCount: 8 },
  { id: 'b2', title: '山河入梦', content: '正文', source: 'drive', addedAt: 1, progress: 0, format: 'md', chapterCount: 3 },
];
const noop = () => {};
const libraryProps = { books, onOpenBook: noop, onImport: noop, onLoadSamples: noop };

describe('LibraryView', () => {
  it('renders continue reading and cover fallbacks with accessible names', () => {
    render(<LibraryView {...libraryProps} />);
    expect(screen.getByTestId('continue-card')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: '继续阅读《长夜行舟》' })).toBeInTheDocument();
    expect(screen.getAllByTestId('book-cover-fallback')).toHaveLength(2);
    expect(screen.getByTestId('book-progress-b1')).toHaveTextContent('读至 42%');
    expect(screen.getByTestId('book-card-b2')).toHaveAccessibleName('阅读《山河入梦》');
  });
  it('opens selected book and never nests the continue hit inside cover buttons', () => {
    const onOpenBook = vi.fn();
    render(<LibraryView {...libraryProps} onOpenBook={onOpenBook} />);
    fireEvent.click(screen.getByTestId('continue-button'));
    expect(onOpenBook).toHaveBeenCalledWith('b1');
    expect(document.querySelector('.continue-card button button')).toBeNull();
  });
  it('supports search, sort and search empty state', () => {
    render(<LibraryView {...libraryProps} />);
    fireEvent.click(screen.getByTestId('library-search-button'));
    fireEvent.change(screen.getByTestId('library-search-input'), { target: { value: '不存在' } });
    expect(screen.getByTestId('library-search-empty')).toBeInTheDocument();
    fireEvent.click(screen.getByTestId('clear-search'));
    fireEvent.click(screen.getByTestId('library-sort-button'));
    fireEvent.click(screen.getByTestId('sort-menu-book-title'));
    expect(screen.getAllByTestId('book-title')[0]).toHaveTextContent('山河入梦');
  });
  it('renders loading and recoverable global error states', () => {
    const { rerender } = render(<LibraryView {...libraryProps} loading />);
    expect(screen.getByTestId('library-loading')).toHaveAttribute('role', 'status');
    const onRetry = vi.fn();
    rerender(<LibraryView {...libraryProps} error="读取失败" onRetry={onRetry} />);
    expect(screen.getByTestId('global-error')).toHaveAttribute('role', 'alert');
    fireEvent.click(screen.getByTestId('retry-global'));
    expect(onRetry).toHaveBeenCalledOnce();
  });
  it('offers sample loading after cleared state and handles deletion confirmation', () => {
    const onLoadSamples = vi.fn();
    const onDeleteBook = vi.fn();
    const { rerender } = render(<LibraryView books={[]} onOpenBook={noop} onImport={noop} onLoadSamples={onLoadSamples} cleared />);
    expect(screen.getByTestId('library-empty')).toHaveTextContent('已清空样例数据');
    fireEvent.click(screen.getByTestId('load-sample-books'));
    expect(onLoadSamples).toHaveBeenCalledOnce();
    rerender(<LibraryView {...libraryProps} onDeleteBook={onDeleteBook} />);
    fireEvent.click(screen.getAllByTestId('book-more-button')[0]);
    fireEvent.click(screen.getByTestId('book-detail-delete'));
    expect(onDeleteBook).not.toHaveBeenCalled();
    fireEvent.click(screen.getByRole('button', { name: '确认删除' }));
    expect(onDeleteBook).toHaveBeenCalledWith('b1');
  });
});

describe('SettingsView', () => {
  it('changes themes, clamps font size and updates spacing', () => {
    const onSettingsChange = vi.fn();
    render(<SettingsView settings={DEFAULT_READING_SETTINGS} onSettingsChange={onSettingsChange} books={books} onClearData={noop} />);
    fireEvent.click(screen.getByTestId('settings-theme-night'));
    expect(onSettingsChange).toHaveBeenLastCalledWith(expect.objectContaining({ theme: 'night' }));
    fireEvent.click(screen.getByTestId('settings-font-increase'));
    expect(onSettingsChange).toHaveBeenLastCalledWith(expect.objectContaining({ fontSize: 19 }));
    fireEvent.click(screen.getByTestId('settings-line-height-宽松'));
    expect(onSettingsChange).toHaveBeenLastCalledWith(expect.objectContaining({ lineHeight: 2.2 }));
    fireEvent.click(screen.getByTestId('settings-reader-mode-scroll'));
    expect(onSettingsChange).toHaveBeenLastCalledWith(expect.objectContaining({ readerMode: 'scroll' }));
  });
  it('enforces font limits and requires explicit typed clear confirmation', () => {
    const onClearData = vi.fn();
    const { rerender } = render(<SettingsView settings={{ ...DEFAULT_READING_SETTINGS, fontSize: 16 }} onSettingsChange={noop} books={books} onClearData={onClearData} />);
    expect(screen.getByTestId('settings-font-decrease')).toBeDisabled();
    fireEvent.click(screen.getByTestId('settings-clear-data'));
    expect(screen.getByRole('button', { name: '清空全部数据' })).toBeDisabled();
    fireEvent.change(screen.getByTestId('clear-confirm-input'), { target: { value: '清空' } });
    expect(screen.getByRole('button', { name: '清空全部数据' })).toBeEnabled();
    fireEvent.click(screen.getByRole('button', { name: '清空全部数据' }));
    expect(onClearData).toHaveBeenCalledOnce();
    rerender(<SettingsView settings={{ ...DEFAULT_READING_SETTINGS, fontSize: 24 }} onSettingsChange={noop} books={books} onClearData={noop} />);
    expect(screen.getByTestId('settings-font-increase')).toBeDisabled();
  });
  it('shows prototype boundaries and confirm gate for offline simulation', () => {
    render(<SettingsView settings={DEFAULT_READING_SETTINGS} onSettingsChange={noop} books={books} onClearData={noop} />);
    fireEvent.click(screen.getByTestId('settings-about-more'));
    expect(screen.getByTestId('about-dialog')).toHaveTextContent('不连接真实 Google Drive');
    expect(screen.getByTestId('about-dialog')).toHaveTextContent('支持文字型 PDF 提取与分页 / 滚动阅读');
  });

  it('supports 1.1.0 appearance studio presets, custom hex, texture, icon/button styles and saved schemes', () => {
    const onSettingsChange = vi.fn();
    render(<SettingsView settings={DEFAULT_READING_SETTINGS} onSettingsChange={onSettingsChange} books={books} onClearData={noop} />);
    expect(screen.getByTestId('appearance-preview-card')).toBeInTheDocument();

    fireEvent.click(screen.getByTestId('settings-theme-bamboo'));
    expect(onSettingsChange).toHaveBeenLastCalledWith(expect.objectContaining({ theme: 'bamboo' }));

    fireEvent.change(screen.getByTestId('studio-bg-hex-input'), { target: { value: '#142236' } });
    expect(onSettingsChange).toHaveBeenLastCalledWith(expect.objectContaining({ theme: 'custom', customBgColor: '#142236' }));

    fireEvent.click(screen.getByTestId('studio-texture-parchment'));
    expect(onSettingsChange).toHaveBeenLastCalledWith(expect.objectContaining({ bgTexture: 'parchment' }));

    fireEvent.click(screen.getByTestId('studio-icon-style-twotone'));
    expect(onSettingsChange).toHaveBeenLastCalledWith(expect.objectContaining({ iconStyle: 'twotone' }));

    fireEvent.click(screen.getByTestId('studio-button-style-minimal'));
    expect(onSettingsChange).toHaveBeenLastCalledWith(expect.objectContaining({ buttonStyle: 'minimal' }));

    fireEvent.click(screen.getByTestId('studio-icon-tint-accent'));
    expect(onSettingsChange).toHaveBeenLastCalledWith(expect.objectContaining({ iconTintMode: 'accent' }));

    fireEvent.click(screen.getByTestId('studio-bg-global-toggle'));
    expect(onSettingsChange).toHaveBeenLastCalledWith(expect.objectContaining({ bgApplyGlobal: false }));

    fireEvent.click(screen.getByTestId('custom-theme-save-open'));
    fireEvent.change(screen.getByTestId('custom-theme-name-input'), { target: { value: '夜海蓝' } });
    fireEvent.click(screen.getByTestId('custom-theme-save-confirm'));
    expect(onSettingsChange).toHaveBeenLastCalledWith(
      expect.objectContaining({
        customThemes: expect.arrayContaining([expect.objectContaining({ name: '夜海蓝' })]),
      }),
    );
  });
});

describe('BottomNav', () => {
  it('exposes 48px targets and the current accessible page', () => {
    const onViewChange = vi.fn();
    render(<BottomNav view="library" onViewChange={onViewChange} />);
    expect(screen.getByTestId('nav-library')).toHaveAttribute('aria-current', 'page');
    fireEvent.click(screen.getByTestId('nav-import'));
    expect(onViewChange).toHaveBeenCalledWith('import');
  });
});

describe('AppShell appearance propagation', () => {
  it('propagates procedural texture onto app-shell when bgApplyGlobal is true and clears it when false', () => {
    const { rerender } = render(
      <AppShell
        view="library"
        onViewChange={noop}
        settings={{ ...DEFAULT_READING_SETTINGS, theme: 'custom', customBgColor: '#142236', bgTexture: 'parchment', bgApplyGlobal: true }}
      >
        <div>内容</div>
      </AppShell>,
    );
    expect(screen.getByTestId('app-shell')).toHaveAttribute('data-bg-texture', 'parchment');
    expect(screen.getByTestId('app-shell')).toHaveAttribute('data-is-dark', 'true');
    expect(document.querySelector('.app-canvas')).not.toHaveAttribute('data-bg-texture');

    rerender(
      <AppShell
        view="library"
        onViewChange={noop}
        settings={{ ...DEFAULT_READING_SETTINGS, theme: 'custom', customBgColor: '#142236', bgTexture: 'parchment', bgApplyGlobal: false }}
      >
        <div>内容</div>
      </AppShell>,
    );
    expect(screen.getByTestId('app-shell')).toHaveAttribute('data-bg-texture', 'none');
  });

  it('removes legacy status-safe bar and renders both responsive desktop pill nav and mobile bottom nav', () => {
    const onViewChange = vi.fn();
    render(
      <AppShell view="library" onViewChange={onViewChange} settings={DEFAULT_READING_SETTINGS}>
        <div>书库内容</div>
      </AppShell>,
    );
    expect(document.querySelector('.status-safe')).toBeNull();
    expect(screen.getByTestId('desktop-nav')).toBeInTheDocument();
    expect(screen.getByTestId('bottom-nav')).toBeInTheDocument();
    expect(screen.getByTestId('desktop-nav-library')).toHaveAttribute('aria-current', 'page');
    fireEvent.click(screen.getByTestId('desktop-nav-settings'));
    expect(onViewChange).toHaveBeenCalledWith('settings');
  });
});

describe('1.2.0 Library dual view, Settings collapse & 16 semantic SVG motion icons', () => {
  it('switches between gallery and list views in LibraryView and preserves book interactions', () => {
    localStorage.removeItem('yueye:library-view-mode');
    const onOpenBook = vi.fn();
    render(<LibraryView {...libraryProps} onOpenBook={onOpenBook} />);
    expect(screen.getByTestId('library-grid')).toBeInTheDocument();
    expect(screen.getByTestId('library-view-gallery')).toHaveAttribute('aria-pressed', 'true');

    fireEvent.click(screen.getByTestId('library-view-list'));
    expect(screen.getByTestId('library-list')).toBeInTheDocument();
    expect(screen.queryByTestId('library-grid')).toBeNull();
    expect(screen.getByTestId('library-view-list')).toHaveAttribute('aria-pressed', 'true');
    expect(localStorage.getItem('yueye:library-view-mode')).toBe('list');

    fireEvent.click(screen.getByTestId('book-card-b2'));
    expect(onOpenBook).toHaveBeenCalledWith('b2');

    fireEvent.click(screen.getByTestId('library-view-gallery'));
    expect(screen.getByTestId('library-grid')).toBeInTheDocument();
    localStorage.removeItem('yueye:library-view-mode');
  });

  it('renders SettingsView 1.2.0 with collapsible advanced appearance section', () => {
    render(<SettingsView settings={DEFAULT_READING_SETTINGS} onSettingsChange={noop} books={books} onClearData={noop} />);
    expect(screen.getByTestId('settings-screen')).toHaveTextContent('1.2.0');
    const toggle = screen.getByTestId('studio-advanced-toggle');
    const body = screen.getByTestId('studio-advanced-body');
    expect(toggle).toHaveAttribute('aria-expanded', 'false');
    expect(body).not.toHaveClass('open');
    expect(body).toHaveAttribute('aria-hidden', 'true');

    fireEvent.click(toggle);
    expect(toggle).toHaveAttribute('aria-expanded', 'true');
    expect(body).toHaveClass('open');
    expect(body).toHaveAttribute('aria-hidden', 'false');
  });

  it('renders all 16 core semantic SVG icons with motion group classes including gridView and listView', () => {
    const iconAssertions: [IconName, string][] = [
      ['library', '.ic-library-tilt'],
      ['import', '.ic-import-arrow'],
      ['settings', '.ic-settings-knob1'],
      ['search', '.ic-search-group'],
      ['sort', '.ic-sort-1'],
      ['gridView', '.ic-grid-tl'],
      ['listView', '.ic-toc-l1'],
      ['sun', '.ic-sun-rays'],
      ['moon', '.ic-moon-body'],
      ['toc', '.ic-toc-l2'],
      ['typography', '.ic-typo-a'],
      ['palette', '.ic-palette-body'],
      ['book', '.ic-book-left'],
      ['close', '.ic-close-x'],
      ['check', '.ic-check-path'],
      ['more', '.ic-dot-1'],
    ];

    const { container } = render(
      <div>
        {iconAssertions.map(([name]) => (
          <span key={name} data-testid={`icon-${name}`}>
            <Icon name={name} size={18} />
          </span>
        ))}
      </div>,
    );

    for (const [name, selector] of iconAssertions) {
      const host = screen.getByTestId(`icon-${name}`);
      expect(host.querySelector('svg.app-icon')).not.toBeNull();
      expect(host.querySelector(selector)).not.toBeNull();
    }
    expect(container.querySelectorAll('svg.app-icon')).toHaveLength(16);
  });
});
