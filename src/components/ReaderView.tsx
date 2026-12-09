import { useEffect, useLayoutEffect, useMemo, useRef, useState, type CSSProperties } from 'react';
import type { Book, ReaderImage, ReaderMode, ReadingSettings } from '../types';
import { calculateProgress, findChapterIndex, splitChapters } from '../lib/chapters';
import { extractImages, Markdown } from '../lib/markdown';
import { paginateChapter, paginateReaderPosition, readerPositionRatio } from '../lib/pagination';
import { ReaderSettings } from './ReaderSettings';
import { ImageLightbox } from './ImageLightbox';
import './reader.css';

type Props = { book: Book; settings: ReadingSettings; onSettingsChange: (settings: ReadingSettings) => void; onBack: () => void; onProgressChange?: (progress: number, currentChapter: number | string) => void };
type Panel = 'toc' | 'settings' | null;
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
  const [toolbarVisible, setToolbarVisible] = useState(false);
  const [query, setQuery] = useState('');
  const [lightbox, setLightbox] = useState<ReaderImage | null>(null);
  const [imageErrors, setImageErrors] = useState<Set<string>>(new Set());
  const [imageRetryKey, setImageRetryKey] = useState(0);
  const [saveError, setSaveError] = useState(false);
  const contentRef = useRef<HTMLDivElement>(null);
  const tocTriggerRef = useRef<HTMLButtonElement>(null);
  const settingsTriggerRef = useRef<HTMLButtonElement>(null);
  const positionRef = useRef(position); positionRef.current = position;
  const index = findChapterIndex(chapters, position.chapterId);
  const chapter = chapters[index] ?? chapters[0];
  const pages = useMemo(() => paginateChapter(chapter?.content ?? ''), [chapter?.content]);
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
    if (!panel && !lightbox) return;
    const keydown = (event: KeyboardEvent) => { if (event.key === 'Escape') { setPanel(null); setLightbox(null); if (panel === 'toc') tocTriggerRef.current?.focus(); if (panel === 'settings') settingsTriggerRef.current?.focus(); } };
    window.addEventListener('keydown', keydown);
    return () => window.removeEventListener('keydown', keydown);
  }, [lightbox, panel]);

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
  const filtered = chapters.filter(item => item.title.toLowerCase().includes(query.trim().toLowerCase()));
  const totalImages = useMemo(() => extractImages(book.content).length, [book.content]);
  if (!chapters.length || !chapter) return <main className="reader-screen reader-theme-day" data-testid="reader-screen"><div className="reader-error" role="alert"><h1>无法打开这本书</h1><p>未找到正文，请返回书库后重新导入。</p><button className="reader-primary-button" type="button" onClick={onBack}>返回书库</button></div></main>;

  const imageErrorNodes = [...imageErrors].map(src => <div key={src} className="reader-image-error" role="alert" data-testid="reader-image-error"><span>图片加载失败：{src}</span><button type="button" data-testid="reader-image-retry" onClick={() => { setImageErrors(previous => { const next = new Set(previous); next.delete(src); return next; }); setImageRetryKey(value => value + 1); }}>重新加载图片</button></div>);
  const markdown = (content: string) => <Markdown content={content} onImage={setLightbox} onImageError={src => setImageErrors(previous => new Set(previous).add(src))} retryKey={imageRetryKey} />;

  return <main className={`reader-screen reader-theme-${settings.theme}`} data-testid="reader-screen" style={{ '--reader-font-size': `${settings.fontSize}px`, '--reader-line-height': settings.lineHeight } as CSSProperties}>
    <header className="reader-toolbar" data-testid="reader-toolbar" hidden={!toolbarVisible}>
      <button type="button" className="reader-icon-button" onClick={onBack} aria-label="返回书库" data-testid="reader-back">←</button>
      <div className="reader-toolbar-title"><strong data-testid="reader-book-title">{book.title}</strong><span>{index + 1} / {chapters.length}</span></div>
      <div className="reader-mode-switch" role="group" aria-label="阅读模式"><button type="button" aria-pressed={mode === 'paginated'} onClick={() => switchMode('paginated')}>分页</button><button type="button" aria-pressed={mode === 'scroll'} onClick={() => switchMode('scroll')}>滚动</button></div>
      <button ref={tocTriggerRef} type="button" className="reader-icon-button" onClick={() => { setPanel('toc'); setToolbarVisible(false); }} aria-label="打开章节目录" data-testid="reader-toc-button">☷</button>
      <button ref={settingsTriggerRef} type="button" className="reader-icon-button" onClick={() => { setPanel('settings'); setToolbarVisible(false); }} aria-label="打开阅读设置" data-testid="reader-settings-button">Aa</button>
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
        </> : <div className="reader-scroll-book"><h1 className="reader-book-heading">{book.title}</h1>{chapters.map(item => <section key={item.id} data-chapter-id={item.id} className="reader-scroll-chapter"><h2 className="reader-chapter-title" data-testid="reader-chapter-title">{item.title}</h2><div className="reader-chapter-body">{markdown(item.content)}</div></section>)}</div>}
      </article>
    </div>
    <button type="button" className="reader-toolbar-trigger" aria-label={toolbarVisible ? '隐藏阅读工具栏' : '显示阅读工具栏'} onClick={() => setToolbarVisible(visible => !visible)} />
    <footer className="reader-progress"><span data-testid="reader-progress-text">第 {index + 1} 章 / 共 {chapters.length} 章 · 已读 {Math.round(progress)}%</span><span>{saveError ? '进度保存失败' : '进度已自动保存'}{totalImages > 0 ? ` · ${totalImages} 张图` : ''}</span></footer>
    {panel === 'toc' && <div className="reader-overlay" role="presentation" onMouseDown={event => { if (event.target === event.currentTarget) { setPanel(null); tocTriggerRef.current?.focus(); } }}><section className="reader-sheet" role="dialog" aria-modal="true" aria-labelledby="toc-title" data-testid="toc-sheet"><header className="reader-sheet-header"><h2 id="toc-title" data-testid="toc-title" tabIndex={-1} ref={node => node?.focus()}>章节目录</h2><button type="button" className="reader-icon-button" onClick={() => { setPanel(null); tocTriggerRef.current?.focus(); }} aria-label="关闭章节目录" data-testid="toc-close">×</button></header><div className="reader-sheet-body"><input type="search" className="reader-search" placeholder="搜索章节" aria-label="搜索章节" value={query} onChange={event => setQuery(event.target.value)} data-testid="toc-search-input" /><ol className="reader-toc-list" data-testid="toc-list">{filtered.map(item => { const itemIndex = findChapterIndex(chapters, item.id); return <li key={item.id}><button type="button" aria-current={item.id === chapter.id ? 'page' : undefined} onClick={() => goTo(itemIndex)} data-testid={`chapter-row-${item.id}`}><span>{item.title}</span>{item.id === chapter.id ? <small data-testid="chapter-current">正在阅读</small> : <small>第 {itemIndex + 1} 章</small>}</button></li>; })}</ol>{!filtered.length && <div className="reader-empty" data-testid="toc-empty"><p>没有匹配的章节</p><button type="button" className="reader-text-button" onClick={() => setQuery('')}>清除搜索</button></div>}</div></section></div>}
    {panel === 'settings' && <ReaderSettings settings={{ ...settings, readerMode: mode }} onChange={handleSettingsChange} onReset={() => {}} onClose={() => { setPanel(null); settingsTriggerRef.current?.focus(); }} />}
    {lightbox && <ImageLightbox src={lightbox.src} alt={lightbox.alt} onClose={() => setLightbox(null)} />}
  </main>;
}
