import type { Book } from '../types';
import { deletePdfImages, savePdfImages } from './imageStore';

export type PdfImageAsset = { key: string; name: string; blob: Blob };
export type PdfBlock =
  | { kind: 'text'; text: string }
  | { kind: 'image'; name: string; width: number; height: number };

export function pdfImageRef(bookId: string, page: number, name: string) {
  return `pdf-image://${encodeURIComponent(bookId)}/${page}/${encodeURIComponent(name)}`;
}

function escapeMarkdown(text: string) {
  return text.replace(/([\\`*_[\]<>])/g, '\\$1').trim();
}

/** Text lines and embedded images are merged by their PDF coordinates. */
export function assemblePdfMarkdown(blocks: PdfBlock[], bookId: string, page = 0) {
  const output: string[] = [];
  let hasContent = false;
  for (const block of blocks) {
    if (block.kind === 'text') {
      const text = escapeMarkdown(block.text);
      if (text) { output.push(isPdfChapterHeading(text) ? `## ${text}` : text, ''); hasContent = true; }
    } else {
      output.push(`![PDF 图片 ${block.width}x${block.height}](${pdfImageRef(bookId, page, block.name)})`, '');
      hasContent = true;
    }
  }
  if (!hasContent) throw new Error('这一页无法提取文字或图片，可能是扫描件或空白页');
  return output.join('\n');
}

/** A chapter marker must be the whole independent line, not a paragraph prefix. */
export function isPdfChapterHeading(text: string) {
  const line = text.trim();
  if (!line || line.length > 40 || /[。！？!?；;]/.test(line)) return false;
  if (/^(?:正文|插图|开始|结束|之前|之后)/.test(line)) return false;
  return /^(?:第[0-9零〇一二三四五六七八九十百千万两]+[章回节卷篇](?:\s+\S.*)?|序章|序言|楔子|尾声|后记|Chapter\s+[0-9IVXLCDM]+(?:\s*[:：.、-]?\s+\S.*)?)$/i.test(line);
}

export const MAX_PDF_BYTES = 100 * 1024 * 1024;
export const MAX_PDF_PAGES = 600;

type PdfCanvas = { width: number; height: number; getContext: (kind: '2d') => unknown };
interface InlinePdfImage { width: number; height: number; bitmap?: ImageBitmap; data?: Uint8ClampedArray }

/** Decode XObjects on only the pages that use them; getOperatorList alone does not resolve page.objs. */
export async function decodePdfImagePage(page: { getViewport: (options: { scale: number }) => { width: number; height: number }; render: (options: { canvasContext: unknown; viewport: unknown }) => { promise: Promise<void> } }, createCanvas: () => PdfCanvas) {
  const viewport = page.getViewport({ scale: 1 });
  const canvas = createCanvas();
  canvas.width = Math.ceil(viewport.width);
  canvas.height = Math.ceil(viewport.height);
  await page.render({ canvasContext: canvas.getContext('2d'), viewport }).promise;
}

export async function extractPdfBook(data: ArrayBuffer, fileName: string, bookId: string, onProgress?: (done: number, total: number) => void, signal?: AbortSignal): Promise<Pick<Book, 'content' | 'title' | 'author' | 'format'>> {
  const checkAbort = () => { if (signal?.aborted) throw new DOMException('已取消 PDF 导入', 'AbortError'); };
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
    const pages: string[] = [];
    const assets: PdfImageAsset[] = [];
    for (let pageNumber = 1; pageNumber <= pdf.numPages; pageNumber += 1) {
      checkAbort();
      const page = await pdf.getPage(pageNumber);
      const [textContent, operatorList] = await Promise.all([page.getTextContent(), page.getOperatorList()]);
      if (operatorList.fnArray.some((fn) => fn === pdfjs.OPS.paintImageXObject)) {
        await decodePdfImagePage(page as unknown as Parameters<typeof decodePdfImagePage>[0], () => document.createElement('canvas'));
      }
      type Event = { y: number; order: number; block: PdfBlock };
      const events: Event[] = [];
      let order = 0;
      let ctm = [1, 0, 0, 1, 0, 0];
      const transforms: number[][] = [ctm];
      for (let index = 0; index < operatorList.fnArray.length; index += 1) {
        const fn = operatorList.fnArray[index];
        if (fn === pdfjs.OPS.save) { transforms.push([...ctm]); continue; }
        if (fn === pdfjs.OPS.restore) { ctm = transforms.pop() ?? ctm; continue; }
        if (fn === pdfjs.OPS.transform) {
          const m = operatorList.argsArray[index][0] as number[];
          ctm = [ctm[0] * m[0] + ctm[2] * m[1], ctm[1] * m[0] + ctm[3] * m[1], ctm[0] * m[2] + ctm[2] * m[3], ctm[1] * m[2] + ctm[3] * m[3], ctm[0] * m[4] + ctm[2] * m[5] + ctm[4], ctm[1] * m[4] + ctm[3] * m[5] + ctm[5]];
          continue;
        }
        if (fn !== pdfjs.OPS.paintImageXObject && fn !== pdfjs.OPS.paintInlineImageXObject && fn !== pdfjs.OPS.paintImageMaskXObject) continue;
        const argument = operatorList.argsArray[index]?.[0];
        const isXObject = fn === pdfjs.OPS.paintImageXObject;
        const name = isXObject ? String(argument ?? `image-${index}`) : `inline-${pageNumber - 1}-${index}`;
        let width = 0; let height = 0;
        try {
          const image = isXObject ? await page.objs.get(name) : argument as InlinePdfImage;
          width = image.width; height = image.height;
          if (!width || !height) throw new Error('图片尺寸无效');
          const key = `${pageNumber - 1}:${name}`;
          if (!assets.some((asset) => asset.key === key)) {
            const canvas = document.createElement('canvas');
            canvas.width = width; canvas.height = height;
            const context = canvas.getContext('2d');
            if (!context) throw new Error('无法创建图片画布');
            if (image.bitmap) context.drawImage(image.bitmap, 0, 0);
            else if (image.data) context.putImageData(new ImageData(new Uint8ClampedArray(image.data), width, height), 0, 0);
            else if (isXObject) context.drawImage(image as unknown as CanvasImageSource, 0, 0);
            else throw new Error('内联图片缺少像素数据');
            const blob = await new Promise<Blob | null>((resolve) => canvas.toBlob(resolve, 'image/png'));
            if (blob) assets.push({ key, name, blob });
          }
        } catch { /* A single failed image must not discard readable text. */ }
        events.push({ y: ctm[5], order: order++, block: { kind: 'image', name, width, height } });
      }
      type TextLineItem = Extract<(typeof textContent.items)[number], { transform: number[] }>;
      const lines = new Map<number, TextLineItem[]>();
      for (const item of textContent.items) {
        if (!('str' in item)) continue;
        const y = Math.round(item.transform[5] / 3);
        const line = lines.get(y) ?? [];
        line.push(item); lines.set(y, line);
      }
      for (const items of lines.values()) {
        items.sort((a, b) => a.transform[4] - b.transform[4]);
        events.push({ y: items[0].transform[5], order: order++, block: { kind: 'text', text: items.map((item) => item.str).join('') } });
      }
      events.sort((a, b) => b.y - a.y || a.order - b.order);
      try { pages.push(assemblePdfMarkdown(events.map((event) => event.block), bookId, pageNumber - 1)); }
      catch (error) { if (!(error instanceof Error) || !error.message.includes('无法提取')) throw error; }
      page.cleanup();
      onProgress?.(pageNumber, pdf.numPages);
    }
    checkAbort();
    await savePdfImages(bookId, assets);
    checkAbort();
    const metadata = await pdf.getMetadata();
    const info = metadata.info as Record<string, unknown>;
    return { content: pages.join('\n\n'), title: String(info.Title || fileName.replace(/\.pdf$/i, '')), author: info.Author ? String(info.Author) : undefined, format: 'pdf' };
  } catch (error) {
    await deletePdfImages(bookId).catch(() => {});
    throw error;
  } finally {
    try { await task?.destroy(); } finally { worker.terminate(); }
  }
}
