import { useState } from 'react';
import { loadLastSyncHint, type SyncSession } from '../lib/syncClient';
import type { Book, ReadingSettings } from '../types';
import { AppearancePreviewCard, AppearanceStudio } from './AppearanceStudio';
import { Dialog, Icon } from './AppShell';

export type SettingsViewProps = {
  settings: ReadingSettings;
  onSettingsChange: (next: ReadingSettings) => void;
  books: Book[];
  onClearData: () => void;
  offline?: boolean;
  onOfflineChange?: (offline: boolean) => void;
  syncSession?: SyncSession | null;
  syncing?: boolean;
  syncStatus?: string;
  syncError?: string;
  onConnectSync?: (serverUrl: string, username: string, password: string) => Promise<boolean>;
  onLogoutSync?: () => Promise<void>;
  onSyncNow?: () => Promise<boolean>;
};

const spacingOptions = [{ value: 1.55, label: '紧凑' }, { value: 1.9, label: '标准' }, { value: 2.2, label: '宽松' }];
const marginOptions = [{ value: 16, label: '紧凑' }, { value: 22, label: '标准' }, { value: 30, label: '宽松' }];
const fontOptions = [{ value: 'sans' as const, label: '默认无衬线' }, { value: 'serif' as const, label: '衬线宋体' }];
const modeOptions = [{ value: 'paginated' as const, label: '左右分页' }, { value: 'scroll' as const, label: '上下滚动' }];

export function SettingsView({
  settings,
  onSettingsChange,
  books,
  onClearData,
  offline = false,
  onOfflineChange,
  syncSession = null,
  syncing = false,
  syncStatus = '',
  syncError = '',
  onConnectSync,
  onLogoutSync,
  onSyncNow,
}: SettingsViewProps) {
  const [clearOpen, setClearOpen] = useState(false);
  const [aboutOpen, setAboutOpen] = useState(false);
  const [offlineOpen, setOfflineOpen] = useState(false);
  const [confirmText, setConfirmText] = useState('');

  const lastHint = loadLastSyncHint();
  const [serverUrl, setServerUrl] = useState(() => syncSession?.serverUrl || lastHint.serverUrl || 'http://127.0.0.1:8080');
  const [username, setUsername] = useState(() => syncSession?.username || lastHint.username || 'admin');
  const [password, setPassword] = useState('');

  const patch = (next: Partial<ReadingSettings>) => onSettingsChange({ ...settings, ...next });
  const clampFont = (value: number) => Math.min(24, Math.max(16, value));
  const progressCount = books.filter(book => book.progress > 0).length;

  const handleLogin = async () => {
    if (!onConnectSync) return;
    const ok = await onConnectSync(serverUrl, username, password);
    if (ok) setPassword('');
  };

  return (
    <main className="page settings-page" aria-label="设置" data-testid="settings-screen">
      <div className="mobile-top-brand">
        <div className="brand-wordmark"><strong>枕书</strong><span>Zhenshu</span></div>
      </div>

      <header className="page-head-row">
        <div className="page-title-group">
          <h1 data-testid="settings-title">外观与设置</h1>
          <span>v1.2.0 · 极简黑白</span>
        </div>
      </header>

      <div className="settings-split">
        <aside className="settings-sticky-col" aria-label="实时预览">
          <AppearancePreviewCard settings={settings} />
        </aside>

        <div className="settings-main-col">
          <section className="setting-section" aria-labelledby="appearance-heading" data-testid="settings-appearance">
            <AppearanceStudio settings={settings} onChange={onSettingsChange} variant="settings" hidePreview />
          </section>

          <section className="setting-section" aria-labelledby="typography-heading">
            <div className="section-bar">
              <h2 id="typography-heading">正文排版</h2>
              <span>实时同步至预览与阅读器</span>
            </div>
            <div className="setting-row first-row">
              <div className="setting-label">
                <label htmlFor="font-size"><strong>字号</strong><small>仅影响正文，封面标题保持原样</small></label>
                <output data-testid="settings-font-size-value">{settings.fontSize}px</output>
              </div>
              <div className="stepper" data-testid="settings-font-size">
                <button type="button" aria-label="减小字号" data-testid="settings-font-decrease" disabled={settings.fontSize <= 16} onClick={() => patch({ fontSize: clampFont(settings.fontSize - 1) })}>A−</button>
                <div className="font-preview" id="font-size" aria-hidden="true" style={{ fontSize: settings.fontSize }}>文</div>
                <button type="button" aria-label="增大字号" data-testid="settings-font-increase" disabled={settings.fontSize >= 24} onClick={() => patch({ fontSize: clampFont(settings.fontSize + 1) })}>A+</button>
              </div>
            </div>
            <div className="setting-row">
              <div className="setting-label">
                <div><strong>行距</strong><small>随时调整到舒适的阅读节奏</small></div>
                <output data-testid="settings-line-height-value">{spacingOptions.find(option => option.value === settings.lineHeight)?.label ?? settings.lineHeight}</output>
              </div>
              <div className="segmented" role="radiogroup" aria-label="行距" data-testid="settings-line-height">
                {spacingOptions.map(option => (
                  <button type="button" role="radio" aria-checked={settings.lineHeight === option.value} key={option.value} data-testid={`settings-line-height-${option.label}`} onClick={() => patch({ lineHeight: option.value })}>
                    {option.label}
                  </button>
                ))}
              </div>
            </div>
            <div className="setting-row">
              <div className="setting-label">
                <div><strong>段距</strong><small>自然段之间的纵向留白</small></div>
                <output data-testid="settings-para-gap-value">{settings.paragraphSpacing}px</output>
              </div>
              <div className="stepper">
                <button type="button" aria-label="减小段距" disabled={settings.paragraphSpacing <= 4} onClick={() => patch({ paragraphSpacing: Math.max(4, settings.paragraphSpacing - 4) })}>−</button>
                <span aria-hidden="true">{settings.paragraphSpacing}</span>
                <button type="button" aria-label="增大段距" disabled={settings.paragraphSpacing >= 28} onClick={() => patch({ paragraphSpacing: Math.min(28, settings.paragraphSpacing + 4) })}>+</button>
              </div>
            </div>
            <div className="toggle-row setting-row">
              <div className="setting-label">
                <label htmlFor="first-line-indent"><strong>首行缩进两字</strong><small>中文正文自然段首自动缩进 2 个字符</small></label>
                <span className="switch">
                  <input type="checkbox" id="first-line-indent" role="switch" aria-checked={settings.firstLineIndent} checked={settings.firstLineIndent} data-testid="settings-indent-toggle" onChange={e => patch({ firstLineIndent: e.target.checked })} />
                  <i aria-hidden="true" />
                </span>
              </div>
            </div>
            <div className="setting-row">
              <div className="setting-label">
                <div><strong>页边距</strong><small>控制正文左右留白宽度</small></div>
                <output>{marginOptions.find(option => option.value === settings.horizontalMargin)?.label ?? '标准'}</output>
              </div>
              <div className="segmented" role="radiogroup" aria-label="页边距">
                {marginOptions.map(option => (
                  <button type="button" role="radio" aria-checked={settings.horizontalMargin === option.value} key={option.value} onClick={() => patch({ horizontalMargin: option.value })}>
                    {option.label}
                  </button>
                ))}
              </div>
            </div>
            <div className="setting-row">
              <div className="setting-label">
                <div><strong>字体</strong><small>正文与标题字体风格</small></div>
                <output>{fontOptions.find(option => option.value === settings.fontFamily)?.label ?? '默认无衬线'}</output>
              </div>
              <div className="segmented two" role="radiogroup" aria-label="字体">
                {fontOptions.map(option => (
                  <button type="button" role="radio" aria-checked={settings.fontFamily === option.value} key={option.value} onClick={() => patch({ fontFamily: option.value })}>
                    {option.label}
                  </button>
                ))}
              </div>
            </div>
          </section>

          <section className="setting-section" aria-labelledby="reading-heading">
            <div className="section-bar">
              <h2 id="reading-heading">阅读与设备</h2>
              <span>翻页 · 常亮 · 离线</span>
            </div>
            <div className="setting-row first-row">
              <div className="setting-label">
                <div><strong>阅读模式</strong><small>切换左右分页或全书上下连续滚动</small></div>
                <output data-testid="settings-reader-mode-value">{modeOptions.find(option => option.value === settings.readerMode)?.label ?? '左右分页'}</output>
              </div>
              <div className="segmented two" role="radiogroup" aria-label="阅读模式" data-testid="settings-reader-mode">
                {modeOptions.map(option => (
                  <button type="button" role="radio" aria-checked={settings.readerMode === option.value} key={option.value} data-testid={`settings-reader-mode-${option.value}`} onClick={() => patch({ readerMode: option.value })}>
                    {option.label}
                  </button>
                ))}
              </div>
            </div>
            <div className="toggle-row setting-row">
              <div className="setting-label">
                <label htmlFor="keep-awake"><strong>阅读时保持常亮</strong><small>仅在前台阅读页请求保持屏幕常亮</small></label>
                <span className="switch" data-testid="settings-keep-awake">
                  <input type="checkbox" id="keep-awake" role="switch" aria-checked={settings.keepAwake} checked={settings.keepAwake} data-testid="settings-keep-awake-toggle" onChange={e => patch({ keepAwake: e.target.checked })} />
                  <i aria-hidden="true" />
                </span>
              </div>
              <p className="setting-footnote">不支持时静默忽略；退出阅读页即释放，不修改系统设置。</p>
            </div>
            <div className="toggle-row setting-row">
              <div className="setting-label">
                <div><strong>模拟离线模式</strong><small>验证已保存书籍可继续离线阅读</small></div>
                <span className="switch">
                  <input type="checkbox" role="switch" aria-checked={offline} aria-label="模拟离线模式" checked={offline} data-testid="settings-offline-toggle" onChange={e => setOfflineOpen(e.target.checked)} />
                  <i aria-hidden="true" />
                </span>
              </div>
              <p className="setting-footnote">离线时 Drive 选择不可用，已保存的书籍仍可打开。</p>
            </div>
          </section>

          <section className="setting-section" aria-labelledby="sync-heading" data-testid="settings-sync">
            <div className="section-bar">
              <h2 id="sync-heading">电脑书库同步</h2>
              <span>局域网 / 本机直连</span>
            </div>
            <p className="setting-footnote sync-intro">直连你电脑上运行的 yueye-server，书籍与阅读记录不经过任何第三方服务器。未登录时保持纯本地运行。</p>
            {!syncSession ? (
              <div className="sync-form">
                <label className="sync-field">
                  <span>电脑服务地址</span>
                  <input value={serverUrl} onChange={e => setServerUrl(e.target.value)} placeholder="http://127.0.0.1:8080" data-testid="sync-server-url" disabled={syncing} />
                </label>
                <div className="sync-form-row">
                  <label className="sync-field">
                    <span>用户名</span>
                    <input value={username} onChange={e => setUsername(e.target.value)} placeholder="admin" data-testid="sync-username" disabled={syncing} />
                  </label>
                  <label className="sync-field">
                    <span>密码</span>
                    <input type="password" value={password} onChange={e => setPassword(e.target.value)} placeholder="输入密码" data-testid="sync-password" disabled={syncing} />
                  </label>
                </div>
                <button type="button" className="button primary full" data-testid="sync-login-btn" disabled={syncing || !onConnectSync} onClick={() => void handleLogin()}>
                  {syncing ? '正在连接…' : '测试连通并登录'}
                </button>
              </div>
            ) : (
              <div className="sync-connected" data-testid="sync-connected-info">
                <div className="sync-meta">
                  <div><span>服务地址</span><strong>{syncSession.serverUrl}</strong></div>
                  <div><span>账号</span><strong>{syncSession.username} ({syncSession.role})</strong></div>
                  <div><span>上次同步</span><strong>{syncSession.lastSyncAt ? new Date(syncSession.lastSyncAt).toLocaleString() : '尚未同步'}</strong></div>
                </div>
                <div className="sync-actions">
                  <button type="button" className="button primary" data-testid="sync-now-btn" disabled={syncing} onClick={() => void onSyncNow?.()}>
                    {syncing ? '同步中…' : '立即同步'}
                  </button>
                  <button type="button" className="button secondary" data-testid="sync-logout-btn" disabled={syncing} onClick={() => void onLogoutSync?.()}>
                    退出登录
                  </button>
                </div>
              </div>
            )}
            {syncStatus && <p className="sync-status" role="status" data-testid="sync-status">{syncStatus}</p>}
            {syncError && <p className="sync-error" role="alert" data-testid="sync-error">{syncError}</p>}
          </section>

          <section className="setting-section" aria-labelledby="storage-heading">
            <div className="section-bar">
              <h2 id="storage-heading">本机存储</h2>
              <span>{books.length} 本 · {progressCount} 本有进度</span>
            </div>
            <div className="setting-row first-row" style={{ borderBottom: 0, paddingBottom: 0, marginBottom: 0 }}>
              <div className="setting-label">
                <div><strong>清空书籍与阅读进度</strong><small>删除样例书籍、本地进度和阅读偏好</small></div>
                <button type="button" className="danger-text-button" data-testid="settings-clear-data" onClick={() => setClearOpen(true)}>清空数据</button>
              </div>
            </div>
            <p className="setting-footnote">会要求再次确认，不会在未经确认时删除。</p>
          </section>

          <section className="setting-section" aria-labelledby="about-heading">
            <div className="section-bar">
              <h2 id="about-heading">关于枕书</h2>
              <span>v1.2.0</span>
            </div>
            <div className="about-card">
              <span className="brand-wordmark"><strong>枕书</strong><span>Zhenshu</span></span>
              <p>一个安静的本地阅读器。把 TXT / Markdown / DOCX / PDF 放进书库，采用现代画廊极简黑白排版，支持自由配色、程序化纸纹、分段归类与跨端进度对齐。</p>
              <div className="about-meta">
                <div><span>版本</span><strong>1.2.0 · 极简黑白画廊与微动效</strong></div>
                <div><span>存储</span><strong>localStorage + IndexedDB</strong></div>
                <div><span>同步</span><strong>本机 yueye-server 直连（可选）</strong></div>
                <div><span>阅读</span><strong>DOCX / PDF 提取 · 中文精排</strong></div>
              </div>
              <button type="button" className="button secondary full" data-testid="settings-about-more" onClick={() => setAboutOpen(true)}>查看原型说明</button>
            </div>
          </section>

          <p className="settings-signoff anim-trigger"><Icon name="book" size={15} /> 少一点打断，多一点阅读。</p>
        </div>
      </div>

      {clearOpen && (
        <Dialog
          title="清空全部数据？"
          testId="clear-dialog"
          onClose={() => setClearOpen(false)}
          confirmLabel="清空全部数据"
          danger
          confirmDisabled={confirmText !== '清空'}
          onConfirm={() => { onClearData(); setClearOpen(false); setConfirmText(''); }}
        >
          <p>将删除 <strong>{books.length} 本书</strong>、全部阅读进度和阅读偏好，并重置外观设置。此操作无法撤销。</p>
          <label className="confirm-label">
            输入 <strong>清空</strong> 以确认
            <input value={confirmText} onChange={e => setConfirmText(e.target.value)} placeholder="输入清空" aria-label="输入清空以确认" data-testid="clear-confirm-input" />
          </label>
        </Dialog>
      )}

      {aboutOpen && (
        <Dialog title="关于这个原型" testId="about-dialog" onClose={() => setAboutOpen(false)}>
          <p>枕书（Zhenshu） 1.2.0 展示现代画廊极简黑白 UI、离线优先分段导入、自动归类、自由外观定制与电脑直连增量同步体验。</p>
          <ul className="dialog-list">
            <li>不连接真实 Google Drive，不发起第三方云端下载；未登录电脑书库时 100% 保持纯本地行为。</li>
            <li>登录后仅直连你自己的 yueye-server，可按书分组增量拉取电脑书库并双向同步进度与阅读设置。</li>
            <li>本地多选 TXT / MD / DOCX / PDF 会按书名自动归类合并，分段快照存入 IndexedDB，新章空白绝不覆盖已有正文。</li>
            <li>支持文字型 PDF 提取与分页 / 滚动阅读，以及 DOCX 原生导入与智能分章清洗。</li>
          </ul>
        </Dialog>
      )}

      {offlineOpen && (
        <Dialog
          title="切换到离线模拟？"
          testId="offline-dialog"
          onClose={() => setOfflineOpen(false)}
          confirmLabel="切换到离线"
          onConfirm={() => { onOfflineChange?.(!offline); setOfflineOpen(false); }}
        >
          <p>{offline ? '将恢复在线模拟，可以继续浏览 Drive 样例。' : `将隐藏在线服务入口。已保存的 ${books.length} 本书仍可阅读，Drive 文件选择会暂时不可用。`}</p>
        </Dialog>
      )}
    </main>
  );
}
