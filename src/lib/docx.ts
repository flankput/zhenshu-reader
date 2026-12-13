import type { Book } from '../types';
import { sanitizeChapters } from './chapters';
import { deletePdfImages, savePdfImages, type StoredPdfImage } from './imageStore';
import { isPdfChapterHeading } from './pdfReflow';

export const MAX_DOCX_BYTES = 100 * 1024 * 1024;
export const MAX_DOCX_ENTRIES = 5000;
export const MAX_DOCX_UNCOMPRESSED = 512 * 1024 * 1024;

type ZipEntry = {
  name: string;
  method: number;
  compressedSize: number;
  uncompressedSize: number;
  localHeaderOffset: number;
};

export function safeZipPath(name: string): string | null {
  if (!name || name.includes('\\') || name.includes('\0')) return null;
  if (name.startsWith('/') || name.includes(':')) return null;
  const parts = name.split('/').filter((p) => p.length > 0 && p !== '.');
  if (!parts.length || parts.some((p) => p === '..')) return null;
  return parts.join('/');
}

async function inflateRaw(compressed: Uint8Array): Promise<Uint8Array> {
  if (typeof DecompressionStream !== 'undefined') {
    const ds = new DecompressionStream('deflate-raw');
    const writer = ds.writable.getWriter();
    const copy = new Uint8Array(compressed.byteLength);
    copy.set(compressed);
    void writer.write(copy).then(() => writer.close());
    const buf = await new Response(ds.readable).arrayBuffer();
    return new Uint8Array(buf);
  }
  throw new Error('当前浏览器不支持 DEFLATE 解压');
}

export async function readZipEntries(buffer: ArrayBuffer): Promise<Map<string, Uint8Array>> {
  if (buffer.byteLength > MAX_DOCX_BYTES) {
    throw new Error('DOCX 文件超过 100 MiB 上限');
  }
  const view = new DataView(buffer);
  const bytes = new Uint8Array(buffer);

  // Locate End of Central Directory (EOCD: 0x06054b50)
  const minOffset = Math.max(0, bytes.length - 65557);
  let eocdOffset = -1;
  for (let i = bytes.length - 22; i >= minOffset; i -= 1) {
    if (view.getUint32(i, true) === 0x06054b50) {
      eocdOffset = i;
      break;
    }
  }
  if (eocdOffset < 0) {
    throw new Error('无效的 DOCX/ZIP 文件结构');
  }

  const totalEntries = view.getUint16(eocdOffset + 10, true);
  const cdOffset = view.getUint32(eocdOffset + 16, true);
  if (totalEntries > MAX_DOCX_ENTRIES) {
    throw new Error(`DOCX 条目数量超过 ${MAX_DOCX_ENTRIES} 限制`);
  }

  const entries: ZipEntry[] = [];
  let ptr = cdOffset;
  const decoder = new TextDecoder('utf-8');
  let totalUncompressed = 0;

  for (let i = 0; i < totalEntries; i += 1) {
    if (ptr + 46 > bytes.length || view.getUint32(ptr, true) !== 0x02014b50) {
      throw new Error('DOCX 中央目录损坏');
    }
    const method = view.getUint16(ptr + 10, true);
    const compressedSize = view.getUint32(ptr + 20, true);
    const uncompressedSize = view.getUint32(ptr + 24, true);
    const nameLen = view.getUint16(ptr + 28, true);
    const extraLen = view.getUint16(ptr + 30, true);
    const commentLen = view.getUint16(ptr + 32, true);
    const localHeaderOffset = view.getUint32(ptr + 42, true);

    const rawName = decoder.decode(bytes.subarray(ptr + 46, ptr + 46 + nameLen));
    ptr += 46 + nameLen + extraLen + commentLen;

    if (rawName.endsWith('/')) continue;
    const safeName = safeZipPath(rawName);
    if (!safeName) {
      throw new Error(`DOCX 含非法路径：${rawName}`);
    }
    totalUncompressed += uncompressedSize;
    if (totalUncompressed > MAX_DOCX_UNCOMPRESSED) {
      throw new Error('DOCX 解压后超过 512 MB 限制');
    }
    entries.push({ name: safeName, method, compressedSize, uncompressedSize, localHeaderOffset });
  }

  const out = new Map<string, Uint8Array>();
  for (const entry of entries) {
    const lower = entry.name.toLowerCase();
    const needed =
      lower === 'word/document.xml' ||
      lower === 'word/_rels/document.xml.rels' ||
      lower === 'word/styles.xml' ||
      lower.startsWith('word/media/');
    if (!needed) continue;

    const lfh = entry.localHeaderOffset;
    if (lfh + 30 > bytes.length || view.getUint32(lfh, true) !== 0x04034b50) {
      throw new Error(`DOCX 本地文件头损坏：${entry.name}`);
    }
    const fnameLen = view.getUint16(lfh + 26, true);
    const fextraLen = view.getUint16(lfh + 28, true);
    const dataStart = lfh + 30 + fnameLen + fextraLen;
    const dataEnd = dataStart + entry.compressedSize;
    if (dataEnd > bytes.length) {
      throw new Error(`DOCX 数据越界：${entry.name}`);
    }
    const slice = bytes.subarray(dataStart, dataEnd);
    let data: Uint8Array;
    if (entry.method === 0) {
      data = slice;
    } else if (entry.method === 8) {
      data = await inflateRaw(slice);
    } else {
      throw new Error(`不支持的 ZIP 压缩方式 (${entry.method})：${entry.name}`);
    }
    if (data.byteLength > MAX_DOCX_UNCOMPRESSED) {
      throw new Error('DOCX 解压后超过 512 MB 限制');
    }
    out.set(entry.name, data);
  }
  return out;
}

function getAttr(el: Element, ...names: string[]): string {
  for (const name of names) {
    const v = el.getAttribute(name);
    if (v !== null) return v;
  }
  for (let i = 0; i < el.attributes.length; i += 1) {
    const attr = el.attributes[i];
    const local = attr.name.includes(':') ? attr.name.split(':').pop()! : attr.name;
    if (names.some((n) => (n.includes(':') ? n.split(':').pop()! : n) === local)) {
      return attr.value;
    }
  }
  return '';
}

function localName(el: Element): string {
  return el.localName || (el.tagName.includes(':') ? el.tagName.split(':').pop()! : el.tagName);
}

function directChildren(el: Element, targetLocal: string): Element[] {
  const res: Element[] = [];
  for (let i = 0; i < el.children.length; i += 1) {
    const child = el.children[i];
    if (localName(child) === targetLocal) res.push(child);
  }
  return res;
}

function parseRelsXml(xmlBytes: Uint8Array): Map<string, string> {
  const map = new Map<string, string>();
  const doc = new DOMParser().parseFromString(new TextDecoder('utf-8').decode(xmlBytes), 'application/xml');
  const rels = doc.getElementsByTagName('*');
  for (let i = 0; i < rels.length; i += 1) {
    const el = rels[i];
    if (localName(el) !== 'Relationship') continue;
    const id = getAttr(el, 'Id');
    const target = getAttr(el, 'Target');
    const type = getAttr(el, 'Type');
    if (id && target && (!type || type.toLowerCase().includes('image'))) {
      const clean = target.trim().replace(/^\/+/, '').replace(/^\.\//, '');
      const normalized = clean.toLowerCase().startsWith('word/') ? clean : `word/${clean}`;
      const safe = safeZipPath(normalized);
      if (safe) map.set(id, safe);
    }
  }
  return map;
}

function parseStylesXml(xmlBytes: Uint8Array): Map<string, string> {
  const map = new Map<string, string>();
  const doc = new DOMParser().parseFromString(new TextDecoder('utf-8').decode(xmlBytes), 'application/xml');
  const all = doc.getElementsByTagName('*');
  for (let i = 0; i < all.length; i += 1) {
    const el = all[i];
    if (localName(el) !== 'style') continue;
    const id = getAttr(el, 'w:styleId', 'styleId');
    const nameEl = directChildren(el, 'name')[0];
    const nameVal = nameEl ? getAttr(nameEl, 'w:val', 'val') : '';
    if (id && nameVal) map.set(id, nameVal);
  }
  return map;
}

type Role = 'chapter' | 'subheading' | 'quote' | 'list' | 'body';

function classifyParagraph(styleId: string, styleNames: Map<string, string>, outlineLvl: number | null, hasNumPr: boolean): Role {
  const candidates = [styleId, styleNames.get(styleId) ?? '']
    .filter(Boolean)
    .map((s) => s.trim().toLowerCase().replace(/\s+/g, ''));
  for (const c of candidates) {
    if (c === 'heading1' || c === 'heading2' || c === '1' || c === '2' || c === '标题1' || c === '标题2' || c === 'title' || c === 'subtitle') {
      return 'chapter';
    }
    if (c.startsWith('heading') || c.startsWith('标题')) {
      const num = Number(c.replace(/^heading|^标题/, ''));
      if (Number.isFinite(num) && num >= 1) return num <= 2 ? 'chapter' : 'subheading';
    }
    if (c.includes('quote') || c.includes('引用')) return 'quote';
    if (c.includes('list') || c.includes('列表')) return 'list';
  }
  if (outlineLvl !== null) return outlineLvl <= 1 ? 'chapter' : 'subheading';
  if (hasNumPr) return 'list';
  return 'body';
}

function mimeFromExt(path: string): string {
  const ext = path.split('.').pop()?.toLowerCase() ?? 'png';
  if (ext === 'jpg' || ext === 'jpeg') return 'image/jpeg';
  if (ext === 'webp') return 'image/webp';
  if (ext === 'gif') return 'image/gif';
  return 'image/png';
}

export async function extractDocxBook(
  buffer: ArrayBuffer,
  fileName: string,
  bookId: string,
): Promise<Pick<Book, 'content' | 'title' | 'format' | 'chapterCount'>> {
  const files = await readZipEntries(buffer);
  const docBytes = files.get('word/document.xml') ?? [...files.entries()].find(([k]) => k.toLowerCase() === 'word/document.xml')?.[1];
  if (!docBytes) {
    throw new Error('DOCX 缺少 word/document.xml，无法导入');
  }

  const relsBytes = files.get('word/_rels/document.xml.rels') ?? [...files.entries()].find(([k]) => k.toLowerCase() === 'word/_rels/document.xml.rels')?.[1];
  const stylesBytes = files.get('word/styles.xml') ?? [...files.entries()].find(([k]) => k.toLowerCase() === 'word/styles.xml')?.[1];
  const relsMap = relsBytes ? parseRelsXml(relsBytes) : new Map<string, string>();
  const styleNames = stylesBytes ? parseStylesXml(stylesBytes) : new Map<string, string>();

  const doc = new DOMParser().parseFromString(new TextDecoder('utf-8').decode(docBytes), 'application/xml');
  const paragraphs = Array.from(doc.getElementsByTagName('*')).filter((el) => localName(el) === 'p');

  type ParsedPara = { role: Role; text: string; plain: string; images: { rId: string; alt: string }[] };
  const parsed: ParsedPara[] = [];

  for (const p of paragraphs) {
    const pPr = directChildren(p, 'pPr')[0];
    const pStyleEl = pPr ? directChildren(pPr, 'pStyle')[0] : undefined;
    const styleId = pStyleEl ? getAttr(pStyleEl, 'w:val', 'val') : '';
    const outlineEl = pPr ? directChildren(pPr, 'outlineLvl')[0] : undefined;
    const outlineRaw = outlineEl ? getAttr(outlineEl, 'w:val', 'val') : '';
    const outlineLvl = outlineRaw !== '' && Number.isFinite(Number(outlineRaw)) ? Number(outlineRaw) : null;
    const hasNumPr = Boolean(pPr && directChildren(pPr, 'numPr').length > 0);
    const role = classifyParagraph(styleId, styleNames, outlineLvl, hasNumPr);

    let styled = '';
    let plain = '';
    const images: { rId: string; alt: string }[] = [];

    const runs = Array.from(p.getElementsByTagName('*')).filter((el) => localName(el) === 'r');
    for (const r of runs) {
      const rPr = directChildren(r, 'rPr')[0];
      const flagOn = (tag: string) => {
        const el = rPr ? directChildren(rPr, tag)[0] : undefined;
        if (!el) return false;
        const v = getAttr(el, 'w:val', 'val').toLowerCase();
        return v !== '0' && v !== 'false';
      };
      const bold = flagOn('b');
      const italic = flagOn('i');
      const strike = flagOn('strike') || flagOn('dstrike');

      let runText = '';
      const walkRun = (node: Element) => {
        for (let i = 0; i < node.children.length; i += 1) {
          const child = node.children[i];
          const lname = localName(child);
          if (lname === 't') runText += child.textContent ?? '';
          else if (lname === 'br') runText += '\n';
          else if (lname === 'tab') runText += '\t';
          else if (lname === 'blip') {
            const rId = getAttr(child, 'r:embed', 'embed', 'r:link');
            if (rId) {
              const docPr = Array.from(r.getElementsByTagName('*')).find((x) => localName(x) === 'docPr');
              const alt = docPr ? (getAttr(docPr, 'descr') || getAttr(docPr, 'name') || '插图') : '插图';
              images.push({ rId, alt });
            }
          } else if (lname === 'imagedata') {
            const rId = getAttr(child, 'r:id', 'id');
            if (rId) images.push({ rId, alt: '插图' });
          } else {
            walkRun(child);
          }
        }
      };
      walkRun(r);

      if (runText) {
        plain += runText;
        if (role !== 'chapter' && (bold || italic || strike) && runText.trim()) {
          const lead = /^\s*/.exec(runText)?.[0] ?? '';
          const trail = /\s*$/.exec(runText)?.[0] ?? '';
          const core = runText.slice(lead.length, runText.length - trail.length);
          let out = core;
          if (bold && italic) out = `***${out}***`;
          else if (bold) out = `**${out}**`;
          else if (italic) out = `*${out}*`;
          if (strike) out = `~~${out}~~`;
          styled += `${lead}${out}${trail}`;
        } else {
          styled += runText;
        }
      }
    }

    const trimmedStyled = styled.trim();
    const trimmedPlain = plain.trim();
    if (trimmedStyled || images.length) {
      parsed.push({ role, text: trimmedStyled, plain: trimmedPlain, images });
    }
  }

  const assets: StoredPdfImage[] = [];
  const savedRefs = new Map<string, string>();
  let imgCounter = 0;
  const resolveImageRef = (rId: string): string | null => {
    const mediaPath = relsMap.get(rId);
    if (!mediaPath) return null;
    const existing = savedRefs.get(mediaPath);
    if (existing) return existing;
    const bytes = files.get(mediaPath) ?? [...files.entries()].find(([k]) => k.toLowerCase() === mediaPath.toLowerCase())?.[1];
    if (!bytes || !bytes.byteLength) return null;
    imgCounter += 1;
    const name = `docx-img-${imgCounter}.${mediaPath.split('.').pop()?.toLowerCase() || 'png'}`;
    const copy = new Uint8Array(bytes.byteLength);
    copy.set(bytes);
    const blob = new Blob([copy], { type: mimeFromExt(mediaPath) });
    assets.push({ key: `0:${name}`, name, blob });
    const ref = `pdf-image://${encodeURIComponent(bookId)}/0/${encodeURIComponent(name)}`;
    savedRefs.set(mediaPath, ref);
    return ref;
  };

  const hasStyledChapter = parsed.some((p) => p.role === 'chapter');
  const mdLines: string[] = [];

  for (const p of parsed) {
    const isFallbackHeading = !hasStyledChapter && p.role === 'body' && !p.images.length && isPdfChapterHeading(p.plain);
    if (p.role === 'chapter' || isFallbackHeading) {
      mdLines.push(`## ${p.plain}`, '');
    } else if (p.role === 'subheading') {
      mdLines.push(`### ${p.plain}`, '');
    } else if (p.role === 'quote') {
      mdLines.push(`> ${p.text}`, '');
    } else if (p.role === 'list') {
      mdLines.push(`- ${p.text}`, '');
    } else if (p.text) {
      mdLines.push(p.text, '');
    }

    for (const img of p.images) {
      const ref = resolveImageRef(img.rId);
      if (ref) mdLines.push(`![${img.alt}](${ref})`, '');
    }
  }

  const rawMarkdown = mdLines.join('\n').trim();
  if (!rawMarkdown) {
    throw new Error('未能从 DOCX 中提取到可阅读内容');
  }

  // Re-run through chapter sanitizer so leading TOC sections are cleanly stripped
  const rawChapters = rawMarkdown.split(/\n(?=##\s+)/).map((chunk, idx) => {
    const firstNewline = chunk.indexOf('\n');
    if (chunk.startsWith('## ')) {
      const titleLine = firstNewline >= 0 ? chunk.slice(3, firstNewline).trim() : chunk.slice(3).trim();
      const body = firstNewline >= 0 ? chunk.slice(firstNewline + 1).trim() : '';
      return { id: `chapter-${idx + 1}`, title: titleLine, content: body };
    }
    return { id: `chapter-${idx + 1}`, title: '正文', content: chunk.trim() };
  });
  const sanitized = sanitizeChapters(rawChapters);
  const content = sanitized.map((ch) => `## ${ch.title}\n\n${ch.content}`).join('\n\n').trim();

  try {
    if (assets.length) await savePdfImages(bookId, assets);
  } catch (err) {
    await deletePdfImages(bookId).catch(() => {});
    throw err;
  }

  return {
    content,
    title: fileName.replace(/\.docx$/i, ''),
    format: 'docx',
    chapterCount: sanitized.length,
  };
}
