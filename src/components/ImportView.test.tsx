import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { act, fireEvent, render, screen, within } from '@testing-library/react';
import { ImportView } from './ImportView';
import type { Book } from '../types';

const noop = () => {};
const props = { onImported: noop, onOpenBook: noop, onBackToLibrary: noop };
const driveAuth = () => {
  fireEvent.click(screen.getByTestId('drive-auth-start'));
  act(() => { vi.advanceTimersByTime(500); });
};
const allow = () => {
  act(() => { vi.advanceTimersByTime(500); });
  fireEvent.click(screen.getByTestId('drive-allow'));
};
const finish = async () => {
  for (let step = 0; step < 8; step += 1) {
    await act(async () => { await vi.advanceTimersByTimeAsync(450); });
  }
};

beforeEach(() => vi.useFakeTimers());
afterEach(() => { vi.useRealTimers(); vi.restoreAllMocks(); });

describe('ImportView', () => {
  it('explains simulation and requires consent without leaking a login', () => {
    render(<ImportView {...props} />);
    expect(screen.getByTestId('prototype-badge')).toHaveTextContent('原型模拟，不连接真实 Drive');
    expect(screen.getByTestId('drive-auth-screen')).toHaveTextContent('本页为合成样例与交互模拟');
    fireEvent.click(screen.getByTestId('drive-auth-start'));
    act(() => vi.advanceTimersByTime(500));
    expect(screen.getByTestId('drive-account-card')).toBeInTheDocument();
    expect(screen.queryByTestId('drive-file-list')).toBeNull();
    fireEvent.click(screen.getByTestId('drive-deny'));
    expect(screen.getByTestId('drive-auth-denied')).toHaveAttribute('role', 'alert');
    expect(screen.queryByTestId('drive-file-list')).toBeNull();
  });
  it('offers read-only browsing after denial without creating authorization', () => {
    render(<ImportView {...props} />);
    driveAuth();
    fireEvent.click(screen.getByTestId('drive-deny'));
    fireEvent.click(screen.getByTestId('drive-deny-browse'));
    expect(screen.getByTestId('drive-file-list')).toBeInTheDocument();
    expect(screen.queryByTestId('drive-logout')).toBeNull();
    expect(screen.getByRole('status')).toHaveTextContent('未授权写入模拟登录状态');
  });
  it('supports folder expansion, deduplication and keeps result page after callback', async () => {
    const onImported = vi.fn();
    render(<ImportView {...props} onImported={onImported} />);
    driveAuth(); allow();
    fireEvent.click(screen.getByRole('button', { name: '打开文件夹《小说》' }));
    fireEvent.click(screen.getByRole('checkbox', { name: '选择《长夜行舟.md》' }));
    fireEvent.click(screen.getByTestId('drive-path-root'));
    fireEvent.click(within(screen.getByTestId('drive-file-row-novels')).getByRole('checkbox'));
    fireEvent.click(screen.getByTestId('drive-import-confirm'));
    expect(screen.getAllByTestId(/^import-task-task-/)).toHaveLength(2);
    await finish();
    expect(onImported).toHaveBeenCalledOnce();
    const imported: Book[] = onImported.mock.calls[0][0];
    expect(imported.map(book => book.id)).toEqual(['drive-long-night', 'drive-mountain']);
    expect(imported.every(book => book.content.length > 50 && book.source === 'drive')).toBe(true);
    expect(screen.getByTestId('import-result-title')).toHaveTextContent('导入成功');
    expect(screen.queryByTestId('drive-file-list')).toBeNull();
  });
  it('reports partial failure, retries only the failed book and preserves successful book', async () => {
    const onImported = vi.fn();
    render(<ImportView {...props} scenarios={{ partialFailure: true }} onImported={onImported} />);
    driveAuth(); allow();
    fireEvent.click(within(screen.getByTestId('drive-file-row-novels')).getByRole('checkbox'));
    fireEvent.click(screen.getByTestId('drive-import-confirm'));
    await finish();
    expect(screen.getByTestId('import-result-title')).toHaveTextContent('部分失败');
    expect(onImported).toHaveBeenCalledOnce();
    expect(onImported.mock.calls[0][0]).toHaveLength(1);
    fireEvent.click(screen.getByTestId('import-result-retry'));
    await finish();
    expect(screen.getByTestId('import-result-title')).toHaveTextContent('导入成功');
    expect(onImported).toHaveBeenCalledTimes(2);
    expect(onImported.mock.calls[1][0]).toHaveLength(1);
  });
  it('supports single cancellation and preserves completed imports', async () => {
    const onImported = vi.fn();
    render(<ImportView {...props} onImported={onImported} />);
    driveAuth(); allow();
    fireEvent.click(within(screen.getByTestId('drive-file-row-novels')).getByRole('checkbox'));
    fireEvent.click(screen.getByTestId('drive-import-confirm'));
    fireEvent.click(screen.getAllByTestId('import-cancel-one')[0]);
    fireEvent.click(screen.getByRole('button', { name: '确认取消' }));
    await finish();
    expect(screen.getByTestId('import-result-title')).toHaveTextContent('已取消');
    expect(onImported.mock.calls[0][0]).toHaveLength(1);
  });
  it('renders unsupported, large, empty and search states without hiding failure', async () => {
    const onImported = vi.fn();
    render(<ImportView {...props} onImported={onImported} />);
    driveAuth(); allow();
    expect(screen.getByTestId('drive-file-disabled-reason')).toHaveTextContent('模拟 Drive 仅支持 TXT / Markdown');
    fireEvent.click(screen.getByRole('button', { name: '打开文件夹《小说》' }));
    expect(screen.getByTestId('drive-file-size-warning')).toBeInTheDocument();
    fireEvent.click(screen.getByTestId('drive-path-root'));
    fireEvent.change(screen.getByTestId('drive-search-input'), { target: { value: '不存在' } });
    expect(screen.getByTestId('drive-search-empty')).toBeInTheDocument();
    fireEvent.click(screen.getAllByTestId('clear-search')[0]);
    fireEvent.click(screen.getByTestId('drive-path-root'));
    fireEvent.click(screen.getByRole('button', { name: '选择《空文件夹》' }));
    expect(screen.getByTestId('drive-folder-empty')).toBeInTheDocument();
    fireEvent.click(screen.getByRole('button', { name: '返回上一级' }));
    fireEvent.click(within(screen.getByTestId('drive-file-row-novels')).getByRole('checkbox'));
    fireEvent.click(screen.getByTestId('drive-import-confirm'));
    await finish();
    expect(onImported.mock.calls[0][0][0]).toMatchObject({ id: 'drive-long-night', format: 'md' });
  });
  it('rejects an empty text body and keeps import result failure visible', async () => {
    const onImported = vi.fn();
    render(<ImportView {...props} onImported={onImported} />);
    driveAuth(); allow();
    fireEvent.click(screen.getByRole('button', { name: '打开文件夹《随手记》' }));
    fireEvent.click(screen.getByRole('checkbox', { name: '选择《一个没有正文的空文件.txt》' }));
    fireEvent.click(screen.getByTestId('drive-import-confirm'));
    await finish();
    expect(screen.getByTestId('import-result-title')).toHaveTextContent('导入失败');
    expect(screen.getByTestId('import-result-retry')).toBeInTheDocument();
    expect(onImported).not.toHaveBeenCalled();
  });
  it('surfaces auth failure and offline guard', () => {
    const { rerender } = render(<ImportView {...props} scenarios={{ authError: true }} />);
    fireEvent.click(screen.getByTestId('drive-auth-start'));
    expect(screen.getByTestId('drive-auth-error')).toHaveAttribute('role', 'alert');
    rerender(<ImportView {...props} offline />);
    expect(screen.getByTestId('drive-offline-error')).toHaveTextContent('离线时无法选择 Drive 文件');
  });
  it('labels missing image recovery without turning a successful body import into failure', async () => {
    const onImported = vi.fn();
    render(<ImportView {...props} scenarios={{ missingImage: true }} onImported={onImported} />);
    driveAuth(); allow();
    fireEvent.click(within(screen.getByTestId('drive-file-row-novels')).getByRole('checkbox'));
    fireEvent.click(screen.getByTestId('drive-import-confirm'));
    await finish();
    expect(screen.getByTestId('import-result-title')).toHaveTextContent('资源有缺失');
    expect(screen.getAllByTestId('import-result-read')).toHaveLength(2);
    expect(onImported.mock.calls[0][0]).toHaveLength(2);
  });
});
