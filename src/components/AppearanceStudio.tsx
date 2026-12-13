import { useEffect, useState, type CSSProperties } from 'react';
import {
  ACCENT_PRESETS,
  BG_TEXTURES,
  BUTTON_STYLES,
  DEFAULT_CUSTOM_BG,
  ICON_STYLES,
  ICON_TINT_MODES,
  MAX_CUSTOM_THEMES,
  QUICK_BG_SWATCHES,
  THEME_PRESETS,
  assessContrast,
  buildAppearanceStyleVars,
  deleteCustomTheme,
  getThemeDisplayName,
  hexToHsv,
  hsvToHex,
  isCustomThemeActive,
  normalizeHex,
  optimizeTextColorForBg,
  resolveAppearanceSettings,
  resolvePalette,
  upsertCustomTheme,
} from '../lib/themeEngine';
import type { CustomThemePreset, ReadingSettings } from '../types';
import { Icon } from './AppShell';
import './appearance.css';

type ColorTab = 'bg' | 'accent';

const CORE_THEME_KEYS = new Set(['day', 'sepia', 'night', 'oled']);

export function AppearancePreviewCard({ settings }: { settings: ReadingSettings }) {
  const app = resolveAppearanceSettings(settings);
  const readerPalette = resolvePalette(settings, true);
  const previewStyle = buildAppearanceStyleVars(settings, 'reader');
  const contrast = assessContrast(readerPalette.text, readerPalette.background);

  return (
    <div
      className="studio-preview-card"
      data-testid="appearance-preview-card"
      data-bg-texture={app.bgTexture}
      data-is-dark={readerPalette.isDark ? 'true' : 'false'}
      data-icon-style={app.iconStyle}
      data-button-style={app.buttonStyle}
      data-icon-tint={app.iconTintMode}
      style={previewStyle}
    >
      <div className="studio-preview-head">
        <span className="studio-preview-chapter">实时外观预览</span>
        <span className={`studio-preview-badge ${contrast.isWarning ? 'is-warn' : ''}`}>
          {contrast.level} {contrast.ratio.toFixed(1)}:1
        </span>
      </div>
      <div className="studio-preview-title">山水清音集 · 第一章</div>
      <p
        className="studio-preview-excerpt"
        style={{
          fontFamily: settings.fontFamily === 'serif' ? '"Songti SC","SimSun",serif' : 'inherit',
          textIndent: settings.firstLineIndent ? '2em' : '0',
          fontSize: `${Math.min(16, Math.max(13, settings.fontSize - 3))}px`,
          lineHeight: settings.lineHeight,
        }}
      >
        白纸黑字，删繁就简。所有按键与交互反馈退居秩序之中，只保留纸面与文字的宁静张力。
      </p>
      <div className="studio-preview-foot">
        <span className="studio-preview-pill">继续阅读</span>
        <span className="studio-preview-ghost">目录</span>
        <span className="studio-preview-icons">
          <Icon name="toc" size={14} />
          <Icon name="palette" size={14} />
          <Icon name="typography" size={14} />
        </span>
      </div>
    </div>
  );
}

export type AppearanceStudioProps = {
  settings: ReadingSettings;
  onChange: (next: ReadingSettings) => void;
  /** 'settings' 完整工作室；'sheet' 阅读器弹层紧凑模式 */
  variant?: 'settings' | 'sheet';
  /** 在设置页左栏已渲染 Sticky 预览卡时隐藏内部预览卡 */
  hidePreview?: boolean;
};

export function AppearanceStudio({
  settings,
  onChange,
  variant = 'settings',
  hidePreview = false,
}: AppearanceStudioProps) {
  const app = resolveAppearanceSettings(settings);
  const readerPalette = resolvePalette(settings, true);
  const [colorTab, setColorTab] = useState<ColorTab>('bg');
  const [manualTextOpen, setManualTextOpen] = useState(() => Boolean(app.customTextColor));
  const [saveFormOpen, setSaveFormOpen] = useState(false);
  const [draftSchemeName, setDraftSchemeName] = useState('');
  const [editingSlotId, setEditingSlotId] = useState<string | null>(null);
  const [advancedOpen, setAdvancedOpen] = useState(false);

  const activeBgHex = settings.theme === 'custom'
    ? (app.customBgColor || DEFAULT_CUSTOM_BG)
    : readerPalette.background;
  const activeAccentHex = app.accentColor || readerPalette.accent;
  const activeTextHex = readerPalette.text;

  const [bgHexInput, setBgHexInput] = useState(activeBgHex);
  const [accentHexInput, setAccentHexInput] = useState(activeAccentHex);
  const [textHexInput, setTextHexInput] = useState(activeTextHex);
  const [hexError, setHexError] = useState('');

  useEffect(() => {
    setBgHexInput(activeBgHex);
  }, [activeBgHex]);

  useEffect(() => {
    setAccentHexInput(activeAccentHex);
  }, [activeAccentHex]);

  useEffect(() => {
    setTextHexInput(activeTextHex);
  }, [activeTextHex]);

  const patch = (partial: Partial<ReadingSettings>) => onChange({ ...settings, ...partial });

  const applyBgHex = (hex: string) => {
    const norm = normalizeHex(hex);
    if (!norm) return;
    patch({
      theme: 'custom',
      customBgColor: norm,
    });
  };

  const applyAccentHex = (hex: string) => {
    if (!hex) {
      patch({ accentColor: '' });
      return;
    }
    const norm = normalizeHex(hex);
    if (!norm) return;
    patch({ accentColor: norm });
  };

  const applyTextHex = (hex: string) => {
    if (!hex) {
      patch({ customTextColor: '' });
      return;
    }
    const norm = normalizeHex(hex);
    if (!norm) return;
    patch({
      theme: 'custom',
      customBgColor: app.customBgColor || readerPalette.background,
      customTextColor: norm,
    });
  };

  const [bgHsv, updateBgHsv] = useStableHsv(activeBgHex);
  const [accentHsv, updateAccentHsv] = useStableHsv(activeAccentHex);
  const [textHsv, updateTextHsv] = useStableHsv(activeTextHex);
  const contrast = assessContrast(activeTextHex, activeBgHex);

  const handleHexInputChange = (raw: string, target: 'bg' | 'accent' | 'text') => {
    const cleaned = raw.trim();
    const withHash = cleaned && !cleaned.startsWith('#') ? `#${cleaned}` : cleaned;
    if (target === 'bg') setBgHexInput(withHash);
    if (target === 'accent') setAccentHexInput(withHash);
    if (target === 'text') setTextHexInput(withHash);

    if (!withHash) {
      setHexError('');
      if (target === 'accent') applyAccentHex('');
      if (target === 'text') applyTextHex('');
      return;
    }
    const norm = normalizeHex(withHash);
    if (norm) {
      setHexError('');
      if (target === 'bg') applyBgHex(norm);
      if (target === 'accent') applyAccentHex(norm);
      if (target === 'text') applyTextHex(norm);
    } else if (withHash.length >= 7) {
      setHexError('请输入合法的 6 位色值，例如 #F7F2E7');
    } else {
      setHexError('');
    }
  };

  const handleSaveScheme = () => {
    const nextList = upsertCustomTheme(app.customThemes, {
      id: editingSlotId ?? undefined,
      name: draftSchemeName,
      bgHex: activeBgHex,
      textHex: app.customTextColor,
      accentHex: app.accentColor,
      texture: app.bgTexture,
    });
    patch({
      theme: 'custom',
      customBgColor: activeBgHex,
      customThemes: nextList,
    });
    setSaveFormOpen(false);
    setDraftSchemeName('');
    setEditingSlotId(null);
  };

  const handleApplyScheme = (slot: CustomThemePreset) => {
    patch({
      theme: 'custom',
      customBgColor: slot.bgHex,
      customTextColor: slot.textHex,
      accentColor: slot.accentHex,
      bgTexture: slot.texture,
    });
    setManualTextOpen(Boolean(slot.textHex));
  };

  const handleDeleteScheme = (slot: CustomThemePreset) => {
    const nextList = deleteCustomTheme(app.customThemes, slot.id);
    patch({
      customThemes: nextList,
    });
  };

  const corePresets = THEME_PRESETS.filter(p => CORE_THEME_KEYS.has(p.key));
  const extraPresets = THEME_PRESETS.filter(p => !CORE_THEME_KEYS.has(p.key));
  const primaryThemeList = variant === 'settings' ? corePresets : THEME_PRESETS;

  const renderThemeButton = (preset: (typeof THEME_PRESETS)[number]) => {
    const active = settings.theme === preset.key;
    return (
      <button
        key={preset.key}
        type="button"
        role="radio"
        aria-checked={active}
        className={`studio-theme-card ${active ? 'is-active' : ''}`}
        data-testid={`settings-theme-${preset.key}`}
        onClick={() => patch({ theme: preset.key })}
      >
        <span
          className="studio-theme-swatch"
          style={{
            background: preset.bg,
            borderColor: preset.isDark ? 'rgba(255,255,255,0.2)' : 'rgba(0,0,0,0.12)',
          }}
          aria-hidden="true"
        >
          <i style={{ background: preset.accent }} />
        </span>
        <span className="studio-theme-name">{preset.name}</span>
      </button>
    );
  };

  const advancedContent = (
    <div className="studio-advanced-stack">
      {variant === 'settings' && (
        <div className="studio-block">
          <div className="setting-label">
            <div>
              <strong>更多书卷主题</strong>
              <small>竹韵青、暮霞笺、晴岚灰与暗夜松</small>
            </div>
          </div>
          <div className="studio-theme-grid" role="radiogroup" aria-label="扩展主题">
            {extraPresets.map(renderThemeButton)}
          </div>
        </div>
      )}

      {/* 已保存自定义方案槽位 */}
      <div className="studio-block studio-slots-block">
        <div className="setting-label">
          <div>
            <strong>自定义方案</strong>
            <small>最多保存 {MAX_CUSTOM_THEMES} 套个人配色与纸纹组合</small>
          </div>
          <button
            type="button"
            className="studio-mini-action anim-trigger"
            data-testid="custom-theme-save-open"
            disabled={app.customThemes.length >= MAX_CUSTOM_THEMES && !editingSlotId}
            onClick={() => {
              setEditingSlotId(null);
              setDraftSchemeName('');
              setSaveFormOpen(v => !v);
            }}
          >
            <Icon name="plus" size={14} />
            <span>{app.customThemes.length >= MAX_CUSTOM_THEMES ? `已满 (${MAX_CUSTOM_THEMES}/${MAX_CUSTOM_THEMES})` : '保存当前方案'}</span>
          </button>
        </div>

        {saveFormOpen && (
          <div className="studio-save-form" data-testid="custom-theme-save-form">
            <input
              type="text"
              maxLength={20}
              value={draftSchemeName}
              onChange={e => setDraftSchemeName(e.target.value)}
              placeholder="方案名称（留空自动命名）"
              aria-label="自定义方案名称"
              data-testid="custom-theme-name-input"
            />
            <button type="button" className="button primary studio-save-btn" data-testid="custom-theme-save-confirm" onClick={handleSaveScheme}>
              {editingSlotId ? '覆盖更新' : '保存'}
            </button>
          </div>
        )}

        {app.customThemes.length > 0 && (
          <div className="studio-slot-list" data-testid="custom-theme-list">
            {app.customThemes.map(slot => {
              const isCurrent = isCustomThemeActive(settings, slot);
              return (
                <div key={slot.id} className={`studio-slot-chip ${isCurrent ? 'is-active' : ''}`} data-testid={`custom-theme-slot-${slot.id}`}>
                  <button type="button" className="studio-slot-apply" onClick={() => handleApplyScheme(slot)}>
                    <span className="studio-slot-swatch" style={{ background: slot.bgHex }} aria-hidden="true">
                      <em style={{ background: slot.accentHex || readerPalette.accent }} />
                    </span>
                    <span className="studio-slot-name">{slot.name}</span>
                  </button>
                  <button
                    type="button"
                    className="studio-slot-del"
                    aria-label={`更新方案 ${slot.name}`}
                    title="用当前设置覆盖此方案"
                    onClick={() => {
                      setEditingSlotId(slot.id);
                      setDraftSchemeName(slot.name);
                      setSaveFormOpen(true);
                    }}
                  >
                    <Icon name="refresh" size={13} />
                  </button>
                  <button
                    type="button"
                    className="studio-slot-del"
                    aria-label={`删除方案 ${slot.name}`}
                    data-testid={`custom-theme-delete-${slot.id}`}
                    onClick={() => handleDeleteScheme(slot)}
                  >
                    <Icon name="trash" size={13} />
                  </button>
                </div>
              );
            })}
          </div>
        )}
      </div>

      {/* 自由取色区：背景色 / 主题强调色 双标签 */}
      <div className="studio-block">
        <div className="segmented two studio-color-tabs" role="tablist" aria-label="自由配色选项">
          <button
            type="button"
            role="tab"
            aria-selected={colorTab === 'bg'}
            data-testid="studio-tab-bg"
            onClick={() => { setColorTab('bg'); setHexError(''); }}
          >
            背景色 {settings.theme === 'custom' ? `· ${activeBgHex}` : ''}
          </button>
          <button
            type="button"
            role="tab"
            aria-selected={colorTab === 'accent'}
            data-testid="studio-tab-accent"
            onClick={() => { setColorTab('accent'); setHexError(''); }}
          >
            主题强调色 {app.accentColor ? `· ${app.accentColor}` : '· 默认'}
          </button>
        </div>

        {colorTab === 'bg' ? (
          <div className="studio-picker-panel" data-testid="studio-bg-panel">
            <div className="studio-swatch-row" aria-label="精选阅读背景色">
              {QUICK_BG_SWATCHES.map(sw => (
                <button
                  key={sw.hex}
                  type="button"
                  title={`${sw.name} ${sw.hex}`}
                  aria-label={`背景色 ${sw.name}`}
                  className={`studio-color-dot ${settings.theme === 'custom' && activeBgHex === sw.hex ? 'is-active' : ''}`}
                  style={{ background: sw.hex }}
                  data-testid={`quick-bg-${sw.hex.slice(1)}`}
                  onClick={() => applyBgHex(sw.hex)}
                />
              ))}
            </div>

            <HsvSliders
              prefix="bg"
              hsv={bgHsv}
              onChange={(h, s, v) => updateBgHsv(h, s, v, applyBgHex)}
            />

            <div className="studio-hex-row">
              <span className="studio-hex-chip" style={{ background: activeBgHex }} aria-hidden="true" />
              <label className="studio-hex-label">
                <span>HEX 色值</span>
                <input
                  type="text"
                  value={bgHexInput}
                  onChange={e => handleHexInputChange(e.target.value, 'bg')}
                  placeholder="#F7F2E7"
                  maxLength={7}
                  data-testid="studio-bg-hex-input"
                />
              </label>
              <span className={`studio-contrast-badge ${contrast.isWarning ? 'is-warn' : 'is-pass'}`} data-testid="studio-contrast-badge">
                {contrast.label}
              </span>
            </div>
            {hexError && <p className="studio-hex-error" role="alert">{hexError}</p>}

            <div className="toggle-row studio-inline-toggle">
              <div className="setting-label">
                <label htmlFor={`bg-apply-global-${variant}`}>
                  <strong>背景色同步应用于书库与设置</strong>
                  <small>关闭后仅阅读器正文应用自定义背景与纸纹，书库保持素白或墨砚底色</small>
                </label>
                <span className="switch">
                  <input
                    id={`bg-apply-global-${variant}`}
                    type="checkbox"
                    role="switch"
                    aria-checked={app.bgApplyGlobal}
                    checked={app.bgApplyGlobal}
                    data-testid="studio-bg-global-toggle"
                    onChange={e => patch({ bgApplyGlobal: e.target.checked })}
                  />
                  <i aria-hidden="true" />
                </span>
              </div>
            </div>

            {/* 折叠式手动微调正文字色 + 一键优化可读性 */}
            <div className="studio-text-tweak">
              <div className="studio-tweak-head">
                <button
                  type="button"
                  className="studio-tweak-toggle"
                  aria-expanded={manualTextOpen}
                  data-testid="studio-manual-text-toggle"
                  onClick={() => setManualTextOpen(v => !v)}
                >
                  <span>手动微调正文字色</span>
                  <small>{app.customTextColor ? app.customTextColor : '自动护眼对比度 (AAA)'}</small>
                </button>
                {(contrast.isWarning || app.customTextColor) && (
                  <button
                    type="button"
                    className="studio-optimize-btn anim-trigger"
                    data-testid="studio-optimize-contrast-btn"
                    onClick={() => {
                      const optimized = optimizeTextColorForBg(activeBgHex, app.customTextColor);
                      applyTextHex(optimized);
                    }}
                  >
                    <Icon name="sparkle" size={13} />
                    <span>一键优化可读性</span>
                  </button>
                )}
              </div>

              {manualTextOpen && (
                <div className="studio-tweak-body" data-testid="studio-manual-text-body">
                  <HsvSliders
                    prefix="text"
                    hsv={textHsv}
                    onChange={(h, s, v) => updateTextHsv(h, s, v, applyTextHex)}
                  />
                  <div className="studio-hex-row">
                    <span className="studio-hex-chip" style={{ background: activeTextHex }} aria-hidden="true" />
                    <label className="studio-hex-label">
                      <span>文字 HEX</span>
                      <input
                        type="text"
                        value={textHexInput}
                        onChange={e => handleHexInputChange(e.target.value, 'text')}
                        placeholder="#0F0F10"
                        maxLength={7}
                        data-testid="studio-text-hex-input"
                      />
                    </label>
                    <button
                      type="button"
                      className="studio-mini-action"
                      onClick={() => applyTextHex('')}
                    >
                      恢复自动字色
                    </button>
                  </div>
                </div>
              )}
            </div>
          </div>
        ) : (
          <div className="studio-picker-panel" data-testid="studio-accent-panel">
            <div className="studio-accent-grid">
              <button
                type="button"
                className={`studio-accent-pill ${!app.accentColor ? 'is-active' : ''}`}
                data-testid="accent-preset-default"
                onClick={() => applyAccentHex('')}
              >
                <span className="studio-accent-dot auto-dot" aria-hidden="true" />
                <span>跟随主题</span>
              </button>
              {ACCENT_PRESETS.map(preset => (
                <button
                  key={preset.hex}
                  type="button"
                  className={`studio-accent-pill ${app.accentColor === preset.hex ? 'is-active' : ''}`}
                  data-testid={`accent-preset-${preset.hex.slice(1)}`}
                  onClick={() => applyAccentHex(preset.hex)}
                >
                  <span className="studio-accent-dot" style={{ background: preset.hex }} aria-hidden="true" />
                  <span>{preset.name}</span>
                </button>
              ))}
            </div>

            <HsvSliders
              prefix="accent"
              hsv={accentHsv}
              onChange={(h, s, v) => updateAccentHsv(h, s, v, applyAccentHex)}
            />

            <div className="studio-hex-row">
              <span className="studio-hex-chip" style={{ background: activeAccentHex }} aria-hidden="true" />
              <label className="studio-hex-label">
                <span>强调色 HEX</span>
                <input
                  type="text"
                  value={accentHexInput}
                  onChange={e => handleHexInputChange(e.target.value, 'accent')}
                  placeholder="#111111"
                  maxLength={7}
                  data-testid="studio-accent-hex-input"
                />
              </label>
            </div>
            {hexError && <p className="studio-hex-error" role="alert">{hexError}</p>}
          </div>
        )}
      </div>

      {/* 程序化纸纹 */}
      <div className="studio-block">
        <div className="setting-label">
          <div>
            <strong>纸纹质感</strong>
            <small>轻量程序化肌理，深浅底色自适应且不干扰文字清晰度</small>
          </div>
          <span>{BG_TEXTURES.find(t => t.key === app.bgTexture)?.label}</span>
        </div>
        <div className="studio-texture-grid" role="radiogroup" aria-label="纸纹质感" data-testid="studio-bg-texture">
          {BG_TEXTURES.map(tex => (
            <button
              key={tex.key}
              type="button"
              role="radio"
              aria-checked={app.bgTexture === tex.key}
              className={`studio-texture-card ${app.bgTexture === tex.key ? 'is-active' : ''}`}
              data-testid={`studio-texture-${tex.key}`}
              onClick={() => patch({ bgTexture: tex.key })}
            >
              <span
                className="studio-texture-thumb"
                data-bg-texture={tex.key}
                data-is-dark={readerPalette.isDark ? 'true' : 'false'}
                style={{ backgroundColor: readerPalette.background }}
                aria-hidden="true"
              />
              <strong>{tex.label}</strong>
              <small>{tex.desc}</small>
            </button>
          ))}
        </div>
      </div>

      {/* 图标色彩 */}
      <div className="studio-block">
        <div className="setting-label">
          <div>
            <strong>图标色彩</strong>
            <small>常规工具栏与操作图标采用中性素雅或呼应主题强调色</small>
          </div>
          <span>{ICON_TINT_MODES.find(m => m.key === app.iconTintMode)?.label}</span>
        </div>
        <div className="segmented two studio-axis-group" role="radiogroup" aria-label="图标色彩" data-testid="studio-icon-tint">
          {ICON_TINT_MODES.map(opt => (
            <button
              key={opt.key}
              type="button"
              role="radio"
              aria-checked={app.iconTintMode === opt.key}
              data-testid={`studio-icon-tint-${opt.key}`}
              onClick={() => patch({ iconTintMode: opt.key })}
            >
              {opt.label}
            </button>
          ))}
        </div>
      </div>
    </div>
  );

  return (
    <div className={`studio-root studio-${variant}`} data-testid="appearance-studio">
      {variant === 'settings' && !hidePreview && <AppearancePreviewCard settings={settings} />}

      {/* 核心主题预设 */}
      <div className="studio-block">
        <div className="setting-label">
          <div>
            <strong>主题预设</strong>
            <small>{app.bgApplyGlobal ? '书库、阅读器与导入页同步切换' : '当前背景仅应用于阅读器正文区'}</small>
          </div>
          <span data-testid="settings-theme-value">{getThemeDisplayName(settings.theme)}</span>
        </div>

        <div className="studio-theme-grid" role="radiogroup" aria-label="阅读主题" data-testid="settings-theme">
          {primaryThemeList.map(renderThemeButton)}
        </div>
      </div>

      {/* 图标风格 */}
      <div className="studio-block">
        <div className="setting-label">
          <div>
            <strong>图标风格</strong>
            <small>全局 SVG 双层图标实时联动</small>
          </div>
          <span>{ICON_STYLES.find(i => i.key === app.iconStyle)?.label}</span>
        </div>
        <div className="segmented studio-axis-group" role="radiogroup" aria-label="图标风格" data-testid="studio-icon-style">
          {ICON_STYLES.map(opt => (
            <button
              key={opt.key}
              type="button"
              role="radio"
              aria-checked={app.iconStyle === opt.key}
              data-testid={`studio-icon-style-${opt.key}`}
              onClick={() => patch({ iconStyle: opt.key })}
            >
              {opt.label}
            </button>
          ))}
        </div>
      </div>

      {/* 按键形态 */}
      <div className="studio-block">
        <div className="setting-label">
          <div>
            <strong>按键形态</strong>
            <small>主按钮、卡片与胶囊的全局圆角联动</small>
          </div>
          <span>{BUTTON_STYLES.find(b => b.key === app.buttonStyle)?.label}</span>
        </div>
        <div className="segmented studio-axis-group" role="radiogroup" aria-label="按键形态" data-testid="studio-button-style">
          {BUTTON_STYLES.map(opt => (
            <button
              key={opt.key}
              type="button"
              role="radio"
              aria-checked={app.buttonStyle === opt.key}
              data-testid={`studio-button-style-${opt.key}`}
              onClick={() => patch({ buttonStyle: opt.key })}
            >
              {opt.label}
            </button>
          ))}
        </div>
      </div>

      {/* 高级外观定制：设置页默认折叠，阅读器弹层直接展开 */}
      {variant === 'settings' ? (
        <div className="studio-block">
          <button
            type="button"
            className="collapse-toggle anim-trigger"
            aria-expanded={advancedOpen}
            data-testid="studio-advanced-toggle"
            onClick={() => setAdvancedOpen(v => !v)}
          >
            <span className="collapse-toggle-label">
              <Icon name="palette" size={18} />
              <span>展开高级外观定制（8 套主题 / 自由取色 / 纸纹）</span>
            </span>
            <span className={`collapse-chevron${advancedOpen ? ' open' : ''}`} aria-hidden="true">
              <Icon name="chevron" size={16} />
            </span>
          </button>
          <div className={`collapse-body${advancedOpen ? ' open' : ''}`} aria-hidden={!advancedOpen} data-testid="studio-advanced-body">
            <div className="collapse-inner">
              <div className="collapse-pad">
                {advancedContent}
              </div>
            </div>
          </div>
        </div>
      ) : (
        advancedContent
      )}
    </div>
  );
}

function useStableHsv(hex: string) {
  const [hsv, setHsv] = useState(() => hexToHsv(hex));
  useEffect(() => {
    setHsv(prev => {
      if (hsvToHex(prev.h, prev.s, prev.v) === hex) return prev;
      const next = hexToHsv(hex);
      return {
        h: next.s === 0 ? prev.h : next.h,
        s: next.v === 0 ? prev.s : next.s,
        v: next.v,
      };
    });
  }, [hex]);
  const update = (h: number, s: number, v: number, apply: (newHex: string) => void) => {
    setHsv({ h, s, v });
    apply(hsvToHex(h, s, v));
  };
  return [hsv, update] as const;
}

function HsvSliders({
  prefix,
  hsv,
  onChange,
}: {
  prefix: string;
  hsv: { h: number; s: number; v: number };
  onChange: (h: number, s: number, v: number) => void;
}) {
  const satStart = hsvToHex(hsv.h, 0, Math.max(hsv.v, 0.25));
  const satEnd = hsvToHex(hsv.h, 1, Math.max(hsv.v, 0.25));
  const valEnd = hsvToHex(hsv.h, hsv.s, 1);

  return (
    <div className="hsv-sliders">
      <label className="hsv-row">
        <span>色相</span>
        <input
          type="range"
          min={0}
          max={360}
          step={1}
          value={Math.round(hsv.h)}
          aria-label={`${prefix} 色相`}
          data-testid={`studio-${prefix}-hue`}
          className="hsv-range hsv-hue"
          onChange={e => onChange(Number(e.target.value), hsv.s, hsv.v)}
        />
        <output>{Math.round(hsv.h)}°</output>
      </label>
      <label className="hsv-row">
        <span>饱和度</span>
        <input
          type="range"
          min={0}
          max={100}
          step={1}
          value={Math.round(hsv.s * 100)}
          aria-label={`${prefix} 饱和度`}
          data-testid={`studio-${prefix}-sat`}
          className="hsv-range"
          style={{ '--track-bg': `linear-gradient(to right, ${satStart}, ${satEnd})` } as CSSProperties}
          onChange={e => onChange(hsv.h, Number(e.target.value) / 100, hsv.v)}
        />
        <output>{Math.round(hsv.s * 100)}%</output>
      </label>
      <label className="hsv-row">
        <span>明度</span>
        <input
          type="range"
          min={0}
          max={100}
          step={1}
          value={Math.round(hsv.v * 100)}
          aria-label={`${prefix} 明度`}
          data-testid={`studio-${prefix}-val`}
          className="hsv-range"
          style={{ '--track-bg': `linear-gradient(to right, #000000, ${valEnd})` } as CSSProperties}
          onChange={e => onChange(hsv.h, hsv.s, Number(e.target.value) / 100)}
        />
        <output>{Math.round(hsv.v * 100)}%</output>
      </label>
    </div>
  );
}
