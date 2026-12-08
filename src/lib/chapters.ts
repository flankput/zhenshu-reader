import type { BookFormat, Chapter, ChapterProgress } from '../types';

const headingPattern = /^\s*(#{1,2})\s+(.+?)\s*#*\s*$/;
const textHeadingPattern = /^\s*(第\s*[0-9零〇一二三四五六七八九十百千万两]+\s*[章回](?:\s+.*)?|第\s*[0-9零〇一二三四五六七八九十百千万两]+\s*卷(?:\s+.*)?|卷\s*[0-9零〇一二三四五六七八九十百千万两]+(?:\s+.*)?)\s*$/;

/** Split whole novels into a chapter index; fenced Markdown headings are body text. */
export function splitChapters(content: string, format: BookFormat = 'md'): Chapter[] {
  if (!content.trim()) return [];
  const lines = content.replace(/\r\n?/g, '\n').split('\n');
  const starts: { line: number; title: string }[] = [];
  let fenced = false;
  for (let i = 0; i < lines.length; i += 1) {
    const line = lines[i];
    if (fenced) {
      if (/^\s*```/.test(line)) fenced = false;
      continue;
    }
    if (format !== 'txt' && /^\s*```/.test(line)) { fenced = true; continue; }
    const md = format !== 'txt' ? headingPattern.exec(line) : null;
    if (md) starts.push({ line: i, title: md[2].trim() });
    else if (format === 'txt' && textHeadingPattern.test(line)) starts.push({ line: i, title: line.trim() });
  }
  if (!starts.length) {
    return [{ id: 'chapter-1', title: '正文', content: content.trim() }];
  }
  return starts.map((start, index) => ({
    id: `chapter-${index + 1}`,
    title: start.title,
    content: `${index === 0 ? `${lines.slice(0, start.line).join('\n').trim()}\n` : ''}${lines.slice(start.line + 1, starts[index + 1]?.line).join('\n').trim()}`.trim(),
  }));
}

export function clampRatio(value: number): number {
  return Number.isFinite(value) ? Math.min(1, Math.max(0, value)) : 0;
}

/** Character-weighted whole-book progress, including position within the current chapter. */
export function calculateProgress(chapters: Chapter[], current: ChapterProgress): number {
  if (!chapters.length) return 0;
  const index = Math.max(0, chapters.findIndex((chapter) => chapter.id === current.chapterId));
  const before = chapters.slice(0, index).reduce((sum, chapter) => sum + Math.max(1, chapter.content.length), 0);
  const total = chapters.reduce((sum, chapter) => sum + Math.max(1, chapter.content.length), 0);
  const within = chapters[index].content.length * clampRatio(current.scrollRatio);
  return Math.round(((before + within) / total) * 1000) / 10;
}

export function findChapterIndex(chapters: Chapter[], chapterId?: string): number {
  if (!chapters.length) return 0;
  const index = chapters.findIndex((chapter) => chapter.id === chapterId);
  return index < 0 ? 0 : index;
}
