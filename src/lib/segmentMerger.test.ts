import { describe, expect, it } from 'vitest';
import {
  isEffectivelyEmptyChapter,
  mergeSegmentSnapshots,
  realignWebProgressAfterMerge,
  reorganizeSnapshotChapters,
} from './segmentMerger';
import type { BookSegmentSnapshot } from '../types';

describe('segmentMerger', () => {
  it('sorts out-of-order segments, updates revised chapter, and preserves old chapter when new is blank', () => {
    const s1: BookSegmentSnapshot = {
      segmentId: 's1',
      sourceName: '星海纪元 第1-3章.docx',
      format: 'docx',
      sha256: 'sha1',
      importedAt: 100,
      segmentLabel: '第1-3章',
      chapters: [
        { title: '第1章 启程', content: '第一章正文。' },
        { title: '第2章 暗流', content: '第二章原始完整正文，绝不能被空白覆盖。' },
        { title: '第3章 初遇', content: '第三章初版正文。' },
      ],
    };
    const s2: BookSegmentSnapshot = {
      segmentId: 's2',
      sourceName: '星海纪元 第7-9章.md',
      format: 'md',
      sha256: 'sha2',
      importedAt: 200,
      segmentLabel: '第7-9章',
      chapters: [
        { title: '第7章 跃迁', content: '第七章正文。' },
        { title: '第8章 星门', content: '第八章正文。' },
      ],
    };
    const s3: BookSegmentSnapshot = {
      segmentId: 's3',
      sourceName: '星海纪元 第4-6章.txt',
      format: 'txt',
      sha256: 'sha3',
      importedAt: 300,
      segmentLabel: '第4-6章',
      chapters: [
        { title: '第2章 暗流', content: '第2章 暗流\n---' },
        { title: '第3章 初遇', content: '第三章修订版正文。' },
        { title: '第4章 航路', content: '第四章正文。' },
      ],
    };

    const merged = mergeSegmentSnapshots([s2, s1, s3], '星海纪元');
    expect(merged.chapters.map(c => c.title)).toEqual([
      '第1章 启程',
      '第2章 暗流',
      '第3章 初遇',
      '第4章 航路',
      '第7章 跃迁',
      '第8章 星门',
    ]);
    expect(merged.chapters[1].content).toBe('第二章原始完整正文，绝不能被空白覆盖。');
    expect(merged.chapters[2].content).toBe('第三章修订版正文。');
    expect(merged.stats).toEqual({ added: 6, updated: 1, skipped: 0, skippedBlank: 1 });

    const realigned = realignWebProgressAfterMerge(merged.chapters, '第7章 跃迁', 4, 80);
    expect(realigned.currentChapter).toBe(5);
  });

  it('treats chapter with image as non-empty', () => {
    expect(isEffectivelyEmptyChapter({ title: '第1章', content: '![插图](pdf-image://b/1/i.png)' })).toBe(false);
    expect(isEffectivelyEmptyChapter({ title: '第1章', content: '第1章\n---' })).toBe(true);
  });

  it('reorganizes image-only pseudo chapters and anchors unnumbered chapters in merge', () => {
    const reorganized = reorganizeSnapshotChapters([
      { title: '云山1', content: '![图1](pdf-image://b/0/1)' },
      { title: '第1章 初雪', content: '第一章正文。' },
      { title: '云山2', content: '![图2](pdf-image://b/2/2)' },
      { title: '第2章 渡口', content: '第二章正文。' },
    ]);
    expect(reorganized.map(c => c.title)).toEqual(['第1章 初雪', '第2章 渡口']);
    expect(reorganized[0].content).toContain('![图1](pdf-image://b/0/1)');
    expect(reorganized[1].content).toContain('![图2](pdf-image://b/2/2)');

    const merged = mergeSegmentSnapshots([
      {
        segmentId: 's1',
        sourceName: '云山.pdf',
        format: 'pdf',
        sha256: 'sha',
        importedAt: 100,
        segmentLabel: '',
        chapters: [
          { title: '序言', content: '序言内容' },
          { title: '第1章', content: '正文1' },
          { title: '幕间插画', content: '插画说明文字' },
          { title: '第2章', content: '正文2' },
          { title: '后记', content: '后记内容' },
        ],
      },
    ], '云山');
    expect(merged.chapters.map(c => c.title)).toEqual(['序言', '第1章', '幕间插画', '第2章', '后记']);
  });
});
