import { expect, it } from 'vitest';
import { paginateChapter } from './pagination';
it('splits long chapters in order and restores a page from ratio', () => {
  const pages = paginateChapter('甲'.repeat(1800), 700);
  expect(pages).toHaveLength(3);
  expect(pages.map(page => page.content).join('')).toBe('甲'.repeat(1800));
  expect(pages[1].startRatio).toBeCloseTo(7 / 18);
});
it('keeps short chapters and image blocks intact', () => {
  expect(paginateChapter('短文')).toHaveLength(1);
  const image = '![图](pdf-image://book/0/image)';
  expect(paginateChapter(image + '\n\n' + '文'.repeat(2000)).some(page => page.content.includes(image))).toBe(true);
});
