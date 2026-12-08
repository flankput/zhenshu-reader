import { describe, expect, it } from 'vitest';
import { calculateProgress, clampRatio, splitChapters } from './chapters';
import { resolveImagePath } from './markdown';

describe('splitChapters', () => {
  it('recognizes Chinese TXT chapter, volume and episode headings without treating numbers or sections as headings', () => {
    const chapters = splitChapters('序言\n第一卷 山下\n正文一\n第二章\n1\n2\n第三节\n第三节不是标题\n第一回\n尾声', 'txt');
    expect(chapters.map((chapter) => chapter.title)).toEqual(['第一卷 山下', '第二章', '第一回']);
    expect(chapters[0].content).toContain('序言');
    expect(chapters[1].content).toBe('1\n2\n第三节\n第三节不是标题');
    expect(chapters[2].content).toContain('尾声');
  });

  it('recognizes Markdown H1/H2, ignores H3 and fenced headings', () => {
    const chapters = splitChapters('# 书名\n## 第一章\n甲\n### 小节\n乙\n```md\n## 代码不是章节\n```\n# 第二章\n丙', 'md');
    expect(chapters.map((chapter) => chapter.title)).toEqual(['书名', '第一章', '第二章']);
    expect(chapters[1].content).toContain('### 小节');
    expect(chapters[1].content).toContain('## 代码不是章节');
  });

  it('keeps heading-free TXT as one chapter and handles empty input', () => {
    expect(splitChapters('没有标题\n123\n456', 'txt')).toEqual([{ id: 'chapter-1', title: '正文', content: '没有标题\n123\n456' }]);
    expect(splitChapters('', 'txt')).toEqual([]);
  });
});

describe('calculateProgress', () => {
  const chapters = [{ id: 'chapter-1', title: '一', content: 'a'.repeat(100) }, { id: 'chapter-2', title: '二', content: 'b'.repeat(300) }];
  it('weights chapters by content and clamps within-chapter ratios', () => {
    expect(calculateProgress(chapters, { chapterId: 'chapter-1', scrollRatio: 0 })).toBe(0);
    expect(calculateProgress(chapters, { chapterId: 'chapter-1', scrollRatio: 0.5 })).toBe(12.5);
    expect(calculateProgress(chapters, { chapterId: 'chapter-2', scrollRatio: 1 })).toBe(100);
    expect(calculateProgress(chapters, { chapterId: 'chapter-2', scrollRatio: 5 })).toBe(100);
    expect(calculateProgress([], { chapterId: 'x', scrollRatio: 0 })).toBe(0);
    expect(clampRatio(Number.NaN)).toBe(0);
  });
});

describe('resolveImagePath', () => {
  it('normalizes relative paths and rejects unsafe schemes and traversal', () => {
    expect(resolveImagePath('./images/a.jpg')).toBe('images/a.jpg');
    expect(resolveImagePath('images/../cover.jpg')).toBe('cover.jpg');
    expect(resolveImagePath('images\\a.jpg')).toBe('images/a.jpg');
    expect(resolveImagePath('../secret.jpg')).toBe('');
    expect(resolveImagePath('javascript:alert(1)')).toBe('');
    expect(resolveImagePath('//example.com/a.jpg')).toBe('');
    expect(resolveImagePath('https://example.com/a.jpg')).toBe('https://example.com/a.jpg');
  });
});
