import { useEffect, useMemo, useRef, useState } from 'react';
import type { Book, MergeStats } from '../types';
import { extractDocxBook } from '../lib/docx';
import { extractPdfBook } from '../lib/pdf';
import { matchTargetBook, type SeriesBookCandidate } from '../lib/series';
import type { StagedWebSegment } from '../store';
import type { RemoteBook, RemoteBookListResponse, RemoteSeries, RescanResponse, SyncSession } from '../lib/syncClient';
import { Cover } from './Cover';
import { Dialog, Icon } from './AppShell';

export type DriveFile = { id: string; name: string; type: 'folder' | 'txt' | 'md' | 'image' | 'pdf' | 'empty'; folderId?: string; size?: string; bookCount?: number; imageCount?: number; content?: string };
export type ImportScenarios = { authError?: boolean; partialFailure?: boolean; missingImage?: boolean };
export type ImportViewProps = {
  onImported: (books: Book[]) => void;
  onOpenBook: (bookId: string) => void;
  onBackToLibrary: () => void;
  offline?: boolean;
  scenarios?: ImportScenarios;
  books?: Book[];
  syncSession?: SyncSession | null;
  onGoToSettings?: () => void;
  onFetchRemoteBooks?: (q?: string, format?: string) => Promise<RemoteBookListResponse>;
  onRescanRemote?: () => Promise<RescanResponse>;
  onImportRemoteBook?: (remoteBook: RemoteBook) => Promise<Book>;
  onImportRemoteSeries?: (series: RemoteSeries) => Promise<{ book: Book; downloadedCount: number; stats: MergeStats }>;
  onStageLocalFile?: (file: File) => Promise<StagedWebSegment>;
  onCreateBookFromStaged?: (staged: StagedWebSegment) => Promise<Book>;
  onAppendSegmentToBook?: (targetBookId: string, staged: StagedWebSegment) => Promise<{ book: Book; stats: MergeStats; duplicate: boolean }>;
  onRemoveSegment?: (bookId: string, segmentId: string) => Promise<Book | null>;
  onDetachSegment?: (bookId: string, segmentId: string) => Promise<{ original: Book; detached: Book }>;
};
type Step = 'intro' | 'auth-loading' | 'account' | 'denied' | 'auth-error' | 'browser' | 'progress' | 'result';
type TaskStatus = 'waiting' | 'running' | 'success' | 'failed' | 'cancelled';
type Task = { id: string; title: string; file: DriveFile; progress: number; stage: string; status: TaskStatus; reason?: string; book?: Book };

const driveFiles: DriveFile[] = [
  { id: 'novels', name: '小说', type: 'folder', bookCount: 2, imageCount: 5, size: '2 本书 · 5 张图片' },
  { id: 'notes', name: '随手记', type: 'folder', bookCount: 1, imageCount: 0, size: '1 本书' },
  { id: 'empty-folder', name: '空文件夹', type: 'empty', size: '0 个文件' },
  { id: 'long-night', name: '长夜行舟.md', type: 'md', folderId: 'novels', size: '1.8 MB' },
  { id: 'mountain', name: '山河入梦.txt', type: 'txt', folderId: 'novels', size: '2.4 MB' },
  { id: 'missing-image', name: '缺图的手记.md', type: 'md', size: '36 KB' },
  { id: 'cover', name: 'cover.jpg', type: 'image', folderId: 'novels', size: '128 KB' },
  { id: 'image-1', name: 'images', type: 'folder', folderId: 'novels', bookCount: 0, imageCount: 5, size: '5 张图片' },
  { id: 'archive', name: '旧版合集.zip', type: 'pdf', size: '8.6 MB' },
  { id: 'draft', name: '一个没有正文的空文件.txt', type: 'txt', folderId: 'notes', size: '0 KB' },
  { id: 'rain', name: '雨天修理铺.md', type: 'md', folderId: 'notes', size: '420 KB' },
];
const txtContent = `长夜行舟\n\n第一章 雾起\n\n雾里的灯，忽然亮了一瞬。江面像一封没有写完的信，把远山和夜色都折进了褶皱里。\n\n他站在渡口，听见船底轻轻碰了一下岸。\n\n第二章 渡口\n\n船家没有问他要到哪里，只把一盏灯移到船头。两个人沿着水声，慢慢离开了岸边。\n\n第三章 天亮以前\n\n天亮以前，江上起了风。他把那封信收进衣袋，决定等靠岸以后再拆开。`;
const mdContent = `# 山河入梦\n\n## 第一卷 春山\n\n山路两旁开满了不知名的花。她抬头看见云从山脊后面漫过来，像一场很慢的雨。\n\n## 第二卷 溪桥\n\n桥下的水清得能看见石头，也能看见许多年前那个站在桥头的自己。\n\n![春山溪桥](images/1.jpg)\n\n她沿着溪水往前走，把烦恼一件一件留在桥边。\n\n## 第三卷 归途\n\n归途并不比来时短，但她已经不再着急。`;

const toBook = (file: DriveFile): Book => ({
  id: `drive-${file.id}`,
  title: file.name.replace(/\.(txt|md)$/i, ''),
  author: '原型样例作者',
  content: file.type === 'md' ? mdContent : txtContent,
  format: file.type === 'md' ? 'md' : 'txt',
  description: '从模拟 Drive 导入的合成样例，仅用于演示流程。',
  source: 'drive', addedAt: Date.now(), chapterCount: file.id === 'draft' ? 0 : 3,
  progress: 0, status: file.id === 'draft' ? 'incomplete' : 'saved', sourceId: file.id,
});

export function ImportView({
  onImported,
  onOpenBook,
  onBackToLibrary,
  offline,
  scenarios,
  books = [],
  syncSession = null,
  onGoToSettings,
  onFetchRemoteBooks,
  onRescanRemote,
  onImportRemoteBook,
  onImportRemoteSeries,
  onStageLocalFile,
  onCreateBookFromStaged,
  onAppendSegmentToBook,
  onRemoveSegment,
  onDetachSegment,
}: ImportViewProps) {
  const [step, setStep] = useState<Step>('intro');
  const [folderId, setFolderId] = useState<string | undefined>();
  const [selected, setSelected] = useState<DriveFile[]>([]);
  const [query, setQuery] = useState('');
  const [supportedOnly, setSupportedOnly] = useState(false);
  const [tasks, setTasks] = useState<Task[]>([]);
  const [cancelOpen, setCancelOpen] = useState(false);
  const [cancelOne, setCancelOne] = useState<string | null>(null);
  const [loggedIn, setLoggedIn] = useState(false);
  const [notice, setNotice] = useState('');
  const notifiedTasksRef = useRef(new Set<string>());
  const timerRef = useRef<number | null>(null);
  const pdfAbortRef = useRef<AbortController | null>(null);
  const [pdfStatus, setPdfStatus] = useState('');
  const [pdfBusy, setPdfBusy] = useState(false);
  const [pdfSettling, setPdfSettling] = useState(false);
  const [pdfError, setPdfError] = useState(false);

  const [remoteBooks, setRemoteBooks] = useState<RemoteBook[]>([]);
  const [remoteSeries, setRemoteSeries] = useState<RemoteSeries[]>([]);
  const [remoteGroupMode, setRemoteGroupMode] = useState<'series' | 'files'>('series');
  const [remoteLoading, setRemoteLoading] = useState(false);
  const [remoteQuery, setRemoteQuery] = useState('');
  const [remoteFormat, setRemoteFormat] = useState('ALL');
  const [remoteStatus, setRemoteStatus] = useState('');
  const [remoteError, setRemoteError] = useState('');
  const [remoteBusyId, setRemoteBusyId] = useState<string | null>(null);
  const [autoMergedBanner, setAutoMergedBanner] = useState<{ bookId: string; segmentId: string; title: string; detail: string } | null>(null);
  const [ambiguousQueue, setAmbiguousQueue] = useState<{ staged: StagedWebSegment; candidates: SeriesBookCandidate[] }[]>([]);

  const localBySha = useMemo(() => {
    const map = new Map<string, Book>();
    for (const b of books) {
      if (b.contentSha256) map.set(b.contentSha256, b);
      b.segments?.forEach(seg => {
        if (seg.sha256) map.set(seg.sha256, b);
      });
    }
    return map;
  }, [books]);

  const localBySeriesKey = useMemo(() => {
    const map = new Map<string, Book>();
    for (const b of books) {
      if (b.seriesKey) map.set(b.seriesKey, b);
    }
    return map;
  }, [books]);

  useEffect(() => {
    if (!syncSession || !onFetchRemoteBooks || offline) {
      setRemoteBooks([]);
      setRemoteSeries([]);
      return;
    }
    let cancelled = false;
    setRemoteLoading(true);
    setRemoteError('');
    onFetchRemoteBooks(remoteQuery, remoteFormat)
      .then(res => {
        if (!cancelled) {
          setRemoteBooks(res.books);
          setRemoteSeries(res.series ?? []);
        }
      })
      .catch(err => {
        if (!cancelled) setRemoteError(err instanceof Error ? err.message : '无法加载电脑书库');
      })
      .finally(() => {
        if (!cancelled) setRemoteLoading(false);
      });
    return () => { cancelled = true; };
  }, [syncSession, onFetchRemoteBooks, remoteQuery, remoteFormat, offline]);

  const handleRemoteRescan = async () => {
    if (!onRescanRemote || !onFetchRemoteBooks) return;
    setRemoteLoading(true);
    setRemoteError('');
    try {
      const scan = await onRescanRemote();
      setRemoteStatus(`扫描完成：共 ${scan.total} 份文件（新增 ${scan.added}，更新 ${scan.updated}）`);
      const res = await onFetchRemoteBooks(remoteQuery, remoteFormat);
      setRemoteBooks(res.books);
      setRemoteSeries(res.series ?? []);
    } catch (err) {
      setRemoteError(err instanceof Error ? err.message : '刷新扫描失败');
    } finally {
      setRemoteLoading(false);
    }
  };

  const handleRemoteSeriesImport = async (series: RemoteSeries) => {
    if (!onImportRemoteSeries) return;
    setRemoteBusyId(series.seriesKey);
    setRemoteError('');
    setRemoteStatus(`正在增量同步《${series.title}》…`);
    try {
      const res = await onImportRemoteSeries(series);
      setRemoteStatus(`《${res.book.title}》已同步 ${res.downloadedCount} 份分段（新增 ${res.stats.added} 章，更新 ${res.stats.updated} 章）`);
      onOpenBook(res.book.id);
    } catch (err) {
      setRemoteError(err instanceof Error ? err.message : '增量拉取失败');
      setRemoteStatus('');
    } finally {
      setRemoteBusyId(null);
    }
  };

  const handleRemoteImport = async (item: RemoteBook) => {
    if (!onImportRemoteBook) return;
    setRemoteBusyId(item.id);
    setRemoteError('');
    setRemoteStatus(`正在从电脑拉取《${item.title}》…`);
    try {
      const imported = await onImportRemoteBook(item);
      setRemoteStatus(`《${imported.title}》已拉取到本地，正在打开…`);
      onOpenBook(imported.id);
    } catch (err) {
      setRemoteError(err instanceof Error ? err.message : '拉取书籍失败');
      setRemoteStatus('');
    } finally {
      setRemoteBusyId(null);
    }
  };

  useEffect(() => () => { if (timerRef.current) window.clearInterval(timerRef.current); pdfAbortRef.current?.abort(); }, []);

  const importPdf = async (file: File) => {
    if (pdfSettling) return;
    pdfAbortRef.current?.abort();
    const controller = new AbortController(); pdfAbortRef.current = controller;
    setPdfBusy(true); setPdfSettling(false); setPdfError(false); setPdfStatus(`正在读取 ${file.name}…`);
    const id = `pdf-${crypto.randomUUID()}`;
    try {
      if (!file.name.toLowerCase().endsWith('.pdf') && file.type !== 'application/pdf') throw new Error('请选择 PDF 文件');
      const extracted = await extractPdfBook(await file.arrayBuffer(), file.name, id, (done, total) => { if (!controller.signal.aborted) setPdfStatus(`正在解析第 ${done} / ${total} 页…`); }, controller.signal);
      if (controller.signal.aborted) return;
      const book: Book = { ...extracted, id, source: 'drive', sourceId: id, addedAt: Date.now(), progress: 0, status: 'saved', description: '从本地 PDF 导入，正文与图片保存在此浏览器。' };
      onImportedRef.current([book]); setPdfStatus(`导入完成：${book.title}`);
    } catch (error) {
      if (!controller.signal.aborted) { setPdfError(true); setPdfStatus(error instanceof Error ? error.message : 'PDF 导入失败，请重试'); }
    } finally {
      if (pdfAbortRef.current === controller) pdfAbortRef.current = null;
      setPdfBusy(false); setPdfSettling(false);
      if (controller.signal.aborted) setPdfStatus('已取消 PDF 导入，本地资源已清理');
    }
  };
  const importDocx = async (file: File) => {
    if (pdfBusy || pdfSettling) return;
    setPdfBusy(true); setPdfError(false); setPdfStatus(`正在解析 DOCX：${file.name}…`);
    const id = `docx-${crypto.randomUUID()}`;
    try {
      if (!file.name.toLowerCase().endsWith('.docx')) throw new Error('请选择 .docx 文件');
      const extracted = await extractDocxBook(await file.arrayBuffer(), file.name, id);
      const book: Book = { ...extracted, id, source: 'drive', sourceId: id, addedAt: Date.now(), progress: 0, status: 'saved', description: '从本地 DOCX 导入，正文与图片保存在此浏览器。' };
      onImportedRef.current([book]); setPdfStatus(`导入完成：${book.title}`);
    } catch (error) {
      setPdfError(true); setPdfStatus(error instanceof Error ? error.message : 'DOCX 导入失败，请重试');
    } finally {
      setPdfBusy(false);
    }
  };

  const importLocalBatch = async (files: FileList | File[]) => {
    const list = Array.from(files);
    if (!list.length || pdfBusy || pdfSettling) return;
    if (!onStageLocalFile || !onCreateBookFromStaged || !onAppendSegmentToBook) {
      const first = list[0];
      if (first.name.toLowerCase().endsWith('.docx')) {
        await importDocx(first);
      } else {
        await importPdf(first);
      }
      return;
    }
    setPdfBusy(true);
    setPdfError(false);
    setAutoMergedBanner(null);
    const workingBooks: Book[] = [...books];
    const pendingAmbiguous: { staged: StagedWebSegment; candidates: SeriesBookCandidate[] }[] = [];
    let created = 0;
    let merged = 0;
    let lastBanner: { bookId: string; segmentId: string; title: string; detail: string } | null = null;
    try {
      for (const file of list) {
        setPdfStatus(`正在解析 ${file.name}…`);
        const staged = await onStageLocalFile(file);
        const candidates: SeriesBookCandidate[] = workingBooks.map(b => ({
          id: b.id,
          title: b.title,
          seriesKey: b.seriesKey,
        }));
        const match = matchTargetBook(staged.parsedSeries, candidates);
        if (match.confidence === 'EXACT' && match.targetBookId) {
          const res = await onAppendSegmentToBook(match.targetBookId, staged);
          if (!res.duplicate) {
            merged += 1;
            const idx = workingBooks.findIndex(b => b.id === res.book.id);
            if (idx >= 0) workingBooks[idx] = res.book;
            lastBanner = {
              bookId: res.book.id,
              segmentId: staged.segmentId,
              title: res.book.title,
              detail: `新增 ${res.stats.added} 章${res.stats.updated > 0 ? ` · 更新 ${res.stats.updated} 章` : ''}${res.stats.skippedBlank > 0 ? ` · 保旧跳过空白 ${res.stats.skippedBlank} 章` : ''}`,
            };
          }
        } else if (match.confidence === 'NONE') {
          const createdBook = await onCreateBookFromStaged(staged);
          workingBooks.unshift(createdBook);
          created += 1;
        } else {
          pendingAmbiguous.push({ staged, candidates: match.candidates });
        }
      }
      if (lastBanner) setAutoMergedBanner(lastBanner);
      if (pendingAmbiguous.length > 0) setAmbiguousQueue(prev => [...prev, ...pendingAmbiguous]);
      setPdfStatus(
        created + merged > 0
          ? `导入完成：新建 ${created} 本，自动归入 ${merged} 份分段`
          : pendingAmbiguous.length > 0
            ? '请选择归属书籍'
            : '所选分段已导入过'
      );
    } catch (error) {
      setPdfError(true);
      setPdfStatus(error instanceof Error ? error.message : '导入失败，请重试');
    } finally {
      setPdfBusy(false);
    }
  };
  useEffect(() => {
    if (step !== 'progress') return;
    timerRef.current = window.setTimeout(() => {
      setTasks(previous => {
        if (!previous.some(task => task.status === 'running' || task.status === 'waiting')) return previous;
        return previous.map(task => {
          if (task.status !== 'running' && task.status !== 'waiting') return task;
          if (task.status === 'waiting' && previous.some(t => t.status === 'running')) return task;
          const progress = Math.min(100, task.progress + 20);
          const stage = progress < 20 ? '扫描文件与章节' : progress < 40 ? '模拟下载到本机' : progress < 60 ? '自动分章' : progress < 80 ? (task.file.type === 'md' ? '关联 5 张图片' : '检查本地图片') : '保存到本机';
          const shouldFail = scenarios?.partialFailure && task.file.id === 'mountain' && !task.id.endsWith('-retry');
          const isEmpty = task.file.id === 'draft' && !task.id.endsWith('-retry');
          return { ...task, progress, stage, status: progress >= 100 ? (shouldFail || isEmpty ? 'failed' : 'success') as TaskStatus : 'running', book: progress >= 100 && !shouldFail && !isEmpty ? toBook(task.file) : undefined, reason: progress >= 100 ? (shouldFail ? '解析中断：模拟文件内容损坏，可单独重试。' : isEmpty ? '正文为空：没有可保存的章节，请补充内容后重新导入。' : undefined) : undefined };
        });
      });
    }, 450);
    return () => { if (timerRef.current) window.clearTimeout(timerRef.current); };
  }, [step, tasks, scenarios?.partialFailure]);

  const onImportedRef = useRef(onImported);
  useEffect(() => { onImportedRef.current = onImported; }, [onImported]);
  useEffect(() => {
    if (step !== 'progress' || !tasks.length || tasks.some(task => task.status === 'waiting' || task.status === 'running')) return;
    const newlySucceeded = tasks.filter(task => task.status === 'success' && task.book && !notifiedTasksRef.current.has(task.id));
    if (newlySucceeded.length) {
      newlySucceeded.forEach(task => notifiedTasksRef.current.add(task.id));
      onImportedRef.current(newlySucceeded.map(task => task.book!));
    }
    const timer = window.setTimeout(() => {
      setTasks(current => {
        if (current.some(task => task.status === 'waiting' || task.status === 'running')) return current;
        setStep('result');
        return current;
      });
    }, 450);
    return () => window.clearTimeout(timer);
  }, [tasks, step]);

  const currentFiles = useMemo(() => driveFiles.filter(file => (file.folderId ?? undefined) === folderId && (!supportedOnly || file.type === 'folder' || file.type === 'txt' || file.type === 'md') && file.name.toLowerCase().includes(query.trim().toLowerCase())), [folderId, supportedOnly, query]);
  const selectedBookCount = selected.reduce((count, file) => count + (file.type === 'folder' ? file.bookCount ?? 0 : 1), 0);
  const selectedImageCount = selected.reduce((count, file) => count + (file.type === 'folder' ? file.imageCount ?? 0 : 0), 0);

  const startAuth = () => {
    if (scenarios?.authError) { setStep('auth-error'); return; }
    setStep('auth-loading');
    window.setTimeout(() => setStep('account'), 450);
  };
  const toggleSelected = (file: DriveFile) => {
    if (!['folder', 'txt', 'md'].includes(file.type)) return;
    setSelected(previous => previous.some(item => item.id === file.id) ? previous.filter(item => item.id !== file.id) : [...previous, file]);
  };
  const startImport = (files: DriveFile[]) => {
    const expanded = files.flatMap(file => file.type === 'folder' ? driveFiles.filter(item => item.folderId === file.id && (item.type === 'txt' || item.type === 'md')) : [file]);
    const unique = [...new Map(expanded.filter(file => file.type === 'txt' || file.type === 'md').map(file => [file.id, file])).values()];
    const initial: Task[] = unique.map(file => ({ id: `task-${file.id}`, title: file.name.replace(/\.(txt|md)$/i, ''), file, progress: 0, stage: '等待中', status: 'waiting' }));
    setTasks(initial);
    setCancelOne(null); setCancelOpen(false); setStep('progress');
  };
  const cancelImport = (onlyTaskId?: string) => {
    setCancelOpen(false);
    setCancelOne(null);
    setTasks(previous => previous.map(task => (task.status === 'running' || task.status === 'waiting') && (!onlyTaskId || task.id === onlyTaskId) ? { ...task, status: 'cancelled', stage: '已取消', reason: '已停止后续步骤，不会在后台继续下载。' } : task));
  };
  const retry = (task: Task) => {
    const replacement: Task = { ...task, id: `${task.id}-retry`, progress: 0, stage: '等待中', status: 'waiting', reason: undefined, book: undefined };
    setTasks(previous => previous.map(item => item.id === task.id ? replacement : item));
    setStep('progress');
  };

  const result = useMemo(() => {
    const success = tasks.filter(task => task.status === 'success');
    const failed = tasks.filter(task => task.status === 'failed');
    const cancelled = tasks.filter(task => task.status === 'cancelled');
    if (cancelled.length) return { title: '已取消', reason: '已成功的书籍保留在书库；未完成项已停止，不会伪装成后台下载。', kind: 'cancelled' };
    if (failed.length && success.length) return { title: '部分失败', reason: `${success.length} 本已加入书库，${failed.length} 本需要重试。`, kind: 'partial' };
    if (failed.length) return { title: '导入失败', reason: '没有书籍被保存。请检查样例文件后重试，或返回重新选择。', kind: 'error' };
    if (success.some(task => (scenarios?.missingImage && success.length > 0) || task.file.id === 'missing-image')) return { title: '导入成功，资源有缺失', reason: '正文已可阅读；有 1 张相对路径图片未找到，书中会显示可重试的占位。', kind: 'partial' };
    return { title: '导入成功', reason: '合成样例已加入本地书库。原型不执行真实下载或写入安卓存储。', kind: 'success' };
  }, [tasks, scenarios?.missingImage]);

  const header = (
    <>
      <div className="mobile-top-brand">
        <div className="brand-wordmark"><strong>枕书</strong><span>Zhenshu</span></div>
      </div>
      <header className="page-head-row">
        <div className="page-title-group">
          <h1 data-testid="import-title">导入书籍</h1>
          <span>离线存储于本机</span>
        </div>
        {loggedIn && step === 'browser' && (
          <button
            className="text-button"
            data-testid="drive-logout"
            onClick={() => {
              setLoggedIn(false);
              setStep('intro');
              setSelected([]);
              setNotice('已退出模拟账号，未连接真实 Google。');
            }}
          >
            退出模拟账号
          </button>
        )}
      </header>
    </>
  );
  const badge = <div className="prototype-badge" data-testid="prototype-badge"><Icon name="info" size={16} /><span>原型模拟，不连接真实 Drive</span><span className="badge-detail">本地文件真实读取 · Drive 为合成样例</span></div>;

  if (offline && step !== 'progress') return <main className="page import-page" aria-label="导入书籍" data-testid="import-screen">{header}{badge}<div className="state-card error-card" role="alert" data-testid="drive-offline-error"><span className="state-icon"><Icon name="warning" size={28} /></span><h2>离线时无法选择 Drive 文件</h2><p>真实产品需要联网浏览 Drive。已保存的书仍可从书库离线阅读。</p><button className="button primary" onClick={onBackToLibrary}>返回书库</button></div></main>;

  if (step === 'intro' || step === 'denied' || step === 'auth-error' || step === 'auth-loading') return (
    <main className="page import-page" aria-label="导入书籍" data-testid="import-screen">
      {header}
      {badge}
      <div className="import-split">
        <div className="import-drop-col">
          <section
            className="drop-zone anim-trigger"
            aria-label="本地文档导入"
            onDragOver={e => { e.preventDefault(); }}
            onDrop={e => {
              e.preventDefault();
              const dropped = e.dataTransfer?.files;
              if (dropped && dropped.length > 0) void importLocalBatch(dropped);
            }}
          >
            <div className="drop-icon-circle" aria-hidden="true">
              <Icon name="import" size={22} />
            </div>
            <h2>拖拽或点选本地书籍文件</h2>
            <p>支持一次多选多个分段文件并自动按书名归类合并；DOCX 保留标题层级与无损插图，文字型 PDF 提取正文和嵌入图片。</p>
            <div className="format-row" aria-label="支持格式">
              <span className="format-pill">TXT</span>
              <span className="format-pill">Markdown</span>
              <span className="format-pill">DOCX</span>
              <span className="format-pill">PDF</span>
            </div>
            <div className="drop-actions">
              <label className="button primary pdf-file-button">
                选择 PDF 文件
                <input
                  type="file"
                  accept=".pdf,application/pdf"
                  aria-label="选择本地 PDF 文件"
                  disabled={step === 'auth-loading' || pdfBusy || pdfSettling}
                  onChange={event => {
                    const fl = event.target.files;
                    const files = fl ? Array.from(fl) : [];
                    event.target.value = '';
                    if (files.length) {
                      if (onStageLocalFile) void importLocalBatch(files);
                      else void importPdf(files[0]);
                    }
                  }}
                />
              </label>
              <label className="button secondary pdf-file-button">
                选择 DOCX 文件
                <input
                  type="file"
                  accept=".docx,application/vnd.openxmlformats-officedocument.wordprocessingml.document"
                  aria-label="选择本地 DOCX 文件"
                  disabled={step === 'auth-loading' || pdfBusy || pdfSettling}
                  onChange={event => {
                    const fl = event.target.files;
                    const files = fl ? Array.from(fl) : [];
                    event.target.value = '';
                    if (files.length) {
                      if (onStageLocalFile) void importLocalBatch(files);
                      else void importDocx(files[0]);
                    }
                  }}
                />
              </label>
              <label className="button secondary pdf-file-button">
                多选分段导入
                <input
                  type="file"
                  multiple
                  accept=".txt,.md,.markdown,.pdf,.docx,application/pdf,application/vnd.openxmlformats-officedocument.wordprocessingml.document,text/*"
                  aria-label="多选本地文件"
                  disabled={step === 'auth-loading' || pdfBusy || pdfSettling}
                  onChange={event => {
                    const fl = event.target.files;
                    const files = fl ? Array.from(fl) : [];
                    event.target.value = '';
                    if (files.length) void importLocalBatch(files);
                  }}
                />
              </label>
            </div>
            {pdfStatus && (
              <div className={`inline-alert ${pdfError ? 'error' : ''}`} role={pdfError ? 'alert' : 'status'} data-testid="pdf-import-status" style={{ marginTop: 16, marginBottom: 0, textAlign: 'left' }}>
                <span>{pdfStatus}</span>
                {pdfBusy && !pdfSettling && (
                  <button
                    type="button"
                    className="text-button"
                    data-testid="pdf-import-cancel"
                    onClick={() => {
                      pdfAbortRef.current?.abort();
                      setPdfSettling(true);
                      setPdfStatus('正在取消并清理 PDF 资源…');
                    }}
                  >
                    取消
                  </button>
                )}
              </div>
            )}
            {autoMergedBanner && (
              <div className="inline-alert" role="status" data-testid="auto-merged-banner" style={{ marginTop: 10, marginBottom: 0, flexWrap: 'wrap', gap: 8, textAlign: 'left' }}>
                <span>已自动归入《{autoMergedBanner.title}》（{autoMergedBanner.detail}）</span>
                {onRemoveSegment && (
                  <button type="button" className="text-button" onClick={() => { void onRemoveSegment(autoMergedBanner.bookId, autoMergedBanner.segmentId); setAutoMergedBanner(null); setPdfStatus('已撤销本次分段归入'); }}>
                    撤销
                  </button>
                )}
                {onDetachSegment && (
                  <button type="button" className="text-button" onClick={() => { void onDetachSegment(autoMergedBanner.bookId, autoMergedBanner.segmentId).then(({ detached }) => { setAutoMergedBanner(null); setPdfStatus(`已另存为新书《${detached.title}》`); }); }}>
                    另存新书
                  </button>
                )}
              </div>
            )}
          </section>
        </div>

        <div className="import-side-col">
          <section className="remote-library-panel" aria-label="从电脑书库导入" data-testid="remote-library-panel">
            <div className="remote-panel-head">
              <div>
                <h3>从电脑书库同步</h3>
                <p>{syncSession ? `已连接 ${syncSession.serverUrl} · 共享进度与阅读设置` : '直连电脑上的 yueye-server，拉取书籍并同步阅读进度'}</p>
              </div>
              {syncSession && onRescanRemote && (
                <button type="button" className="text-button" data-testid="remote-rescan-btn" disabled={remoteLoading || Boolean(remoteBusyId)} onClick={() => void handleRemoteRescan()}>
                  刷新扫描
                </button>
              )}
            </div>
            {!syncSession ? (
              onGoToSettings && (
                <button type="button" className="button secondary full anim-trigger" data-testid="remote-go-settings" onClick={onGoToSettings}>
                  <span>前往设置页连接电脑书库</span>
                  <Icon name="chevron" size={16} />
                </button>
              )
            ) : (
              <>
                <div className="remote-controls">
                  <input
                    className="remote-search-input"
                    value={remoteQuery}
                    onChange={e => setRemoteQuery(e.target.value)}
                    placeholder="搜索电脑书库书名…"
                    aria-label="搜索电脑书库"
                    data-testid="remote-search-input"
                  />
                  <select
                    className="remote-format-select"
                    value={remoteFormat}
                    onChange={e => setRemoteFormat(e.target.value)}
                    aria-label="按格式筛选"
                    data-testid="remote-format-select"
                  >
                    <option value="ALL">全部格式</option>
                    <option value="DOCX">DOCX</option>
                    <option value="PDF">PDF</option>
                    <option value="TXT">TXT</option>
                    <option value="MARKDOWN">Markdown</option>
                    <option value="ZIP">ZIP</option>
                  </select>
                  {remoteSeries.length > 0 && (
                    <div className="segmented two" role="tablist" aria-label="视图切换" style={{ minWidth: 160 }}>
                      <button type="button" role="tab" aria-selected={remoteGroupMode === 'series'} onClick={() => setRemoteGroupMode('series')}>
                        按书分组 ({remoteSeries.length})
                      </button>
                      <button type="button" role="tab" aria-selected={remoteGroupMode === 'files'} onClick={() => setRemoteGroupMode('files')}>
                        按文件 ({remoteBooks.length})
                      </button>
                    </div>
                  )}
                </div>
                {remoteStatus && <div className="inline-alert" role="status" data-testid="remote-import-status"><span>{remoteStatus}</span></div>}
                {remoteError && <div className="inline-alert error" role="alert" data-testid="remote-import-error"><span>{remoteError}</span></div>}
                {remoteLoading ? (
                  <p className="loading-copy">正在读取电脑书库…</p>
                ) : remoteBooks.length === 0 ? (
                  <p className="microcopy centered">电脑书库暂无匹配书籍，可点击右上角「刷新扫描」。</p>
                ) : remoteGroupMode === 'series' && remoteSeries.length > 0 ? (
                  <div className="remote-book-list" data-testid="remote-series-list">
                    {remoteSeries.map(series => {
                      const localBook = localBySeriesKey.get(series.seriesKey);
                      const knownShas = new Set<string>();
                      if (localBook?.contentSha256) knownShas.add(localBook.contentSha256);
                      localBook?.segments?.forEach(s => { if (s.sha256) knownShas.add(s.sha256); });
                      const missingCount = series.segments.filter(seg => seg.format.toUpperCase() !== 'ZIP' && (!seg.sha256 || !knownShas.has(seg.sha256))).length;
                      const isBusy = remoteBusyId === series.seriesKey;
                      const sizeLabel = series.totalBytes < 1024 * 1024 ? `${(series.totalBytes / 1024).toFixed(1)} KB` : `${(series.totalBytes / 1024 / 1024).toFixed(1)} MB`;
                      return (
                        <div className="remote-book-row" key={series.seriesKey} data-testid={`remote-series-row-${series.seriesKey}`}>
                          <div className="remote-book-meta">
                            <strong>{series.title}</strong>
                            <small>{series.segmentCount} 份分段 · {series.formats.join('/')} · {sizeLabel}{series.progress ? ` · 云端 ${series.progress.chapterTitle || `第 ${series.progress.chapterIndex + 1} 章`} (${Math.round(series.progress.percent)}%)` : ''}</small>
                          </div>
                          {localBook && missingCount === 0 ? (
                            <button type="button" className="button secondary remote-action-btn" onClick={() => onOpenBook(localBook.id)}>
                              打开阅读
                            </button>
                          ) : (
                            <button type="button" className="button primary remote-action-btn" disabled={Boolean(remoteBusyId)} onClick={() => void handleRemoteSeriesImport(series)}>
                              {isBusy ? '同步中…' : localBook ? `增量拉取 (${missingCount})` : `拉取整本 (${series.segmentCount})`}
                            </button>
                          )}
                        </div>
                      );
                    })}
                  </div>
                ) : (
                  <div className="remote-book-list" data-testid="remote-book-list">
                    {remoteBooks.map(item => {
                      const localMatch = localBySha.get(item.sha256);
                      const isBusy = remoteBusyId === item.id;
                      const sizeLabel = item.sizeBytes < 1024 * 1024 ? `${(item.sizeBytes / 1024).toFixed(1)} KB` : `${(item.sizeBytes / 1024 / 1024).toFixed(1)} MB`;
                      return (
                        <div className="remote-book-row" key={item.id} data-testid={`remote-book-row-${item.id}`}>
                          <div className="remote-book-meta">
                            <strong>{item.title}</strong>
                            <small>{item.format} · {sizeLabel}{item.progress ? ` · 云端第 ${item.progress.chapterIndex + 1} 章 (${Math.round(item.progress.percent)}%)` : ''}</small>
                          </div>
                          {localMatch ? (
                            <button type="button" className="button secondary remote-action-btn" data-testid={`remote-open-${item.id}`} onClick={() => onOpenBook(localMatch.id)}>
                              打开阅读
                            </button>
                          ) : (
                            <button type="button" className="button primary remote-action-btn" data-testid={`remote-import-${item.id}`} disabled={Boolean(remoteBusyId)} onClick={() => void handleRemoteImport(item)}>
                              {isBusy ? '拉取中…' : '拉取阅读'}
                            </button>
                          )}
                        </div>
                      );
                    })}
                  </div>
                )}
              </>
            )}
          </section>

          <section className="auth-hero" data-testid="drive-auth-screen">
            <div className="drive-hero-head">
              <div className="drive-symbol" aria-hidden="true"><Icon name="folder" size={24} /></div>
              <div>
                <h2 data-testid="drive-auth-title">从 Google Drive 选书</h2>
                <p className="auth-lead" data-testid="drive-auth-description">选择一个 TXT / Markdown 文件，或整个小说文件夹。导入后整本保存在本机，图片按相对路径关联。</p>
              </div>
            </div>
            <div className="permission-list">
              <div><Icon name="file" size={18} /><span><strong>读取你选择的文件</strong><small>本地文件真实读取并分段保存，Drive 为合成样例</small></span></div>
              <div><Icon name="import" size={18} /><span><strong>保存到本机</strong><small>离线可读，支持跨格式混拼与断网阅读</small></span></div>
              <div><Icon name="eye" size={18} /><span><strong>不连接真实 Google</strong><small>本页为合成样例与交互模拟</small></span></div>
            </div>
            {step === 'denied' && <div className="inline-alert" role="alert" data-testid="drive-auth-denied"><Icon name="info" /><span>未授权，仍可浏览样例书籍。没有写入模拟登录状态。</span></div>}
            {step === 'auth-error' && <div className="inline-alert error" role="alert" data-testid="drive-auth-error"><Icon name="warning" /><span>模拟授权失败：网络异常（演示）。没有连接真实 Google，可重试或返回书库。</span></div>}
            {step === 'denied' && <button className="button secondary full" data-testid="drive-deny-browse" onClick={() => { setStep('browser'); setNotice('浏览模式：未授权写入模拟登录状态，只能查看样例。'); }}>仅浏览样例</button>}
            {step === 'auth-loading' && <p className="loading-copy" role="status" data-testid="drive-auth-loading">正在准备模拟授权…</p>}
            <div className="auth-actions">
              <button className="button primary" data-testid="drive-auth-start" disabled={step === 'auth-loading' || pdfBusy || pdfSettling} onClick={startAuth}>{step === 'auth-loading' ? '正在准备…' : step === 'auth-error' ? '重试模拟授权' : '模拟授权'}</button>
              {step === 'auth-error' && <button className="button secondary" data-testid="drive-auth-retry" onClick={startAuth}>重新尝试</button>}
              <button className="button secondary" data-testid="drive-auth-cancel" onClick={onBackToLibrary}>暂不连接</button>
            </div>
          </section>
        </div>
      </div>

      {ambiguousQueue[0] && (
        <Dialog
          title="选择归属书籍"
          testId="ambiguous-book-dialog"
          onClose={() => setAmbiguousQueue(q => q.slice(1))}
          confirmLabel="新建为独立书籍"
          onConfirm={() => {
            const cur = ambiguousQueue[0];
            setAmbiguousQueue(q => q.slice(1));
            if (cur && onCreateBookFromStaged) {
              void onCreateBookFromStaged(cur.staged).then(b => setPdfStatus(`已新建书籍《${b.title}》`));
            }
          }}
        >
          <p>文件「{ambiguousQueue[0].staged.snapshot.sourceName}」无法自动确定归属书籍，请选择并入目标或新建：</p>
          <div style={{ display: 'flex', flexDirection: 'column', gap: 6, marginTop: 8 }}>
            {(ambiguousQueue[0].candidates.length ? ambiguousQueue[0].candidates : books.map(b => ({ id: b.id, title: b.title, seriesKey: b.seriesKey }))).map(c => (
              <button
                key={c.id}
                type="button"
                className="button secondary full"
                onClick={() => {
                  const cur = ambiguousQueue[0];
                  setAmbiguousQueue(q => q.slice(1));
                  if (cur && onAppendSegmentToBook) {
                    void onAppendSegmentToBook(c.id, cur.staged).then(res => setPdfStatus(`已归入《${res.book.title}》（新增 ${res.stats.added} 章）`));
                  }
                }}
              >
                并入《{c.title}》
              </button>
            ))}
          </div>
        </Dialog>
      )}
    </main>
  );

  if (step === 'account') return <main className="page import-page" aria-label="导入书籍" data-testid="import-screen">{header}{badge}<section className="account-card" data-testid="drive-account-card"><span className="avatar large" aria-hidden="true">样</span><h2>确认模拟账号</h2><p className="account-email" data-testid="drive-account-email">reader.prototype@example.com</p><p>这是合成账号，不是你的 Google 账号。</p><ul className="permission-list" data-testid="drive-permission-list"><li>读取你主动选择的 TXT / Markdown 文件</li><li>下载并保存书籍、封面与相对图片路径</li><li>不访问其他 Drive 内容，不做云同步</li></ul><p className="capability-note" data-testid="drive-permission-note">允许只会在本原型中记录模拟登录状态，不会弹出真实系统授权，也不会发起网络请求。</p></section><div className="auth-actions"><button className="button primary" data-testid="drive-allow" onClick={() => { setLoggedIn(true); setStep('browser'); }}>允许模拟授权</button><button className="button secondary" data-testid="drive-deny" onClick={() => setStep('denied')}>拒绝</button></div></main>;

  if (step === 'browser') {
    const breadcrumb = <nav className="breadcrumb" aria-label="Drive 路径" data-testid="drive-path"><button data-testid="drive-path-root" onClick={() => { setFolderId(undefined); setQuery(''); }}>我的 Drive</button>{folderId && <><Icon name="chevron" size={14} /><button onClick={() => setFolderId(folderId)}>{folderId === 'novels' ? '小说' : '随手记'}</button></>}</nav>;
    return <main className="page import-page drive-page" aria-label="导入书籍" data-testid="import-screen">{header}{badge}{breadcrumb}<div className="browser-tools"><label className="search-field"><Icon name="search" size={18} /><input value={query} onChange={e => setQuery(e.target.value)} placeholder="搜索 Drive 文件" aria-label="搜索 Drive 文件" data-testid="drive-search-input" />{query && <button className="icon-button compact" aria-label="清除搜索" data-testid="clear-search" onClick={() => setQuery('')}><Icon name="close" size={16} /></button>}</label><label className="filter-chip"><input type="checkbox" checked={supportedOnly} onChange={e => setSupportedOnly(e.target.checked)} data-testid="drive-filter-supported" /><span>仅支持格式</span></label></div>
      <div className="account-strip"><span className="avatar tiny" aria-hidden="true">样</span><span>reader.prototype@example.com</span><span className="sim-tag">模拟</span></div>
      {notice && <div className="inline-alert" role="status"><Icon name="info" size={16} /><span>{notice}</span></div>}
      <div className="file-list" role="list" aria-label="Drive 文件" data-testid="drive-file-list">{currentFiles.map(file => {
        const isSelected = selected.some(item => item.id === file.id);
        const unsupported = file.type === 'pdf';
        const selectable = file.type === 'folder' || file.type === 'txt' || file.type === 'md';
        return <div className={`file-row ${isSelected ? 'selected' : ''} ${unsupported ? 'disabled' : ''}`} role="listitem" key={file.id} data-testid={`drive-file-row-${file.id}`}><button className="file-open" aria-label={file.type === 'folder' ? `打开文件夹《${file.name}》` : file.type === 'pdf' ? `${file.name}，不支持` : `选择《${file.name}》`} onClick={() => file.type === 'folder' ? setFolderId(file.id) : file.type === 'empty' ? setFolderId(file.id) : toggleSelected(file)} disabled={unsupported}><span className={`file-icon ${file.type}`}><Icon name={file.type === 'folder' || file.type === 'empty' ? 'folder' : file.type === 'image' ? 'image' : 'file'} size={22} /></span><span className="file-info"><strong>{file.name}</strong><small data-testid="drive-file-meta">{file.type === 'folder' ? `${file.size}` : file.type === 'pdf' ? 'ZIP 压缩包' : file.type === 'image' ? '图片' : `${file.type.toUpperCase()} · ${file.size}`}</small>{unsupported && <small className="disabled-reason" data-testid="drive-file-disabled-reason">模拟 Drive 仅支持 TXT / Markdown</small>}{file.size?.includes('2.4') && <small className="size-warning" data-testid="drive-file-size-warning">体积较大：原型仅演示，不验证真实性能</small>}</span></button><label className={`check-control ${selectable ? '' : 'hidden'}`}><input type="checkbox" checked={isSelected} onChange={() => toggleSelected(file)} disabled={!selectable} aria-label={`选择《${file.name}》`} data-testid="drive-file-checkbox" /><span aria-hidden="true"><Icon name="check" size={16} /></span></label></div>;
      })}</div>
      {currentFiles.length === 0 && <div className="empty-state compact-empty" data-testid={query ? 'drive-search-empty' : 'drive-folder-empty'}><Icon name={query ? 'search' : 'folder'} size={30} /><h2>{query ? '没有匹配的文件' : '这个文件夹是空的'}</h2><p>{query ? '换个关键词，或清除搜索查看全部。' : '返回上一级继续选择。'}</p><button className="button secondary" onClick={() => query ? setQuery('') : setFolderId(undefined)}>{query ? '清除搜索' : '返回上一级'}</button></div>}
      <div className="selection-summary"><div><strong data-testid="drive-selection-count">已选 {selectedBookCount} 本书{selectedImageCount > 0 ? ` · 文件夹将关联 ${selectedImageCount} 张图片` : ` · ${selected.length} 个文件`}</strong><small>{selected.length === 0 ? '支持 TXT / Markdown，也可选择整个文件夹' : '文件夹与文件会按来源去重'}</small></div><div className="selection-actions">{selected.length > 0 && <button className="text-button" data-testid="drive-clear-selection" onClick={() => setSelected([])}>清空</button>}<button className="button primary" data-testid="drive-import-confirm" disabled={selected.length === 0} onClick={() => startImport(selected)}>导入 {selectedBookCount || selected.length} 本书</button></div></div></main>;
  }

  if (step === 'progress') return <main className="page import-page" aria-label="导入书籍" data-testid="import-screen">{header}{badge}<section className="progress-heading"><div><h2 data-testid="import-progress-title">正在导入</h2><p>模拟进度 · 不代表真实下载速率</p></div><span className="progress-count">{tasks.filter(task => task.status === 'success').length} / {tasks.length}</span></section><div className="task-list" aria-live="polite">{tasks.map(task => <article className={`import-task ${task.status}`} key={task.id} data-testid={`import-task-${task.id}`}><div className="task-heading"><span className="file-icon"><Icon name="file" /></span><div><h3>{task.title}</h3><p data-testid="import-task-stage">{task.stage}</p></div>{task.status === 'success' ? <span className="result-mark success"><Icon name="check" /> 完成</span> : task.status === 'failed' ? <span className="result-mark error"><Icon name="warning" /> 失败</span> : task.status === 'cancelled' ? <span className="result-mark">已取消</span> : <button className="icon-button" data-testid="import-cancel-one" aria-label={`取消导入《${task.title}》`} onClick={() => setCancelOne(task.id)}><Icon name="close" /></button>}</div>{['running', 'waiting'].includes(task.status) && <><div className="progress-track" role="progressbar" aria-label={`《${task.title}》导入进度`} aria-valuenow={task.progress} aria-valuemin={0} aria-valuemax={100} data-testid="import-task-progress"><i style={{ width: `${task.progress}%` }} /></div><span className="task-percent">{task.progress}%</span></>}{task.reason && <p className="task-reason">{task.reason}</p>}</article>)}</div><button className="button secondary full" data-testid="import-cancel-all" onClick={() => setCancelOpen(true)}>取消全部导入</button>{cancelOpen && <Dialog title="取消全部导入？" testId="cancel-dialog" onClose={() => setCancelOpen(false)} confirmLabel="确认取消" onConfirm={() => cancelImport()}><p>未完成的书籍会停止处理。已完成的书籍保留在书库，原型不会在后台继续下载。</p></Dialog>}{cancelOne && <Dialog title="取消这本书的导入？" testId="cancel-one-dialog" onClose={() => setCancelOne(null)} confirmLabel="确认取消" onConfirm={() => cancelImport(cancelOne)}><p>《{tasks.find(task => task.id === cancelOne)?.title}》不会保存到书库，其他书籍继续导入。</p></Dialog>}<p className="microcopy centered">已完成的书籍会保留；取消不会在后台继续。</p></main>;

  return <main className="page import-page" aria-label="导入书籍" data-testid="import-screen">{header}{badge}<section className={`result-hero ${result.kind}`} role="status"><span className="result-icon"><Icon name={result.kind === 'success' ? 'check' : result.kind === 'cancelled' ? 'close' : 'warning'} size={34} /></span><h2 data-testid="import-result-title">{result.title}</h2><p data-testid="import-result-reason">{result.reason}</p></section><div className="result-list" aria-live="polite">{tasks.map(task => <article className={`result-card ${task.status}`} key={task.id} data-testid={`import-result-card-${task.id}`}><div className="result-book">{task.book ? <Cover book={task.book} size="mini" decorative /> : <span className="file-icon"><Icon name="file" /></span>}<div><h3>{task.title}</h3><p>{task.status === 'success' ? '已保存到本机 · 可离线阅读' : task.status === 'failed' ? task.reason : task.status === 'cancelled' ? '未开始，未保存到书库' : '正在处理'}</p>{task.status === 'success' && tasks.some(item => item.file.id === task.file.id && item.id !== task.id) && <span className="update-note">已更新，阅读进度已保留</span>}</div><span className="result-mark">{task.status === 'success' ? <Icon name="check" /> : task.status === 'failed' ? <Icon name="warning" /> : <Icon name="close" />}</span></div>{task.status === 'success' && task.book && <button className="button secondary full" data-testid="import-result-read" onClick={() => onOpenBook(task.book!.id)}>阅读《{task.book.title}》</button>}{task.status === 'failed' && <button className="button secondary full" data-testid="import-result-retry" onClick={() => retry(task)}>重试《{task.title}》</button>}</article>)}</div><div className="auth-actions"><button className="button primary" data-testid="import-result-back-library" onClick={onBackToLibrary}>返回书库</button><button className="button secondary" data-testid="import-result-done" onClick={() => { setStep('browser'); setSelected([]); setTasks([]); }}>继续选择</button></div></main>;
}
