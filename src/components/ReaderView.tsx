import { useEffect, useLayoutEffect, useMemo, useRef, useState, type CSSProperties } from 'react';
import type { Book, CustomThemePreset, ReaderImage, ReaderMode, ReaderTheme, ReadingSettings } from '../types';
import { calculateProgress, findChapterIndex, splitChapters } from '../lib/chapters';
import { Markdown } from '../lib/markdown';
import {
  buildWebChapterImageCounts,
  buildWebIllustrations,
  filterAndOrderWebCatalog,
} from '../lib/readerGallery';
import {
  THEME_PRESETS,
  buildAppearanceStyleVars,
  getThemeDisplayName,
  isCustomThemeActive,
  resolveAppearanceSettings,
  resolvePalette,
  toggleQuickDayNight,
} from '../lib/themeEngine';
import { useResolvedImage } from '../lib/useResolvedImage';
import { computePageBudget, paginateChapter, paginateReaderPosition, readerPositionRatio } from '../lib/pagination';
import { AppearanceStudio } from './AppearanceStudio';
import { Icon } from './AppShell';
import { ReaderSettings } from './ReaderSettings';
import { ImageLightbox } from './ImageLightbox';
import './reader.css';

type Props = { book: Book; settings: ReadingSettings; onSettingsChange: (settings: ReadingSettings) => void; onBack: () => void; onProgressChange?: (progress: number, currentChapter: number | string) => void };
type Panel = 'toc' | 'settings' | 'appearance' | null;
type Position = { chapterId: string; scrollRatio: number };
const MODE_KEY = 'yueye:reader-mode';
const progressKey = (id: string) => `yueye:reader:${id}`;

function readPosition(book: Book, count: number): Position {
  try {
    const value = JSON.parse(localStorage.getItem(progressKey(book.id)) ?? 'null') as Position | null;
    if (value && /^chapter-\d+$/.test(value.chapterId) && Number(value.chapterId.slice(8)) <= count) return { chapterId: value.chapterId, scrollRatio: Math.max(0, Math.min(1, Number(value.scrollRatio) || 0)) };
  } catch { /* Damaged progress falls back to the library. */ }
  return { chapterId: `chapter-${Math.min(count, Math.max(1, Number(book.lastChapterId ?? book.currentChapter ?? 1)))}`, scrollRatio: Math.min(0.99, book.lastScrollRatio ?? (book.progress ?? 0) / 100) };
}

function readInitialMode(settingsMode?: ReaderMode): ReaderMode {
  if (settingsMode === 'scroll') return 'scroll';
  try {
    return localStorage.getItem(MODE_KEY) === 'scroll' ? 'scroll' : 'paginated';
  } catch {
    return settingsMode ?? 'paginated';
  }
}

export function ReaderView({ book, settings, onSettingsChange, onBack, onProgressChange }: Props) {
  const chapters = useMemo(() => splitChapters(book.content, book.format ?? 'md'), [book.content, book.format]);
  const [mode, setMode] = useState<ReaderMode>(() => readInitialMode(settings.readerMode));
  const prevSettingsModeRef = useRef<ReaderMode>(settings.readerMode);
  useEffect(() => {
    try { localStorage.setItem(MODE_KEY, mode); } catch { /* Mode still works for this visit. */ }
  }, [mode]);
  const [position, setPosition] = useState<Position>(() => readPosition(book, chapters.length));
  const [restored, setRestored] = useState(false);
  const [pendingImages, setPendingImages] = useState(true);
  const pendingImagesRef = useRef(true);
  const imageLoadRef = useRef<(() => void) | null>(null);
  const [panel, setPanel] = useState<Panel>(null);
  const [drawerTab, setDrawerTab] = useState<'toc' | 'gallery'>('toc');
  const [tocReversed, setTocReversed] = useState(false);
  const [tocOnlyImages, setTocOnlyImages] = useState(false);
  const [toolbarVisible, setToolbarVisible] = useState(false);
  const [quickThemeOpen, setQuickThemeOpen] = useState(false);
  const [lastLightTheme, setLastLightTheme] = useState<ReaderTheme>('day');
  const [lastDarkTheme, setLastDarkTheme] = useState<ReaderTheme>('night');
  const [sliderDraft, setSliderDraft] = useState<number | null>(null);
  const [query, setQuery] = useState('');
  const [lightboxIndex, setLightboxIndex] = useState<number | null>(null);
  const [imageErrors, setImageErrors] = useState<Set<string>>(new Set());
  const [imageRetryKey, setImageRetryKey] = useState(0);
  const [saveError, setSaveError] = useState(false);
  const contentRef = useRef<HTMLDivElement>(null);
  const tocTriggerRef = useRef<HTMLButtonElement>(null);
  const settingsTriggerRef = useRef<HTMLButtonElement>(null);
  const tocTitleRef = useRef<HTMLHeadingElement>(null);
  const appearanceTitleRef = useRef<HTMLHeadingElement>(null);
  const currentTocRowRef = useRef<HTMLButtonElement | null>(null);
  const positionRef = useRef(position); positionRef.current = position;
  const index = findChapterIndex(chapters, position.chapterId);
  const chapter = chapters[index] ?? chapters[0];
  const pageBudget = useMemo(() => computePageBudget(settings), [settings.fontSize, settings.lineHeight, settings.paragraphSpacing]);
  const pages = useMemo(() => paginateChapter(chapter?.content ?? '', pageBudget), [chapter?.content, pageBudget]);
  const { pageIndex, withinPageRatio: pageRatio } = paginateReaderPosition(pages, position.scrollRatio);
  const progress = calculateProgress(chapters, { chapterId: chapter?.id ?? 'chapter-1', scrollRatio: position.scrollRatio });
  const onProgressRef = useRef(onProgressChange);
  useEffect(() => { onProgressRef.current = onProgressChange; }, [onProgressChange]);
  const reportedRef = useRef('');

  useEffect(() => {
    if (prevSettingsModeRef.current !== settings.readerMode) {
      prevSettingsModeRef.current = settings.readerMode;
      pendingImagesRef.current = true;
      setPendingImages(true);
      setMode(settings.readerMode);
      setRestored(false);
    }
  }, [settings.readerMode]);

  useEffect(() => {
    if (!restored || !chapter || pendingImages) return;
    try { localStorage.setItem(progressKey(book.id), JSON.stringify(position)); setSaveError(false); } catch { setSaveError(true); }
    const report = `${progress}:${index + 1}`;
    if (report !== reportedRef.current) { reportedRef.current = report; onProgressRef.current?.(progress, index + 1); }
  }, [book.id, chapter, index, position, progress, restored, pendingImages]);

  // Restore the exact chapter, page and within-page ratio in either mode, with 300ms timeout guard against stalled/lazy images.
  useLayoutEffect(() => {
    if (restored || !contentRef.current || !chapter) return;
    const element = contentRef.current;
    const alignScroll = () => {
      if (mode === 'paginated') {
        element.scrollTop = Math.max(0, (element.scrollHeight - element.clientHeight) * pageRatio);
      } else {
        const section = element.querySelector<HTMLElement>(`[data-chapter-id="${chapter.id}"]`);
        element.scrollTop = Math.max(0, (section?.offsetTop ?? 0) - element.offsetTop + (section?.offsetHeight ?? 0) * position.scrollRatio - 8);
      }
    };
    alignScroll();
    let released = false;
    let fallbackTimer: number | null = null;
    const release = () => {
      if (released) return;
      released = true;
      if (fallbackTimer !== null) {
        window.clearTimeout(fallbackTimer);
        fallbackTimer = null;
      }
      imageLoadRef.current = null;
      alignScroll();
      pendingImagesRef.current = false;
      setPendingImages(false);
      setRestored(true);
    };
    const settleImages = () => {
      const images = Array.from(element.querySelectorAll('img')).filter(image => {
        if (!image.getAttribute('src')) return false;
        if (mode === 'paginated') return true;
        const rect = image.getBoundingClientRect();
        const viewport = element.getBoundingClientRect();
        return rect.bottom > viewport.top - viewport.height && rect.top < viewport.bottom + viewport.height;
      });
      if (images.some(image => !image.complete)) {
        imageLoadRef.current = settleImages;
        if (fallbackTimer === null) {
          fallbackTimer = window.setTimeout(release, 300);
        }
        return;
      }
      release();
    };
    settleImages();
    return () => {
      if (fallbackTimer !== null) window.clearTimeout(fallbackTimer);
      if (imageLoadRef.current === settleImages) imageLoadRef.current = null;
    };
  }, [chapter, mode, pageRatio, position.scrollRatio, restored]);

  useEffect(() => {
    if (panel === 'toc') {
      tocTitleRef.current?.focus();
    } else if (panel === 'appearance') {
      appearanceTitleRef.current?.focus();
    }
  }, [panel]);

  useEffect(() => {
    if (panel === 'toc' && drawerTab === 'toc') {
      currentTocRowRef.current?.scrollIntoView?.({ block: 'center' });
    }
  }, [panel, drawerTab]);

  useEffect(() => {
    if (!panel && lightboxIndex === null) return;
    const keydown = (event: KeyboardEvent) => { if (event.key === 'Escape') { setPanel(null); setLightboxIndex(null); if (panel === 'toc') tocTriggerRef.current?.focus(); if (panel === 'settings') settingsTriggerRef.current?.focus(); } };
    window.addEventListener('keydown', keydown);
    return () => window.removeEventListener('keydown', keydown);
  }, [lightboxIndex, panel]);

  const goTo = (nextIndex: number, ratio = 0) => {
    const target = chapters[Math.max(0, Math.min(chapters.length - 1, nextIndex))];
    if (!target) return;
    setPosition({ chapterId: target.id, scrollRatio: ratio }); setRestored(false); setPanel(null); setQuery(''); setToolbarVisible(false); reportedRef.current = '';
  };
  const switchMode = (next: ReaderMode) => {
    if (next === mode) return;
    pendingImagesRef.current = true; setPendingImages(true);
    try { localStorage.setItem(MODE_KEY, next); } catch { /* Mode still works for this visit. */ }
    setMode(next); setToolbarVisible(false); setPanel(null); setRestored(false);
    if (settings.readerMode !== next) {
      onSettingsChange({ ...settings, readerMode: next });
    }
  };
  const handleSettingsChange = (next: ReadingSettings) => {
    if (next.readerMode !== mode) {
      pendingImagesRef.current = true;
      setPendingImages(true);
      try { localStorage.setItem(MODE_KEY, next.readerMode); } catch { /* Mode still works for this visit. */ }
      setMode(next.readerMode);
      setRestored(false);
    }
    onSettingsChange(next);
  };
  const turnPage = (direction: number) => {
    if (mode !== 'paginated' || !pages.length) return;
    const targetPage = pageIndex + direction;
    if (targetPage >= 0 && targetPage < pages.length) setPosition({ ...position, scrollRatio: pages[targetPage].startRatio });
    else goTo(index + direction);
  };
  const chapterImageCounts = useMemo(() => buildWebChapterImageCounts(chapters), [chapters]);
  const illustrations = useMemo(() => buildWebIllustrations(chapters), [chapters]);
  const filtered = useMemo(
    () => filterAndOrderWebCatalog(chapters, chapterImageCounts, query, tocOnlyImages, tocReversed),
    [chapters, chapterImageCounts, query, tocOnlyImages, tocReversed],
  );
  const totalImages = illustrations.length;
  const openLightbox = (img: ReaderImage) => {
    const idx = illustrations.findIndex((it) => it.src === img.src && it.chapterIndex === index);
    const fallback = idx >= 0 ? idx : illustrations.findIndex((it) => it.src === img.src);
    setLightboxIndex(fallback >= 0 ? fallback : 0);
  };
  if (!chapters.length || !chapter) return <main className="reader-screen reader-theme-day" data-testid="reader-screen"><div className="reader-error" role="alert"><h1>无法打开这本书</h1><p>未找到正文，请返回书库后重新导入。</p><button className="reader-primary-button" type="button" onClick={onBack}>返回书库</button></div></main>;

  const imageErrorNodes = [...imageErrors].map(src => <div key={src} className="reader-image-error" role="alert" data-testid="reader-image-error"><span>图片加载失败：{src}</span><button type="button" data-testid="reader-image-retry" onClick={() => { setImageErrors(previous => { const next = new Set(previous); next.delete(src); return next; }); setImageRetryKey(value => value + 1); }}>重新加载图片</button></div>);
  const markdown = (content: string) => <Markdown content={content} onImage={openLightbox} onImageError={src => setImageErrors(previous => new Set(previous).add(src))} retryKey={imageRetryKey} />;

  const readerFontCss = settings.fontFamily === 'serif'
    ? '"Songti SC","SimSun","Noto Serif CJK SC",serif'
    : 'system-ui,"Microsoft YaHei",sans-serif';

  const app = resolveAppearanceSettings(settings);
  const readerPalette = resolvePalette(settings, true);
  const dynamicVars = buildAppearanceStyleVars(settings, 'reader');

  const applyCustomPreset = (slot: CustomThemePreset) => {
    handleSettingsChange({
      ...settings,
      theme: 'custom',
      customBgColor: slot.bgHex,
      customTextColor: slot.textHex,
      accentColor: slot.accentHex,
      bgTexture: slot.texture,
    });
  };

  const selectThemeAndTrack = (nextTheme: ReaderTheme) => {
    if (readerPalette.isDark) {
      setLastDarkTheme(settings.theme);
    } else {
      setLastLightTheme(settings.theme);
    }
    handleSettingsChange({ ...settings, theme: nextTheme });
  };

  return <main
    className={`reader-screen reader-theme-${settings.theme}`}
    data-testid="reader-screen"
    data-is-dark={readerPalette.isDark ? 'true' : 'false'}
    data-icon-style={app.iconStyle}
    data-button-style={app.buttonStyle}
    data-icon-tint={app.iconTintMode}
    data-bg-texture={readerPalette.effectiveTexture}
    style={{
      ...dynamicVars,
      '--reader-font-size': `${settings.fontSize}px`,
      '--reader-line-height': settings.lineHeight,
      '--reader-indent': settings.firstLineIndent ? '2em' : '0',
      '--reader-para-gap': `${settings.paragraphSpacing}px`,
      '--reader-margin-x': `${settings.horizontalMargin}px`,
      '--reader-font-family': readerFontCss,
    } as CSSProperties}
  >
    <header className="reader-toolbar" data-testid="reader-toolbar" hidden={!toolbarVisible}>
      <button type="button" className="reader-icon-button anim-trigger" onClick={onBack} aria-label="返回书库" data-testid="reader-back"><Icon name="arrow" size={20} /></button>
      <div className="reader-toolbar-title"><strong data-testid="reader-book-title">{book.title}</strong><span>{index + 1} / {chapters.length}</span></div>
      <div className="reader-mode-switch" role="group" aria-label="阅读模式"><button type="button" aria-pressed={mode === 'paginated'} onClick={() => switchMode('paginated')}>分页</button><button type="button" aria-pressed={mode === 'scroll'} onClick={() => switchMode('scroll')}>滚动</button></div>
      <button ref={tocTriggerRef} type="button" className="reader-icon-button anim-trigger" onClick={() => { setPanel('toc'); setToolbarVisible(false); setQuickThemeOpen(false); }} aria-label="打开章节目录" data-testid="reader-toc-button"><Icon name="toc" size={20} /></button>
      <button ref={settingsTriggerRef} type="button" className="reader-icon-button anim-trigger" onClick={() => { setPanel('settings'); setToolbarVisible(false); setQuickThemeOpen(false); }} aria-label="打开阅读设置" data-testid="reader-settings-button"><Icon name="typography" size={20} /></button>
    </header>
    <div className={`reader-scroll reader-mode-${mode}`} onLoadCapture={() => imageLoadRef.current?.()} onErrorCapture={() => imageLoadRef.current?.()} ref={contentRef} data-testid="reader-content" onClick={event => {
      if (window.getSelection()?.toString().trim()) return;
      const target = event.target as HTMLElement | null;
      if (target?.closest('button, a, input, textarea, select, [role="button"]')) return;
      setToolbarVisible(visible => !visible);
    }} onScroll={() => {
      if (!restored || pendingImagesRef.current) return;
      setToolbarVisible(false);
      const element = contentRef.current; if (!element) return;
      if (mode === 'paginated') {
        const ratio = element.scrollHeight <= element.clientHeight ? 1 : element.scrollTop / (element.scrollHeight - element.clientHeight);
        setPosition(previous => ({ ...previous, scrollRatio: readerPositionRatio(pages, pageIndex, ratio) }));
      } else {
        const sections = Array.from(element.querySelectorAll<HTMLElement>('[data-chapter-id]'));
        const top = element.getBoundingClientRect().top;
        let active = sections[0];
        for (const section of sections) if (section.getBoundingClientRect().top <= top + 40) active = section;
        if (active) { const ratio = Math.max(0, Math.min(1, (top - active.getBoundingClientRect().top + 40) / Math.max(1, active.offsetHeight))); setPosition(previous => previous.chapterId === active.dataset.chapterId && Math.abs(previous.scrollRatio - ratio) < 0.0005 ? previous : { chapterId: active.dataset.chapterId!, scrollRatio: ratio }); }
      }
    }}>
      <article className="reader-article">
        {book.isSample && <p className="reader-sample-note">合成样例 · 非用户真实书籍</p>}
        {index === 0 && mode === 'paginated' && <h1 className="reader-book-heading">{book.title}</h1>}
        {mode === 'paginated' ? <>
          <h2 className="reader-chapter-title" data-testid="reader-chapter-title">{chapter.title}</h2>
          <div className="reader-chapter-body" data-testid="reader-chapter-body">{pages[pageIndex]?.content ? markdown(pages[pageIndex].content) : <p data-testid="reader-chapter-empty">本章暂无内容</p>}</div>
          {imageErrorNodes}
          <nav className="reader-chapter-nav" aria-label="章节导航">
            <button type="button" disabled={index === 0 && pageIndex === 0} onClick={() => turnPage(-1)} data-testid="reader-prev-chapter">{index === 0 && pageIndex === 0 ? '已是第一章' : pageIndex > 0 ? '上一页' : '上一章'}</button>
            <span aria-live="polite" data-testid="reader-page-number">{index + 1} / {chapters.length} 章 · {pageIndex + 1} / {Math.max(1, pages.length)} 页</span>
            <button type="button" disabled={index === chapters.length - 1 && pageIndex === pages.length - 1} onClick={() => turnPage(1)} data-testid="reader-next-chapter">{index === chapters.length - 1 && pageIndex === pages.length - 1 ? '已是最后一章' : pageIndex < pages.length - 1 ? '下一页' : '下一章'}</button>
          </nav>
        </> : <div className="reader-scroll-book"><h1 className="reader-book-heading">{book.title}</h1>{chapters.map((item, idx) => <section key={item.id} data-chapter-id={item.id} className="reader-scroll-chapter"><h2 className="reader-chapter-title" data-testid="reader-chapter-title">{item.title}</h2><div className="reader-chapter-body">{markdown(item.content)}</div><p className="reader-scroll-chapter-end">{idx === chapters.length - 1 ? '—— 全书完 ——' : '—— 本章完 ——'}</p></section>)}</div>}
      </article>
    </div>
    <button type="button" className="reader-toolbar-trigger" aria-label={toolbarVisible ? '隐藏阅读工具栏' : '显示阅读工具栏'} onClick={() => setToolbarVisible(visible => !visible)} />
    {toolbarVisible && (
      <section className="reader-bottom-bar" aria-label="快捷控制栏" data-testid="reader-bottom-bar">
        {sliderDraft !== null && chapters[sliderDraft] && (
          <div className="reader-slider-preview" data-testid="reader-slider-preview">
            {chapters[sliderDraft].title} · {chapters.length <= 1 ? 100 : Math.round(((sliderDraft + 1) / chapters.length) * 100)}%
          </div>
        )}
        {quickThemeOpen && (
          <div className="reader-quick-theme-strip" data-testid="reader-quick-theme-strip">
            <button
              type="button"
              className="reader-quick-daynight anim-trigger"
              data-testid="reader-quick-daynight"
              onClick={() => selectThemeAndTrack(toggleQuickDayNight(settings, lastLightTheme, lastDarkTheme))}
              aria-label={readerPalette.isDark ? '一键切换日间' : '一键切换夜间'}
            >
              <Icon name={readerPalette.isDark ? 'sun' : 'moon'} size={16} />
              <span>{readerPalette.isDark ? '日间' : '夜间'}</span>
            </button>
            <div className="reader-quick-swatches" role="list" aria-label="快捷主题选择">
              {THEME_PRESETS.map(preset => (
                <button
                  key={preset.key}
                  type="button"
                  className={`reader-quick-swatch ${settings.theme === preset.key ? 'is-active' : ''}`}
                  data-testid={`reader-quick-theme-${preset.key}`}
                  onClick={() => selectThemeAndTrack(preset.key)}
                >
                  <span className="reader-quick-dot" style={{ background: preset.bg, borderColor: preset.accent }} aria-hidden="true" />
                  <span>{preset.name}</span>
                </button>
              ))}
              {app.customThemes.map(slot => (
                <button
                  key={slot.id}
                  type="button"
                  className={`reader-quick-swatch ${isCustomThemeActive(settings, slot) ? 'is-active' : ''}`}
                  data-testid={`reader-quick-custom-${slot.id}`}
                  onClick={() => applyCustomPreset(slot)}
                >
                  <span className="reader-quick-dot" style={{ background: slot.bgHex, borderColor: slot.accentHex || readerPalette.accent }} aria-hidden="true" />
                  <span>{slot.name}</span>
                </button>
              ))}
            </div>
            <button
              type="button"
              className="reader-quick-more"
              data-testid="reader-more-appearance"
              onClick={() => {
                setQuickThemeOpen(false);
                setToolbarVisible(false);
                setPanel('appearance');
              }}
            >
              更多定制
            </button>
          </div>
        )}
        <div className="reader-bottom-slider-row">
          <button type="button" disabled={index <= 0} onClick={() => goTo(index - 1)} data-testid="reader-bar-prev-chapter"><Icon name="prev" size={14} />上一章</button>
          <input
            type="range"
            min={0}
            max={Math.max(0, chapters.length - 1)}
            value={sliderDraft ?? index}
            disabled={chapters.length <= 1}
            aria-label="章节进度"
            data-testid="reader-chapter-slider"
            onChange={(e) => setSliderDraft(Number(e.target.value))}
            onMouseUp={() => { if (sliderDraft !== null) { goTo(sliderDraft); setSliderDraft(null); } }}
            onTouchEnd={() => { if (sliderDraft !== null) { goTo(sliderDraft); setSliderDraft(null); } }}
            onKeyUp={() => { if (sliderDraft !== null) { goTo(sliderDraft); setSliderDraft(null); } }}
          />
          <button type="button" disabled={index >= chapters.length - 1} onClick={() => goTo(index + 1)} data-testid="reader-bar-next-chapter">下一章<Icon name="next" size={14} /></button>
        </div>
        <div className="reader-bottom-actions">
          <button type="button" className="anim-trigger" onClick={() => { setPanel('toc'); setToolbarVisible(false); setQuickThemeOpen(false); }} data-testid="reader-bar-toc">
            <Icon name="toc" size={18} />
            <span>目录</span>
          </button>
          <button
            type="button"
            aria-expanded={quickThemeOpen}
            className={`anim-trigger${quickThemeOpen ? ' is-active active' : ''}`}
            data-testid="reader-bar-theme"
            onClick={() => setQuickThemeOpen(v => !v)}
          >
            <Icon name="palette" size={18} />
            <span>{getThemeDisplayName(settings.theme)}</span>
          </button>
          <button
            type="button"
            className="anim-trigger"
            data-testid="reader-bar-mode"
            onClick={() => switchMode(mode === 'paginated' ? 'scroll' : 'paginated')}
          >
            <Icon name={mode === 'paginated' ? 'scrollMode' : 'pageMode'} size={18} />
            <span>{mode === 'paginated' ? '切换滚动' : '切换分页'}</span>
          </button>
          <button type="button" className="anim-trigger" onClick={() => { setPanel('settings'); setToolbarVisible(false); setQuickThemeOpen(false); }} data-testid="reader-bar-settings">
            <Icon name="typography" size={18} />
            <span>排版</span>
          </button>
        </div>
      </section>
    )}
    <footer className="reader-progress"><span data-testid="reader-progress-text">第 {index + 1} 章 / 共 {chapters.length} 章 · 已读 {Math.round(progress)}%</span><span>{saveError ? '进度保存失败' : '进度已自动保存'}{totalImages > 0 ? ` · ${totalImages} 张图` : ''}</span></footer>
    {panel === 'toc' && (
      <div className="reader-drawer-overlay" role="presentation" onMouseDown={event => { if (event.target === event.currentTarget) { setPanel(null); tocTriggerRef.current?.focus(); } }}>
        <aside className="reader-drawer" role="dialog" aria-modal="true" aria-labelledby="toc-title" data-testid="toc-sheet">
          <header className="reader-sheet-header">
            <h2 id="toc-title" data-testid="toc-title" tabIndex={-1} ref={tocTitleRef}>{book.title}</h2>
            <button type="button" className="reader-icon-button anim-trigger" onClick={() => { setPanel(null); tocTriggerRef.current?.focus(); }} aria-label="关闭章节目录" data-testid="toc-close"><Icon name="close" size={20} /></button>
          </header>
          <div className="reader-drawer-tabs" role="tablist">
            <button type="button" role="tab" aria-selected={drawerTab === 'toc'} data-testid="drawer-tab-toc" onClick={() => setDrawerTab('toc')}>
              目录（{chapters.length} 章）
            </button>
            <button type="button" role="tab" aria-selected={drawerTab === 'gallery'} data-testid="drawer-tab-gallery" onClick={() => setDrawerTab('gallery')}>
              插图（{totalImages} 张）
            </button>
          </div>
          {drawerTab === 'toc' ? (
            <div className="reader-sheet-body">
              <div className="reader-drawer-search-row">
                <input type="search" className="reader-search" placeholder="搜索章节" aria-label="搜索章节" value={query} onChange={event => setQuery(event.target.value)} data-testid="toc-search-input" />
                {query && <button type="button" className="reader-text-button" onClick={() => setQuery('')} data-testid="toc-clear-search">清除</button>}
              </div>
              <div className="reader-drawer-filters">
                <button type="button" aria-pressed={tocReversed} onClick={() => setTocReversed(v => !v)} data-testid="toc-reverse-btn">
                  {tocReversed ? '倒序' : '正序'}
                </button>
                <button type="button" aria-pressed={tocOnlyImages} onClick={() => setTocOnlyImages(v => !v)} data-testid="toc-only-images-btn">
                  仅看含图
                </button>
                <button type="button" onClick={() => currentTocRowRef.current?.scrollIntoView?.({ block: 'center' })} data-testid="toc-locate-current">
                  定位当前
                </button>
              </div>
              <ol className="reader-toc-list" data-testid="toc-list">
                {filtered.map(item => {
                  const itemIndex = findChapterIndex(chapters, item.id);
                  const imgCount = chapterImageCounts[item.id] ?? 0;
                  const isCurrent = item.id === chapter.id;
                  return (
                    <li key={item.id}>
                      <button
                        type="button"
                        ref={isCurrent ? currentTocRowRef : undefined}
                        aria-current={isCurrent ? 'page' : undefined}
                        onClick={() => goTo(itemIndex)}
                        data-testid={`chapter-row-${item.id}`}
                      >
                        <span className="reader-toc-title-text">{item.title}</span>
                        <span className="reader-toc-meta">
                          {imgCount > 0 && <em className="reader-toc-img-badge" data-testid={`chapter-img-badge-${item.id}`}>{imgCount}图</em>}
                          {isCurrent ? <small data-testid="chapter-current">正在阅读</small> : <small>第 {itemIndex + 1} 章</small>}
                        </span>
                      </button>
                    </li>
                  );
                })}
              </ol>
              {!filtered.length && (
                <div className="reader-empty" data-testid="toc-empty">
                  <p>没有匹配的章节</p>
                  <button type="button" className="reader-text-button" onClick={() => { setQuery(''); setTocOnlyImages(false); }}>清除搜索</button>
                </div>
              )}
            </div>
          ) : (
            <div className="reader-sheet-body" data-testid="drawer-gallery-body">
              {illustrations.length === 0 ? (
                <div className="reader-empty" data-testid="drawer-gallery-empty"><p>本书暂未包含插图</p></div>
              ) : (
                <div className="reader-gallery-groups">
                  {chapters.map((ch) => {
                    const chIlls = illustrations.filter(it => it.chapterId === ch.id);
                    if (!chIlls.length) return null;
                    return (
                      <section key={ch.id} className="reader-gallery-group">
                        <h3>{ch.title}（{chIlls.length}）</h3>
                        <div className="reader-gallery-grid">
                          {chIlls.map(ill => (
                            <GalleryThumb
                              key={`${ill.globalIndex}-${ill.src}`}
                              src={ill.src}
                              alt={ill.alt}
                              onClick={() => { setPanel(null); setLightboxIndex(ill.globalIndex); }}
                            />
                          ))}
                        </div>
                      </section>
                    );
                  })}
                </div>
              )}
            </div>
          )}
        </aside>
      </div>
    )}
    {panel === 'settings' && (
      <ReaderSettings
        settings={{ ...settings, readerMode: mode }}
        onChange={handleSettingsChange}
        onReset={() => {}}
        onClose={() => { setPanel(null); settingsTriggerRef.current?.focus(); }}
        onOpenAppearance={() => setPanel('appearance')}
      />
    )}
    {panel === 'appearance' && (
      <div
        className="reader-overlay reader-overlay-light"
        role="presentation"
        onMouseDown={event => { if (event.target === event.currentTarget) setPanel(null); }}
      >
        <section className="reader-sheet reader-appearance-sheet" role="dialog" aria-modal="true" aria-labelledby="reader-appearance-title" data-testid="reader-appearance-sheet">
          <header className="reader-sheet-header">
            <h2 id="reader-appearance-title" tabIndex={-1} ref={appearanceTitleRef}>外观与自由配色</h2>
            <button type="button" className="reader-icon-button anim-trigger" onClick={() => setPanel(null)} aria-label="关闭外观定制" data-testid="reader-appearance-close"><Icon name="close" size={20} /></button>
          </header>
          <div className="reader-sheet-body">
            <AppearanceStudio settings={settings} onChange={handleSettingsChange} variant="sheet" />
          </div>
        </section>
      </div>
    )}
    {lightboxIndex !== null && (
      <ImageLightbox
        illustrations={illustrations}
        initialIndex={lightboxIndex}
        onClose={() => setLightboxIndex(null)}
        onJumpToChapter={(targetIdx) => goTo(targetIdx)}
      />
    )}
  </main>;
}

function GalleryThumb({ src, alt, onClick }: { src: string; alt: string; onClick: () => void }) {
  const { src: resolved } = useResolvedImage(src);
  return (
    <button type="button" className="reader-gallery-thumb" onClick={onClick} aria-label={`查看插图：${alt}`}>
      <img src={resolved} alt={alt} loading="lazy" />
    </button>
  );
}
