import { useEffect, useRef } from 'react';
import { DEFAULT_READING_SETTINGS, type ReadingSettings } from '../types';
import { Icon } from './AppShell';

const lineOptions = [
  { value: 1.55, label: '紧凑', testId: 'reader-line-height-compact' },
  { value: 1.9, label: '标准', testId: 'reader-line-height-standard' },
  { value: 2.2, label: '宽松', testId: 'reader-line-height-relaxed' },
];
const themeOptions = [
  { value: 'day', label: '日间 · 纯白', testId: 'reader-theme-day' },
  { value: 'sepia', label: '护眼 · 淡米', testId: 'reader-theme-sepia' },
  { value: 'night', label: '夜间 · 深灰', testId: 'reader-theme-night' },
] as const;
const modeOptions = [
  { value: 'paginated', label: '左右分页', testId: 'reader-settings-mode-paginated' },
  { value: 'scroll', label: '上下滚动', testId: 'reader-settings-mode-scroll' },
] as const;
const marginOptions = [
  { value: 16, label: '紧凑', testId: 'reader-margin-compact' },
  { value: 22, label: '标准', testId: 'reader-margin-standard' },
  { value: 30, label: '宽松', testId: 'reader-margin-relaxed' },
] as const;
const fontOptions = [
  { value: 'sans', label: '默认无衬线', testId: 'reader-font-sans' },
  { value: 'serif', label: '衬线宋体', testId: 'reader-font-serif' },
] as const;

export function ReaderSettings({ settings, onChange, onReset, onClose, onOpenAppearance }: {
  settings: ReadingSettings;
  onChange: (settings: ReadingSettings) => void;
  onReset: () => void;
  onClose: () => void;
  onOpenAppearance?: () => void;
}) {
  const titleRef = useRef<HTMLHeadingElement>(null);
  useEffect(() => {
    titleRef.current?.focus();
  }, []);
  const patch = (next: Partial<ReadingSettings>) => onChange({ ...settings, ...next });
  return (
    <div className="reader-overlay" role="presentation" onMouseDown={(event) => { if (event.target === event.currentTarget) onClose(); }}>
      <section className="reader-sheet reader-settings-sheet" role="dialog" aria-modal="true" aria-labelledby="reader-settings-title" data-testid="reader-settings-sheet">
        <header className="reader-sheet-header">
          <h2 id="reader-settings-title" tabIndex={-1} ref={titleRef}>阅读设置</h2>
          <button type="button" className="reader-icon-button" onClick={onClose} aria-label="关闭阅读设置" data-testid="reader-settings-close"><Icon name="close" size={20} /></button>
        </header>
        <div className="reader-sheet-body">
          <div className="reader-setting-row">
            <span>字号</span>
            <div className="reader-stepper">
              <button type="button" aria-label="减小字号" data-testid="reader-font-decrease" disabled={settings.fontSize <= 16} onClick={() => patch({ fontSize: settings.fontSize - 1 })}>A−</button>
              <output aria-live="polite" data-testid="reader-font-size-value">{settings.fontSize}</output>
              <button type="button" aria-label="增大字号" data-testid="reader-font-increase" disabled={settings.fontSize >= 28} onClick={() => patch({ fontSize: settings.fontSize + 1 })}>A＋</button>
            </div>
          </div>
          <fieldset className="reader-setting-group">
            <legend>行距</legend>
            <div className="reader-segmented">
              {lineOptions.map((option) => <button key={option.value} type="button" aria-pressed={settings.lineHeight === option.value} onClick={() => patch({ lineHeight: option.value })} data-testid={option.testId}>{settings.lineHeight === option.value ? '✓ ' : ''}行距：{option.label}</button>)}
            </div>
          </fieldset>
          <fieldset className="reader-setting-group">
            <legend>主题</legend>
            <div className="reader-segmented reader-theme-options">
              {themeOptions.map((option) => <button key={option.value} type="button" aria-pressed={settings.theme === option.value} onClick={() => patch({ theme: option.value })} data-testid={option.testId}>{settings.theme === option.value ? '✓ ' : ''}{option.label}</button>)}
            </div>
            {onOpenAppearance && (
              <button type="button" className="reader-text-button reader-more-theme-link" onClick={onOpenAppearance} data-testid="reader-settings-open-studio">
                展开全部 8 套主题、自由配色与纸纹定制 →
              </button>
            )}
          </fieldset>
          <div className="reader-setting-row">
            <span>段距</span>
            <div className="reader-stepper">
              <button type="button" aria-label="减小段距" data-testid="reader-para-gap-decrease" disabled={settings.paragraphSpacing <= 4} onClick={() => patch({ paragraphSpacing: Math.max(4, settings.paragraphSpacing - 4) })}>−</button>
              <output aria-live="polite" data-testid="reader-para-gap-value">{settings.paragraphSpacing}px</output>
              <button type="button" aria-label="增大段距" data-testid="reader-para-gap-increase" disabled={settings.paragraphSpacing >= 28} onClick={() => patch({ paragraphSpacing: Math.min(28, settings.paragraphSpacing + 4) })}>+</button>
            </div>
          </div>
          <div className="reader-setting-row">
            <label htmlFor="reader-first-line-indent">首行缩进两字</label>
            <button id="reader-first-line-indent" type="button" role="switch" aria-checked={settings.firstLineIndent} className={`reader-switch ${settings.firstLineIndent ? 'is-on' : ''}`} onClick={() => patch({ firstLineIndent: !settings.firstLineIndent })} data-testid="reader-indent-switch"><span /></button>
          </div>
          <fieldset className="reader-setting-group">
            <legend>页边距</legend>
            <div className="reader-segmented">
              {marginOptions.map((option) => <button key={option.value} type="button" aria-pressed={settings.horizontalMargin === option.value} onClick={() => patch({ horizontalMargin: option.value })} data-testid={option.testId}>{settings.horizontalMargin === option.value ? '✓ ' : ''}{option.label}</button>)}
            </div>
          </fieldset>
          <fieldset className="reader-setting-group">
            <legend>字体</legend>
            <div className="reader-segmented reader-segmented-two">
              {fontOptions.map((option) => <button key={option.value} type="button" aria-pressed={settings.fontFamily === option.value} onClick={() => patch({ fontFamily: option.value })} data-testid={option.testId}>{settings.fontFamily === option.value ? '✓ ' : ''}{option.label}</button>)}
            </div>
          </fieldset>
          <fieldset className="reader-setting-group">
            <legend>阅读模式</legend>
            <div className="reader-segmented reader-segmented-two">
              {modeOptions.map((option) => <button key={option.value} type="button" aria-pressed={settings.readerMode === option.value} onClick={() => patch({ readerMode: option.value })} data-testid={option.testId}>{settings.readerMode === option.value ? '✓ ' : ''}{option.label}</button>)}
            </div>
          </fieldset>
          <div className="reader-setting-row">
            <label htmlFor="reader-keep-awake">屏幕常亮（原型模拟）</label>
            <button id="reader-keep-awake" type="button" role="switch" aria-checked={settings.keepAwake} className={`reader-switch ${settings.keepAwake ? 'is-on' : ''}`} onClick={() => patch({ keepAwake: !settings.keepAwake })} data-testid="reader-keep-awake-switch"><span /></button>
          </div>
          <p className="reader-note">原型仅记录偏好，不会真正阻止屏幕熄灭；正式安卓能力将在 APK 中验证。</p>
          <button
            type="button"
            className="reader-text-button"
            onClick={() => {
              onChange(
                settings.customThemes?.length
                  ? { ...DEFAULT_READING_SETTINGS, customThemes: settings.customThemes }
                  : { ...DEFAULT_READING_SETTINGS },
              );
              onReset();
            }}
            data-testid="reader-settings-reset"
          >
            恢复默认阅读设置
          </button>
        </div>
      </section>
    </div>
  );
}
