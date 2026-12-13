import fixtureText from '../test/fixtures/pdf-chapters.html?raw';
import { describe, expect, it, vi } from 'vitest';
import { assemblePdfMarkdown, decodePdfImagePage, extractPdfBook, isPdfChapterHeading, pdfImageRef, pdfImageToCanvas } from './pdf';
import { splitChapters } from './chapters';

describe('PDF extraction helpers', () => {
  it('orders illustrations using the six flat transform arguments emitted by PDF.js', async () => {
    const page = {
      getViewport: () => ({ width: 600, height: 800 }),
      getTextContent: async () => ({ items: [
        { str: '插图上方的一整段正文内容。', transform: [12, 0, 0, 12, 40, 700], width: 180 },
        { str: '插图下方的另一段正文内容。', transform: [12, 0, 0, 12, 40, 200], width: 180 },
      ] }),
      getOperatorList: async () => ({
        fnArray: [12, 86],
        argsArray: [[200, 0, 0, 100, 40, 400], [{ width: 100, height: 50, bitmap: {} }]],
      }),
      cleanup: vi.fn(),
    };
    const pdf = { numPages: 1, getPage: async () => page, getMetadata: async () => ({ info: {} }) };
    vi.doMock('pdfjs-dist', () => ({
      GlobalWorkerOptions: {},
      OPS: { transform: 12, paintInlineImageXObject: 86 },
      getDocument: () => ({ promise: Promise.resolve(pdf), destroy: vi.fn() }),
    }));
    vi.doMock('pdfjs-dist/build/pdf.worker.min.mjs?url', () => ({ default: 'test-worker' }));
    vi.stubGlobal('Worker', class { terminate() {} });
    vi.spyOn(HTMLCanvasElement.prototype, 'getContext').mockReturnValue({ drawImage: vi.fn() } as unknown as CanvasRenderingContext2D);
    vi.spyOn(HTMLCanvasElement.prototype, 'toBlob').mockImplementation(callback => callback(new Blob(['png'])));
    const images = await import('./imageStore');
    vi.spyOn(images, 'savePdfImages').mockResolvedValue(undefined);
    try {
      const { content } = await extractPdfBook(new ArrayBuffer(1), 'test.pdf', 'test');
      expect(content).toMatch(/插图上方[\s\S]*pdf-image:[\s\S]*插图下方/);
    } finally {
      vi.restoreAllMocks();
      vi.unstubAllGlobals();
      vi.doUnmock('pdfjs-dist');
      vi.doUnmock('pdfjs-dist/build/pdf.worker.min.mjs?url');
    }
  });

  it('keeps text and embedded images in drawing order', () => {
    const markdown = assemblePdfMarkdown([
      { kind: 'text', text: '第一章 起点' },
      { kind: 'text', text: '图片前的正文。' },
      { kind: 'image', name: 'Im1', width: 300, height: 200 },
      { kind: 'text', text: '图片后的正文。' },
      { kind: 'image', name: 'Im2', width: 10, height: 10 },
    ], 'book-1');
    expect(markdown.indexOf('图片前')).toBeLessThan(markdown.indexOf(pdfImageRef('book-1', 0, 'Im1')));
    expect(markdown.indexOf(pdfImageRef('book-1', 0, 'Im1'))).toBeLessThan(markdown.indexOf('图片后'));
    expect(markdown.indexOf('图片后')).toBeLessThan(markdown.indexOf(pdfImageRef('book-1', 0, 'Im2')));
    expect(markdown).not.toContain('data:image');
  });

  it('throws on pages with no extractable text or images', () => {
    expect(() => assemblePdfMarkdown([{ kind: 'text', text: '  \n' }], 'b')).toThrow(/无法提取/);
  });

  it('escapes image names and creates a stable local reference', () => {
    expect(pdfImageRef('b', 2, 'a/b c')).toBe('pdf-image://b/2/a%2Fb%20c');
  });

  it('recognizes only complete independent chapter heading lines', () => {
    expect(isPdfChapterHeading('第01章 雾起')).toBe(true);
    expect(isPdfChapterHeading('Chapter 12: A New Road')).toBe(true);
    expect(isPdfChapterHeading('序言')).toBe(true);
    expect(isPdfChapterHeading('第01章正文开始。山镇的灯火在暮色里一盏盏亮起。')).toBe(false);
    expect(isPdfChapterHeading('第17章正文结束。')).toBe(false);
    expect(isPdfChapterHeading('第17章插图之后的正文。旅人收起地图。')).toBe(false);
    expect(isPdfChapterHeading('第01章')).toBe(true);
  });

  it('resolves image XObjects through a page render before reading them', async () => {
    const calls: string[] = [];
    const page = {
      getViewport: () => { calls.push('viewport'); return { width: 600, height: 800 }; },
      render: ({ canvasContext, viewport }: { canvasContext: unknown; viewport: unknown }) => {
        calls.push('render');
        expect(canvasContext).toEqual({ context: true });
        expect(viewport).toEqual({ width: 600, height: 800 });
        return { promise: Promise.resolve() };
      },
    };
    await decodePdfImagePage(page, () => {
      calls.push('canvas');
      return { width: 0, height: 0, getContext: (kind: string) => { calls.push(kind); return { context: true }; } };
    });
    expect(calls).toEqual(['viewport', 'canvas', '2d', 'render']);
  });

  it('keeps exactly 20 chapters from the real PDF text fixture', () => {
    const blocks: Parameters<typeof assemblePdfMarkdown>[0] = Array.from(fixtureText.matchAll(/<h1>([^<]+)<\/h1>|<p(?: class="marker")?>([^<]+)<\/p>/g), (match) => ({
      kind: 'text' as const, text: match[1] ?? match[2],
    }));
    const markdown = assemblePdfMarkdown(blocks, 'real-fixture');
    const chapters = splitChapters(markdown, 'pdf');
    expect(chapters).toHaveLength(20);
    expect(chapters.map((chapter) => chapter.title)).toEqual(Array.from({ length: 20 }, (_, index) => `第${String(index + 1).padStart(2, '0')}章 ${['晨光', '山谷', '河流', '钟声', '旅人', '灯火', '旧信', '长巷', '桥边', '北境', '迷雾', '海风', '石阶', '云层', '星空', '边界之前', '崩溃回归', '边界之后', '归途', '终章'][index]}`));
    expect(chapters[16].content).toContain('第17章正文开始。');
    expect(chapters[16].content).toContain('第17章正文结束。');
    expect(chapters[17].content).not.toContain('第17章正文开始。');
  });

  it('decodes RGB 24bpp and 8bpp grayscale PDF image buffers into RGBA canvas pixels', () => {
    const putCalls: { data: Uint8ClampedArray; width: number; height: number }[] = [];
    const makeCanvas = () => ({
      width: 0,
      height: 0,
      getContext: () => ({
        drawImage: () => {},
        createImageData: (w: number, h: number) => ({ data: new Uint8ClampedArray(w * h * 4), width: w, height: h }),
        putImageData: (img: { data: Uint8ClampedArray; width: number; height: number }) => { putCalls.push(img); },
      }),
    });

    // RGB 24bpp: 2x1 pixels (red, green)
    pdfImageToCanvas({ width: 2, height: 1, data: new Uint8Array([255, 0, 0, 0, 255, 0]) }, makeCanvas);
    expect(Array.from(putCalls[0].data)).toEqual([255, 0, 0, 255, 0, 255, 0, 255]);

    // Grayscale 8bpp: 2x1 pixels (64, 192)
    pdfImageToCanvas({ width: 2, height: 1, data: new Uint8Array([64, 192]) }, makeCanvas);
    expect(Array.from(putCalls[1].data)).toEqual([64, 64, 64, 255, 192, 192, 192, 255]);
  });
});
