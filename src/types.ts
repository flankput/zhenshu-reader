export type ReaderTheme = 'day' | 'sepia' | 'night';
export type ReaderMode = 'paginated' | 'scroll';
export type BookFormat = 'txt' | 'md' | 'pdf';
export type Chapter = { id: string; title: string; content: string };
export type ReadingSettings = {
  theme: ReaderTheme;
  fontSize: number;
  /** CSS line-height multiplier; 1.55 compact / 1.9 standard / 2.2 relaxed. */
  lineHeight: number;
  keepAwake: boolean;
  readerMode: ReaderMode;
};
export type Book = {
  id: string;
  title: string;
  author?: string;
  cover?: string;
  content: string;
  format?: BookFormat;
  description?: string;
  isSample?: boolean;
  source: 'sample' | 'drive';
  addedAt: number;
  chapterCount?: number;
  progress: number;
  currentChapter?: number | string;
  lastChapterId?: string;
  lastScrollRatio?: number;
  status?: 'saved' | 'incomplete';
  sourceId?: string;
};
export type ChapterProgress = { chapterId: string; scrollRatio: number };
export type ReaderImage = { src: string; alt: string };
export const DEFAULT_READING_SETTINGS: ReadingSettings = {
  theme: 'day',
  fontSize: 18,
  lineHeight: 1.9,
  keepAwake: false,
  readerMode: 'paginated',
};
