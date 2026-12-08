import { useCallback, useEffect, useLayoutEffect, useMemo, useRef, useState, type CSSProperties } from 'react';
import type { Book, ChapterProgress, ReaderImage, ReadingSettings } from '../types';
import { calculateProgress, findChapterIndex, splitChapters } from '../lib/chapters';
import { extractImages, Markdown } from '../lib/markdown';
import { ReaderSettings } from './ReaderSettings';
import { ImageLightbox } from './ImageLightbox';
import './reader.css';

type Props = {
  book: Book;
  settings: ReadingSettings;
  onSettingsChange: (settings: ReadingSettings) => void;
  onBack: () => void;
  onProgressChange?: (progress: number, currentChapter: number | string) => void;
};

type Panel = 'toc' | 'settings' | null;
const progressKey = (bookId: string) => `yueye:reader:${bookId}`;

function readProgress(book: Book, chapterCount: number): ChapterProgress {
  const fallback = {
    chapterId: `chapter-${Math.min(chapterCount, Math.max(1, Number(book.lastChapterId ?? book.currentChapter ?? 1)))}`,
    scrollRatio: book.lastScrollRatio ?? Math.min(0.99, (book.progress ?? 0) / 100),
  };
  try {
    const saved = JSON.parse(localStorage.getItem(progressKey(book.id)) ?? 'null') as ChapterProgress | null;
    if (saved && /^chapter-\d+$/.test(saved.chapterId) && Number(saved.chapterId.slice(8)) <= chapterCount) {
      return { chapterId: saved.chapterId, scrollRatio: Number.isFinite(saved.scrollRatio) ? Math.max(0, Math.min(1, saved.scrollRatio)) : 0 };
    }
  } catch { /* A damaged progress record falls back to the library position. */ }
  return fallback;
}

export function ReaderView({ book, settings, onSettingsChange, onBack, onProgressChange }: Props) {
  const chapters = useMemo(() => splitChapters(book.content, book.format ?? (book.id.includes('sample') ? 'md' : 'md')), [book.content, book.format, book.id]);
  const [currentId, setCurrentId] = useState(() => readProgress(book, chapters.length).chapterId);
  const [panel, setPanel] = useState<Panel>(null);
  const [toolbarVisible, setToolbarVisible] = useState(false);
  const [query, setQuery] = useState('');
  const [lightbox, setLightbox] = useState<ReaderImage | null>(null);
  const [imageErrors, setImageErrors] = useState<Set<string>>(new Set());
  const [saveError, setSaveError] = useState(false);
  const [restored, setRestored] = useState(false);
  const contentRef = useRef<HTMLDivElement>(null);
  const tocTriggerRef = useRef<HTMLButtonElement>(null);
  const settingsTriggerRef = useRef<HTMLButtonElement>(null);
  const skipRestoreRef = useRef(false);
  const [imageRetryKey, setImageRetryKey] = useState(0);
  const chapter = chapters[findChapterIndex(chapters, currentId)] ?? chapters[0];
  const index = findChapterIndex(chapters, currentId);
  const [scrollRatio, setScrollRatio] = useState(0);

  const onProgressRef = useRef(onProgressChange);
  useEffect(() => { onProgressRef.current = onProgressChange; }, [onProgressChange]);
  const lastReported = useRef('');
  const persist = useCallback((chapterId: string, ratio: number) => {
    try {
      localStorage.setItem(progressKey(book.id), JSON.stringify({ chapterId, scrollRatio: ratio }));
      setSaveError(false);
    } catch { setSaveError(true); }
  }, [book.id]);

  // Restore the saved location only after the browser has laid out the target chapter.
  useLayoutEffect(() => {
    if (restored || !chapter || !contentRef.current) return;
    if (skipRestoreRef.current) {
      skipRestoreRef.current = false;
      contentRef.current.scrollTop = 0;
      setRestored(true);
      return;
    }
    const saved = readProgress(book, chapters.length);
    const ratio = saved.chapterId === chapter.id ? saved.scrollRatio : 0;
    const element = contentRef.current;
    element.scrollTop = Math.max(0, (element.scrollHeight - element.clientHeight) * ratio);
    setRestored(true);
  }, [book, chapter, chapters.length, restored]);

  useEffect(() => {
    if (!restored || !chapter) return;
    const progress = calculateProgress(chapters, { chapterId: chapter.id, scrollRatio });
    const report = `${progress}:${index + 1}`;
    if (report !== lastReported.current) {
      lastReported.current = report;
      onProgressRef.current?.(progress, index + 1);
    }
    persist(chapter.id, scrollRatio);
  }, [chapter, chapters, index, persist, restored, scrollRatio]);

  useEffect(() => {
    if (!panel && !lightbox) return;
    const keydown = (event: KeyboardEvent) => {
      if (event.key === 'Escape') {
        setPanel(null); setLightbox(null);
        if (panel === 'toc') tocTriggerRef.current?.focus();
        if (panel === 'settings') settingsTriggerRef.current?.focus();
      }
    };
    window.addEventListener('keydown', keydown);
    return () => window.removeEventListener('keydown', keydown);
  }, [lightbox, panel]);

  const goTo = (nextIndex: number) => {
    const target = chapters[Math.max(0, Math.min(chapters.length - 1, nextIndex))];
    if (!target) return;
    skipRestoreRef.current = true;
    setCurrentId(target.id); setPanel(null); setQuery(''); setScrollRatio(0); setToolbarVisible(false); setRestored(false);
    contentRef.current?.scrollTo?.({ top: 0 });
    if (contentRef.current) contentRef.current.scrollTop = 0;
    lastReported.current = '';
    requestAnimationFrame(() => { if (contentRef.current) contentRef.current.scrollTop = 0; });
  };

  const filtered = chapters.filter((item) => item.title.toLowerCase().includes(query.trim().toLowerCase()));
  const totalImages = useMemo(() => extractImages(book.content).length, [book.content]);

  if (!chapters.length || !chapter) {
    return <main className="reader-screen reader-theme-day" data-testid="reader-screen"><div className="reader-error" role="alert"><h1>无法打开这本书</h1><p>未找到正文，请返回书库后重新导入。</p><button className="reader-primary-button" type="button" onClick={onBack}>返回书库</button></div></main>;
  }

  return (
    <main className={`reader-screen reader-theme-${settings.theme}`} data-testid="reader-screen" style={{ '--reader-font-size': `${settings.fontSize}px`, '--reader-line-height': settings.lineHeight } as CSSProperties}>
      <header className="reader-toolbar" data-testid="reader-toolbar" hidden={!toolbarVisible}>
        <button type="button" className="reader-icon-button" onClick={onBack} aria-label="返回书库" data-testid="reader-back">←</button>
        <div className="reader-toolbar-title"><strong data-testid="reader-book-title">{book.title}</strong><span>{index + 1} / {chapters.length}</span></div>
        <button ref={tocTriggerRef} type="button" className="reader-icon-button" onClick={() => { setPanel('toc'); setToolbarVisible(false); }} aria-label="打开章节目录" data-testid="reader-toc-button">☷</button>
        <button ref={settingsTriggerRef} type="button" className="reader-icon-button" onClick={() => { setPanel('settings'); setToolbarVisible(false); }} aria-label="打开阅读设置" data-testid="reader-settings-button">Aa</button>
      </header>

      <div className="reader-scroll" ref={contentRef} data-testid="reader-content"
        onClick={(event) => { if (event.target === event.currentTarget) setToolbarVisible((visible) => !visible); }}
        onScroll={() => {
          setToolbarVisible(false);
          const element = contentRef.current;
          if (element) setScrollRatio(element.scrollHeight <= element.clientHeight ? 1 : element.scrollTop / (element.scrollHeight - element.clientHeight));
        }}>
        <article className="reader-article">
          {book.isSample && <p className="reader-sample-note">合成样例 · 非用户真实书籍</p>}
          {index === 0 && <h1 className="reader-book-heading">{book.title}</h1>}
          <h2 className="reader-chapter-title" data-testid="reader-chapter-title">{chapter.title}</h2>
          <div className="reader-chapter-body" data-testid="reader-chapter-body">
            {chapter.content ? <Markdown key={`${chapter.id}-${imageRetryKey}`} content={chapter.content} onImage={setLightbox} onImageError={(src) => setImageErrors((previous) => new Set(previous).add(src))} /> : <p data-testid="reader-chapter-empty">本章暂无内容</p>}
          </div>
          {[...imageErrors].map((src) => <div key={src} className="reader-image-error" role="alert" data-testid="reader-image-error"><span>图片加载失败：{src}</span><button type="button" data-testid="reader-image-retry" onClick={() => { setImageErrors((previous) => { const next = new Set(previous); next.delete(src); return next; }); setImageRetryKey((value) => value + 1); }}>重新加载图片</button></div>)}
          {settings.keepAwake && <p className="reader-awake-note">屏幕常亮已开启（原型仅模拟）</p>}
          <nav className="reader-chapter-nav" aria-label="章节导航">
            <button type="button" disabled={index === 0} onClick={() => goTo(index - 1)} data-testid="reader-prev-chapter">{index === 0 ? '已是第一章' : '上一章'}</button>
            <span aria-live="polite">{index + 1} / {chapters.length} 章</span>
            <button type="button" disabled={index === chapters.length - 1} onClick={() => goTo(index + 1)} data-testid="reader-next-chapter">{index === chapters.length - 1 ? '已是最后一章' : '下一章'}</button>
          </nav>
        </article>
      </div>

      <button type="button" className="reader-toolbar-trigger" aria-label={toolbarVisible ? '隐藏阅读工具栏' : '显示阅读工具栏'} onClick={() => setToolbarVisible((visible) => !visible)} />
      <footer className="reader-progress">
        <span data-testid="reader-progress-text">第 {index + 1} 章 / 共 {chapters.length} 章 · 已读 {Math.round(calculateProgress(chapters, { chapterId: chapter.id, scrollRatio }))}%</span>
        <span>{saveError ? '进度保存失败' : '进度已自动保存'}{totalImages > 0 ? ` · ${totalImages} 张图` : ''}</span>
      </footer>

      {panel === 'toc' && <div className="reader-overlay" role="presentation" onMouseDown={(event) => { if (event.target === event.currentTarget) { setPanel(null); tocTriggerRef.current?.focus(); } }}>
        <section className="reader-sheet" role="dialog" aria-modal="true" aria-labelledby="toc-title" data-testid="toc-sheet">
          <header className="reader-sheet-header"><h2 id="toc-title" data-testid="toc-title" tabIndex={-1} ref={(node) => node?.focus()}>章节目录</h2><button type="button" className="reader-icon-button" onClick={() => { setPanel(null); tocTriggerRef.current?.focus(); }} aria-label="关闭章节目录" data-testid="toc-close">×</button></header>
          <div className="reader-sheet-body">
            <input type="search" className="reader-search" placeholder="搜索章节" aria-label="搜索章节" value={query} onChange={(event) => setQuery(event.target.value)} data-testid="toc-search-input" />
            <ol className="reader-toc-list" data-testid="toc-list">
              {filtered.map((item) => {
                const itemIndex = findChapterIndex(chapters, item.id);
                return <li key={item.id}><button type="button" aria-current={item.id === chapter.id ? 'page' : undefined} onClick={() => goTo(itemIndex)} data-testid={`chapter-row-${item.id}`}><span>{item.title}</span>{item.id === chapter.id ? <small data-testid="chapter-current">正在阅读</small> : <small>第 {itemIndex + 1} 章</small>}</button></li>;
              })}
            </ol>
            {!filtered.length && <div className="reader-empty" data-testid="toc-empty"><p>没有匹配的章节</p><button type="button" className="reader-text-button" onClick={() => setQuery('')}>清除搜索</button></div>}
          </div>
        </section>
      </div>}
      {panel === 'settings' && <ReaderSettings settings={settings} onChange={onSettingsChange} onReset={() => { /* Shared store owns persistence and user feedback. */ }} onClose={() => { setPanel(null); settingsTriggerRef.current?.focus(); }} />}
      {lightbox && <ImageLightbox src={lightbox.src} alt={lightbox.alt} onClose={() => setLightbox(null)} />}
    </main>
  );
}
