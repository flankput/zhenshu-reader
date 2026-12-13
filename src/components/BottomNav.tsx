import { Icon, type View } from './AppShell';

export type BottomNavProps = { view: View; onViewChange: (view: View) => void };

const ITEMS = [
  { view: 'library' as const, label: '书库', icon: 'library' as const },
  { view: 'import' as const, label: '导入', icon: 'import' as const },
  { view: 'settings' as const, label: '设置', icon: 'settings' as const },
];

export function BottomNav({ view, onViewChange }: BottomNavProps) {
  const activeIdx = Math.max(0, ITEMS.findIndex(item => item.view === view));

  return (
    <div className="floating-nav-wrap">
      <nav className="bottom-nav floating-nav" aria-label="主导航" data-testid="bottom-nav">
        <div
          className="nav-indicator"
          aria-hidden="true"
          style={{ transform: `translateX(${activeIdx * 100}%)` }}
        />
        {ITEMS.map(item => (
          <button
            key={item.view}
            type="button"
            className={`nav-item anim-trigger${view === item.view ? ' active' : ''}`}
            aria-current={view === item.view ? 'page' : undefined}
            data-testid={`nav-${item.view}`}
            onClick={() => onViewChange(item.view)}
          >
            <Icon name={item.icon} size={18} />
            <span>{item.label}</span>
          </button>
        ))}
      </nav>
    </div>
  );
}
