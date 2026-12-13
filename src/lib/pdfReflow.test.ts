import { describe, expect, it } from 'vitest';
import {
  isIsolatedPageNumber,
  isPdfChapterHeading,
  joinReflowLines,
  reflowPdfPages,
  stripEdgeNoise,
  type PdfPageInput,
  type PdfTextLine,
} from './pdfReflow';

const makeLine = (
  text: string,
  yTop: number,
  overrides: Partial<PdfTextLine> = {},
): PdfTextLine => ({
  text,
  x: 72,
  yTop,
  yBottom: yTop + 12,
  width: 450,
  fontSize: 12,
  pageWidth: 595,
  pageHeight: 842,
  ...overrides,
});

describe('pdfReflow', () => {
  it('strips repeated headers, footers and isolated page numbers', () => {
    const pages: PdfPageInput[] = Array.from({ length: 5 }, (_, idx) => {
      const p = idx + 1;
      return {
        pageNumber: p,
        pageWidth: 595,
        pageHeight: 842,
        lines: [
          makeLine(`山海行记 · 第 ${p} 页`, 24, { x: 200, width: 120 }),
          makeLine(`这是第${p}页正文，应当完整保留。`, 120),
          makeLine(`- ${p} -`, 810, { x: 280, width: 30 }),
        ],
        images: [],
      };
    });
    const cleaned = stripEdgeNoise(pages);
    expect(cleaned.map((lines) => lines.map((l) => l.text))).toEqual([
      ['这是第1页正文，应当完整保留。'],
      ['这是第2页正文，应当完整保留。'],
      ['这是第3页正文，应当完整保留。'],
      ['这是第4页正文，应当完整保留。'],
      ['这是第5页正文，应当完整保留。'],
    ]);
    expect(isIsolatedPageNumber('第 12 页 / 共 40 页')).toBe(true);
    expect(isIsolatedPageNumber('12/40')).toBe(true);
    expect(isIsolatedPageNumber('第12章 渡口')).toBe(false);
  });

  it('merges hard-wrapped CJK lines, joins English hyphens and continues across pages', () => {
    expect(joinReflowLines('旅人沿', '着河流')).toBe('旅人沿着河流');
    expect(joinReflowLines('extra-', 'ordinary')).toBe('extraordinary');
    expect(joinReflowLines('hello', 'world')).toBe('hello world');

    const pages: PdfPageInput[] = [
      {
        pageNumber: 1,
        pageWidth: 595,
        pageHeight: 842,
        lines: [
          makeLine('第一章 晨光', 80, { width: 100 }),
          makeLine('山镇的灯火在暮色里一盏盏亮起，旅人沿', 110, { x: 96, width: 426 }),
          makeLine('着河流缓缓向前走去，心里记下每一次', 128, { x: 72, width: 450 }),
        ],
        images: [],
      },
      {
        pageNumber: 2,
        pageWidth: 595,
        pageHeight: 842,
        lines: [
          makeLine('微小的停顿。', 100, { x: 72, width: 110 }),
          makeLine('远处传来钟声。', 118, { x: 96, width: 120 }),
        ],
        images: [],
      },
    ];
    const blocks = reflowPdfPages(pages);
    expect(blocks).toEqual([
      { kind: 'heading', text: '第一章 晨光' },
      { kind: 'paragraph', text: '山镇的灯火在暮色里一盏盏亮起，旅人沿着河流缓缓向前走去，心里记下每一次微小的停顿。' },
      { kind: 'paragraph', text: '远处传来钟声。' },
    ]);
  });

  it('interleaves images in vertical reading order and matches unified chapter heading rules', () => {
    expect(isPdfChapterHeading('序章 迷雾')).toBe(true);
    expect(isPdfChapterHeading('引子 旧信')).toBe(true);
    expect(isPdfChapterHeading('番外 归途')).toBe(true);
    expect(isPdfChapterHeading('第17章 正文开始')).toBe(false);
    expect(isPdfChapterHeading('第17章 标题，正文内容。')).toBe(false);

    const blocks = reflowPdfPages([
      {
        pageNumber: 1,
        pageWidth: 595,
        pageHeight: 842,
        lines: [
          makeLine('插图前段落。', 100, { width: 200 }),
          makeLine('插图后段落。', 420, { width: 200 }),
        ],
        images: [
          {
            name: 'Im1',
            width: 400,
            height: 240,
            x: 100,
            yTop: 160,
            yBottom: 380,
            displayWidth: 320,
            displayHeight: 220,
            pageWidth: 595,
            pageHeight: 842,
          },
        ],
      },
    ]);
    expect(blocks).toEqual([
      { kind: 'paragraph', text: '插图前段落。' },
      { kind: 'image', name: 'Im1', width: 400, height: 240, pageIndex: 0 },
      { kind: 'paragraph', text: '插图后段落。' },
    ]);
  });

  it('strips leading TOC entries and empty chapters from reflowed PDF blocks', () => {
    const blocks = reflowPdfPages([
      {
        pageNumber: 1,
        pageWidth: 595,
        pageHeight: 842,
        lines: [
          makeLine('章节目录', 80, { width: 80 }),
          makeLine('第 1 章 晨雾', 110, { width: 100 }),
          makeLine('第 2 章 渡口', 130, { width: 100 }),
        ],
        images: [],
      },
      {
        pageNumber: 2,
        pageWidth: 595,
        pageHeight: 842,
        lines: [
          makeLine('第 1 章 晨雾', 80, { width: 100 }),
          makeLine('第一章正文内容。', 110, { width: 200 }),
          makeLine('第 2 章 渡口', 150, { width: 100 }),
          makeLine('第二章正文内容。', 180, { width: 200 }),
        ],
        images: [],
      },
    ]);
    expect(blocks.filter((b) => b.kind === 'heading').map((b) => b.text)).toEqual(['第 1 章 晨雾', '第 2 章 渡口']);
  });

  it('supports extended chapter separators and attaches leading/pre-heading images', () => {
    expect(isPdfChapterHeading('第 123 章 · 副标题')).toBe(true);
    expect(isPdfChapterHeading('第123章·副标题')).toBe(true);
    expect(isPdfChapterHeading('第 2 章：A、B')).toBe(true);
    expect(isPdfChapterHeading('第 2 章：这是一句包含逗号的正文，不应切章')).toBe(false);

    const blocks = reflowPdfPages([
      {
        pageNumber: 1,
        pageWidth: 595,
        pageHeight: 842,
        lines: [],
        images: [{ name: 'lead', width: 400, height: 300, x: 80, yTop: 80, yBottom: 380, displayWidth: 300, displayHeight: 220, pageWidth: 595, pageHeight: 842 }],
      },
      {
        pageNumber: 2,
        pageWidth: 595,
        pageHeight: 842,
        lines: [
          makeLine('第 1 章 · 初雪', 80, { width: 120 }),
          makeLine('第一章正文。', 120, { width: 200 }),
        ],
        images: [],
      },
      {
        pageNumber: 3,
        pageWidth: 595,
        pageHeight: 842,
        lines: [
          makeLine('第 2 章：林间、渡口', 360, { width: 160 }),
          makeLine('第二章正文。', 400, { width: 200 }),
        ],
        images: [{ name: 'pre2', width: 400, height: 240, x: 80, yTop: 80, yBottom: 320, displayWidth: 300, displayHeight: 200, pageWidth: 595, pageHeight: 842 }],
      },
    ]);

    expect(blocks).toEqual([
      { kind: 'heading', text: '第 1 章 · 初雪' },
      { kind: 'image', name: 'lead', width: 400, height: 300, pageIndex: 0 },
      { kind: 'paragraph', text: '第一章正文。' },
      { kind: 'heading', text: '第 2 章：林间、渡口' },
      { kind: 'image', name: 'pre2', width: 400, height: 240, pageIndex: 2 },
      { kind: 'paragraph', text: '第二章正文。' },
    ]);
  });
});
