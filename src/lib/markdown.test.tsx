import { fireEvent, render, screen } from '@testing-library/react';
import { describe, expect, it, vi } from 'vitest';
import { extractImages, Markdown } from './markdown';
import { sampleBooks, getSampleImage } from '../data/sampleBooks';

describe('extractImages', () => {
  it('extracts standard Markdown and HTML images with captions', () => {
    expect(extractImages('![灯](images/a.jpg)\n<img src="images/b.svg" alt="港">')).toEqual([
      { src: 'images/a.jpg', alt: '灯' }, { src: 'images/b.svg', alt: '港' },
    ]);
  });
});

describe('Markdown', () => {
  it('renders paragraphs and lazy-loaded Markdown/HTML images and opens a lightbox callback', () => {
    const onImage = vi.fn();
    const { container } = render(<Markdown content={'第一段\n\n![灯](images/a.jpg)\n\n<img src="images/b.svg" alt="港">'} onImage={onImage} onImageError={vi.fn()} />);
    expect(screen.getByText('第一段').tagName).toBe('P');
    const images = container.querySelectorAll('img');
    expect(images).toHaveLength(2);
    expect(images[0]).toHaveAttribute('loading', 'lazy');
    expect(images[1]).toHaveAttribute('alt', '港');
    fireEvent.click(screen.getByRole('button', { name: '查看插图：灯' }));
    expect(onImage).toHaveBeenCalledWith({ src: 'images/a.jpg', alt: '灯' });
  });

  it('renders built-in sample images as data URIs rather than requesting missing asset files', () => {
    const { container } = render(<Markdown content="![灯](images/fog-lamp.svg)" onImage={vi.fn()} onImageError={vi.fn()} />);
    expect(container.querySelector('img')?.getAttribute('src')).toMatch(/^data:image\/svg\+xml/);
  });

  it('reports image failures so the reader can offer retry', () => {
    const onImageError = vi.fn();
    const { container } = render(<Markdown content="![缺图](images/missing.svg)" onImage={vi.fn()} onImageError={onImageError} />);
    fireEvent.error(container.querySelector('img')!);
    expect(onImageError).toHaveBeenCalledWith('images/missing.svg');
  });

  it('unescapes backslash-escaped punctuation without leaking visible backslashes', () => {
    render(
      <Markdown
        content={'注意\\! \\[注1\\] \\*星号\\* \\_下划线\\_ \\`代码\\` \\> 引用 \\#标签'}
        onImage={vi.fn()}
        onImageError={vi.fn()}
      />,
    );
    const paragraph = screen.getByText('注意! [注1] *星号* _下划线_ `代码` > 引用 #标签');
    expect(paragraph.tagName).toBe('P');
    expect(paragraph.textContent).not.toContain('\\');
  });
});

describe('sample books', () => {
  it('provides at least three clearly synthetic samples, including illustrated 长夜行舟', () => {
    expect(sampleBooks.length).toBeGreaterThanOrEqual(3);
    expect(sampleBooks.every((book) => book.isSample && book.content.includes('合成样例'))).toBe(true);
    const book = sampleBooks.find((item) => item.title === '长夜行舟')!;
    expect(extractImages(book.content)).toHaveLength(3);
    expect(getSampleImage('images/fog-lamp.svg')).toMatch(/^data:image\/svg\+xml/);
    expect(book.cover).toMatch(/^data:image\/svg\+xml/);
  });
});
