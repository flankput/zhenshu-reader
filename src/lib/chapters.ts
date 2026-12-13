import type { BookFormat, Chapter, ChapterProgress } from '../types';

const headingPattern = /^\s*(#{1,2})\s+(.+?)\s*#*\s*$/;
const textHeadingPattern = /^\s*(第\s*[0-9零〇一二三四五六七八九十百千万两]+\s*[章回](?:\s+.*)?|第\s*[0-9零〇一二三四五六七八九十百千万两]+\s*卷(?:\s+.*)?|卷\s*[0-9零〇一二三四五六七八九十百千万两]+(?:\s+.*)?)\s*$/;
const tocHeaderPattern = /^(?:章节目录|目\s*录|contents|table\s+of\s+contents)\s*[:：]?\s*$/i;
const tocSuffixPattern = /(?:（|\()\s*\d+\s*字\s*(?:）|\))\s*$|(?:…+|\.{2,}|·{3,}|—{2,})\s*\d+\s*$/;
const tocCandidatePattern = /^(?:第\s*[0-9零〇一二三四五六七八九十百千万两]+\s*[章回卷篇节]|序章|序言|楔子|引子|尾声|后记|番外|Chapter\s+[0-9IVXLCDM]+|\d+[.、\s]+).+$/i;
const dividerLinePattern = /^\s*(?:[-*_—–·•=]{3,})\s*$/;
const cnKeyPattern = /第\s*([0-9零〇一二三四五六七八九十百千万两]+)\s*([章回卷篇节])/;
const enKeyPattern = /^Chapter\s+([0-9IVXLCDM]+)\b/i;
const specialKeyPattern = /^(序章|序言|楔子|引子|尾声|后记|番外)\b/;

export function isTocHeaderLine(line: string): boolean {
  return tocHeaderPattern.test(line.trim());
}

export function hasTocStatsOrPageSuffix(line: string): boolean {
  return tocSuffixPattern.test(line.trim());
}

export function extractChapterKey(title: string): string | null {
  const trimmed = title.trim();
  if (!trimmed) return null;
  const cn = cnKeyPattern.exec(trimmed);
  if (cn) return `cn:${cn[1]}:${cn[2]}`;
  const en = enKeyPattern.exec(trimmed);
  if (en) return `en:${en[1].toLowerCase()}`;
  const sp = specialKeyPattern.exec(trimmed);
  if (sp) return `sp:${sp[1]}`;
  return null;
}

function stripInlineTocFromContent(rawContent: string): { text: string; stripped: boolean } {
  const lines = rawContent.replace(/\r\n?/g, '\n').split('\n');
  const out: string[] = [];
  let inToc = false;
  let stripped = false;
  for (const line of lines) {
    const t = line.trim();
    if (!inToc) {
      if (isTocHeaderLine(t)) {
        inToc = true;
        stripped = true;
        continue;
      }
      out.push(line);
    } else {
      const candidate =
        !t ||
        dividerLinePattern.test(t) ||
        hasTocStatsOrPageSuffix(t) ||
        tocCandidatePattern.test(t) ||
        textHeadingPattern.test(t);
      if (!candidate) {
        inToc = false;
        out.push(line);
      }
    }
  }
  return { text: out.join('\n').trim(), stripped };
}

function hasEffectiveBody(chapter: Chapter): boolean {
  const trimmed = chapter.content.trim();
  if (!trimmed) return false;
  if (trimmed === chapter.title.trim()) return false;
  // Pure horizontal rules or blank lines do not count as body
  const meaningful = trimmed
    .split('\n')
    .some((line) => {
      const t = line.trim();
      return t.length > 0 && !dividerLinePattern.test(t) && t !== chapter.title.trim();
    });
  return meaningful;
}

/** Sanitize chapter list: strip leading TOC sections and forbid empty chapters. */
export function sanitizeChapters(chapters: Chapter[]): Chapter[] {
  if (!chapters.length) return [];
  const working = chapters.map((c) => ({ ...c }));

  // 1. Strip inline TOC block inside chapter 0 if present
  const firstCleaned = stripInlineTocFromContent(working[0].content);
  if (firstCleaned.stripped) {
    working[0].content = firstCleaned.text;
  }
  if (!hasEffectiveBody(working[0]) && isTocHeaderLine(working[0].title)) {
    working.shift();
  }
  if (!working.length) {
    return chapters.slice(0, 1);
  }

  // 2. Detect leading empty chapters (Case A: guided TOC, Case B: unguided consecutive TOC entries)
  const hasBody = working.map((ch) => hasEffectiveBody(ch));
  let leadingEmpty = 0;
  while (leadingEmpty < working.length && !hasBody[leadingEmpty]) {
    leadingEmpty += 1;
  }

  let dropLeading = 0;
  if (leadingEmpty > 0) {
    const firstIsToc = isTocHeaderLine(working[0].title);
    const laterTitles = new Set<string>();
    const laterKeys = new Set<string>();
    for (let i = leadingEmpty; i < working.length; i += 1) {
      if (hasBody[i]) {
        const t = working[i].title.trim();
        laterTitles.add(t);
        const k = extractChapterKey(t);
        if (k) laterKeys.add(k);
      }
    }
    if (firstIsToc && (leadingEmpty >= 2 || laterTitles.size > 0)) {
      dropLeading = leadingEmpty;
    } else if (leadingEmpty >= 3) {
      const leading = working.slice(0, leadingEmpty);
      const suffixCount = leading.filter((c) => hasTocStatsOrPageSuffix(c.title)).length;
      const repeatCount = leading.filter((c) => {
        const t = c.title.trim();
        const k = extractChapterKey(t);
        return laterTitles.has(t) || (k !== null && laterKeys.has(k));
      }).length;
      if (suffixCount >= 2 || repeatCount >= 2) {
        dropLeading = leadingEmpty;
      }
    }
  }

  const afterToc = dropLeading > 0 && dropLeading < working.length ? working.slice(dropLeading) : working;
  const nonEmpty = afterToc.filter((ch) => hasEffectiveBody(ch));
  const finalChapters = nonEmpty.length ? nonEmpty : [
    {
      id: 'chapter-1',
      title: chapters.find((c) => !isTocHeaderLine(c.title))?.title || '正文',
      content: chapters.map((c) => c.content).join('\n\n').trim(),
    },
  ];
  return finalChapters.map((ch, idx) => ({ ...ch, id: `chapter-${idx + 1}` }));
}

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
    const cleaned = stripInlineTocFromContent(content.trim()).text || content.trim();
    return [{ id: 'chapter-1', title: '正文', content: cleaned }];
  }
  const rawChapters: Chapter[] = [];
  const prefaceRaw = lines.slice(0, starts[0].line).join('\n').trim();
  const cleanedPreface = prefaceRaw ? stripInlineTocFromContent(prefaceRaw) : { text: '', stripped: false };
  const prefaceText = cleanedPreface.text && (!cleanedPreface.stripped || !isTocHeaderLine(cleanedPreface.text)) ? cleanedPreface.text : '';
  const prefaceHasImg = /!\[[^\]]*\]\([^)]+\)|<img\b/i.test(prefaceText);
  if (prefaceHasImg) {
    rawChapters.push({ id: 'chapter-0', title: '卷首插图', content: prefaceText });
  }
  for (let index = 0; index < starts.length; index += 1) {
    const start = starts[index];
    const body = lines.slice(start.line + 1, starts[index + 1]?.line).join('\n').trim();
    const contentWithPreface = index === 0 && !prefaceHasImg && prefaceText ? `${prefaceText}\n${body}`.trim() : body;
    rawChapters.push({
      id: `chapter-${index + 1}`,
      title: start.title,
      content: contentWithPreface,
    });
  }
  return sanitizeChapters(rawChapters);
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
