import { useMemo, useState } from 'react';
import type { Book } from '../types';
import { Cover } from './Cover';
import { Dialog, Icon } from './AppShell';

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
};

export function LibraryView({ books, loading, error, cleared, onOpenBook, onImport, onLoadSamples, onRetry, onDeleteBook }: LibraryViewProps) {
  const [searchOpen, setSearchOpen] = useState(false);
  const [query, setQuery] = useState('');
  const [sort, setSort] = useState<'recent' | 'title'>('recent');
  const [sortOpen, setSortOpen] = useState(false);
  const [detail, setDetail] = useState<Book | null>(null);
  const [deleteOpen, setDeleteOpen] = useState(false);
  const visible = useMemo(() => {
    const filtered = books.filter(book => book.title.toLowerCase().includes(query.trim().toLowerCase()));
    return sort === 'title' ? [...filtered].sort((a, b) => a.title.localeCompare(b.title, 'zh-CN')) : [...filtered].sort((a, b) => (b.progress > 0 ? 1 : 0) - (a.progress > 0 ? 1 : 0) || b.addedAt - a.addedAt);
  }, [books, query, sort]);
  const recent = [...books].filter(book => book.progress > 0 && book.status !== 'incomplete').sort((a, b) => b.addedAt - a.addedAt)[0];
  const progressLabel = (book: Book) => book.progress >= 100 ? '已读完' : book.progress > 0 ? `读至 ${Math.round(book.progress)}%` : '尚未开始';

  if (loading) return <main className="page" aria-label="书库" data-testid="library-screen"><div className="brand-row"><span className="brand">阅页</span><span className="avatar">我</span></div><h1>我的书架</h1><div className="loading-state" data-testid="library-loading" role="status"><Icon name="book" /><p>正在打开书库…</p><div className="skeleton-grid" aria-hidden="true">{[1, 2, 3, 4].map(i => <div className="skeleton-book" key={i} />)}</div></div></main>;
  if (error) return <main className="page" aria-label="书库" data-testid="library-screen"><div className="brand-row"><span className="brand">阅页</span><span className="avatar">我</span></div><h1>我的书架</h1><div className="state-card error-card" role="alert" data-testid="global-error"><span className="state-icon"><Icon name="warning" size={28} /></span><h2>暂时打不开书库</h2><p>{error}。你的本地数据没有被删除，可以重试。</p><button className="button primary" data-testid="retry-global" onClick={onRetry}>重新打开</button></div></main>;

  return (
    <main className="page library-page" aria-label="书库" data-testid="library-screen">
      <header className="brand-row"><span className="brand" data-testid="library-title">阅页</span><button className="avatar" aria-label="个人资料（原型）" onClick={onImport} data-testid="profile-avatar">我</button></header>
      <div className="page-heading"><h1 data-testid="library-page-title">我的书架</h1><div className="heading-actions"><button className="icon-button" aria-label="搜索书籍" data-testid="library-search-button" onClick={() => { setSearchOpen(!searchOpen); if (searchOpen) setQuery(''); }}><Icon name="search" /></button><button className="icon-button" aria-label="排序书籍" aria-expanded={sortOpen} data-testid="library-sort-button" onClick={() => setSortOpen(!sortOpen)}><Icon name="sort" /></button></div></div>
      {searchOpen && <label className="search-field"><Icon name="search" size={18} /><input autoFocus value={query} onChange={e => setQuery(e.target.value)} placeholder="搜索书名" aria-label="搜索书籍" data-testid="library-search-input" />{query && <button className="icon-button compact" aria-label="清除搜索" data-testid="clear-search" onClick={() => setQuery('')}><Icon name="close" size={16} /></button>}</label>}
      {sortOpen && <><div className="sort-dismiss" aria-hidden="true" onClick={() => setSortOpen(false)} /><div className="sort-menu" role="menu" aria-label="排序方式" data-testid="library-sort-menu"><button role="menuitemradio" aria-checked={sort === 'recent'} data-testid="sort-menu-recent" onClick={() => { setSort('recent'); setSortOpen(false); }}>最近阅读 {sort === 'recent' && <Icon name="check" size={16} />}</button><button role="menuitemradio" aria-checked={sort === 'title'} data-testid="sort-menu-book-title" onClick={() => { setSort('title'); setSortOpen(false); }}>按书名 {sort === 'title' && <Icon name="check" size={16} />}</button></div></>}

      {!query && recent && <section className="continue-card" aria-label="继续阅读" data-testid="continue-card"><Cover book={recent} size="mini" decorative /><div className="continue-info"><span className="eyebrow">上次读到 · 第 {recent.currentChapter ?? 1} 章</span><h2>{recent.title}</h2><p>{recent.description ?? '接着上次的位置，安静读一会儿。'}</p><div className="progress-track" role="progressbar" aria-label={`《${recent.title}》阅读进度`} aria-valuenow={Math.round(recent.progress)} aria-valuemin={0} aria-valuemax={100}><i style={{ width: `${recent.progress}%` }} /></div></div><button className="continue-hit" aria-label={`继续阅读《${recent.title}》`} data-testid="continue-button" onClick={() => onOpenBook(recent.id)}><span>继续阅读</span><Icon name="chevron" size={18} /></button></section>}

      {books.length === 0 ? <div className="empty-state" data-testid="library-empty"><div className="empty-art" aria-hidden="true"><Icon name="book" size={44} /><span /></div><h2>{cleared ? '已清空样例数据' : '书库还是空的'}</h2><p>{cleared ? '书籍、进度和偏好都已移除。你可以重新载入合成样例，或导入一本自己的书。' : '把想读的 TXT 或 Markdown 放进来，整本离线保存在本机。'}</p><div className="empty-actions"><button className="button primary" data-testid="import-first-book" onClick={onImport}>导入第一本书</button><button className="button secondary" data-testid="load-sample-books" onClick={onLoadSamples}>载入样例书籍</button></div><p className="microcopy">当前为浏览器原型 · 样例均为合成内容</p></div> : visible.length === 0 ? <div className="empty-state compact-empty" data-testid="library-search-empty"><Icon name="search" size={32} /><h2>没有找到这本书</h2><p>换个书名关键词试试。</p><button className="button secondary" data-testid="library-search-clear-empty" onClick={() => setQuery('')}>清除搜索</button></div> : <>
        <div className="section-heading"><h2>全部书籍</h2><span>{visible.length} 本 · 离线可读</span></div>
        <div className="book-grid" role="list" data-testid="library-grid">{visible.map(book => <article className="book-item" role="listitem" key={book.id} data-testid="book-card"><button className="book-open" aria-label={`阅读《${book.title}》`} data-testid={`book-card-${book.id}`} disabled={book.status === 'incomplete'} onClick={() => onOpenBook(book.id)}><Cover book={book} decorative />{!book.cover && <span className="fallback-label" data-testid="book-cover-fallback">无封面 · 标题封面</span>}<span className="book-title" data-testid="book-title">{book.title}</span><span className="book-status" data-testid={`book-progress-${book.id}`}>{book.status === 'incomplete' ? '未完成 · 请重新导入' : `${progressLabel(book)} · ${book.chapterCount ?? '—'} 章`}</span></button>{onDeleteBook && <button className="book-more icon-button" aria-label={`《${book.title}》的更多操作`} data-testid="book-more-button" onClick={() => setDetail(book)}><Icon name="more" size={18} /></button>}</article>)}</div>
        <p className="shelf-note"><Icon name="check" size={14} /> 已保存到本机 · 无需联网即可阅读</p>
      </>}

      {detail && <>
        <div className="sheet-layer"><div className="sheet-backdrop" onClick={() => setDetail(null)} aria-hidden="true" /><section className="bottom-sheet" role="dialog" aria-modal="true" aria-label={`《${detail.title}》的详情`} data-testid="book-detail-sheet"><div className="sheet-handle" /><div className="sheet-title-row"><h2>《{detail.title}》的详情</h2><button className="icon-button" aria-label="关闭详情" onClick={() => setDetail(null)}><Icon name="close" /></button></div><div className="detail-body"><Cover book={detail} size="mini" /><dl><div><dt>格式</dt><dd>{detail.format?.toUpperCase() ?? 'TXT'}</dd></div><div><dt>章节</dt><dd>{detail.chapterCount ?? '—'} 章</dd></div><div><dt>状态</dt><dd>已保存到本机</dd></div><div><dt>进度</dt><dd>{progressLabel(detail)}</dd></div></dl></div><button className="button primary" data-testid="book-detail-read" onClick={() => { onOpenBook(detail.id); setDetail(null); }}>继续阅读《{detail.title}》</button>{onDeleteBook && <button className="button danger-outline" data-testid="book-detail-delete" onClick={() => setDeleteOpen(true)}>删除《{detail.title}》</button>}</section></div>
        {deleteOpen && <Dialog title={`删除《${detail.title}》？`} testId="delete-dialog" onClose={() => setDeleteOpen(false)} confirmLabel="确认删除" danger onConfirm={() => { onDeleteBook?.(detail.id); setDeleteOpen(false); setDetail(null); }}><p>书籍和它的阅读进度会从此原型书库移除。此操作无法撤销。</p></Dialog>}
      </>}
    </main>
  );
}
