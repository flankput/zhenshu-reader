import { Icon, type View } from './AppShell';

export type BottomNavProps = { view: View; onViewChange: (view: View) => void };

export function BottomNav({ view, onViewChange }: BottomNavProps) {
  const items = [
    { view: 'library' as const, label: '书库', icon: 'library' as const },
    { view: 'import' as const, label: '导入', icon: 'import' as const },
    { view: 'settings' as const, label: '设置', icon: 'settings' as const },
  ];
  return (
    <nav className="bottom-nav" aria-label="主导航" data-testid="bottom-nav">
      {items.map(item => <button key={item.view} className={`nav-item ${view === item.view ? 'active' : ''}`} aria-current={view === item.view ? 'page' : undefined} data-testid={`nav-${item.view}`} onClick={() => onViewChange(item.view)}><Icon name={item.icon} size={20} /><span>{item.label}</span></button>)}
    </nav>
  );
}
