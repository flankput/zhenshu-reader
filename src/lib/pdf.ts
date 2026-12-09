import type { Book } from '../types';
import { deletePdfImages, savePdfImages } from './imageStore';
import {
  effectiveCharCount,
  isPdfChapterHeading,
  MIN_TEXT_PAGE_CHARS,
  reflowPdfPages,
  stripEdgeNoise,
  type PdfImagePlacement,
  type PdfPageInput,
  type PdfTextLine,
} from './pdfReflow';

export { isPdfChapterHeading } from './pdfReflow';

export type PdfImageAsset = { key: string; name: string; blob: Blob };
export type PdfBlock =
  | { kind: 'text'; text: string }
  | { kind: 'image'; name: string; width: number; height: number; alt?: string };

export function pdfImageRef(bookId: string, page: number, name: string) {
  return `pdf-image://${encodeURIComponent(bookId)}/${page}/${encodeURIComponent(name)}`;
}

function escapeMarkdown(text: string) {
  return text.replace(/([\\`*_[\]<>!#])/g, '\\$1').trim();
}

/** Text lines and embedded images are merged by their PDF coordinates. */
export function assemblePdfMarkdown(blocks: PdfBlock[], bookId: string, page = 0) {
  const output: string[] = [];
  let hasContent = false;
  for (const block of blocks) {
    if (block.kind === 'text') {
      const text = escapeMarkdown(block.text);
      if (text) {
        output.push(isPdfChapterHeading(block.text) ? `## ${text}` : text, '');
        hasContent = true;
      }
    } else {
      const label = block.alt ?? `PDF 图片 ${block.width}x${block.height}`;
      output.push(`![${label}](${pdfImageRef(bookId, page, block.name)})`, '');
      hasContent = true;
    }
  }
  if (!hasContent) throw new Error('这一页无法提取文字或图片，可能是扫描件或空白页');
  return output.join('\n');
}

export const MAX_PDF_BYTES = 100 * 1024 * 1024;
export const MAX_PDF_PAGES = 600;

type Canvas2DLike = {
  drawImage: (source: unknown, dx: number, dy: number) => void;
  createImageData?: (width: number, height: number) => { data: Uint8ClampedArray; width: number; height: number };
  putImageData: (imageData: unknown, dx: number, dy: number) => void;
};

type PdfCanvas = {
  width: number;
  height: number;
  getContext: (kind: '2d') => Canvas2DLike | unknown;
  toBlob?: (cb: (blob: Blob | null) => void, type?: string, quality?: number) => void;
};

export interface PdfRawImageData {
  width: number;
  height: number;
  bitmap?: ImageBitmap;
  data?: Uint8ClampedArray | Uint8Array;
}

/** Convert PDF.js decoded image objects (ImageBitmap / RGBA / RGB 24bpp / 8bpp & 1bpp gray) onto a 2D canvas. */
export function pdfImageToCanvas<T extends PdfCanvas>(image: PdfRawImageData, createCanvas: () => T): T {
  const width = image.width;
  const height = image.height;
  if (!width || !height || width <= 0 || height <= 0) {
    throw new Error('图片尺寸无效');
  }
  const canvas = createCanvas();
  canvas.width = width;
  canvas.height = height;
  const context = canvas.getContext('2d') as Canvas2DLike | null;
  if (!context) throw new Error('无法创建图片画布');

  if (image.bitmap) {
    context.drawImage(image.bitmap, 0, 0);
    return canvas;
  }

  if (image.data) {
    const src = image.data;
    const pixelCount = width * height;
    const rgba = new Uint8ClampedArray(new ArrayBuffer(pixelCount * 4));

    if (src.length === pixelCount * 4) {
      rgba.set(src);
    } else if (src.length === pixelCount * 3) {
      for (let i = 0, j = 0; i < src.length; i += 3, j += 4) {
        rgba[j] = src[i];
        rgba[j + 1] = src[i + 1];
        rgba[j + 2] = src[i + 2];
        rgba[j + 3] = 255;
      }
    } else if (src.length === pixelCount) {
      for (let i = 0, j = 0; i < pixelCount; i += 1, j += 4) {
        const gray = src[i];
        rgba[j] = gray;
        rgba[j + 1] = gray;
        rgba[j + 2] = gray;
        rgba[j + 3] = 255;
      }
    } else if (src.length === Math.ceil(width / 8) * height) {
      const rowBytes = Math.ceil(width / 8);
      for (let y = 0; y < height; y += 1) {
        for (let x = 0; x < width; x += 1) {
          const byte = src[y * rowBytes + (x >> 3)];
          const bit = (byte >> (7 - (x & 7))) & 1;
          const v = bit ? 255 : 0;
          const dst = (y * width + x) * 4;
          rgba[dst] = v;
          rgba[dst + 1] = v;
          rgba[dst + 2] = v;
          rgba[dst + 3] = 255;
        }
      }
    } else {
      throw new Error(`不支持的 PDF 图片像素格式（${src.length} 字节 / ${width}x${height}）`);
    }

    if (typeof ImageData === 'function') {
      context.putImageData(new ImageData(rgba, width, height), 0, 0);
    } else if (context.createImageData) {
      const target = context.createImageData(width, height);
      target.data.set(rgba);
      context.putImageData(target, 0, 0);
    } else {
      context.putImageData({ data: rgba, width, height }, 0, 0);
    }
    return canvas;
  }

  context.drawImage(image as unknown as CanvasImageSource, 0, 0);
  return canvas;
}

/** Decode XObjects (or render a scanned page) onto a canvas and return it. */
export async function decodePdfImagePage<T extends PdfCanvas>(
  page: {
    getViewport: (options: { scale: number }) => { width: number; height: number };
    render: (options: { canvasContext: unknown; viewport: unknown }) => { promise: Promise<void> };
  },
  createCanvas: () => T,
): Promise<T> {
  const viewport = page.getViewport({ scale: 1 });
  const canvas = createCanvas();
  canvas.width = Math.ceil(viewport.width);
  canvas.height = Math.ceil(viewport.height);
  await page.render({ canvasContext: canvas.getContext('2d'), viewport }).promise;
  return canvas;
}

async function resolvePdfXObject(
  page: { objs: { has?: (name: string) => boolean; get: (name: string) => unknown }; commonObjs?: { has?: (name: string) => boolean; get: (name: string) => unknown } },
  name: string,
): Promise<PdfRawImageData> {
  try {
    if (!page.objs.has || page.objs.has(name)) {
      const obj = await page.objs.get(name);
      if (obj) return obj as PdfRawImageData;
    }
  } catch { /* fall through to commonObjs */ }
  if (page.commonObjs) {
    const obj = await page.commonObjs.get(name);
    if (obj) return obj as PdfRawImageData;
  }
  throw new Error(`找不到 PDF 图片对象：${name}`);
}

function canvasToBlob(canvas: HTMLCanvasElement, mime: string, quality?: number): Promise<Blob | null> {
  return new Promise((resolve) => canvas.toBlob(resolve, mime, quality));
}

export async function extractPdfBook(
  data: ArrayBuffer,
  fileName: string,
  bookId: string,
  onProgress?: (done: number, total: number) => void,
  signal?: AbortSignal,
): Promise<Pick<Book, 'content' | 'title' | 'author' | 'format'>> {
  const checkAbort = () => {
    if (signal?.aborted) throw new DOMException('已取消 PDF 导入', 'AbortError');
  };
  checkAbort();
  if (data.byteLength > MAX_PDF_BYTES) throw new Error('PDF 超过 100 MiB 上限，请先拆分文件。');

  const pdfjs = await import('pdfjs-dist');
  const { default: pdfWorkerUrl } = await import('pdfjs-dist/build/pdf.worker.min.mjs?url');
  const worker = new Worker(pdfWorkerUrl, { type: 'module' });
  pdfjs.GlobalWorkerOptions.workerPort = worker;
  let task: ReturnType<typeof pdfjs.getDocument> | undefined;

  try {
    task = pdfjs.getDocument({ data: new Uint8Array(data) });
    const pdf = await task.promise;
    if (pdf.numPages > MAX_PDF_PAGES) throw new Error('PDF 超过 600 页上限，请先拆分文件。');

    const assets: PdfImageAsset[] = [];
    const pageInputs: PdfPageInput[] = [];
    const rawScanCandidates: { pageIdx: number; pageNumber: number; pageWidth: number; pageHeight: number }[] = [];

    for (let pageNumber = 1; pageNumber <= pdf.numPages; pageNumber += 1) {
      checkAbort();
      const page = await pdf.getPage(pageNumber);
      const viewport = page.getViewport({ scale: 1 });
      const pageWidth = viewport.width;
      const pageHeight = viewport.height;
      const [textContent, operatorList] = await Promise.all([page.getTextContent(), page.getOperatorList()]);

      let renderedCanvas: HTMLCanvasElement | null = null;
      const hasXObjectImage = operatorList.fnArray.some((fn) => fn === pdfjs.OPS.paintImageXObject);
      if (hasXObjectImage) {
        renderedCanvas = await decodePdfImagePage(
          page as unknown as Parameters<typeof decodePdfImagePage>[0],
          () => document.createElement('canvas'),
        );
      }

      // Build positioned text lines in top-down coordinates
      type TextLineItem = Extract<(typeof textContent.items)[number], { transform: number[] }>;
      const lineGroups = new Map<number, TextLineItem[]>();
      for (const item of textContent.items) {
        if (!('str' in item) || !item.str) continue;
        const yBucket = Math.round(item.transform[5] / 3);
        const bucket = lineGroups.get(yBucket) ?? [];
        bucket.push(item);
        lineGroups.set(yBucket, bucket);
      }
      const textLines: PdfTextLine[] = [];
      for (const items of lineGroups.values()) {
        items.sort((a, b) => a.transform[4] - b.transform[4]);
        const text = items.map((item) => item.str).join('').trim();
        if (!text) continue;
        const x = items[0].transform[4];
        const last = items[items.length - 1];
        const lastWidth = 'width' in last && typeof last.width === 'number' ? last.width : 0;
        const right = Math.max(x, last.transform[4] + lastWidth);
        const fontSize = Math.max(
          ...items.map((item) => {
            const h = 'height' in item && typeof item.height === 'number' && item.height > 0 ? item.height : Math.hypot(item.transform[2], item.transform[3]);
            return h > 0 ? h : 12;
          }),
        );
        const pdfBaselineY = items[0].transform[5];
        const yBottom = pageHeight - pdfBaselineY;
        const yTop = yBottom - fontSize;
        textLines.push({
          text,
          x,
          yTop,
          yBottom,
          width: Math.max(0, right - x),
          fontSize,
          pageWidth,
          pageHeight,
        });
      }

      // Extract embedded images with atomic asset enqueue + Y-midpoint alignment
      const pageImages: PdfImagePlacement[] = [];
      let ctm = [1, 0, 0, 1, 0, 0];
      const transforms: number[][] = [ctm];
      for (let index = 0; index < operatorList.fnArray.length; index += 1) {
        const fn = operatorList.fnArray[index];
        if (fn === pdfjs.OPS.save) { transforms.push([...ctm]); continue; }
        if (fn === pdfjs.OPS.restore) { ctm = transforms.pop() ?? ctm; continue; }
        if (fn === pdfjs.OPS.transform) {
          const m = operatorList.argsArray[index][0] as number[];
          ctm = [
            ctm[0] * m[0] + ctm[2] * m[1],
            ctm[1] * m[0] + ctm[3] * m[1],
            ctm[0] * m[2] + ctm[2] * m[3],
            ctm[1] * m[2] + ctm[3] * m[3],
            ctm[0] * m[4] + ctm[2] * m[5] + ctm[4],
            ctm[1] * m[4] + ctm[3] * m[5] + ctm[5],
          ];
          continue;
        }
        if (fn !== pdfjs.OPS.paintImageXObject && fn !== pdfjs.OPS.paintInlineImageXObject && fn !== pdfjs.OPS.paintImageMaskXObject) continue;

        const argument = operatorList.argsArray[index]?.[0];
        const isXObject = fn === pdfjs.OPS.paintImageXObject;
        const name = isXObject ? String(argument ?? `image-${index}`) : `inline-${pageNumber - 1}-${index}`;

        try {
          const image = isXObject
            ? await resolvePdfXObject(page as unknown as Parameters<typeof resolvePdfXObject>[0], name)
            : (argument as PdfRawImageData);
          const width = image.width;
          const height = image.height;
          if (!width || !height || width < 48 || height < 48) continue;

          const corners = [
            [ctm[4], ctm[5]],
            [ctm[0] + ctm[4], ctm[1] + ctm[5]],
            [ctm[2] + ctm[4], ctm[3] + ctm[5]],
            [ctm[0] + ctm[2] + ctm[4], ctm[1] + ctm[3] + ctm[5]],
          ];
          const minX = Math.min(...corners.map((c) => c[0]));
          const maxX = Math.max(...corners.map((c) => c[0]));
          const minPdfY = Math.min(...corners.map((c) => c[1]));
          const maxPdfY = Math.max(...corners.map((c) => c[1]));
          const displayWidth = Math.abs(maxX - minX);
          const displayHeight = Math.abs(maxPdfY - minPdfY);
          if (displayWidth < 24 || displayHeight < 24) continue;

          const key = `${pageNumber - 1}:${name}`;
          let hasAsset = assets.some((asset) => asset.key === key);
          if (!hasAsset) {
            const canvas = pdfImageToCanvas(image, () => document.createElement('canvas'));
            const blob = await canvasToBlob(canvas, 'image/png');
            if (blob && blob.size > 0) {
              assets.push({ key, name, blob });
              hasAsset = true;
            }
          }
          // Atomic enqueue: only add an image block when its asset Blob exists
          if (hasAsset) {
            pageImages.push({
              name,
              width,
              height,
              x: minX,
              yTop: pageHeight - maxPdfY,
              yBottom: pageHeight - minPdfY,
              displayWidth,
              displayHeight,
              pageWidth,
              pageHeight,
            });
          }
        } catch {
          // Skip broken/unsupported image without creating a broken placeholder
        }
      }

      // Scanned / image-only page fallback: render full page canvas so scanned PDFs never lose pages
      const rawChars = effectiveCharCount(textLines);
      if (rawChars < MIN_TEXT_PAGE_CHARS && pageImages.length === 0) {
        try {
          const scanCanvas = renderedCanvas ?? await decodePdfImagePage(
            page as unknown as Parameters<typeof decodePdfImagePage>[0],
            () => document.createElement('canvas'),
          );
          const blob = await canvasToBlob(scanCanvas, 'image/jpeg', 0.85);
          if (blob && blob.size > 0) {
            const scanName = `scan-page-${pageNumber}`;
            const key = `${pageNumber - 1}:${scanName}`;
            assets.push({ key, name: scanName, blob });
            pageImages.push({
              name: scanName,
              width: scanCanvas.width,
              height: scanCanvas.height,
              x: 0,
              yTop: 0,
              yBottom: pageHeight,
              displayWidth: pageWidth,
              displayHeight: pageHeight,
              pageWidth,
              pageHeight,
              alt: `PDF 第 ${pageNumber} 页（版面图）`,
            });
          }
        } catch {
          rawScanCandidates.push({ pageIdx: pageNumber - 1, pageNumber, pageWidth, pageHeight });
        }
      }

      pageInputs.push({
        pageNumber,
        pageWidth,
        pageHeight,
        lines: textLines,
        images: pageImages,
      });

      page.cleanup();
      onProgress?.(pageNumber, pdf.numPages);
    }

    checkAbort();
    // Filter edge noise before checking if any text-sparse pages remain
    const cleaned = stripEdgeNoise(pageInputs);
    const normalizedPages = pageInputs.map((page, idx) => ({
      ...page,
      lines: effectiveCharCount(cleaned[idx]) >= MIN_TEXT_PAGE_CHARS ? page.lines : [],
    }));
    const reflowed = reflowPdfPages(normalizedPages);
    const markdownParts: string[] = [];
    for (const block of reflowed) {
      if (block.kind === 'heading') {
        markdownParts.push(`## ${escapeMarkdown(block.text)}`, '');
      } else if (block.kind === 'paragraph') {
        markdownParts.push(escapeMarkdown(block.text), '');
      } else {
        const label = block.alt ?? `PDF 图片 ${block.width}x${block.height}`;
        markdownParts.push(`![${label}](${pdfImageRef(bookId, block.pageIndex, block.name)})`, '');
      }
    }
    const content = markdownParts.join('\n').trim();
    if (!content && rawScanCandidates.length >= 0) {
      throw new Error('未能从 PDF 中提取到可阅读内容');
    }

    await savePdfImages(bookId, assets);
    checkAbort();
    const metadata = await pdf.getMetadata();
    const info = metadata.info as Record<string, unknown>;
    return {
      content,
      title: String(info.Title || fileName.replace(/\.pdf$/i, '')),
      author: info.Author ? String(info.Author) : undefined,
      format: 'pdf',
    };
  } catch (error) {
    await deletePdfImages(bookId).catch(() => {});
    throw error;
  } finally {
    try { await task?.destroy(); } finally { worker.terminate(); }
  }
}
