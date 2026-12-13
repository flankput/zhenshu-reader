import type { Chapter } from '../types';
import { extractImages } from './markdown';

export type WebIllustration = {
  globalIndex: number;
  chapterIndex: number;
  chapterId: string;
  chapterTitle: string;
  src: string;
  alt: string;
};

export function buildWebChapterImageCounts(chapters: Chapter[]): Record<string, number> {
  const counts: Record<string, number> = {};
  for (const ch of chapters) {
    const imgs = extractImages(ch.content);
    if (imgs.length > 0) counts[ch.id] = imgs.length;
  }
  return counts;
}

export function buildWebIllustrations(chapters: Chapter[]): WebIllustration[] {
  const result: WebIllustration[] = [];
  chapters.forEach((ch, chapterIndex) => {
    const imgs = extractImages(ch.content);
    for (const img of imgs) {
      result.push({
        globalIndex: result.length,
        chapterIndex,
        chapterId: ch.id,
        chapterTitle: ch.title,
        src: img.src,
        alt: img.alt || `插图 ${result.length + 1}`,
      });
    }
  });
  return result;
}

export function filterAndOrderWebCatalog(
  chapters: Chapter[],
  imageCounts: Record<string, number>,
  query: string,
  onlyWithImages: boolean,
  reversed: boolean,
): Chapter[] {
  const trimmed = query.trim().toLowerCase();
  const filtered = chapters.filter((ch) => {
    const matchesQuery = !trimmed || ch.title.toLowerCase().includes(trimmed);
    const matchesImg = !onlyWithImages || (imageCounts[ch.id] ?? 0) > 0;
    return matchesQuery && matchesImg;
  });
  return reversed ? [...filtered].reverse() : filtered;
}
