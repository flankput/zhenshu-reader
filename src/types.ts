export type ReaderTheme =
  | 'day'
  | 'sepia'
  | 'bamboo'
  | 'blossom'
  | 'slate'
  | 'night'
  | 'pine_night'
  | 'oled'
  | 'custom';

export type BgTexture = 'none' | 'paper' | 'parchment' | 'gradient';
export type IconStyle = 'outlined' | 'rounded' | 'twotone';
export type ButtonStyle = 'soft' | 'pill' | 'minimal';
export type IconTintMode = 'neutral' | 'accent';

export type CustomThemePreset = {
  id: string;
  name: string;
  bgHex: string;
  textHex: string;
  accentHex: string;
  texture: BgTexture;
};

export type ReaderMode = 'paginated' | 'scroll';
export type BookFormat = 'txt' | 'md' | 'pdf' | 'docx';
export type Chapter = { id: string; title: string; content: string };

export type ReadingSettings = {
  theme: ReaderTheme;
  fontSize: number;
  /** CSS line-height multiplier; 1.55 compact / 1.9 standard / 2.2 relaxed. */
  lineHeight: number;
  keepAwake: boolean;
  readerMode: ReaderMode;
  firstLineIndent: boolean;
  paragraphSpacing: number;
  horizontalMargin: number;
  fontFamily: 'sans' | 'serif';
  /** 1.1.0 自由外观配置（均保持可选以 100% 兼容 1.0.1 旧配置与测试） */
  accentColor?: string;
  customBgColor?: string;
  customTextColor?: string;
  bgTexture?: BgTexture;
  bgApplyGlobal?: boolean;
  iconStyle?: IconStyle;
  buttonStyle?: ButtonStyle;
  iconTintMode?: IconTintMode;
  customThemes?: CustomThemePreset[];
};

export type BookSegmentChapter = { title: string; content: string };
export type BookSegmentMeta = {
  id: string;
  sourceName: string;
  format: BookFormat;
  sha256: string;
  remoteBookId?: string;
  importedAt: number;
  chapterCount: number;
  firstChapterTitle: string;
  lastChapterTitle: string;
};
export type BookSegmentSnapshot = {
  segmentId: string;
  sourceName: string;
  format: BookFormat;
  sha256: string;
  remoteBookId?: string;
  importedAt: number;
  segmentLabel: string;
  chapters: BookSegmentChapter[];
};
export type MergeStats = {
  added: number;
  updated: number;
  skipped: number;
  skippedBlank: number;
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
  contentSha256?: string;
  remoteBookId?: string;
  progressUpdatedAt?: number;
  seriesKey?: string;
  segments?: BookSegmentMeta[];
};
export type ChapterProgress = { chapterId: string; scrollRatio: number };
export type ReaderImage = { src: string; alt: string };

export const DEFAULT_READING_SETTINGS: ReadingSettings = {
  theme: 'day',
  fontSize: 18,
  lineHeight: 1.9,
  keepAwake: false,
  readerMode: 'paginated',
  firstLineIndent: true,
  paragraphSpacing: 12,
  horizontalMargin: 22,
  fontFamily: 'sans',
};
