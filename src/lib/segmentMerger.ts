import type { BookSegmentChapter, BookSegmentSnapshot, MergeStats } from '../types';
import { splitChapters } from './chapters';
import { normalizeSeriesTitle, sha256HexSync } from './series';

const CN_DIGITS = '零〇一二三四五六七八九十百千万两';
const CN_VOLUME_REGEX = new RegExp(`(?:第\\s*([0-9${CN_DIGITS}]+)\\s*[卷部册]|卷\\s*([0-9${CN_DIGITS}]+))`);
const EN_VOLUME_REGEX = /\b(?:Vol|Volume|Book)\.?\s*([0-9]+)\b/i;
const CN_CHAPTER_REGEX = new RegExp(`第\\s*([0-9${CN_DIGITS}]+)\\s*[章回节篇话集]`);
const EN_CHAPTER_REGEX = /\b(?:Ch|Chapter|Ep)\.?\s*([0-9]+)\b/i;
const FRONT_MATTER_REGEX = /^(?:卷首插图|封面|序章|序言|自序|前言|楔子|引子|扉页)\b/;
const DIVIDER_LINE_REGEX = /^\s*(?:[-*_—–·•=]{3,})\s*$/;
const IMAGE_SYNTAX_REGEX = /!\[[^\]]*\]\([^)]+\)|<img\b/i;

const CN_DIGIT_MAP: Record<string, number> = {
  零: 0, 〇: 0, 一: 1, 二: 2, 两: 2, 三: 3, 四: 4,
  五: 5, 六: 6, 七: 7, 八: 8, 九: 9,
};
const CN_UNIT_MAP: Record<string, number> = { 十: 10, 百: 100, 千: 1000, 万: 10000 };

export function parseChineseNumber(raw: string): number | null {
  const s = raw.trim();
  if (!s) return null;
  if (/^\d+$/.test(s)) return Number.parseInt(s, 10);

  let hasUnit = false;
  for (const ch of s) {
    if (ch in CN_UNIT_MAP) {
      hasUnit = true;
      break;
    }
  }
  if (!hasUnit) {
    let acc = 0;
    for (const ch of s) {
      const d = CN_DIGIT_MAP[ch];
      if (d === undefined) return null;
      acc = acc * 10 + d;
    }
    return acc;
  }

  let total = 0;
  let section = 0;
  let num = 0;
  for (const ch of s) {
    const d = CN_DIGIT_MAP[ch];
    if (d !== undefined) {
      num = d;
      continue;
    }
    const unit = CN_UNIT_MAP[ch];
    if (unit === undefined) return null;
    if (unit === 10000) {
      section = section + num === 0 ? 1 : section + num;
      total += section * unit;
      section = 0;
      num = 0;
    } else {
      const v = num === 0 && unit === 10 && section === 0 ? 1 : num;
      section += v * unit;
      num = 0;
    }
  }
  return total + section + num;
}

export function parseChapterNumbers(title: string): { volumeNum: number | null; chapterNum: number | null } {
  const trimmed = title.trim();
  if (!trimmed) return { volumeNum: null, chapterNum: null };

  let volumeNum: number | null = null;
  const cnVol = CN_VOLUME_REGEX.exec(trimmed);
  if (cnVol) {
    volumeNum = parseChineseNumber(cnVol[1] || cnVol[2] || '');
  } else {
    const enVol = EN_VOLUME_REGEX.exec(trimmed);
    if (enVol) volumeNum = Number.parseInt(enVol[1], 10);
  }

  let chapterNum: number | null = null;
  const cnChap = CN_CHAPTER_REGEX.exec(trimmed);
  if (cnChap) {
    chapterNum = parseChineseNumber(cnChap[1]);
  } else {
    const enChap = EN_CHAPTER_REGEX.exec(trimmed);
    if (enChap) chapterNum = Number.parseInt(enChap[1], 10);
  }

  return { volumeNum, chapterNum };
}

export function dedupeKey(title: string): string {
  const nums = parseChapterNumbers(title);
  if (nums.chapterNum !== null) {
    return `chap:${nums.volumeNum ?? 0}:${nums.chapterNum}`;
  }
  return `title:${normalizeSeriesTitle(title)}`;
}

export function isEffectivelyEmptyChapter(chapter: BookSegmentChapter): boolean {
  if (IMAGE_SYNTAX_REGEX.test(chapter.content)) return false;
  const trimmedTitle = chapter.title.trim();
  let chars = 0;
  for (const line of chapter.content.split(/\r?\n/)) {
    const t = line.trim();
    if (!t || t === trimmedTitle || DIVIDER_LINE_REGEX.test(t)) continue;
    chars += t.replace(/\s+/g, '').length;
    if (chars > 0) return false;
  }
  return chars === 0;
}

export function extractSegmentChapters(
  content: string,
  format: 'txt' | 'md' | 'pdf' | 'docx',
  rawFileTitle: string,
  segmentLabel: string
): BookSegmentChapter[] {
  const chapters = splitChapters(content, format).map(ch => ({
    title: ch.title.trim(),
    content: ch.content.trim(),
  }));
  if (chapters.length === 1 && segmentLabel.trim()) {
    const t = chapters[0].title;
    if (t === rawFileTitle.trim() || t === '正文') {
      chapters[0] = { ...chapters[0], title: segmentLabel.trim() };
    }
  }
  return chapters;
}

function isImageOnlyChapter(chapter: BookSegmentChapter): boolean {
  const nums = parseChapterNumbers(chapter.title);
  if (nums.chapterNum !== null) return false;
  if (FRONT_MATTER_REGEX.test(chapter.title.trim())) return false;
  if (!IMAGE_SYNTAX_REGEX.test(chapter.content)) return false;
  const trimmedTitle = chapter.title.trim();
  for (const rawLine of chapter.content.split(/\r?\n/)) {
    const line = rawLine.trim();
    if (!line || line === trimmedTitle || DIVIDER_LINE_REGEX.test(line)) continue;
    if (/^(?:!\[[^\]]*\]\([^)]+\)|<img\b[^>]*>)$/i.test(line)) continue;
    return false;
  }
  return true;
}

export function reorganizeSnapshotChapters(chapters: BookSegmentChapter[]): BookSegmentChapter[] {
  if (chapters.length <= 1) return chapters;
  const result: BookSegmentChapter[] = [];
  let pendingImages: BookSegmentChapter[] = [];

  for (const ch of chapters) {
    if (isImageOnlyChapter(ch)) {
      pendingImages.push(ch);
      continue;
    }
    const nums = parseChapterNumbers(ch.title);
    if (pendingImages.length > 0) {
      if (nums.chapterNum !== null) {
        const prefix = pendingImages.map(p => p.content.trim()).filter(Boolean).join('\n\n');
        const body = ch.content.trim();
        result.push({
          ...ch,
          content: prefix && body ? `${prefix}\n\n${body}` : (prefix || body),
        });
      } else {
        result.push(...pendingImages, ch);
      }
      pendingImages = [];
    } else {
      result.push(ch);
    }
  }
  if (pendingImages.length > 0) {
    result.push(...pendingImages);
  }
  return result;
}

type ChapterAnchor = { volumeNum: number; chapterNum: number; side: 'BEFORE' | 'AFTER' };

function sortGroup(title: string, chapterNum: number | null, anchor: ChapterAnchor | null): number {
  if (chapterNum !== null) return 1;
  if (FRONT_MATTER_REGEX.test(title.trim())) return 0;
  if (anchor !== null) return 1;
  return 2;
}

export function mergeSegmentSnapshots(
  snapshots: BookSegmentSnapshot[],
  fallbackTitle: string
): { chapters: BookSegmentChapter[]; markdownContent: string; stats: MergeStats } {
  const ordered = [...snapshots].sort((a, b) => a.importedAt - b.importedAt);
  type Entry = {
    key: string;
    chapter: BookSegmentChapter;
    hash: string;
    empty: boolean;
    volumeNum: number | null;
    chapterNum: number | null;
    group: number;
    anchor: ChapterAnchor | null;
    importOrder: number;
  };

  const map = new Map<string, Entry>();
  let added = 0;
  let updated = 0;
  let skipped = 0;
  let skippedBlank = 0;
  let order = 0;

  for (const snap of ordered) {
    const snapNums = snap.chapters.map(c => parseChapterNumbers(c.title));
    for (let idx = 0; idx < snap.chapters.length; idx += 1) {
      const rawCh = snap.chapters[idx];
      const ch: BookSegmentChapter = {
        title: rawCh.title.trim() || fallbackTitle || '正文',
        content: rawCh.content.trim(),
      };
      const key = dedupeKey(ch.title);
      const empty = isEffectivelyEmptyChapter(ch);
      const hash = sha256HexSync(`${ch.title}\n${ch.content}`);
      const nums = snapNums[idx];
      let anchor: ChapterAnchor | null = null;
      if (nums.chapterNum === null && !FRONT_MATTER_REGEX.test(ch.title.trim())) {
        for (let j = idx + 1; j < snap.chapters.length; j += 1) {
          const nextChap = snapNums[j].chapterNum;
          if (nextChap !== null) {
            anchor = { volumeNum: snapNums[j].volumeNum ?? 0, chapterNum: nextChap, side: 'BEFORE' };
            break;
          }
        }
        if (!anchor) {
          for (let j = idx - 1; j >= 0; j -= 1) {
            const prevChap = snapNums[j].chapterNum;
            if (prevChap !== null) {
              anchor = { volumeNum: snapNums[j].volumeNum ?? 0, chapterNum: prevChap, side: 'AFTER' };
              break;
            }
          }
        }
      }
      const group = sortGroup(ch.title, nums.chapterNum, anchor);
      const existing = map.get(key);
      if (!existing) {
        map.set(key, {
          key,
          chapter: ch,
          hash,
          empty,
          volumeNum: nums.volumeNum,
          chapterNum: nums.chapterNum,
          group,
          anchor,
          importOrder: order++,
        });
        added += 1;
      } else if (empty && !existing.empty) {
        skippedBlank += 1;
      } else if (existing.hash === hash) {
        skipped += 1;
      } else {
        map.set(key, {
          ...existing,
          chapter: ch,
          hash,
          empty,
          volumeNum: nums.volumeNum,
          chapterNum: nums.chapterNum,
          group,
          anchor: anchor ?? existing.anchor,
        });
        updated += 1;
      }
    }
  }

  const sorted = [...map.values()].sort((a, b) => {
    if (a.group !== b.group) return a.group - b.group;
    if (a.group === 1) {
      const aVol = a.chapterNum !== null ? (a.volumeNum ?? 0) : (a.anchor?.volumeNum ?? 0);
      const bVol = b.chapterNum !== null ? (b.volumeNum ?? 0) : (b.anchor?.volumeNum ?? 0);
      if (aVol !== bVol) return aVol - bVol;
      const aChap = a.chapterNum !== null ? a.chapterNum : (a.anchor?.chapterNum ?? 0);
      const bChap = b.chapterNum !== null ? b.chapterNum : (b.anchor?.chapterNum ?? 0);
      if (aChap !== bChap) return aChap - bChap;
      const aRank = a.chapterNum !== null ? 0 : (a.anchor?.side === 'BEFORE' ? -1 : 1);
      const bRank = b.chapterNum !== null ? 0 : (b.anchor?.side === 'BEFORE' ? -1 : 1);
      if (aRank !== bRank) return aRank - bRank;
    }
    return a.importOrder - b.importOrder;
  });

  const chapters = sorted.map(e => e.chapter);
  const markdownContent = chapters
    .map(ch => `## ${ch.title}\n\n${ch.content}`.trim())
    .join('\n\n');

  return {
    chapters,
    markdownContent,
    stats: { added, updated, skipped, skippedBlank },
  };
}

export function realignWebProgressAfterMerge(
  chapters: BookSegmentChapter[],
  previousChapterTitle: string | undefined,
  previousChapterNumber: number | string | undefined,
  previousProgress: number
): { currentChapter: number; lastChapterId: string; progress: number } {
  if (chapters.length === 0) {
    return { currentChapter: 1, lastChapterId: '1', progress: 0 };
  }
  const prevTitle = (previousChapterTitle ?? '').trim();
  let matchedIdx = prevTitle ? chapters.findIndex(ch => ch.title.trim() === prevTitle) : -1;
  if (matchedIdx < 0 && prevTitle) {
    const prevKey = dedupeKey(prevTitle);
    matchedIdx = chapters.findIndex(ch => dedupeKey(ch.title) === prevKey);
  }
  if (matchedIdx < 0) {
    const oldNum = Math.max(1, Number(previousChapterNumber) || 1);
    matchedIdx = Math.min(chapters.length - 1, oldNum - 1);
  }

  const totalWeight = chapters.reduce((sum, ch) => sum + Math.max(1, ch.content.length), 0);
  const beforeWeight = chapters.slice(0, matchedIdx).reduce((sum, ch) => sum + Math.max(1, ch.content.length), 0);
  const computedProgress = totalWeight > 0 ? Math.round((beforeWeight / totalWeight) * 1000) / 10 : previousProgress;

  return {
    currentChapter: matchedIdx + 1,
    lastChapterId: String(matchedIdx + 1),
    progress: beforeWeight > 0 || previousProgress > 0 ? computedProgress : 0,
  };
}
