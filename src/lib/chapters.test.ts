import { describe, expect, it } from 'vitest';
import { calculateProgress, clampRatio, splitChapters } from './chapters';
import { resolveImagePath } from './markdown';
describe('splitChapters', () => {
  it('recognizes Chinese TXT headings', () => {
    const chapters = splitChapters('序言\n第一卷 山下\n正文一\n第二章\n1\n2\n第三节\n第三节不是标题\n第一回\n尾声', 'txt');
    expect(chapters.map(chapter => chapter.title)).toEqual(['第一卷 山下', '第二章', '第一回']);
  });
  it('recognizes Markdown and PDF headings and strips empty TOC chapters', () => {
    expect(splitChapters('# 书名\n序言正文\n## 第一章\n甲\n# 第二章\n丙', 'md').map(chapter => chapter.title)).toEqual(['书名', '第一章', '第二章']);
    expect(splitChapters('## 第一章\n甲\n## 第二章\n丙', 'pdf').map(chapter => chapter.title)).toEqual(['第一章', '第二章']);
  });
  it('strips guided TOC with word-count suffixes and unguided repeated TOC entries', () => {
    const guided = [
      '# 章节目录',
      '## 第 1 章 晨雾（1681 字）',
      '## 第 2 章 渡口（2040 字）',
      '## 第 1 章 晨雾',
      '第一章正文。',
      '## 第 2 章 渡口',
      '第二章正文。',
    ].join('\n');
    expect(splitChapters(guided, 'md').map((c) => c.title)).toEqual(['第 1 章 晨雾', '第 2 章 渡口']);

    const unguided = [
      '第 112 章 初雪',
      '第 113 章 炉火',
      '第 114 章 长街',
      '第 112 章 初雪',
      '初雪正文。',
      '第 113 章 炉火',
      '炉火正文。',
      '第 114 章 长街',
      '长街正文。',
    ].join('\n');
    expect(splitChapters(unguided, 'txt').map((c) => c.title)).toEqual(['第 112 章 初雪', '第 113 章 炉火', '第 114 章 长街']);
  });
  it('preserves short diary chapters with body text', () => {
    const diary = '第 1 章 12月1日\n晴。\n第 2 章 12月2日\n风。\n第 3 章 12月3日\n雨。';
    expect(splitChapters(diary, 'txt')).toHaveLength(3);
  });
  it('handles heading-free and empty input', () => {
    expect(splitChapters('没有标题\n123', 'txt')).toHaveLength(1);
    expect(splitChapters('', 'txt')).toEqual([]);
  });
});
describe('calculateProgress', () => {
  it('weights chapters and clamps ratios', () => {
    const chapters = [{ id: 'chapter-1', title: '一', content: 'a'.repeat(100) }, { id: 'chapter-2', title: '二', content: 'b'.repeat(300) }];
    expect(calculateProgress(chapters, { chapterId: 'chapter-1', scrollRatio: 0.5 })).toBe(12.5);
    expect(calculateProgress(chapters, { chapterId: 'chapter-2', scrollRatio: 1 })).toBe(100);
    expect(clampRatio(Number.NaN)).toBe(0);
  });
});
describe('resolveImagePath', () => {
  it('rejects unsafe paths', () => {
    expect(resolveImagePath('./images/a.jpg')).toBe('images/a.jpg');
    expect(resolveImagePath('../secret.jpg')).toBe('');
    expect(resolveImagePath('javascript:alert(1)')).toBe('');
  });
});
