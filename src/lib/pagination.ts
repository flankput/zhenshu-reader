import type { ReadingSettings } from '../types';

export type ReaderPage = { startRatio: number; endRatio: number; content: string };
export type PagePosition = { pageIndex: number; withinPageRatio: number };
export const clampRatio = (ratio: number) => Math.max(0, Math.min(1, Number.isFinite(ratio) ? ratio : 0));

export function paginateReaderPosition(pages: ReaderPage[], ratio: number): PagePosition {
  if (!pages.length) return { pageIndex: 0, withinPageRatio: 0 };
  const value = clampRatio(ratio);
  const rawIndex = pages.findIndex((page) => value < page.endRatio);
  const pageIndex = rawIndex === -1 ? pages.length - 1 : rawIndex;
  const page = pages[pageIndex];
  const span = page.endRatio - page.startRatio;
  return { pageIndex, withinPageRatio: span > 0 ? clampRatio((value - page.startRatio) / span) : 0 };
}

export function readerPositionRatio(pages: ReaderPage[], pageIndex: number, withinPageRatio: number): number {
  if (!pages.length) return 0;
  const page = pages[Math.max(0, Math.min(pages.length - 1, pageIndex))];
  return page.startRatio + (page.endRatio - page.startRatio) * clampRatio(withinPageRatio);
}

/** Dynamically compute character budget per page based on font size, line height and paragraph spacing. */
export function computePageBudget(settings: Pick<ReadingSettings, 'fontSize' | 'lineHeight' | 'paragraphSpacing'>): number {
  const fontScale = 18 / Math.max(14, Math.min(28, settings.fontSize || 18));
  const lineScale = 1.9 / Math.max(1.3, Math.min(2.5, settings.lineHeight || 1.9));
  const gapPenalty = Math.max(0.85, 1 - ((settings.paragraphSpacing ?? 12) - 12) * 0.008);
  return Math.max(360, Math.min(1100, Math.round(700 * fontScale * lineScale * gapPenalty)));
}

const SENTENCE_ENDS = '。！？!?…\n';
const CLOSING_QUOTES = '”’』」）】"\'';

function findSentenceBreak(text: string, maxLen: number): number {
  if (text.length <= maxLen) return text.length;
  const minSearch = Math.max(1, Math.floor(maxLen * 0.55));
  for (let i = maxLen - 1; i >= minSearch; i -= 1) {
    if (SENTENCE_ENDS.includes(text[i])) {
      let end = i + 1;
      while (end < text.length && end < maxLen + 2 && CLOSING_QUOTES.includes(text[end])) {
        end += 1;
      }
      return end;
    }
  }
  const last = text.charCodeAt(maxLen - 1);
  if (last >= 0xD800 && last <= 0xDBFF && text.charCodeAt(maxLen) >= 0xDC00 && text.charCodeAt(maxLen) <= 0xDFFF) {
    return maxLen + 1;
  }
  return maxLen;
}

/** Keep Markdown constructs intact while bounding a page's plain-text weight. */
export function paginateChapter(content: string, budget = 700): ReaderPage[] {
  if (!content.trim()) return [];
  const blocks = content.split(/(\n\s*\n)/);
  const pages: ReaderPage[] = [];
  let current = '';
  let weight = 0;
  const flush = () => {
    if (current.trim()) pages.push({ startRatio: 0, endRatio: 0, content: current.trim() });
    current = '';
    weight = 0;
  };
  for (const block of blocks) {
    const blockWeight = Math.max(1, block.replace(/[#!*`\[\]<>\\]/g, '').length);
    if (current && weight + blockWeight > budget) flush();
    if (!current && blockWeight > budget && !block.includes('![')) {
      let remaining = block;
      while (remaining.length > budget) {
        const end = findSentenceBreak(remaining, budget);
        const chunk = remaining.slice(0, end);
        pages.push({ startRatio: 0, endRatio: 0, content: chunk });
        remaining = remaining.slice(end);
      }
      current = remaining;
      weight = remaining.length;
    } else {
      current += block;
      weight += blockWeight;
    }
  }
  flush();
  const totalWeight = pages.reduce((total, page) => total + Math.max(1, page.content.length), 0);
  let start = 0;
  return pages.map((page) => {
    const end = start + Math.max(1, page.content.length) / totalWeight;
    const result = { ...page, startRatio: start, endRatio: end };
    start = end;
    return result;
  });
}
