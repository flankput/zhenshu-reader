import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { beforeEach, expect, it, vi } from 'vitest';
import { ReaderView } from './ReaderView';
import { DEFAULT_READING_SETTINGS, type Book, type ReadingSettings } from '../types';

const settings: ReadingSettings = { ...DEFAULT_READING_SETTINGS, fontSize: 20, lineHeight: 1.75 };
function makeBook(): Book {
  return { id: 'scroll-book', title: '滚动测试', author: '本地', format: 'txt', source: 'drive', content: Array.from({ length: 18 }, (_, index) => `第 ${index + 1} 章\n正文 ${index + 1}`).join('\n\n'), progress: 0, currentChapter: 1, addedAt: 0 };
}
function showToolbar() { fireEvent.click(screen.getByTestId('reader-content')); }
function mockScroll(element: HTMLElement, top: number) {
  Object.defineProperty(element, 'scrollHeight', { configurable: true, value: 1800 });
  Object.defineProperty(element, 'clientHeight', { configurable: true, value: 600 });
  element.scrollTop = top;
  fireEvent.scroll(element);
}

beforeEach(() => localStorage.clear());

it('renders the whole book in scroll mode and tracks a chapter crossing', () => {
  render(<ReaderView book={makeBook()} settings={settings} onSettingsChange={vi.fn()} onBack={vi.fn()} />);
  expect(screen.queryByTestId('reader-scroll-book')).toBeNull();
  showToolbar();
  fireEvent.click(screen.getByRole('button', { name: '滚动' }));
  expect(screen.getAllByTestId('reader-chapter-title')).toHaveLength(18);
  expect(screen.getByText('第 18 章')).toBeTruthy();
  const content = screen.getByTestId('reader-content');
  mockScroll(content, 1300);
  expect(JSON.parse(localStorage.getItem('yueye:reader:scroll-book')!).chapterId).toBe('chapter-18');
});

it('persists mode and preserves the same chapter and ratio when switching both ways', () => {
  const book = makeBook();
  const view = render(<ReaderView book={book} settings={settings} onSettingsChange={vi.fn()} onBack={vi.fn()} />);
  mockScroll(screen.getByTestId('reader-content'), 600);
  showToolbar(); fireEvent.click(screen.getByRole('button', { name: '滚动' }));
  expect(localStorage.getItem('yueye:reader-mode')).toBe('scroll');
  showToolbar(); fireEvent.click(screen.getByRole('button', { name: '分页' }));
  expect(screen.getByTestId('reader-chapter-title').textContent).toBe('第 1 章');
  expect(screen.getByTestId('reader-content').scrollTop).toBe(600);
  expect(localStorage.getItem('yueye:reader-mode')).toBe('paginated');
  showToolbar(); fireEvent.click(screen.getByRole('button', { name: '滚动' }));
  expect(localStorage.getItem('yueye:reader-mode')).toBe('scroll');
  view.unmount();
  render(<ReaderView book={book} settings={settings} onSettingsChange={vi.fn()} onBack={vi.fn()} />);
  fireEvent.click(screen.getByRole('button', { name: '显示阅读工具栏' }));
  expect(screen.getByRole('button', { name: '滚动' }).getAttribute('aria-pressed')).toBe('true');
  expect(screen.getAllByTestId('reader-chapter-title')).toHaveLength(18);
});

it('keeps TOC navigation and pagination as the default', () => {
  localStorage.setItem('yueye:reader-mode', 'scroll');
  render(<ReaderView book={makeBook()} settings={settings} onSettingsChange={vi.fn()} onBack={vi.fn()} />);
  showToolbar(); fireEvent.click(screen.getByTestId('reader-toc-button'));
  fireEvent.change(screen.getByTestId('toc-search-input'), { target: { value: '第 18 章' } });
  fireEvent.click(screen.getByTestId('chapter-row-chapter-18'));
  expect(JSON.parse(localStorage.getItem('yueye:reader:scroll-book')!).chapterId).toBe('chapter-18');
});

it("restores and saves long scroll books without loading lazy offscreen images", async () => {
  const book = makeBook();
  book.content = Array.from({ length: 30 }, (_, index) => `第 ${index + 1} 章\n正文 ${index + 1}\n\n![图](pdf-image://book/0/img)`).join("\n\n");
  localStorage.setItem("yueye:reader-mode", "scroll");
  localStorage.setItem("yueye:reader:scroll-book", JSON.stringify({ chapterId: "chapter-25", scrollRatio: 0.5 }));
  const { container } = render(<ReaderView book={book} settings={settings} onSettingsChange={vi.fn()} onBack={vi.fn()} />);
  const images = Array.from(container.querySelectorAll("img"));
  images.forEach(image => Object.defineProperty(image, "complete", { configurable: true, value: false }));
  await waitFor(() => expect(JSON.parse(localStorage.getItem("yueye:reader:scroll-book")!).chapterId).toBe("chapter-25"));
  expect(images.some(image => image.getAttribute("src")?.startsWith("blob:"))).toBe(false);
});

it('toggles the toolbar when clicking body paragraph text without selecting text', () => {
  render(<ReaderView book={makeBook()} settings={settings} onSettingsChange={vi.fn()} onBack={vi.fn()} />);
  expect(screen.getByTestId('reader-toolbar')).not.toBeVisible();
  fireEvent.click(screen.getByText('正文 1'));
  expect(screen.getByTestId('reader-toolbar')).toBeVisible();
});

it('releases pendingImages after 300ms timeout so stalled images never block scroll saving', async () => {
  const book = makeBook();
  book.content = Array.from({ length: 18 }, (_, index) => `第 ${index + 1} 章\n正文 ${index + 1}\n\n![图](images/fog-lamp.svg)`).join('\n\n');
  const { container } = render(<ReaderView book={book} settings={{ ...settings, readerMode: 'scroll' }} onSettingsChange={vi.fn()} onBack={vi.fn()} />);
  const images = Array.from(container.querySelectorAll('img'));
  images.forEach((img) => Object.defineProperty(img, 'complete', { configurable: true, value: false }));
  // Re-trigger mode switch to enter pendingImages with incomplete images
  fireEvent.click(screen.getByRole('button', { name: '显示阅读工具栏' }));
  fireEvent.click(screen.getByRole('button', { name: '分页' }));
  fireEvent.click(screen.getByRole('button', { name: '显示阅读工具栏' }));
  fireEvent.click(screen.getByRole('button', { name: '滚动' }));
  const content = screen.getByTestId('reader-content');
  await waitFor(() => {
    mockScroll(content, 1300);
    expect(JSON.parse(localStorage.getItem('yueye:reader:scroll-book') ?? '{}').chapterId).toBe('chapter-18');
  }, { timeout: 1500 });
});
