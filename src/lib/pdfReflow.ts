import { extractChapterKey, hasTocStatsOrPageSuffix, isTocHeaderLine } from './chapters';

export type PdfTextLine = {
  text: string;
  x: number;
  yTop: number;
  yBottom: number;
  width: number;
  fontSize: number;
  pageWidth: number;
  pageHeight: number;
};

export type PdfImagePlacement = {
  name: string;
  width: number;
  height: number;
  x: number;
  yTop: number;
  yBottom: number;
  displayWidth: number;
  displayHeight: number;
  pageWidth: number;
  pageHeight: number;
  alt?: string;
};

export type PdfPageInput = {
  pageNumber: number;
  pageWidth: number;
  pageHeight: number;
  lines: PdfTextLine[];
  images: PdfImagePlacement[];
};

export type ReflowedPdfBlock =
  | { kind: 'heading'; text: string }
  | { kind: 'paragraph'; text: string }
  | { kind: 'image'; name: string; width: number; height: number; pageIndex: number; alt?: string };

const ISOLATED_NUM_RE = /^\s*[-—–·•]?\s*\d{1,4}\s*[-—–·•]?\s*$/;
const CN_PAGE_NUM_RE = /^第\s*\d+\s*页(?:\s*\/\s*共\s*\d+\s*页)?$/;
const RATIO_PAGE_NUM_RE = /^\d{1,4}\s*\/\s*\d{1,4}$/;
const LIST_OR_DIALOGUE_RE = /^(?:[「“]|——|\d+[.、)）]|[•·●▪]\s*)/;

const CHINESE_CHAPTER_RE = /^(第\s*[0-9零〇一二三四五六七八九十百千万两]+\s*[章回卷篇节])(?:(?:\s*[·•・:：\-—、.]\s*|\s+)([^\r\n]{0,34}))?$/;
const SPECIAL_CHAPTER_RE = /^(序章|序言|楔子|引子|尾声|后记|番外)(?:(?:\s*[·•・:：\-—、.]\s*|\s+)([^\r\n]{0,34}))?$/;
const ENGLISH_CHAPTER_RE = /^(Chapter\s+[0-9IVXLCDM]+)(?:(?:\s*[:：.\-—]\s*|\s+)([^\r\n]{0,34}))?$/i;
const BODY_MARKER_RE = /^(?:正文|插图|图片|开始|结束|之前|之后|续|续表|待续|本章正文|本章开始|本章结束).*$/;
const FORBIDDEN_SUBTITLE_PUNCT = /[，,。.；;！!？?…]/;

const SENTENCE_END_CHARS = '。！？!?…"”’》）】」';
const STRONG_SENTENCE_END_CHARS = '。！？!?…」”';

export const MIN_TEXT_PAGE_CHARS = 10;

export function isIsolatedPageNumber(text: string): boolean {
  const trimmed = text.trim();
  if (!trimmed) return false;
  return ISOLATED_NUM_RE.test(trimmed) || CN_PAGE_NUM_RE.test(trimmed) || RATIO_PAGE_NUM_RE.test(trimmed);
}

/** Unified chapter heading matcher shared by Web PDF reflow and assembly. */
export function isPdfChapterHeading(text: string): boolean {
  const line = text.trim();
  if (!line || line.length > 40) return false;
  const match = CHINESE_CHAPTER_RE.exec(line) ?? SPECIAL_CHAPTER_RE.exec(line) ?? ENGLISH_CHAPTER_RE.exec(line);
  if (!match) return false;
  const detail = (match[2] ?? '').trim();
  if (!detail) return true;
  return !FORBIDDEN_SUBTITLE_PUNCT.test(detail) && !BODY_MARKER_RE.test(detail);
}

export function effectiveCharCount(lines: PdfTextLine[]): number {
  return lines.reduce((sum, line) => sum + line.text.replace(/\s+/g, '').length, 0);
}

function normalizeEdgeKey(text: string): string {
  return text.trim().replace(/\d+/g, '#').replace(/\s+/g, ' ');
}

function lineYMid(line: PdfTextLine): number {
  return (line.yTop + line.yBottom) / 2;
}

function lineRight(line: PdfTextLine): number {
  return line.x + line.width;
}

export function stripEdgeNoise(pages: PdfPageInput[]): PdfTextLine[][] {
  const topCounts = new Map<string, number>();
  const bottomCounts = new Map<string, number>();

  if (pages.length >= 4) {
    for (const page of pages) {
      const topZone = page.pageHeight * 0.08;
      const bottomZone = page.pageHeight * 0.92;
      const seenTop = new Set<string>();
      const seenBottom = new Set<string>();
      for (const line of page.lines) {
        const trimmed = line.text.trim();
        if (!trimmed || trimmed.length > 40) continue;
        const key = normalizeEdgeKey(trimmed);
        const yMid = lineYMid(line);
        if (page.pageHeight > 0 && yMid <= topZone) seenTop.add(key);
        if (page.pageHeight > 0 && yMid >= bottomZone) seenBottom.add(key);
      }
      for (const key of seenTop) topCounts.set(key, (topCounts.get(key) ?? 0) + 1);
      for (const key of seenBottom) bottomCounts.set(key, (bottomCounts.get(key) ?? 0) + 1);
    }
  }

  const threshold = pages.length * 0.4;
  const repeatedTop = new Set([...topCounts.entries()].filter(([, c]) => c >= threshold).map(([k]) => k));
  const repeatedBottom = new Set([...bottomCounts.entries()].filter(([, c]) => c >= threshold).map(([k]) => k));

  return pages.map((page) => {
    const topZone = page.pageHeight * 0.08;
    const bottomZone = page.pageHeight * 0.92;
    return page.lines.filter((line) => {
      const trimmed = line.text.trim();
      if (!trimmed || isIsolatedPageNumber(trimmed)) return false;
      if (trimmed.length <= 40 && page.pageHeight > 0) {
        const key = normalizeEdgeKey(trimmed);
        const yMid = lineYMid(line);
        if (yMid <= topZone && repeatedTop.has(key)) return false;
        if (yMid >= bottomZone && repeatedBottom.has(key)) return false;
      }
      return true;
    });
  });
}

function isCjkOrPunct(ch: string): boolean {
  const code = ch.charCodeAt(0);
  return (
    (code >= 0x4e00 && code <= 0x9fff) ||
    (code >= 0x3400 && code <= 0x4dbf) ||
    (code >= 0x3000 && code <= 0x303f) ||
    (code >= 0xff00 && code <= 0xffef) ||
    '“”‘’—…'.includes(ch)
  );
}

export function joinReflowLines(prev: string, next: string): string {
  const left = prev.trimEnd();
  const right = next.trimStart();
  if (!left) return right;
  if (!right) return left;
  if (/[A-Za-z]-$/.test(left) && /^[a-z]/.test(right)) {
    return left.slice(0, -1) + right;
  }
  const lastChar = left[left.length - 1];
  const firstChar = right[0];
  if (isCjkOrPunct(lastChar) || isCjkOrPunct(firstChar)) {
    return left + right;
  }
  return `${left} ${right}`;
}

type BodyMetrics = {
  medianFontSize: number;
  medianLineGap: number;
  medianBaselineGap: number;
  bodyLeft: number;
  bodyRight: number;
};

function percentile(sorted: number[], p: number): number | undefined {
  if (!sorted.length) return undefined;
  const idx = Math.max(0, Math.min(sorted.length - 1, Math.floor((sorted.length - 1) * p)));
  return sorted[idx];
}

function computeBodyMetrics(lines: PdfTextLine[], fallback?: BodyMetrics): BodyMetrics {
  if (!lines.length) {
    return fallback ?? { medianFontSize: 12, medianLineGap: 6, medianBaselineGap: 18, bodyLeft: 72, bodyRight: 520 };
  }
  const fonts = lines.map((l) => l.fontSize).filter((s) => s > 0).sort((a, b) => a - b);
  const medianFontSize = percentile(fonts, 0.5) ?? fallback?.medianFontSize ?? 12;

  const sorted = [...lines].sort((a, b) => a.yTop - b.yTop || a.x - b.x);
  const gaps: number[] = [];
  const baselines: number[] = [];
  for (let i = 1; i < sorted.length; i += 1) {
    const prev = sorted[i - 1];
    const curr = sorted[i];
    const dy = curr.yBottom - prev.yBottom;
    if (dy > medianFontSize * 0.4 && dy < medianFontSize * 5) {
      baselines.push(dy);
      const gap = curr.yTop - prev.yBottom;
      if (gap >= -medianFontSize * 0.2 && gap < medianFontSize * 4) {
        gaps.push(Math.max(0, gap));
      }
    }
  }
  gaps.sort((a, b) => a - b);
  baselines.sort((a, b) => a - b);

  const xs = lines.map((l) => l.x).sort((a, b) => a - b);
  const rights = lines.map(lineRight).sort((a, b) => a - b);
  const medianLineGap = percentile(gaps, 0.5) ?? fallback?.medianLineGap ?? medianFontSize * 0.5;
  const medianBaselineGap = percentile(baselines, 0.5) ?? fallback?.medianBaselineGap ?? medianFontSize * 1.5;
  const bodyLeft = xs.length >= 3 ? percentile(xs, 0.2)! : Math.min(xs[0], fallback?.bodyLeft ?? xs[0]);
  const bodyRight = rights.length >= 3 ? percentile(rights, 0.85)! : Math.max(rights[rights.length - 1], fallback?.bodyRight ?? rights[rights.length - 1]);

  return { medianFontSize, medianLineGap, medianBaselineGap, bodyLeft, bodyRight };
}

function shouldBreakParagraph(prev: PdfTextLine, curr: PdfTextLine, metrics: BodyMetrics): boolean {
  const font = Math.max(6, metrics.medianFontSize);
  const lineGap = curr.yTop - prev.yBottom;
  const baselineGap = curr.yBottom - prev.yBottom;
  const isLargeGap = metrics.medianLineGap > 1
    ? lineGap > metrics.medianLineGap * 1.45 && lineGap > font * 0.35
    : metrics.medianBaselineGap > 1 && baselineGap > metrics.medianBaselineGap * 1.45;
  if (isLargeGap) return true;

  if (curr.x - metrics.bodyLeft >= font * 1.2) return true;

  const prevTrimmed = prev.text.trimEnd();
  if (lineRight(prev) < metrics.bodyRight - font * 2.5 && prevTrimmed.length > 0 && SENTENCE_END_CHARS.includes(prevTrimmed[prevTrimmed.length - 1])) {
    return true;
  }

  const currTrimmed = curr.text.trimStart();
  if (lineRight(prev) < metrics.bodyRight - font * 1.2 && LIST_OR_DIALOGUE_RE.test(currTrimmed)) {
    return true;
  }
  return false;
}

type TrackedBlock = {
  block: ReflowedPdfBlock;
  pageNumber: number;
};

function attachLeadingAndPreHeadingImages(
  tracked: TrackedBlock[],
  pureImagePages: Set<number>,
): ReflowedPdfBlock[] {
  if (!tracked.length) return [];

  type Sec = { heading: TrackedBlock | null; items: TrackedBlock[] };
  const sections: Sec[] = [];
  const leading: TrackedBlock[] = [];
  let current: Sec | null = null;

  for (const item of tracked) {
    if (item.block.kind === 'heading') {
      current = { heading: item, items: [] };
      sections.push(current);
    } else if (current) {
      current.items.push(item);
    } else {
      leading.push(item);
    }
  }

  if (leading.length > 0) {
    const hasLeadingPara = leading.some((it) => it.block.kind === 'paragraph' && it.block.text.trim().length > 0);
    if (!hasLeadingPara && sections.length > 0) {
      sections[0].items.unshift(...leading);
    } else {
      sections.unshift({ heading: null, items: leading });
    }
  }

  for (let i = 0; i < sections.length - 1; i += 1) {
    const cur = sections[i];
    const next = sections[i + 1];
    if (!next.heading) continue;
    const nextPage = next.heading.pageNumber;
    const absorbed: TrackedBlock[] = [];
    while (cur.items.length > 0) {
      const last = cur.items[cur.items.length - 1];
      if (last.block.kind !== 'image') break;
      const samePageAboveHeading = nextPage > 0 && last.pageNumber === nextPage;
      const fromPureImagePage = last.pageNumber > 0 && pureImagePages.has(last.pageNumber);
      if (samePageAboveHeading || fromPureImagePage) {
        cur.items.pop();
        absorbed.unshift(last);
      } else {
        break;
      }
    }
    if (absorbed.length > 0) {
      next.items.unshift(...absorbed);
    }
  }

  const out: ReflowedPdfBlock[] = [];
  for (const sec of sections) {
    if (sec.heading) out.push(sec.heading.block);
    for (const it of sec.items) out.push(it.block);
  }
  return out;
}

export function reflowPdfPages(pages: PdfPageInput[]): ReflowedPdfBlock[] {
  if (!pages.length) return [];
  const cleanedByPage = stripEdgeNoise(pages);
  const docMetrics = computeBodyMetrics(cleanedByPage.flat());
  const trackedResult: TrackedBlock[] = [];
  const pureImagePages = new Set<number>();

  let prevTail: { lastLine: PdfTextLine; metrics: BodyMetrics; blockText: string } | null = null;

  for (let pageIdx = 0; pageIdx < pages.length; pageIdx += 1) {
    const page = pages[pageIdx];
    const lines = cleanedByPage[pageIdx];
    const pageMetrics = computeBodyMetrics(lines, docMetrics);

    type PageEl =
      | { kind: 'text'; yMid: number; yTop: number; x: number; order: number; line: PdfTextLine }
      | { kind: 'image'; yMid: number; yTop: number; x: number; order: number; image: PdfImagePlacement };

    const elements: PageEl[] = [
      ...lines.map((line, order): PageEl => ({ kind: 'text', yMid: lineYMid(line), yTop: line.yTop, x: line.x, order, line })),
      ...page.images.map((image, idx): PageEl => ({
        kind: 'image',
        yMid: (image.yTop + image.yBottom) / 2,
        yTop: image.yTop,
        x: image.x,
        order: lines.length + idx,
        image,
      })),
    ].sort((a, b) => a.yMid - b.yMid || a.yTop - b.yTop || a.x - b.x || a.order - b.order);

    if (!elements.length) {
      prevTail = null;
      continue;
    }

    const pageBlocks: TrackedBlock[] = [];
    const pageMeta: {
      first: { firstLine: PdfTextLine; metrics: BodyMetrics } | null;
      last: { lastLine: PdfTextLine; metrics: BodyMetrics; blockText: string } | null;
    } = { first: null, last: null };
    let seenImage = false;

    let currentText = '';
    let prevLine: PdfTextLine | null = null;
    let currentFirst: PdfTextLine | null = null;
    let currentLast: PdfTextLine | null = null;

    const flush = () => {
      const trimmed = currentText.trim();
      if (trimmed) {
        if (!pageBlocks.length && !seenImage && currentFirst) {
          pageMeta.first = { firstLine: currentFirst, metrics: pageMetrics };
        }
        pageBlocks.push({ block: { kind: 'paragraph', text: trimmed }, pageNumber: page.pageNumber });
        pageMeta.last = currentLast ? { lastLine: currentLast, metrics: pageMetrics, blockText: trimmed } : null;
      }
      currentText = '';
      prevLine = null;
      currentFirst = null;
      currentLast = null;
    };

    for (const el of elements) {
      if (el.kind === 'image') {
        flush();
        seenImage = true;
        pageBlocks.push({
          block: {
            kind: 'image',
            name: el.image.name,
            width: el.image.width,
            height: el.image.height,
            pageIndex: page.pageNumber - 1,
            ...(el.image.alt ? { alt: el.image.alt } : {}),
          },
          pageNumber: page.pageNumber,
        });
        pageMeta.last = null;
      } else {
        const line = el.line;
        const trimmed = line.text.trim();
        if (!trimmed) continue;
        if (isPdfChapterHeading(trimmed)) {
          flush();
          pageBlocks.push({ block: { kind: 'heading', text: trimmed }, pageNumber: page.pageNumber });
          pageMeta.last = null;
          continue;
        }
        if (!prevLine) {
          currentText = trimmed;
          currentFirst = line;
          currentLast = line;
          prevLine = line;
        } else if (shouldBreakParagraph(prevLine, line, pageMetrics)) {
          flush();
          currentText = trimmed;
          currentFirst = line;
          currentLast = line;
          prevLine = line;
        } else {
          currentText = joinReflowLines(currentText, trimmed);
          currentLast = line;
          prevLine = line;
        }
      }
    }
    flush();

    if (pageBlocks.length > 0 && lines.every((l) => !l.text.trim()) && pageBlocks.every((b) => b.block.kind === 'image')) {
      pureImagePages.add(page.pageNumber);
    }

    const lastResult = trackedResult[trackedResult.length - 1]?.block;
    const firstPageBlock = pageBlocks[0]?.block;
    let continued = false;
    if (prevTail && pageMeta.first && lastResult?.kind === 'paragraph' && firstPageBlock?.kind === 'paragraph') {
      const tailText = prevTail.lastLine.text.trimEnd();
      const tailSpan = Math.max(prevTail.metrics.medianFontSize * 6, prevTail.metrics.bodyRight - prevTail.metrics.bodyLeft);
      const shortTitle = tailText.length < 14 && prevTail.lastLine.width < tailSpan * 0.45 && prevTail.blockText.length < 24;
      const headIndented = pageMeta.first.firstLine.x - pageMeta.first.metrics.bodyLeft >= Math.max(6, pageMeta.first.metrics.medianFontSize) * 1.2;
      if (tailText && !STRONG_SENTENCE_END_CHARS.includes(tailText[tailText.length - 1]) && !shortTitle && !headIndented) {
        const merged = joinReflowLines(lastResult.text, firstPageBlock.text);
        trackedResult[trackedResult.length - 1] = {
          block: { kind: 'paragraph', text: merged },
          pageNumber: trackedResult[trackedResult.length - 1].pageNumber,
        };
        pageBlocks.shift();
        if (!pageBlocks.length && pageMeta.last) {
          pageMeta.last = { ...pageMeta.last, blockText: merged };
        }
        continued = true;
      }
    }
    trackedResult.push(...pageBlocks);
    prevTail = trackedResult[trackedResult.length - 1]?.block.kind === 'paragraph'
      ? (pageMeta.last ?? (continued ? prevTail : null))
      : null;
  }

  return sanitizeReflowBlocks(attachLeadingAndPreHeadingImages(trackedResult, pureImagePages));
}

/** Strip leading TOC headings/entries and empty chapters from reflowed PDF blocks. */
export function sanitizeReflowBlocks(blocks: ReflowedPdfBlock[]): ReflowedPdfBlock[] {
  if (!blocks.length) return blocks;
  type Section = { heading: string | null; items: ReflowedPdfBlock[] };
  const sections: Section[] = [];
  let current: Section = { heading: null, items: [] };
  for (const b of blocks) {
    if (b.kind === 'heading') {
      if (current.heading !== null || current.items.length > 0) sections.push(current);
      current = { heading: b.text, items: [] };
    } else {
      current.items.push(b);
    }
  }
  if (current.heading !== null || current.items.length > 0) sections.push(current);

  const hasBody = (sec: Section) =>
    sec.items.some((it) => it.kind === 'image' || (it.kind === 'paragraph' && it.text.trim().length > 0 && it.text.trim() !== (sec.heading ?? '').trim()));

  // Strip inline TOC from leading unheaded section if present
  if (sections.length > 0 && sections[0].heading === null) {
    const cleanedItems: ReflowedPdfBlock[] = [];
    for (const it of sections[0].items) {
      if (it.kind !== 'paragraph') {
        cleanedItems.push(it);
        continue;
      }
      const lines = it.text.split('\n');
      const kept: string[] = [];
      let inToc = false;
      for (const l of lines) {
        const t = l.trim();
        if (!inToc && isTocHeaderLine(t)) {
          inToc = true;
          continue;
        }
        if (inToc) {
          if (!t || hasTocStatsOrPageSuffix(t) || isPdfChapterHeading(t)) continue;
          inToc = false;
        }
        kept.push(l);
      }
      const joined = kept.join('\n').trim();
      if (joined) cleanedItems.push({ kind: 'paragraph', text: joined });
    }
    sections[0].items = cleanedItems;
  }

  let leadingEmpty = 0;
  while (leadingEmpty < sections.length && !hasBody(sections[leadingEmpty])) {
    leadingEmpty += 1;
  }

  let dropLeading = 0;
  if (leadingEmpty > 0) {
    const firstIsToc = sections[0].heading !== null && isTocHeaderLine(sections[0].heading);
    const laterTitles = new Set<string>();
    const laterKeys = new Set<string>();
    for (let i = leadingEmpty; i < sections.length; i += 1) {
      if (hasBody(sections[i]) && sections[i].heading) {
        const t = sections[i].heading!.trim();
        laterTitles.add(t);
        const k = extractChapterKey(t);
        if (k) laterKeys.add(k);
      }
    }
    if (firstIsToc && (leadingEmpty >= 2 || laterTitles.size > 0)) {
      dropLeading = leadingEmpty;
    } else if (leadingEmpty >= 3) {
      const leading = sections.slice(0, leadingEmpty);
      const suffixCount = leading.filter((s) => s.heading && hasTocStatsOrPageSuffix(s.heading)).length;
      const repeatCount = leading.filter((s) => {
        if (!s.heading) return false;
        const t = s.heading.trim();
        const k = extractChapterKey(t);
        return laterTitles.has(t) || (k !== null && laterKeys.has(k));
      }).length;
      if (suffixCount >= 2 || repeatCount >= 2) {
        dropLeading = leadingEmpty;
      }
    }
  }

  const afterToc = dropLeading > 0 && dropLeading < sections.length ? sections.slice(dropLeading) : sections;
  const nonEmpty = afterToc.filter((s) => hasBody(s));
  const finalSections = nonEmpty.length ? nonEmpty : sections.filter((s) => s.items.length > 0);
  if (!finalSections.length) return blocks;

  const out: ReflowedPdfBlock[] = [];
  for (const sec of finalSections) {
    if (sec.heading) out.push({ kind: 'heading', text: sec.heading });
    out.push(...sec.items);
  }
  return out;
}
