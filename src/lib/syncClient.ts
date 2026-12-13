import { splitChapters } from './chapters';
import {
  normalizeBgTexture,
  normalizeButtonStyle,
  normalizeHex,
  normalizeIconStyle,
  normalizeIconTintMode,
  normalizeThemeKey,
  parseCustomThemesJson,
  resolveAppearanceSettings,
  serializeCustomThemes,
  themeKeyToWire,
} from './themeEngine';
import type { Book, ReaderMode, ReaderTheme, ReadingSettings } from '../types';

export type SyncSession = {
  serverUrl: string;
  username: string;
  userId: string;
  role: string;
  accessToken: string;
  refreshToken: string;
  lastSyncAt: number;
};

export type SyncHealth = {
  version: string;
  mode: string;
  registration: string;
  serverTime: number;
};

export type RemoteProgress = {
  bookKey: string;
  chapterIndex: number;
  chapterTitle?: string;
  scrollBlock: number;
  scrollOffset: number;
  percent: number;
  anchor: string;
  deviceName: string;
  updatedAt: number;
};

export type RemoteBook = {
  id: string;
  title: string;
  format: 'TXT' | 'MARKDOWN' | 'PDF' | 'DOCX' | 'ZIP' | string;
  entryKind: 'FILE' | 'FOLDER_ZIP' | string;
  sizeBytes: number;
  sha256: string;
  relPath: string;
  fileName: string;
  updatedAt: number;
  progress?: RemoteProgress;
  seriesKey?: string;
  seriesTitle?: string;
  segmentLabel?: string;
  segmentOrder?: number;
};

export type RemoteSeries = {
  seriesKey: string;
  title: string;
  segmentCount: number;
  totalBytes: number;
  formats: string[];
  updatedAt: number;
  segments: RemoteBook[];
  progress?: RemoteProgress;
};

export type RemoteBookListResponse = {
  books: RemoteBook[];
  series?: RemoteSeries[];
  total: number;
  lastScanAt: number;
};

export type RescanResponse = {
  scanned: number;
  added: number;
  updated: number;
  missing: number;
  total: number;
  durationMs: number;
};

export type RemoteSettings = {
  fontSize: number;
  lineSpacing: number;
  theme: 'light' | 'eyecare' | 'dark' | 'bamboo' | 'blossom' | 'slate' | 'pine_night' | 'oled' | 'custom' | string;
  readerMode: 'paginated' | 'scroll' | string;
  keepAwake: boolean;
  firstLineIndent?: boolean;
  paragraphSpacing?: number;
  horizontalMargin?: number;
  fontFamily?: 'sans' | 'serif' | string;
  accentColor?: string;
  customBgColor?: string;
  customTextColor?: string;
  bgTexture?: string;
  bgApplyGlobal?: boolean;
  iconStyle?: string;
  buttonStyle?: string;
  iconTintMode?: string;
  customThemesJson?: string;
  updatedAt: number;
};

export type SyncStateResponse = {
  serverTime: number;
  progress: RemoteProgress[];
  settings: RemoteSettings | null;
};

const SESSION_KEY = 'yueye:sync-session';
const LAST_URL_KEY = 'yueye:sync-last-url';
const LAST_USER_KEY = 'yueye:sync-last-user';

export function normalizeServerUrl(raw: string): string {
  const trimmed = raw.trim().replace(/\/+$/, '');
  if (!trimmed) return '';
  if (/^https?:\/\//i.test(trimmed)) return trimmed;
  return `http://${trimmed}`;
}

export function loadSyncSession(): SyncSession | null {
  try {
    const raw = localStorage.getItem(SESSION_KEY);
    if (!raw) return null;
    const parsed = JSON.parse(raw) as Partial<SyncSession>;
    if (!parsed.serverUrl || !parsed.accessToken || !parsed.refreshToken) return null;
    return {
      serverUrl: normalizeServerUrl(parsed.serverUrl),
      username: parsed.username ?? '',
      userId: parsed.userId ?? '',
      role: parsed.role ?? 'member',
      accessToken: parsed.accessToken,
      refreshToken: parsed.refreshToken,
      lastSyncAt: Number(parsed.lastSyncAt) || 0,
    };
  } catch {
    return null;
  }
}

export function saveSyncSession(session: SyncSession): void {
  try {
    localStorage.setItem(SESSION_KEY, JSON.stringify(session));
    localStorage.setItem(LAST_URL_KEY, session.serverUrl);
    localStorage.setItem(LAST_USER_KEY, session.username);
  } catch {
    // Ignore storage quota issues for session cache.
  }
}

export function clearSyncSession(): void {
  try {
    localStorage.removeItem(SESSION_KEY);
  } catch {
    // Ignore storage errors.
  }
}

export function loadLastSyncHint(): { serverUrl: string; username: string } {
  try {
    return {
      serverUrl: localStorage.getItem(LAST_URL_KEY) ?? '',
      username: localStorage.getItem(LAST_USER_KEY) ?? '',
    };
  } catch {
    return { serverUrl: '', username: '' };
  }
}

export function webThemeToWire(theme: ReaderTheme): string {
  return themeKeyToWire(theme);
}

export function wireThemeToWeb(theme: string): ReaderTheme {
  return normalizeThemeKey(theme);
}

export function wireLineSpacingToWeb(spacing: number): number {
  const candidates = [1.55, 1.9, 2.2];
  return candidates.reduce((best, cur) => (Math.abs(cur - spacing) < Math.abs(best - spacing) ? cur : best), 1.9);
}

export function toRemoteSettings(settings: ReadingSettings, updatedAt: number): RemoteSettings {
  const app = resolveAppearanceSettings(settings);
  return {
    fontSize: settings.fontSize,
    lineSpacing: settings.lineHeight,
    theme: webThemeToWire(settings.theme),
    readerMode: settings.readerMode,
    keepAwake: settings.keepAwake,
    firstLineIndent: settings.firstLineIndent,
    paragraphSpacing: settings.paragraphSpacing,
    horizontalMargin: settings.horizontalMargin,
    fontFamily: settings.fontFamily,
    accentColor: app.accentColor,
    customBgColor: app.customBgColor,
    customTextColor: app.customTextColor,
    bgTexture: app.bgTexture,
    bgApplyGlobal: app.bgApplyGlobal,
    iconStyle: app.iconStyle,
    buttonStyle: app.buttonStyle,
    iconTintMode: app.iconTintMode,
    customThemesJson: serializeCustomThemes(app.customThemes),
    updatedAt,
  };
}

export function fromRemoteSettings(remote: RemoteSettings): ReadingSettings {
  const fontSize = Math.min(24, Math.max(16, Math.round(remote.fontSize || 18)));
  const readerMode: ReaderMode = remote.readerMode === 'scroll' ? 'scroll' : 'paginated';
  const rawPara = Number(remote.paragraphSpacing);
  const paragraphSpacing = Number.isFinite(rawPara) && rawPara >= 4 && rawPara <= 28 ? Math.round(rawPara / 4) * 4 : 12;
  const rawMargin = Number(remote.horizontalMargin);
  const horizontalMargin = [16, 22, 30].includes(rawMargin) ? rawMargin : 22;
  const base: ReadingSettings = {
    theme: wireThemeToWeb(remote.theme || 'light'),
    fontSize,
    lineHeight: wireLineSpacingToWeb(Number(remote.lineSpacing) || 1.9),
    keepAwake: Boolean(remote.keepAwake),
    readerMode,
    firstLineIndent: typeof remote.firstLineIndent === 'boolean' ? remote.firstLineIndent : true,
    paragraphSpacing,
    horizontalMargin,
    fontFamily: remote.fontFamily === 'serif' ? 'serif' : 'sans',
  };
  if (remote.accentColor !== undefined) base.accentColor = normalizeHex(remote.accentColor) ?? '';
  if (remote.customBgColor !== undefined) base.customBgColor = normalizeHex(remote.customBgColor) ?? '';
  if (remote.customTextColor !== undefined) base.customTextColor = normalizeHex(remote.customTextColor) ?? '';
  if (remote.bgTexture !== undefined) base.bgTexture = normalizeBgTexture(remote.bgTexture);
  if (remote.bgApplyGlobal !== undefined) base.bgApplyGlobal = Boolean(remote.bgApplyGlobal);
  if (remote.iconStyle !== undefined) base.iconStyle = normalizeIconStyle(remote.iconStyle);
  if (remote.buttonStyle !== undefined) base.buttonStyle = normalizeButtonStyle(remote.buttonStyle);
  if (remote.iconTintMode !== undefined) base.iconTintMode = normalizeIconTintMode(remote.iconTintMode);
  if (remote.customThemesJson !== undefined) base.customThemes = parseCustomThemesJson(remote.customThemesJson);
  return base;
}

/**
 * Resolves a server 0-based RemoteProgress onto a Web Book's 1-based chapter index.
 * Tries matching the synced text anchor first (resilient when Android includes an extra cover chapter).
 */
export function resolveWebChapterFromRemote(
  book: Pick<Book, 'content' | 'format'>,
  remote: RemoteProgress
): { chapterNumber: number; scrollRatio: number; percent: number } {
  const chapters = splitChapters(book.content, book.format ?? 'md');
  const count = Math.max(1, chapters.length);
  let matchedNumber: number | null = null;
  const remoteTitle = (remote.chapterTitle ?? '').trim();
  if (remoteTitle) {
    const titleIdx = chapters.findIndex(ch => ch.title.trim() === remoteTitle);
    if (titleIdx >= 0) matchedNumber = titleIdx + 1;
  }
  const anchorSnippet = (remote.anchor ?? '').trim().slice(0, 24);
  if (matchedNumber === null && anchorSnippet.length >= 4) {
    const foundIdx = chapters.findIndex(
      ch => ch.title.includes(anchorSnippet) || ch.content.includes(anchorSnippet)
    );
    if (foundIdx >= 0) {
      matchedNumber = foundIdx + 1;
    }
  }
  const chapterNumber = matchedNumber ?? Math.min(count, Math.max(1, (remote.chapterIndex ?? 0) + 1));
  const percent = Math.min(100, Math.max(0, Math.round(Number(remote.percent) || 0)));
  return {
    chapterNumber,
    scrollRatio: 0,
    percent,
  };
}

export class SyncApiError extends Error {
  status: number;
  constructor(status: number, message: string) {
    super(message);
    this.status = status;
  }
}

async function parseError(resp: Response): Promise<SyncApiError> {
  try {
    const data = (await resp.json()) as { error?: string };
    if (data.error) return new SyncApiError(resp.status, data.error);
  } catch {
    // Non-JSON error body
  }
  return new SyncApiError(resp.status, `请求失败 (HTTP ${resp.status})`);
}

async function fetchWithTimeout(input: string, init: RequestInit, timeoutMs = 10000): Promise<Response> {
  const controller = new AbortController();
  const timer = window.setTimeout(() => controller.abort(), timeoutMs);
  try {
    return await fetch(input, { ...init, signal: controller.signal });
  } finally {
    window.clearTimeout(timer);
  }
}

export async function checkHealth(serverUrl: string): Promise<SyncHealth> {
  const base = normalizeServerUrl(serverUrl);
  if (!base) throw new Error('请输入电脑服务地址');
  const resp = await fetchWithTimeout(`${base}/api/v1/health`, { method: 'GET' }, 5000);
  if (!resp.ok) throw await parseError(resp);
  return (await resp.json()) as SyncHealth;
}

export async function loginSync(
  serverUrl: string,
  username: string,
  password: string,
  deviceName = 'Web Browser'
): Promise<SyncSession> {
  const base = normalizeServerUrl(serverUrl);
  if (!base) throw new Error('请输入电脑服务地址');
  const resp = await fetchWithTimeout(
    `${base}/api/v1/auth/login`,
    {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ username: username.trim(), password, deviceName }),
    },
    10000
  );
  if (!resp.ok) throw await parseError(resp);
  const data = (await resp.json()) as {
    accessToken: string;
    refreshToken: string;
    user: { id: string; username: string; role: string };
  };
  return {
    serverUrl: base,
    username: data.user.username,
    userId: data.user.id,
    role: data.user.role,
    accessToken: data.accessToken,
    refreshToken: data.refreshToken,
    lastSyncAt: 0,
  };
}

export async function refreshSync(session: SyncSession, deviceName = 'Web Browser'): Promise<SyncSession> {
  const resp = await fetchWithTimeout(
    `${session.serverUrl}/api/v1/auth/refresh`,
    {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ refreshToken: session.refreshToken, deviceName }),
    },
    8000
  );
  if (!resp.ok) throw await parseError(resp);
  const data = (await resp.json()) as {
    accessToken: string;
    refreshToken: string;
    user: { id: string; username: string; role: string };
  };
  return {
    ...session,
    accessToken: data.accessToken,
    refreshToken: data.refreshToken,
    username: data.user.username,
    userId: data.user.id,
    role: data.user.role,
  };
}

export async function logoutSyncApi(session: SyncSession): Promise<void> {
  try {
    await fetchWithTimeout(
      `${session.serverUrl}/api/v1/auth/logout`,
      {
        method: 'POST',
        headers: {
          'Content-Type': 'application/json',
          Authorization: `Bearer ${session.accessToken}`,
        },
        body: JSON.stringify({ refreshToken: session.refreshToken }),
      },
      4000
    );
  } catch {
    // Best-effort revoke
  }
}

async function withAutoRefresh<T>(
  session: SyncSession,
  onSessionUpdated: ((s: SyncSession, previous: SyncSession) => void) | undefined,
  action: (active: SyncSession) => Promise<T>
): Promise<T> {
  try {
    return await action(session);
  } catch (err) {
    if (err instanceof SyncApiError && err.status === 401 && session.refreshToken) {
      const refreshed = await refreshSync(session);
      onSessionUpdated?.(refreshed, session);
      return await action(refreshed);
    }
    throw err;
  }
}

export async function listRemoteBooks(
  session: SyncSession,
  opts?: { q?: string; format?: string; onSessionUpdated?: (s: SyncSession) => void }
): Promise<RemoteBookListResponse> {
  return withAutoRefresh(session, opts?.onSessionUpdated, async active => {
    const params = new URLSearchParams();
    if (opts?.q?.trim()) params.set('q', opts.q.trim());
    if (opts?.format && opts.format !== 'ALL') params.set('format', opts.format);
    const suffix = params.toString() ? `?${params.toString()}` : '';
    const resp = await fetchWithTimeout(
      `${active.serverUrl}/api/v1/books${suffix}`,
      { headers: { Authorization: `Bearer ${active.accessToken}` } },
      10000
    );
    if (!resp.ok) throw await parseError(resp);
    return (await resp.json()) as RemoteBookListResponse;
  });
}

export async function rescanRemoteBooks(
  session: SyncSession,
  onSessionUpdated?: (s: SyncSession) => void
): Promise<RescanResponse> {
  return withAutoRefresh(session, onSessionUpdated, async active => {
    const resp = await fetchWithTimeout(
      `${active.serverUrl}/api/v1/books/rescan`,
      { method: 'POST', headers: { Authorization: `Bearer ${active.accessToken}` } },
      20000
    );
    if (!resp.ok) throw await parseError(resp);
    return (await resp.json()) as RescanResponse;
  });
}

export async function downloadRemoteBook(
  session: SyncSession,
  bookId: string,
  onSessionUpdated?: (s: SyncSession) => void
): Promise<{ buffer: ArrayBuffer; sha256: string; contentType: string }> {
  return withAutoRefresh(session, onSessionUpdated, async active => {
    const resp = await fetchWithTimeout(
      `${active.serverUrl}/api/v1/books/${encodeURIComponent(bookId)}/download`,
      { headers: { Authorization: `Bearer ${active.accessToken}` } },
      60000
    );
    if (!resp.ok) throw await parseError(resp);
    const buffer = await resp.arrayBuffer();
    const sha256 = resp.headers.get('X-Content-Sha256') ?? '';
    const contentType = resp.headers.get('Content-Type') ?? '';
    return { buffer, sha256, contentType };
  });
}

export async function getSyncState(
  session: SyncSession,
  sinceMs = 0,
  onSessionUpdated?: (s: SyncSession) => void,
  timeoutMs = 5000
): Promise<SyncStateResponse> {
  return withAutoRefresh(session, onSessionUpdated, async active => {
    const resp = await fetchWithTimeout(
      `${active.serverUrl}/api/v1/sync/state?since=${sinceMs}`,
      { headers: { Authorization: `Bearer ${active.accessToken}` } },
      timeoutMs
    );
    if (!resp.ok) throw await parseError(resp);
    return (await resp.json()) as SyncStateResponse;
  });
}

export async function putRemoteProgress(
  session: SyncSession,
  progress: RemoteProgress,
  onSessionUpdated?: (s: SyncSession) => void
): Promise<{ applied: boolean; progress: RemoteProgress }> {
  return withAutoRefresh(session, onSessionUpdated, async active => {
    const resp = await fetchWithTimeout(
      `${active.serverUrl}/api/v1/sync/progress/${encodeURIComponent(progress.bookKey)}`,
      {
        method: 'PUT',
        headers: {
          'Content-Type': 'application/json',
          Authorization: `Bearer ${active.accessToken}`,
        },
        body: JSON.stringify(progress),
      },
      5000
    );
    if (!resp.ok) throw await parseError(resp);
    return (await resp.json()) as { applied: boolean; progress: RemoteProgress };
  });
}

export async function putRemoteSettings(
  session: SyncSession,
  settings: RemoteSettings,
  onSessionUpdated?: (s: SyncSession) => void
): Promise<{ applied: boolean; settings: RemoteSettings }> {
  return withAutoRefresh(session, onSessionUpdated, async active => {
    const resp = await fetchWithTimeout(
      `${active.serverUrl}/api/v1/sync/settings`,
      {
        method: 'PUT',
        headers: {
          'Content-Type': 'application/json',
          Authorization: `Bearer ${active.accessToken}`,
        },
        body: JSON.stringify(settings),
      },
      5000
    );
    if (!resp.ok) throw await parseError(resp);
    return (await resp.json()) as { applied: boolean; settings: RemoteSettings };
  });
}
