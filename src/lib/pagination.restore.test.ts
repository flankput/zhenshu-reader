import { describe, expect, it } from "vitest";
import { paginateChapter, paginateReaderPosition, readerPositionRatio } from "./pagination";

describe("pagination restoration", () => {
  it('never splits a surrogate pair when paginating long unbroken text', () => {
    const pages = paginateChapter('甲'.repeat(698) + '😀' + '乙'.repeat(10), 700);
    expect(pages.map(page => page.content).join('')).toBe('甲'.repeat(698) + '😀' + '乙'.repeat(10));
    expect(pages[0].content.endsWith('😀')).toBe(true);
  });
  it("selects weighted page boundaries and round-trips within-page position", () => {
    const pages = paginateChapter(`${"a".repeat(100)}\n\n${"b".repeat(900)}\n\n${"c".repeat(100)}`);
    const ratio = pages[2].startRatio + (pages[2].endRatio - pages[2].startRatio) * 0.4;
    const restored = paginateReaderPosition(pages, ratio);
    expect(restored.pageIndex).toBe(2);
    expect(readerPositionRatio(pages, restored.pageIndex, restored.withinPageRatio)).toBeCloseTo(ratio);
  });
});
