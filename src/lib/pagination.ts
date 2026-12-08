export type ReaderPage = { startRatio: number; endRatio: number; content: string };
export type PagePosition = { pageIndex: number; withinPageRatio: number };
export const clampRatio = (ratio: number) => Math.max(0, Math.min(1, Number.isFinite(ratio) ? ratio : 0));
export function paginateReaderPosition(pages: ReaderPage[], ratio: number): PagePosition {
  if (!pages.length) return { pageIndex: 0, withinPageRatio: 0 };
  const value = clampRatio(ratio);
  const rawIndex = pages.findIndex(page => value < page.endRatio);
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
/** Keep Markdown constructs intact while bounding a page's plain-text weight. */
export function paginateChapter(content: string, budget = 700): ReaderPage[] {
  if (!content.trim()) return [];
  const blocks = content.split(/(\n\s*\n)/);
  const pages: ReaderPage[] = [];
  let current = ''; let weight = 0;
  const flush = () => { if (current.trim()) pages.push({ startRatio: 0, endRatio: 0, content: current.trim() }); current = ''; weight = 0; };
  for (const block of blocks) {
    const blockWeight = Math.max(1, block.replace(/[#!*`\[\]<>\\]/g, '').length);
    if (current && weight + blockWeight > budget) flush();
    if (!current && blockWeight > budget && !block.includes('![')) {
      let remaining = block;
      while (remaining.length > budget) {
        let end = budget;
        const last = remaining.charCodeAt(end - 1);
        if (last >= 0xD800 && last <= 0xDBFF && remaining.charCodeAt(end) >= 0xDC00 && remaining.charCodeAt(end) <= 0xDFFF) end += 1;
        const chunk = remaining.slice(0, end);
        pages.push({ startRatio: 0, endRatio: 0, content: chunk });
        remaining = remaining.slice(end);
      }
      current = remaining; weight = remaining.length;
    } else { current += block; weight += blockWeight; }
  }
  flush();
  const totalWeight = pages.reduce((total, page) => total + Math.max(1, page.content.length), 0);
  let start = 0;
  return pages.map(page => { const end = start + Math.max(1, page.content.length) / totalWeight; const result = { ...page, startRatio: start, endRatio: end }; start = end; return result; });
}
