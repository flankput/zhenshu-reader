import { useEffect, useRef, type ReactNode } from 'react';
import { BottomNav } from './BottomNav';
import './shell.css';

export type View = 'library' | 'import' | 'settings';
export type Theme = 'day' | 'sepia' | 'night';

export function Icon({ name, size = 20 }: { name: 'library' | 'import' | 'settings' | 'search' | 'sort' | 'close' | 'folder' | 'file' | 'check' | 'warning' | 'chevron' | 'book' | 'arrow' | 'more' | 'image' | 'info' | 'sun' | 'moon' | 'eye' | 'refresh'; size?: number }) {
  const paths: Record<string, ReactNode> = {
    library: <><path d="M4 4h5v16H4zM11 4h4v16h-4zM17 5l3 14" /></>,
    import: <><path d="M12 4v11m-4-4 4 4 4-4M5 17v3h14v-3" /></>,
    settings: <><path d="M4 7h16M4 17h16" /><circle cx="9" cy="7" r="2.5" /><circle cx="15" cy="17" r="2.5" /></>,
    search: <><circle cx="10.5" cy="10.5" r="6.5" /><path d="m16 16 4 4" /></>,
    sort: <><path d="M5 6h14M5 12h10M5 18h6" /></>,
    close: <path d="m6 6 12 12M18 6 6 18" />,
    folder: <path d="M3 7V5h7l2 3h9v11H3z" />,
    file: <><path d="M6 3h8l4 4v14H6zM14 3v5h5" /><path d="M9 13h6M9 17h6" /></>,
    check: <path d="m5 12 4 4L19 6" />,
    warning: <><path d="M12 3 2.5 20h19z" /><path d="M12 9v5M12 17v.5" /></>,
    chevron: <path d="m9 5 7 7-7 7" />,
    book: <><path d="M3 5c4-1 7 0 9 2 2-2 5-3 9-2v14c-4-1-7 0-9 2-2-2-5-3-9-2zM12 7v14" /></>,
    arrow: <path d="M20 12H4m6-6-6 6 6 6" />,
    more: <><circle cx="5" cy="12" r="1" /><circle cx="12" cy="12" r="1" /><circle cx="19" cy="12" r="1" /></>,
    image: <><rect x="3" y="4" width="18" height="16" rx="2" /><circle cx="8" cy="9" r="1.5" /><path d="m3 17 5-5 4 4 3-3 6 5" /></>,
    info: <><circle cx="12" cy="12" r="9" /><path d="M12 11v6M12 7v.5" /></>,
    sun: <><circle cx="12" cy="12" r="4" /><path d="M12 2v2M12 20v2M2 12h2M20 12h2M5 5l1.5 1.5M17.5 17.5 19 19M5 19l1.5-1.5M17.5 6.5 19 5" /></>,
    moon: <path d="M20 15.5A9 9 0 0 1 8.5 4 9 9 0 1 0 20 15.5Z" />,
    eye: <><path d="M2 12s4-7 10-7 10 7 10 7-4 7-10 7S2 12 2 12Z" /><circle cx="12" cy="12" r="3" /></>,
    refresh: <><path d="M20 7v5h-5M4 17v-5h5" /><path d="M6 8a7 7 0 0 1 12-2l2 3M4 15l2 3a7 7 0 0 0 12-2" /></>,
  };
  return <svg aria-hidden="true" width={size} height={size} viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.8" strokeLinecap="round" strokeLinejoin="round" focusable="false">{paths[name]}</svg>;
}

export type AppShellProps = {
  children: ReactNode;
  view: View;
  onViewChange: (view: View) => void;
  theme?: Theme;
  offline?: boolean;
  onDismissOffline?: () => void;
};

export function AppShell({ children, view, onViewChange, theme = 'day', offline, onDismissOffline }: AppShellProps) {
  return (
    <div className="app-canvas" data-theme={theme}>
      <div className="app-shell" data-testid="app-shell">
        <div className="status-safe" aria-hidden="true"><span>9:41</span><span>5G · 100%</span></div>
        {offline && <div className="offline-banner" role="status" data-testid="offline-banner"><Icon name="info" size={16} /><span>离线模式：已保存的书仍可阅读</span>{onDismissOffline && <button className="icon-button compact" aria-label="关闭离线提示" onClick={onDismissOffline}><Icon name="close" size={16} /></button>}</div>}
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
