import { useEffect, useRef, type ReactNode } from 'react';
import {
  buildAppearanceStyleVars,
  resolveAppearanceSettings,
  resolvePalette,
} from '../lib/themeEngine';
import { DEFAULT_READING_SETTINGS, type ReaderTheme, type ReadingSettings } from '../types';
import { BottomNav } from './BottomNav';
import './motion.css';
import './shell.css';

export type View = 'library' | 'import' | 'settings';
export type Theme = ReaderTheme;

export type IconName =
  | 'library'
  | 'import'
  | 'settings'
  | 'search'
  | 'sort'
  | 'gridView'
  | 'listView'
  | 'close'
  | 'folder'
  | 'file'
  | 'check'
  | 'warning'
  | 'chevron'
  | 'book'
  | 'arrow'
  | 'more'
  | 'image'
  | 'info'
  | 'sun'
  | 'moon'
  | 'eye'
  | 'refresh'
  | 'toc'
  | 'typography'
  | 'palette'
  | 'pageMode'
  | 'scrollMode'
  | 'prev'
  | 'next'
  | 'gallery'
  | 'plus'
  | 'trash'
  | 'sparkle';

type IconSpec = {
  /** 底层遮罩/轨道层（如 settings 滑轨与居中镂空圆，确保激活态与双色模式均清晰） */
  underlay?: ReactNode;
  /** 双色柔光与温润实心模式使用的内腔填充层 */
  fill?: ReactNode;
  /** 主描边路径 */
  stroke: ReactNode;
};

const ICON_SPECS: Record<IconName, IconSpec> = {
  library: {
    fill: (
      <>
        <rect className="ic-library-book1" x="4" y="4" width="4.5" height="16" rx="1" />
        <rect x="10.5" y="4" width="4" height="16" rx="1" />
      </>
    ),
    stroke: (
      <>
        <rect className="ic-library-book1" x="4" y="4" width="4.5" height="16" rx="1" />
        <rect x="10.5" y="4" width="4" height="16" rx="1" />
        <path className="ic-library-tilt" d="M17.2 5l2.8 14.2" />
      </>
    ),
  },
  import: {
    fill: <rect x="4.5" y="15" width="15" height="5" rx="1.5" />,
    stroke: (
      <>
        <g className="ic-import-arrow">
          <path d="M12 4v10.5" />
          <path d="m8.2 10.8 3.8 3.8 3.8-3.8" />
        </g>
        <path d="M4.5 16.5v2A1.5 1.5 0 0 0 6 20h12a1.5 1.5 0 0 0 1.5-1.5v-2" />
      </>
    ),
  },
  settings: {
    underlay: (
      <>
        <path className="icon-stroke" d="M4 7.5h16M4 16.5h16" />
        <circle className="ic-settings-knob1" cx="9" cy="7.5" r="2.3" stroke="none" fill="var(--icon-cutout, var(--surface))" />
        <circle className="ic-settings-knob2" cx="15" cy="16.5" r="2.3" stroke="none" fill="var(--icon-cutout, var(--surface))" />
      </>
    ),
    fill: (
      <>
        <circle className="ic-settings-knob1" cx="9" cy="7.5" r="2.3" />
        <circle className="ic-settings-knob2" cx="15" cy="16.5" r="2.3" />
      </>
    ),
    stroke: (
      <>
        <circle className="ic-settings-knob1" cx="9" cy="7.5" r="2.3" />
        <circle className="ic-settings-knob2" cx="15" cy="16.5" r="2.3" />
      </>
    ),
  },
  search: {
    fill: <circle className="ic-search-group" cx="10.5" cy="10.5" r="6.2" />,
    stroke: (
      <g className="ic-search-group">
        <circle cx="10.5" cy="10.5" r="6.2" />
        <path d="m15.3 15.3 4.4 4.4" />
      </g>
    ),
  },
  sort: {
    stroke: (
      <>
        <path className="ic-sort-1" d="M4.5 6.5h15" />
        <path className="ic-sort-2" d="M4.5 12h10.5" />
        <path className="ic-sort-3" d="M4.5 17.5h6" />
      </>
    ),
  },
  gridView: {
    fill: (
      <>
        <rect className="ic-grid-tl" x="4" y="4" width="6.5" height="6.5" rx="1.4" />
        <rect className="ic-grid-tr" x="13.5" y="4" width="6.5" height="6.5" rx="1.4" />
        <rect className="ic-grid-bl" x="4" y="13.5" width="6.5" height="6.5" rx="1.4" />
        <rect className="ic-grid-br" x="13.5" y="13.5" width="6.5" height="6.5" rx="1.4" />
      </>
    ),
    stroke: (
      <>
        <rect className="ic-grid-tl" x="4" y="4" width="6.5" height="6.5" rx="1.4" />
        <rect className="ic-grid-tr" x="13.5" y="4" width="6.5" height="6.5" rx="1.4" />
        <rect className="ic-grid-bl" x="4" y="13.5" width="6.5" height="6.5" rx="1.4" />
        <rect className="ic-grid-br" x="13.5" y="13.5" width="6.5" height="6.5" rx="1.4" />
      </>
    ),
  },
  listView: {
    stroke: (
      <>
        <path className="ic-toc-l1" d="M4.5 6.5h15" />
        <path className="ic-toc-l2" d="M4.5 12h15" />
        <path className="ic-toc-l3" d="M4.5 17.5h15" />
      </>
    ),
  },
  close: {
    stroke: (
      <g className="ic-close-x">
        <path d="m6.5 6.5 11 11M17.5 6.5l-11 11" />
      </g>
    ),
  },
  folder: {
    fill: <path d="M3 7V5h7l2 3h9v11H3z" />,
    stroke: <path d="M3 7V5h7l2 3h9v11H3z" />,
  },
  file: {
    fill: <path d="M6 3h8l4 4v14H6z" />,
    stroke: (
      <>
        <path d="M6 3h8l4 4v14H6zM14 3v5h5" />
        <path d="M9 13h6M9 17h6" />
      </>
    ),
  },
  check: {
    stroke: <path className="ic-check-path" d="m5 12.5 4.2 4.2L19 7" />,
  },
  warning: {
    fill: <path d="M12 3 2.5 20h19z" />,
    stroke: (
      <>
        <path d="M12 3 2.5 20h19z" />
        <path d="M12 9v5M12 17v.5" />
      </>
    ),
  },
  chevron: {
    stroke: <path className="ic-arrow-right" d="m9 5.5 6.5 6.5L9 18.5" />,
  },
  book: {
    fill: (
      <>
        <path className="ic-book-left" d="M3 5.5c3.8-.9 6.8 0 9 2v13c-2.2-2-5.2-2.9-9-2z" />
        <path className="ic-book-right" d="M21 5.5c-3.8-.9-6.8 0-9 2v13c2.2-2 5.2-2.9 9-2z" />
      </>
    ),
    stroke: (
      <>
        <path className="ic-book-left" d="M3 5.5c3.8-.9 6.8 0 9 2v13c-2.2-2-5.2-2.9-9-2z" />
        <path className="ic-book-right" d="M21 5.5c-3.8-.9-6.8 0-9 2v13c2.2-2 5.2-2.9 9-2z" />
      </>
    ),
  },
  arrow: {
    stroke: (
      <g className="ic-arrow-left">
        <path d="M19.5 12h-15" />
        <path d="m10.5 6-6 6 6 6" />
      </g>
    ),
  },
  more: {
    fill: (
      <>
        <circle className="ic-dot-1" cx="5.5" cy="12" r="1.4" />
        <circle className="ic-dot-2" cx="12" cy="12" r="1.4" />
        <circle className="ic-dot-3" cx="18.5" cy="12" r="1.4" />
      </>
    ),
    stroke: (
      <>
        <circle className="ic-dot-1" cx="5.5" cy="12" r="1.2" fill="currentColor" />
        <circle className="ic-dot-2" cx="12" cy="12" r="1.2" fill="currentColor" />
        <circle className="ic-dot-3" cx="18.5" cy="12" r="1.2" fill="currentColor" />
      </>
    ),
  },
  image: {
    fill: <rect x="3" y="4" width="18" height="16" rx="2" />,
    stroke: (
      <>
        <rect x="3" y="4" width="18" height="16" rx="2" />
        <circle cx="8" cy="9" r="1.5" />
        <path d="m3 17 5-5 4 4 3-3 6 5" />
      </>
    ),
  },
  info: {
    fill: <circle cx="12" cy="12" r="9" />,
    stroke: (
      <>
        <circle cx="12" cy="12" r="9" />
        <path d="M12 11v6M12 7v.5" />
      </>
    ),
  },
  sun: {
    fill: <circle cx="12" cy="12" r="4" />,
    stroke: (
      <>
        <circle cx="12" cy="12" r="4" />
        <g className="ic-sun-rays">
          <path d="M12 2.5v2M12 19.5v2M2.5 12h2M19.5 12h2M5.3 5.3l1.4 1.4M17.3 17.3l1.4 1.4M5.3 18.7l1.4-1.4M17.3 6.7l1.4-1.4" />
        </g>
      </>
    ),
  },
  moon: {
    fill: <path className="ic-moon-body" d="M20 15.2A8.5 8.5 0 0 1 8.8 4 8.5 8.5 0 1 0 20 15.2Z" />,
    stroke: <path className="ic-moon-body" d="M20 15.2A8.5 8.5 0 0 1 8.8 4 8.5 8.5 0 1 0 20 15.2Z" />,
  },
  eye: {
    fill: <circle cx="12" cy="12" r="3" />,
    stroke: (
      <>
        <path d="M2 12s4-7 10-7 10 7 10 7-4 7-10 7S2 12 2 12Z" />
        <circle cx="12" cy="12" r="3" />
      </>
    ),
  },
  refresh: {
    stroke: (
      <>
        <path d="M20 7v5h-5M4 17v-5h5" />
        <path d="M6 8a7 7 0 0 1 12-2l2 3M4 15l2 3a7 7 0 0 0 12-2" />
      </>
    ),
  },
  toc: {
    fill: (
      <>
        <rect x="4" y="5.5" width="3" height="3" rx="0.8" />
        <rect x="4" y="10.5" width="3" height="3" rx="0.8" />
        <rect x="4" y="15.5" width="3" height="3" rx="0.8" />
      </>
    ),
    stroke: (
      <>
        <circle cx="5" cy="7" r="1" />
        <circle cx="5" cy="12" r="1" />
        <circle cx="5" cy="17" r="1" />
        <path className="ic-toc-l1" d="M9 7h10.5" />
        <path className="ic-toc-l2" d="M9 12h10.5" />
        <path className="ic-toc-l3" d="M9 17h7.5" />
      </>
    ),
  },
  typography: {
    fill: <path className="ic-typo-a" d="M4.5 18 9 6h1.5l4.5 12h-2l-1-3H7.5l-1 3z" />,
    stroke: (
      <>
        <g className="ic-typo-a">
          <path d="M4 18 8.5 6h1.5L14.5 18M6.2 14h6.1" />
        </g>
        <path d="M16.5 11.5c0-1.1 1-1.8 2.2-1.8 1.2 0 2.1.7 2.1 2V18M20.8 14.5c-1.7 0-4 .4-4 1.9 0 1 1 1.7 2 1.7s1.7-.5 2-1.2" />
      </>
    ),
  },
  palette: {
    fill: <path className="ic-palette-body" d="M12 3a9 9 0 1 0 0 18h1.2a2.2 2.2 0 0 0 1.5-3.8 1.5 1.5 0 0 1 1.1-2.6H18a3 3 0 0 0 3-3A8.5 8.5 0 0 0 12 3Z" />,
    stroke: (
      <g className="ic-palette-body">
        <path d="M12 3a9 9 0 1 0 0 18h1.2a2.2 2.2 0 0 0 1.5-3.8 1.5 1.5 0 0 1 1.1-2.6H18a3 3 0 0 0 3-3A8.5 8.5 0 0 0 12 3Z" />
        <circle cx="7.8" cy="11.5" r="1" />
        <circle cx="10.8" cy="7.6" r="1" />
        <circle cx="15.2" cy="8.6" r="1" />
      </g>
    ),
  },
  pageMode: {
    fill: <rect x="4" y="4.5" width="7.5" height="15" rx="1.2" />,
    stroke: (
      <g className="ic-typo-a">
        <rect x="3.5" y="4.5" width="17" height="15" rx="2" />
        <path d="M12 4.5v15M7 9.5h2.5M7 13h2.5M14.5 9.5H17M14.5 13H17" />
      </g>
    ),
  },
  scrollMode: {
    fill: <rect x="5" y="4" width="14" height="16" rx="2" />,
    stroke: (
      <>
        <rect x="5" y="4" width="14" height="16" rx="2" />
        <path d="M8.5 9h7M8.5 12.5h7M8.5 16h4.5" />
      </>
    ),
  },
  prev: {
    stroke: <path className="ic-arrow-left" d="m15 6-6 6 6 6" />,
  },
  next: {
    stroke: <path className="ic-arrow-right" d="m9 6 6 6-6 6" />,
  },
  gallery: {
    fill: <rect x="3" y="5" width="14" height="14" rx="2" />,
    stroke: (
      <>
        <rect x="3" y="5" width="14" height="14" rx="2" />
        <path d="M7 15l3-3 3 3 2-2 2 2M19 8v9a2 2 0 0 1-2 2H8" />
      </>
    ),
  },
  plus: {
    stroke: <path d="M12 5v14M5 12h14" />,
  },
  trash: {
    fill: <path d="M6 7h12l-1 13H7z" />,
    stroke: (
      <>
        <path d="M4 7h16M9 4h6M6 7l1 13h10l1-13M10 11v5M14 11v5" />
      </>
    ),
  },
  sparkle: {
    fill: <path className="ic-sun-rays" d="M12 3l2.2 6.8L21 12l-6.8 2.2L12 21l-2.2-6.8L3 12l6.8-2.2z" />,
    stroke: <path className="ic-sun-rays" d="M12 3l2.2 6.8L21 12l-6.8 2.2L12 21l-2.2-6.8L3 12l6.8-2.2z" />,
  },
};

export function Icon({ name, size = 20, className = '' }: { name: IconName; size?: number; className?: string }) {
  const spec = ICON_SPECS[name];
  return (
    <svg
      aria-hidden="true"
      className={`app-icon${className ? ` ${className}` : ''}`}
      width={size}
      height={size}
      viewBox="0 0 24 24"
      fill="none"
      stroke="currentColor"
      strokeLinecap="round"
      strokeLinejoin="round"
      focusable="false"
    >
      {spec.underlay && <g className="icon-underlay">{spec.underlay}</g>}
      {spec.fill && <g className="icon-fill" stroke="none">{spec.fill}</g>}
      <g className="icon-stroke">{spec.stroke}</g>
    </svg>
  );
}

const NAV_ITEMS: { view: View; label: string; icon: IconName }[] = [
  { view: 'library', label: '书库', icon: 'library' },
  { view: 'import', label: '导入', icon: 'import' },
  { view: 'settings', label: '设置', icon: 'settings' },
];

export type AppShellProps = {
  children: ReactNode;
  view: View;
  onViewChange: (view: View) => void;
  theme?: Theme;
  settings?: ReadingSettings;
  offline?: boolean;
  onDismissOffline?: () => void;
};

export function AppShell({ children, view, onViewChange, theme = 'day', settings, offline, onDismissOffline }: AppShellProps) {
  const effectiveSettings: ReadingSettings = settings ?? { ...DEFAULT_READING_SETTINGS, theme };
  const app = resolveAppearanceSettings(effectiveSettings);
  const palette = resolvePalette(effectiveSettings, false);
  const styleVars = buildAppearanceStyleVars(effectiveSettings, 'shell');
  const activeIdx = Math.max(0, NAV_ITEMS.findIndex(item => item.view === view));

  return (
    <div
      className="app-canvas"
      data-theme={effectiveSettings.theme}
      data-is-dark={palette.isDark ? 'true' : 'false'}
      data-icon-style={app.iconStyle}
      data-button-style={app.buttonStyle}
      data-icon-tint={app.iconTintMode}
      style={styleVars}
    >
      <div
        className="app-shell"
        data-testid="app-shell"
        data-is-dark={palette.isDark ? 'true' : 'false'}
        data-bg-texture={palette.effectiveTexture}
      >
        {/* 桌面端（≥ 768px）顶部极简毛玻璃居中胶囊导航 */}
        <header className="desktop-nav-bar" data-testid="desktop-nav">
          <div className="desktop-nav-inner">
            <div className="brand-wordmark">
              <strong>枕书</strong>
              <span>Zhenshu</span>
            </div>
            <nav className="top-pill-nav" aria-label="桌面主导航">
              <div
                className="top-pill-indicator"
                aria-hidden="true"
                style={{ transform: `translateX(${activeIdx * 100}%)` }}
              />
              {NAV_ITEMS.map(item => (
                <button
                  key={item.view}
                  type="button"
                  className={`top-pill-item anim-trigger${view === item.view ? ' active' : ''}`}
                  aria-current={view === item.view ? 'page' : undefined}
                  data-testid={`desktop-nav-${item.view}`}
                  onClick={() => onViewChange(item.view)}
                >
                  <Icon name={item.icon} size={17} />
                  <span>{item.label}</span>
                </button>
              ))}
            </nav>
            <div className="desktop-nav-right">
              <span className="desktop-version-label">v1.2.0</span>
            </div>
          </div>
        </header>

        {offline && (
          <div className="offline-banner" role="status" data-testid="offline-banner">
            <Icon name="info" size={16} />
            <span>离线模式：已保存的书仍可阅读</span>
            {onDismissOffline && (
              <button className="icon-button compact anim-trigger" aria-label="关闭离线提示" onClick={onDismissOffline}>
                <Icon name="close" size={16} />
              </button>
            )}
          </div>
        )}
        <div className="shell-viewport" key={view}>{children}</div>
        <div className="nav-spacer" aria-hidden="true" />
        <BottomNav view={view} onViewChange={onViewChange} />
      </div>
    </div>
  );
}

export type DialogProps = {
  title: string;
  children: ReactNode;
  onClose: () => void;
  testId: string;
  confirmLabel?: string;
  onConfirm?: () => void;
  cancelLabel?: string;
  danger?: boolean;
  confirmDisabled?: boolean;
};

export function Dialog({ title, children, onClose, testId, confirmLabel, onConfirm, cancelLabel = '取消', danger, confirmDisabled }: DialogProps) {
  const ref = useRef<HTMLDivElement>(null);
  useEffect(() => {
    const previous = document.activeElement as HTMLElement | null;
    const target = ref.current?.querySelector<HTMLElement>('button');
    target?.focus();
    const keydown = (event: KeyboardEvent) => {
      if (event.key === 'Escape') onClose();
      if (event.key === 'Tab' && ref.current) {
        const items = Array.from(ref.current.querySelectorAll<HTMLElement>('button:not(:disabled), [href], input, [tabindex="0"]'));
        const first = items[0]; const last = items[items.length - 1];
        if (event.shiftKey && document.activeElement === first) { event.preventDefault(); last?.focus(); }
        if (!event.shiftKey && document.activeElement === last) { event.preventDefault(); first?.focus(); }
      }
    };
    document.addEventListener('keydown', keydown);
    return () => { document.removeEventListener('keydown', keydown); previous?.focus(); };
  }, [onClose]);
  return (
    <div className="modal-layer">
      <div className="modal-backdrop" onClick={onClose} aria-hidden="true" />
      <div className="dialog" role="dialog" aria-modal="true" aria-label={title} data-testid={testId} ref={ref}>
        <h2>{title}</h2>
        <div className="dialog-copy">{children}</div>
        <div className="dialog-actions">
          <button className="button secondary" onClick={onClose}>{cancelLabel}</button>
          {confirmLabel && <button className={`button ${danger ? 'danger' : 'primary'}`} disabled={confirmDisabled} onClick={onConfirm}>{confirmLabel}</button>}
        </div>
      </div>
    </div>
  );
}
