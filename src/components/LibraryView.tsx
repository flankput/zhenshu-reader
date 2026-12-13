import { useEffect, useMemo, useRef, useState } from 'react';
import type { Book, BookSegmentMeta, MergeStats } from '../types';
import type { StagedWebSegment } from '../store';
import { Cover } from './Cover';
import { Dialog, Icon } from './AppShell';

const VIEW_MODE_KEY = 'yueye:library-view-mode';

function readInitialViewMode(): 'gallery' | 'list' {
  try {
    return localStorage.getItem(VIEW_MODE_KEY) === 'list' ? 'list' : 'gallery';
  } catch {
    return 'gallery';
  }
}

export type LibraryViewProps = {
  books: Book[];
  loading?: boolean;
  error?: string;
  cleared?: boolean;
  onOpenBook: (bookId: string) => void;
  onImport: () => void;
  onLoadSamples: () => void;
  onRetry?: () => void;
  onDeleteBook?: (bookId: string) => void;
  onStageLocalFile?: (file: File) => Promise<StagedWebSegment>;
  onAppendSegmentToBook?: (targetBookId: string, staged: StagedWebSegment) => Promise<{ book: Book; stats: MergeStats; duplicate: boolean }>;
  onLoadSegments?: (bookId: string) => Promise<BookSegmentMeta[]>;
  onRemoveSegment?: (bookId: string, segmentId: string) => Promise<Book | null>;
  onDetachSegment?: (bookId: string, segmentId: string) => Promise<{ original: Book; detached: Book }>;
  onMergeTwoBooks?: (sourceBookId: string, targetBookId: string) => Promise<Book>;
  onRenameBook?: (bookId: string, newTitle: string) => void;
  onReorganizeBook?: (bookId: string) => Promise<{ book: Book; beforeChapters: number; afterChapters: number; absorbedChapters: number }>;
};

export function LibraryView({
  books,
  loading,
  error,
  cleared,
  onOpenBook,
  onImport,
  onLoadSamples,
  onRetry,
  onDeleteBook,
  onStageLocalFile,
  onAppendSegmentToBook,
  onLoadSegments,
  onRemoveSegment,
  onDetachSegment,
  onMergeTwoBooks,
  onRenameBook,
  onReorganizeBook,
}: LibraryViewProps) {
  const [searchOpen, setSearchOpen] = useState(false);
  const [query, setQuery] = useState('');
  const [sort, setSort] = useState<'recent' | 'title'>('recent');
  const [sortOpen, setSortOpen] = useState(false);
  const [viewMode, setViewMode] = useState<'gallery' | 'list'>(readInitialViewMode);
  const [detail, setDetail] = useState<Book | null>(null);
  const [deleteOpen, setDeleteOpen] = useState(false);
  const [segmentsOpen, setSegmentsOpen] = useState(false);
  const [segmentsList, setSegmentsList] = useState<BookSegmentMeta[]>([]);
  const [mergeTargetOpen, setMergeTargetOpen] = useState(false);
  const [renameOpen, setRenameOpen] = useState(false);
  const [renameValue, setRenameValue] = useState('');
  const [notice, setNotice] = useState('');
  const searchInputRef = useRef<HTMLInputElement>(null);

  useEffect(() => {
    if (searchOpen) {
      searchInputRef.current?.focus();
    }
  }, [searchOpen]);

  const changeViewMode = (next: 'gallery' | 'list') => {
    setViewMode(next);
    try {
      localStorage.setItem(VIEW_MODE_KEY, next);
    } catch {
      /* ignore storage errors */
    }
  };

  const visible = useMemo(() => {
    const filtered = books.filter(book => book.title.toLowerCase().includes(query.trim().toLowerCase()));
    return sort === 'title'
      ? [...filtered].sort((a, b) => a.title.localeCompare(b.title, 'zh-CN'))
      : [...filtered].sort((a, b) => (b.progress > 0 ? 1 : 0) - (a.progress > 0 ? 1 : 0) || b.addedAt - a.addedAt);
  }, [books, query, sort]);

  const recent = [...books]
    .filter(book => book.progress > 0 && book.status !== 'incomplete')
    .sort((a, b) => b.addedAt - a.addedAt)[0];

  const progressLabel = (book: Book) =>
    book.progress >= 100 ? '已读完' : book.progress > 0 ? `读至 ${Math.round(book.progress)}%` : '尚未开始';

  if (loading) {
    return (
      <main className="page library-page" aria-label="书库" data-testid="library-screen">
        <div className="mobile-top-brand">
          <div className="brand-wordmark"><strong>枕书</strong><span>Zhenshu</span></div>
        </div>
        <div className="page-head-row">
          <div className="page-title-group"><h1>我的书架</h1></div>
        </div>
        <div className="loading-state" data-testid="library-loading" role="status">
          <Icon name="book" />
          <p>正在打开书库…</p>
          <div className="skeleton-grid" aria-hidden="true">
            {[1, 2, 3, 4].map(i => <div className="skeleton-book" key={i} />)}
          </div>
        </div>
      </main>
    );
  }

  if (error) {
    return (
      <main className="page library-page" aria-label="书库" data-testid="library-screen">
        <div className="mobile-top-brand">
          <div className="brand-wordmark"><strong>枕书</strong><span>Zhenshu</span></div>
        </div>
        <div className="page-head-row">
          <div className="page-title-group"><h1>我的书架</h1></div>
        </div>
        <div className="state-card error-card" role="alert" data-testid="global-error">
          <span className="state-icon"><Icon name="warning" size={28} /></span>
          <h2>暂时打不开书库</h2>
          <p>{error}。你的本地数据没有被删除，可以重试。</p>
          <button className="button primary" data-testid="retry-global" onClick={onRetry}>重新打开</button>
        </div>
      </main>
    );
  }

  return (
    <main className="page library-page" aria-label="书库" data-testid="library-screen">
      <header className="mobile-top-brand">
        <span className="brand-wordmark" data-testid="library-title"><strong>枕书</strong><span>Zhenshu</span></span>
        <button className="avatar" aria-label="个人资料（原型）" onClick={onImport} data-testid="profile-avatar">我</button>
      </header>

      <div className="page-head-row">
        <div className="page-title-group">
          <h1 data-testid="library-page-title">我的书架</h1>
          <span>{visible.length} 本离线可读</span>
        </div>
        <div className="toolbar-group">
          <button
            type="button"
            className={`icon-button anim-trigger${searchOpen ? ' active' : ''}`}
            aria-label="搜索书籍"
            aria-expanded={searchOpen}
            data-testid="library-search-button"
            onClick={() => {
              setSearchOpen(prev => !prev);
              setSortOpen(false);
              if (searchOpen) setQuery('');
            }}
          >
            <Icon name="search" size={18} />
          </button>
          <button
            type="button"
            className={`icon-button anim-trigger${sortOpen ? ' active' : ''}`}
            aria-label="排序书籍"
            aria-expanded={sortOpen}
            data-testid="library-sort-button"
            onClick={() => setSortOpen(prev => !prev)}
          >
            <Icon name="sort" size={18} />
          </button>
          <div className="view-switch" role="group" aria-label="视图切换" data-testid="library-view-switch">
            <button
              type="button"
              className={`anim-trigger${viewMode === 'gallery' ? ' active' : ''}`}
              aria-label="画廊视图"
              aria-pressed={viewMode === 'gallery'}
              data-testid="library-view-gallery"
              onClick={() => changeViewMode('gallery')}
            >
              <Icon name="gridView" size={16} />
            </button>
            <button
              type="button"
              className={`anim-trigger${viewMode === 'list' ? ' active' : ''}`}
              aria-label="清单视图"
              aria-pressed={viewMode === 'list'}
              data-testid="library-view-list"
              onClick={() => changeViewMode('list')}
            >
              <Icon name="listView" size={16} />
            </button>
          </div>
        </div>

        {sortOpen && (
          <>
            <div className="sort-dismiss" aria-hidden="true" onClick={() => setSortOpen(false)} />
            <div className="sort-menu" role="menu" aria-label="排序方式" data-testid="library-sort-menu">
              <button
                type="button"
                role="menuitemradio"
                aria-checked={sort === 'recent'}
                className={`anim-trigger${sort === 'recent' ? ' selected' : ''}`}
                data-testid="sort-menu-recent"
                onClick={() => { setSort('recent'); setSortOpen(false); }}
              >
                <span>最近阅读</span>
                {sort === 'recent' && <Icon name="check" size={16} />}
              </button>
              <button
                type="button"
                role="menuitemradio"
                aria-checked={sort === 'title'}
                className={`anim-trigger${sort === 'title' ? ' selected' : ''}`}
                data-testid="sort-menu-book-title"
                onClick={() => { setSort('title'); setSortOpen(false); }}
              >
                <span>按书名</span>
                {sort === 'title' && <Icon name="check" size={16} />}
              </button>
            </div>
          </>
        )}
      </div>

      <div className={`search-wrap${searchOpen ? ' open' : ''}`} aria-hidden={!searchOpen}>
        <div className="search-inner">
          <label className="search-field anim-trigger">
            <Icon name="search" size={17} />
            <input
              ref={searchInputRef}
              value={query}
              onChange={e => setQuery(e.target.value)}
              placeholder="搜索书架中的书名…"
              aria-label="搜索书籍"
              tabIndex={searchOpen ? 0 : -1}
              data-testid="library-search-input"
            />
            {query && (
              <button
                type="button"
                className="icon-button compact anim-trigger"
                aria-label="清除搜索"
                tabIndex={searchOpen ? 0 : -1}
                data-testid="clear-search"
                onClick={() => setQuery('')}
              >
                <Icon name="close" size={16} />
              </button>
            )}
          </label>
        </div>
      </div>

      {notice && (
        <div className="inline-alert" role="status" style={{ marginBottom: 16 }}>
          <span>{notice}</span>
          <button type="button" className="text-button" onClick={() => setNotice('')}>知道了</button>
        </div>
      )}

      {!query && recent && (
        <section className="continue-card continue-strip anim-trigger" aria-label="继续阅读" data-testid="continue-card">
          <div className="continue-left">
            <Cover book={recent} size="mini" decorative />
            <div className="continue-info">
              <h2>{recent.title}</h2>
              <p>上次读至第 {recent.currentChapter ?? 1} 章 · 共 {recent.chapterCount ?? '—'} 章</p>
              <div className="progress-inline">
                <div
                  className="progress-track"
                  role="progressbar"
                  aria-label={`《${recent.title}》阅读进度`}
                  aria-valuenow={Math.round(recent.progress)}
                  aria-valuemin={0}
                  aria-valuemax={100}
                >
                  <i style={{ width: `${recent.progress}%` }} />
                </div>
                <span className="progress-pct">{Math.round(recent.progress)}%</span>
              </div>
            </div>
          </div>
          <button
            type="button"
            className="button primary continue-cta anim-trigger"
            aria-label={`继续阅读《${recent.title}》`}
            data-testid="continue-button"
            onClick={() => onOpenBook(recent.id)}
          >
            <span className="continue-cta-text">继续阅读</span>
            <Icon name="chevron" size={16} />
          </button>
        </section>
      )}

      {books.length === 0 ? (
        <div className="empty-state" data-testid="library-empty">
          <div className="empty-art anim-trigger" aria-hidden="true">
            <Icon name="book" size={40} />
          </div>
          <h2>{cleared ? '已清空样例数据' : '书库还是空的'}</h2>
          <p>{cleared ? '书籍、进度和偏好都已移除。你可以重新载入合成样例，或导入一本自己的书。' : '把想读的 TXT、Markdown、DOCX 或 PDF 放进来，整本离线保存在本机。'}</p>
          <div className="empty-actions">
            <button className="button primary" data-testid="import-first-book" onClick={onImport}>导入第一本书</button>
            <button className="button secondary" data-testid="load-sample-books" onClick={onLoadSamples}>载入样例书籍</button>
          </div>
          <p className="microcopy">当前为离线阅读工作台 · 样例均为合成内容</p>
        </div>
      ) : visible.length === 0 ? (
        <div className="empty-state compact-empty" data-testid="library-search-empty">
          <Icon name="search" size={32} />
          <h2>没有找到这本书</h2>
          <p>换个书名关键词试试。</p>
          <button className="button secondary" data-testid="library-search-clear-empty" onClick={() => setQuery('')}>清除搜索</button>
        </div>
      ) : (
        <>
          {viewMode === 'gallery' ? (
            <div className="book-grid book-gallery-grid" role="list" data-testid="library-grid">
              {visible.map(book => (
                <article className="book-item book-card" role="listitem" key={book.id} data-testid="book-card">
                  <button
                    type="button"
                    className="book-open"
                    aria-label={`阅读《${book.title}》`}
                    data-testid={`book-card-${book.id}`}
                    disabled={book.status === 'incomplete'}
                    onClick={() => onOpenBook(book.id)}
                  >
                    <Cover book={book} decorative />
                    {!book.cover && <span className="fallback-label sr-only" data-testid="book-cover-fallback">无封面 · 标题封面</span>}
                    <div className="book-meta-block">
                      <span className="book-title" data-testid="book-title">{book.title}</span>
                      <span className="book-status" data-testid={`book-progress-${book.id}`}>
                        {book.status === 'incomplete' ? '未完成 · 请重新导入' : `${progressLabel(book)} · ${book.chapterCount ?? '—'} 章`}
                      </span>
                    </div>
                  </button>
                  {(onDeleteBook || onRenameBook || onLoadSegments) && (
                    <button
                      type="button"
                      className="book-more book-more-btn anim-trigger"
                      aria-label={`《${book.title}》的更多操作`}
                      data-testid="book-more-button"
                      onClick={() => setDetail(book)}
                    >
                      <Icon name="more" size={17} />
                    </button>
                  )}
                </article>
              ))}
            </div>
          ) : (
            <div className="book-list-table" role="list" data-testid="library-list">
              {visible.map(book => (
                <article className="book-list-row" role="listitem" key={book.id} data-testid="book-card">
                  <button
                    type="button"
                    className="book-list-open"
                    aria-label={`阅读《${book.title}》`}
                    data-testid={`book-card-${book.id}`}
                    disabled={book.status === 'incomplete'}
                    onClick={() => onOpenBook(book.id)}
                  >
                    <Cover book={book} size="spine" decorative />
                    {!book.cover && <span className="sr-only" data-testid="book-cover-fallback">无封面 · 标题封面</span>}
                    <div className="book-list-info">
                      <span className="book-list-title" data-testid="book-title">{book.title}</span>
                      <span className="book-list-meta">
                        <span className="format-tag">{(book.format ?? 'TXT').toUpperCase()}</span>
                        <span>共 {book.chapterCount ?? '—'} 章</span>
                        <span>·</span>
                        <span data-testid={`book-progress-${book.id}`}>
                          {book.status === 'incomplete' ? '未完成 · 请重新导入' : progressLabel(book)}
                        </span>
                      </span>
                    </div>
                    <div className="list-progress-box" aria-hidden="true">
                      <div className="progress-track"><i style={{ width: `${Math.round(book.progress)}%` }} /></div>
                      <span className="progress-pct">{Math.round(book.progress)}%</span>
                    </div>
                  </button>
                  {(onDeleteBook || onRenameBook || onLoadSegments) && (
                    <button
                      type="button"
                      className="book-more-btn anim-trigger"
                      aria-label={`《${book.title}》的更多操作`}
                      data-testid="book-more-button"
                      onClick={() => setDetail(book)}
                    >
                      <Icon name="more" size={17} />
                    </button>
                  )}
                </article>
              ))}
            </div>
          )}
          <p className="shelf-note anim-trigger">
            <Icon name="check" size={14} /> 已保存到本机 · 无需联网即可阅读
          </p>
        </>
      )}

      {detail && (
        <>
          <div className="sheet-layer">
            <div className="sheet-backdrop" onClick={() => setDetail(null)} aria-hidden="true" />
            <section className="bottom-sheet" role="dialog" aria-modal="true" aria-label={`《${detail.title}》的详情`} data-testid="book-detail-sheet">
              <div className="sheet-handle" />
              <div className="sheet-title-row">
                <h2>《{detail.title}》的详情</h2>
                <button className="icon-button anim-trigger" aria-label="关闭详情" onClick={() => setDetail(null)}>
                  <Icon name="close" size={18} />
                </button>
              </div>
              <div className="detail-body">
                <Cover book={detail} size="mini" />
                <dl>
                  <div><dt>格式</dt><dd>{detail.format?.toUpperCase() ?? 'TXT'}</dd></div>
                  <div><dt>章节</dt><dd>{detail.chapterCount ?? '—'} 章 · {(detail.segments?.length ?? 1)} 份分段</dd></div>
                  <div><dt>状态</dt><dd>已保存到本机</dd></div>
                  <div><dt>进度</dt><dd>{progressLabel(detail)}</dd></div>
                </dl>
              </div>
              <button className="button primary full" data-testid="book-detail-read" onClick={() => { onOpenBook(detail.id); setDetail(null); }}>
                继续阅读《{detail.title}》
              </button>
              {onStageLocalFile && onAppendSegmentToBook && (
                <label className="button secondary full" style={{ textAlign: 'center', cursor: 'pointer' }}>
                  追加章节
                  <input
                    type="file"
                    multiple
                    accept=".txt,.md,.markdown,.pdf,.docx"
                    style={{ display: 'none' }}
                    onChange={async e => {
                      const files = e.target.files ? Array.from(e.target.files) : [];
                      e.target.value = '';
                      if (!files.length) return;
                      let added = 0;
                      for (const f of files) {
                        const staged = await onStageLocalFile(f);
                        const res = await onAppendSegmentToBook(detail.id, staged);
                        if (!res.duplicate) added += res.stats.added;
                        setDetail(res.book);
                      }
                      setNotice(`已向《${detail.title}》追加章节（新增 ${added} 章）`);
                    }}
                  />
                </label>
              )}
              {onLoadSegments && (
                <button
                  type="button"
                  className="button secondary full"
                  data-testid="book-detail-segments"
                  onClick={async () => {
                    const list = await onLoadSegments(detail.id);
                    setSegmentsList(list);
                    setSegmentsOpen(true);
                  }}
                >
                  分段管理 ({detail.segments?.length ?? 1})
                </button>
              )}
              {onMergeTwoBooks && books.length >= 2 && (
                <button type="button" className="button secondary full" data-testid="book-detail-merge" onClick={() => setMergeTargetOpen(true)}>
                  合并到其他书
                </button>
              )}
              {onRenameBook && (
                <button type="button" className="button secondary full" data-testid="book-detail-rename" onClick={() => { setRenameValue(detail.title); setRenameOpen(true); }}>
                  重命名书籍
                </button>
              )}
              {onDeleteBook && (
                <button className="button danger-outline full" data-testid="book-detail-delete" onClick={() => setDeleteOpen(true)}>
                  删除《{detail.title}》
                </button>
              )}
            </section>
          </div>

          {deleteOpen && (
            <Dialog
              title={`删除《${detail.title}》？`}
              testId="delete-dialog"
              onClose={() => setDeleteOpen(false)}
              confirmLabel="确认删除"
              danger
              onConfirm={() => { onDeleteBook?.(detail.id); setDeleteOpen(false); setDetail(null); }}
            >
              <p>书籍和它的阅读进度会从此书库移除。此操作无法撤销。</p>
            </Dialog>
          )}

          {segmentsOpen && (
            <Dialog title={`分段管理 · 《${detail.title}》`} testId="segments-dialog" onClose={() => setSegmentsOpen(false)}>
              <div style={{ display: 'flex', flexDirection: 'column', gap: 8 }}>
                {segmentsList.map(seg => (
                  <div key={seg.id} style={{ padding: 10, borderRadius: 8, background: 'var(--surface-card)', border: '1px solid var(--line)' }}>
                    <strong>{seg.sourceName}</strong>
                    <div style={{ fontSize: 12, color: 'var(--muted)' }}>{seg.format.toUpperCase()} · {seg.chapterCount} 章（{seg.firstChapterTitle} … {seg.lastChapterTitle}）</div>
                    {segmentsList.length > 1 && (
                      <div style={{ display: 'flex', gap: 8, marginTop: 6 }}>
                        {onDetachSegment && (
                          <button type="button" className="text-button" onClick={async () => {
                            const { original, detached } = await onDetachSegment(detail.id, seg.id);
                            setDetail(original);
                            setSegmentsList(await onLoadSegments!(detail.id));
                            setNotice(`已拆出新书《${detached.title}》`);
                          }}>拆为新书</button>
                        )}
                        {onRemoveSegment && (
                          <button type="button" className="danger-text-button" onClick={async () => {
                            const updated = await onRemoveSegment(detail.id, seg.id);
                            if (updated) {
                              setDetail(updated);
                              setSegmentsList(await onLoadSegments!(detail.id));
                              setNotice(`已删除分段，剩余 ${updated.chapterCount} 章`);
                            }
                          }}>删除</button>
                        )}
                      </div>
                    )}
                  </div>
                ))}
                {onReorganizeBook && (
                  <button
                    type="button"
                    className="button secondary full"
                    data-testid="book-reorganize-btn"
                    onClick={async () => {
                      const res = await onReorganizeBook(detail.id);
                      setDetail(res.book);
                      if (onLoadSegments) setSegmentsList(await onLoadSegments(detail.id));
                      setNotice(
                        res.absorbedChapters > 0
                          ? `已重整：吸收 ${res.absorbedChapters} 个游离插图章，现共 ${res.afterChapters} 章`
                          : `已完成章节与插图重整（共 ${res.afterChapters} 章）`
                      );
                    }}
                  >
                    重整章节与插图
                  </button>
                )}
              </div>
            </Dialog>
          )}

          {mergeTargetOpen && onMergeTwoBooks && (
            <Dialog title={`保留源书，将《${detail.title}》合并到…`} testId="merge-book-dialog" onClose={() => setMergeTargetOpen(false)}>
              <div style={{ display: 'flex', flexDirection: 'column', gap: 6 }}>
                {books.filter(b => b.id !== detail.id).map(target => (
                  <button key={target.id} type="button" className="button secondary full" onClick={async () => {
                    const merged = await onMergeTwoBooks(detail.id, target.id);
                    setMergeTargetOpen(false);
                    setDetail(null);
                    setNotice(`已合并到《${merged.title}》（共 ${merged.chapterCount} 章），源书和记录已保留`);
                  }}>
                    {target.title}（{target.chapterCount ?? 0} 章）
                  </button>
                ))}
                {onReorganizeBook && (
                  <button
                    type="button"
                    className="button secondary full"
                    data-testid="book-reorganize-btn"
                    onClick={async () => {
                      const res = await onReorganizeBook(detail.id);
                      setDetail(res.book);
                      if (onLoadSegments) setSegmentsList(await onLoadSegments(detail.id));
                      setNotice(
                        res.absorbedChapters > 0
                          ? `已重整：吸收 ${res.absorbedChapters} 个游离插图章，现共 ${res.afterChapters} 章`
                          : `已完成章节与插图重整（共 ${res.afterChapters} 章）`
                      );
                    }}
                  >
                    重整章节与插图
                  </button>
                )}
              </div>
            </Dialog>
          )}

          {renameOpen && onRenameBook && (
            <Dialog
              title="重命名书籍"
              testId="rename-book-dialog"
              onClose={() => setRenameOpen(false)}
              confirmLabel="保存"
              confirmDisabled={!renameValue.trim()}
              onConfirm={() => {
                onRenameBook(detail.id, renameValue);
                setDetail({ ...detail, title: renameValue.trim() });
                setRenameOpen(false);
                setNotice(`已重命名为《${renameValue.trim()}》`);
              }}
            >
              <input value={renameValue} onChange={e => setRenameValue(e.target.value)} placeholder="输入新书名" aria-label="新书名" style={{ width: '100%', padding: 8 }} />
            </Dialog>
          )}
        </>
      )}
    </main>
  );
}
