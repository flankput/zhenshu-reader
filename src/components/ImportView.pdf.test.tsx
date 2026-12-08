import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { beforeEach, expect, it, vi } from 'vitest';
import { installFileArrayBuffer } from '../test/fileReader';
import { ImportView } from './ImportView';

vi.mock('../lib/pdf', () => ({ extractPdfBook: vi.fn() }));
import { extractPdfBook } from '../lib/pdf';

installFileArrayBuffer();
beforeEach(() => vi.clearAllMocks());

it('imports a real chosen PDF and keeps the mock Drive flow available', async () => {
  vi.mocked(extractPdfBook).mockResolvedValue({ content: '# 第一章\n真实正文', title: '本地书籍', format: 'pdf' });
  const onImported = vi.fn();
  const { container } = render(<ImportView onImported={onImported} onOpenBook={vi.fn()} onBackToLibrary={vi.fn()} />);
  const input = container.querySelector('input[type="file"]') as HTMLInputElement;
  expect(input.accept).toBe('.pdf,application/pdf');
  const file = new File([new Uint8Array([37, 80, 68, 70])], '本地书籍.pdf', { type: 'application/pdf' });
  fireEvent.change(input, { target: { files: [file] } });
  expect(screen.getByTestId('pdf-import-status').textContent).toContain('正在读取');
  await waitFor(() => expect(onImported).toHaveBeenCalledTimes(1));
  expect(vi.mocked(extractPdfBook).mock.calls[0][1]).toBe('本地书籍.pdf');
  expect(onImported.mock.calls[0][0][0]).toMatchObject({ title: '本地书籍', format: 'pdf', source: 'drive' });
  expect(screen.getByTestId('pdf-import-status').textContent).toContain('导入完成');
  expect(screen.getByTestId('drive-auth-start')).toBeTruthy();
});

it('shows PDF errors and can cancel an active import', async () => {
  vi.mocked(extractPdfBook).mockRejectedValue(new Error('PDF 已加密'));
  const { container } = render(<ImportView onImported={vi.fn()} onOpenBook={vi.fn()} onBackToLibrary={vi.fn()} />);
  fireEvent.change(container.querySelector('input[type="file"]')!, { target: { files: [new File(['bad'], 'bad.pdf', { type: 'application/pdf' })] } });
  await waitFor(() => expect(screen.getByTestId('pdf-import-status').textContent).toContain('PDF 已加密'));
  let finishCancellation!: () => void;
  vi.mocked(extractPdfBook).mockImplementation((_data, _name, _id, _progress, signal) => new Promise((_resolve, reject) => {
    finishCancellation = () => reject(new DOMException('已取消 PDF 导入', 'AbortError'));
    signal?.addEventListener('abort', finishCancellation, { once: true });
  }));
  fireEvent.change(container.querySelector('input[type="file"]')!, { target: { files: [new File(['ok'], 'ok.pdf', { type: 'application/pdf' })] } });
  fireEvent.click(screen.getByTestId('pdf-import-cancel'));
  expect(screen.getByTestId('pdf-import-status').textContent).toContain('正在取消');
  expect(container.querySelector('input[type="file"]')).toHaveProperty('disabled', true);
  await waitFor(() => expect(finishCancellation).toBeTypeOf('function'));
  finishCancellation();
  await waitFor(() => expect(screen.getByTestId('pdf-import-status').textContent).toContain('已取消'));
  expect(container.querySelector('input[type="file"]')).toHaveProperty('disabled', false);
});
