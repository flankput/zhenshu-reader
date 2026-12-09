import { useState } from 'react';
import type { Book, ReadingSettings } from '../types';
import { Dialog, Icon, type Theme } from './AppShell';

export type SettingsViewProps = {
  settings: ReadingSettings;
  onSettingsChange: (next: ReadingSettings) => void;
  books: Book[];
  onClearData: () => void;
  offline?: boolean;
  onOfflineChange?: (offline: boolean) => void;
};

const themeOptions: { value: Theme; label: string; icon: 'sun' | 'eye' | 'moon' }[] = [
  { value: 'day', label: '日间', icon: 'sun' }, { value: 'sepia', label: '护眼', icon: 'eye' }, { value: 'night', label: '夜间', icon: 'moon' },
];
const spacingOptions = [{ value: 1.55, label: '紧凑' }, { value: 1.9, label: '标准' }, { value: 2.2, label: '宽松' }];
const modeOptions = [{ value: 'paginated' as const, label: '左右分页' }, { value: 'scroll' as const, label: '上下滚动' }];

export function SettingsView({ settings, onSettingsChange, books, onClearData, offline = false, onOfflineChange }: SettingsViewProps) {
  const [clearOpen, setClearOpen] = useState(false);
  const [aboutOpen, setAboutOpen] = useState(false);
  const [offlineOpen, setOfflineOpen] = useState(false);
  const [confirmText, setConfirmText] = useState('');
  const patch = (next: Partial<ReadingSettings>) => onSettingsChange({ ...settings, ...next });
  const clampFont = (value: number) => Math.min(24, Math.max(16, value));
  const progressCount = books.filter(book => book.progress > 0).length;

  return <main className="page settings-page" aria-label="设置" data-testid="settings-screen"><header className="subpage-header"><div><span className="brand">阅页</span><h1 data-testid="settings-title">设置</h1></div><span className="version-chip">v0.2.1 · 原型</span></header>
    <section className="settings-section" aria-labelledby="appearance-heading"><div className="section-heading"><h2 id="appearance-heading">外观</h2><span>全局立即生效</span></div><div className="setting-card" data-testid="settings-appearance"><div className="setting-label"><div><strong>阅读主题</strong><small>书库、阅读器与导入页同步切换</small></div><span data-testid="settings-theme-value">{themeOptions.find(option => option.value === settings.theme)?.label}</span></div><div className="theme-options" role="radiogroup" aria-label="阅读主题" data-testid="settings-theme">{themeOptions.map(option => <button key={option.value} role="radio" aria-checked={settings.theme === option.value} className={`theme-choice ${option.value}`} data-testid={`settings-theme-${option.value}`} onClick={() => patch({ theme: option.value })}><span className="theme-sample" aria-hidden="true"><i /><i /><i /></span><span><Icon name={option.icon} size={16} />{option.label}</span></button>)}</div>
      <div className="setting-row"><div className="setting-label"><label htmlFor="font-size"><strong>字号</strong><small>仅影响正文，封面标题保持原样</small></label><output data-testid="settings-font-size-value">{settings.fontSize}px</output></div><div className="stepper" data-testid="settings-font-size"><button aria-label="减小字号" data-testid="settings-font-decrease" disabled={settings.fontSize <= 16} onClick={() => patch({ fontSize: clampFont(settings.fontSize - 1) })}>A−</button><div className="font-preview" id="font-size" aria-hidden="true" style={{ fontSize: settings.fontSize }}>文</div><button aria-label="增大字号" data-testid="settings-font-increase" disabled={settings.fontSize >= 24} onClick={() => patch({ fontSize: clampFont(settings.fontSize + 1) })}>A+</button></div></div>
      <div className="setting-row"><div className="setting-label"><div><strong>行距</strong><small>随时调整到舒适的阅读节奏</small></div><output data-testid="settings-line-height-value">{spacingOptions.find(option => option.value === settings.lineHeight)?.label ?? settings.lineHeight}</output></div><div className="segmented" role="radiogroup" aria-label="行距" data-testid="settings-line-height">{spacingOptions.map(option => <button role="radio" aria-checked={settings.lineHeight === option.value} key={option.value} data-testid={`settings-line-height-${option.label}`} onClick={() => patch({ lineHeight: option.value })}>{option.label}</button>)}</div></div>
    </div></section>
    <section className="settings-section" aria-labelledby="reading-heading"><div className="section-heading"><h2 id="reading-heading">阅读</h2><span>设备与状态</span></div><div className="setting-card"><div className="setting-row first-row"><div className="setting-label"><div><strong>阅读模式</strong><small>切换左右分页或全书上下连续滚动</small></div><output data-testid="settings-reader-mode-value">{modeOptions.find(option => option.value === settings.readerMode)?.label ?? '左右分页'}</output></div><div className="segmented two" role="radiogroup" aria-label="阅读模式" data-testid="settings-reader-mode">{modeOptions.map(option => <button role="radio" aria-checked={settings.readerMode === option.value} key={option.value} data-testid={`settings-reader-mode-${option.value}`} onClick={() => patch({ readerMode: option.value })}>{option.label}</button>)}</div></div><div className="toggle-row"><div className="setting-label"><label htmlFor="keep-awake"><strong>阅读时保持常亮</strong><small>仅在前台阅读页请求保持屏幕常亮</small></label><span className="switch" data-testid="settings-keep-awake"><input type="checkbox" id="keep-awake" role="switch" aria-checked={settings.keepAwake} checked={settings.keepAwake} data-testid="settings-keep-awake-toggle" onChange={e => patch({ keepAwake: e.target.checked })} /><i aria-hidden="true" /></span></div><p className="setting-footnote">不支持时静默忽略；退出阅读页即释放，不修改系统设置。</p></div><div className="toggle-row"><div className="setting-label"><div><strong>模拟离线模式</strong><small>验证已保存书籍可继续离线阅读</small></div><span className="switch"><input type="checkbox" role="switch" aria-checked={offline} aria-label="模拟离线模式" checked={offline} data-testid="settings-offline-toggle" onChange={e => setOfflineOpen(e.target.checked)} /><i aria-hidden="true" /></span></div><p className="setting-footnote">离线时 Drive 选择不可用，已保存的书籍仍可打开。</p></div></div></section>
    <section className="settings-section" aria-labelledby="storage-heading"><div className="section-heading"><h2 id="storage-heading">本机存储</h2><span>{books.length} 本 · {progressCount} 本有进度</span></div><div className="setting-card"><div className="setting-row"><div className="setting-label"><strong>清空书籍与阅读进度</strong><small>删除样例书籍、本地进度和阅读偏好</small></div><button className="danger-text-button" data-testid="settings-clear-data" onClick={() => setClearOpen(true)}>清空数据</button></div><p className="setting-footnote">会要求再次确认，不会在未经确认时删除。</p></div></section>
    <section className="settings-section" aria-labelledby="about-heading"><div className="section-heading"><h2 id="about-heading">关于</h2><span>原型边界</span></div><div className="about-card"><span className="brand">阅页</span><p>一个安静的本地阅读器原型。把 TXT / Markdown / PDF 放进书库，接着上次的位置继续读。</p><div className="about-meta"><div><span>版本</span><strong>0.2.1 · 可点击原型</strong></div><div><span>存储</span><strong>localStorage + IndexedDB</strong></div><div><span>Drive</span><strong>合成样例 · 不连接 Google</strong></div><div><span>阅读</span><strong>PDF 提取 · 分页 / 滚动阅读</strong></div></div><button className="button secondary full" data-testid="settings-about-more" onClick={() => setAboutOpen(true)}>查看原型说明</button></div></section>
    <p className="settings-signoff"><Icon name="book" size={15} /> 少一点打断，多一点阅读。</p>

    {clearOpen && <Dialog title="清空全部数据？" testId="clear-dialog" onClose={() => setClearOpen(false)} confirmLabel="清空全部数据" danger confirmDisabled={confirmText !== '清空'} onConfirm={() => { onClearData(); setClearOpen(false); setConfirmText(''); }}><p>将删除 <strong>{books.length} 本书</strong>、全部阅读进度和阅读偏好，并重置外观设置。此操作无法撤销。</p><label className="confirm-label">输入 <strong>清空</strong> 以确认<input value={confirmText} onChange={e => setConfirmText(e.target.value)} placeholder="输入清空" aria-label="输入清空以确认" data-testid="clear-confirm-input" /></label></Dialog>}
    {aboutOpen && <Dialog title="关于这个原型" testId="about-dialog" onClose={() => setAboutOpen(false)}><p>阅页展示从导入到阅读的完整体验。样例书籍均为合成文本，不包含真实出版物。</p><ul className="dialog-list"><li>不连接真实 Google Drive，不发起真实下载。</li><li>本地 PDF 会真实读取所选文件，正文写入 localStorage，图片存入 IndexedDB。</li><li>支持文字型 PDF 提取与分页 / 滚动阅读；不支持 EPUB、账户登录、云同步和真实设备常亮。</li><li>进度和设置保存在当前浏览器；清除站点数据会丢失。</li></ul></Dialog>}
    {offlineOpen && <Dialog title="切换到离线模拟？" testId="offline-dialog" onClose={() => setOfflineOpen(false)} confirmLabel="切换到离线" onConfirm={() => { onOfflineChange?.(!offline); setOfflineOpen(false); }}><p>{offline ? '将恢复在线模拟，可以继续浏览 Drive 样例。' : '将隐藏在线服务入口。已保存的 {books.length} 本书仍可阅读，Drive 文件选择会暂时不可用。'}</p></Dialog>}
  </main>;
}
