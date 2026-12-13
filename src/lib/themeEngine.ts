import type { CSSProperties } from 'react';
import type {
  BgTexture,
  ButtonStyle,
  CustomThemePreset,
  IconStyle,
  IconTintMode,
  ReaderTheme,
  ReadingSettings,
} from '../types';

/**
 * 枕书（Zhenshu）1.2.0 语义色彩与外观引擎（Web 纯函数实现）
 * 默认采用纯白画布 + 炭黑主按键的现代画廊极简色系，彻底去绿，同时完整保留 1.1.0 自由定制能力。
 */

export const MAX_CUSTOM_THEMES = 6;
export const DEFAULT_CUSTOM_BG = '#F7F2E7';

export type ThemePresetSpec = {
  key: Exclude<ReaderTheme, 'custom'>;
  wireKey: string;
  name: string;
  isDark: boolean;
  bg: string;
  text: string;
  accent: string;
};

export const THEME_PRESETS: readonly ThemePresetSpec[] = [
  { key: 'day', wireKey: 'light', name: '素白', isDark: false, bg: '#FFFFFF', text: '#0F0F10', accent: '#111111' },
  { key: 'sepia', wireKey: 'eyecare', name: '羊皮纸', isDark: false, bg: '#F7F2E7', text: '#1F1D18', accent: '#1F1D18' },
  { key: 'bamboo', wireKey: 'bamboo', name: '竹韵青', isDark: false, bg: '#EBF3EC', text: '#1C2B22', accent: '#2E6F5E' },
  { key: 'blossom', wireKey: 'blossom', name: '暮霞笺', isDark: false, bg: '#FBF0EC', text: '#352522', accent: '#A4524C' },
  { key: 'slate', wireKey: 'slate', name: '晴岚灰', isDark: false, bg: '#EFEFF1', text: '#23262B', accent: '#466380' },
  { key: 'night', wireKey: 'dark', name: '墨砚', isDark: true, bg: '#121214', text: '#F5F5F7', accent: '#F5F5F7' },
  { key: 'pine_night', wireKey: 'pine_night', name: '暗夜松', isDark: true, bg: '#131D1A', text: '#D7E4DD', accent: '#74B89D' },
  { key: 'oled', wireKey: 'oled', name: '极夜黑', isDark: true, bg: '#000000', text: '#EAEAEF', accent: '#FFFFFF' },
] as const;

export const ALL_THEME_KEYS: readonly ReaderTheme[] = [
  'day',
  'sepia',
  'bamboo',
  'blossom',
  'slate',
  'night',
  'pine_night',
  'oled',
  'custom',
] as const;

export type NamedSwatch = { name: string; hex: string };

export const ACCENT_PRESETS: readonly NamedSwatch[] = [
  { name: '炭墨黑', hex: '#111111' },
  { name: '石墨灰', hex: '#4A4A4F' },
  { name: '靛青蓝', hex: '#3B5F8A' },
  { name: '陶土橙', hex: '#B3643E' },
  { name: '茶梅红', hex: '#A44A54' },
  { name: '藤萝紫', hex: '#6C5893' },
  { name: '琥珀棕', hex: '#8E6B32' },
  { name: '碧玉青', hex: '#2E7873' },
] as const;

export const QUICK_BG_SWATCHES: readonly NamedSwatch[] = [
  { name: '素宣', hex: '#FFFFFF' },
  { name: '暖纸', hex: '#F7F2E7' },
  { name: '羊皮', hex: '#F5EEDC' },
  { name: '冷灰', hex: '#F5F5F7' },
  { name: '晴岚', hex: '#EEF2F5' },
  { name: '暮霞', hex: '#FBF0EC' },
  { name: '杏仁', hex: '#F3E7D3' },
  { name: '浅藕', hex: '#F2EEF5' },
  { name: '墨砚', hex: '#121214' },
  { name: '暗夜松', hex: '#131D1A' },
  { name: '靛夜', hex: '#141A24' },
  { name: '极夜黑', hex: '#000000' },
] as const;

export const BG_TEXTURES: readonly { key: BgTexture; label: string; desc: string }[] = [
  { key: 'none', label: '纯净无纹', desc: '纯色无干扰' },
  { key: 'paper', label: '素纸细纹', desc: '微弱横向纸纤' },
  { key: 'parchment', label: '羊皮纸感', desc: '柔晕暗角肌理' },
  { key: 'gradient', label: '柔和微渐变', desc: '上柔下静光感' },
] as const;

export const ICON_STYLES: readonly { key: IconStyle; label: string; desc: string }[] = [
  { key: 'outlined', label: '清雅线框', desc: '细线条书卷感' },
  { key: 'rounded', label: '温润实心', desc: '饱满圆润醒目' },
  { key: 'twotone', label: '双色柔光', desc: '强调色柔光衬底' },
] as const;

export const BUTTON_STYLES: readonly { key: ButtonStyle; label: string; desc: string }[] = [
  { key: 'soft', label: '现代圆角', desc: '温和平衡' },
  { key: 'pill', label: '圆润胶囊', desc: '轻快流线' },
  { key: 'minimal', label: '书卷方正', desc: '细描边墨水屏感' },
] as const;

export const ICON_TINT_MODES: readonly { key: IconTintMode; label: string }[] = [
  { key: 'neutral', label: '中性素雅' },
  { key: 'accent', label: '主题染色' },
] as const;

export type Rgb = { r: number; g: number; b: number };
export type Hsv = { h: number; s: number; v: number };

export type ContrastAssessment = {
  ratio: number;
  level: 'AAA' | 'AA' | 'LARGE' | 'LOW';
  label: string;
  isWarning: boolean;
};

export type ResolvedAppearance = {
  accentColor: string;
  customBgColor: string;
  customTextColor: string;
  bgTexture: BgTexture;
  bgApplyGlobal: boolean;
  iconStyle: IconStyle;
  buttonStyle: ButtonStyle;
  iconTintMode: IconTintMode;
  customThemes: CustomThemePreset[];
};

export type ResolvedPalette = {
  isDark: boolean;
  background: string;
  text: string;
  secondary: string;
  surface: string;
  canvas: string;
  line: string;
  accent: string;
  accentSoft: string;
  accentDeep: string;
  onAccent: string;
  navBg: string;
  danger: string;
  dangerSoft: string;
  effectiveTexture: BgTexture;
  textContrast: number;
};

export function normalizeHex(raw: string | null | undefined): string | null {
  if (!raw) return null;
  let cleaned = raw.trim();
  if (!cleaned) return null;
  if (cleaned.startsWith('#')) cleaned = cleaned.slice(1);
  if (!/^[0-9a-fA-F]{6}$/.test(cleaned)) return null;
  return `#${cleaned.toUpperCase()}`;
}

export function hexToRgb(hex: string): Rgb {
  const norm = normalizeHex(hex) ?? '#FFFFFF';
  const num = parseInt(norm.slice(1), 16);
  return {
    r: (num >> 16) & 0xff,
    g: (num >> 8) & 0xff,
    b: num & 0xff,
  };
}

export function rgbToHex(r: number, g: number, b: number): string {
  const clamp = (v: number) => Math.max(0, Math.min(255, Math.round(v)));
  const hex = (v: number) => clamp(v).toString(16).padStart(2, '0').toUpperCase();
  return `#${hex(r)}${hex(g)}${hex(b)}`;
}

export function rgbToHsv(r: number, g: number, b: number): Hsv {
  const rn = Math.max(0, Math.min(255, r)) / 255;
  const gn = Math.max(0, Math.min(255, g)) / 255;
  const bn = Math.max(0, Math.min(255, b)) / 255;
  const max = Math.max(rn, gn, bn);
  const min = Math.min(rn, gn, bn);
  const d = max - min;
  let h = 0;
  if (d !== 0) {
    if (max === rn) {
      h = 60 * (((gn - bn) / d) % 6);
    } else if (max === gn) {
      h = 60 * ((bn - rn) / d + 2);
    } else {
      h = 60 * ((rn - gn) / d + 4);
    }
  }
  if (h < 0) h += 360;
  const s = max === 0 ? 0 : d / max;
  const v = max;
  return { h, s, v };
}

export function hsvToRgb(h: number, s: number, v: number): Rgb {
  const hn = ((h % 360) + 360) % 360;
  const sn = Math.max(0, Math.min(1, s));
  const vn = Math.max(0, Math.min(1, v));
  const c = vn * sn;
  const x = c * (1 - Math.abs(((hn / 60) % 2) - 1));
  const m = vn - c;
  let r1 = 0;
  let g1 = 0;
  let b1 = 0;
  if (hn < 60) {
    r1 = c; g1 = x; b1 = 0;
  } else if (hn < 120) {
    r1 = x; g1 = c; b1 = 0;
  } else if (hn < 180) {
    r1 = 0; g1 = c; b1 = x;
  } else if (hn < 240) {
    r1 = 0; g1 = x; b1 = c;
  } else if (hn < 300) {
    r1 = x; g1 = 0; b1 = c;
  } else {
    r1 = c; g1 = 0; b1 = x;
  }
  return {
    r: Math.round((r1 + m) * 255),
    g: Math.round((g1 + m) * 255),
    b: Math.round((b1 + m) * 255),
  };
}

export function hexToHsv(hex: string): Hsv {
  const { r, g, b } = hexToRgb(hex);
  return rgbToHsv(r, g, b);
}

export function hsvToHex(h: number, s: number, v: number): string {
  const { r, g, b } = hsvToRgb(h, s, v);
  return rgbToHex(r, g, b);
}

export function mixHex(hexA: string, hexB: string, ratioB: number): string {
  const t = Math.max(0, Math.min(1, ratioB));
  const a = hexToRgb(hexA);
  const b = hexToRgb(hexB);
  return rgbToHex(
    a.r + (b.r - a.r) * t,
    a.g + (b.g - a.g) * t,
    a.b + (b.b - a.b) * t,
  );
}

export function hexToRgba(hex: string, alpha: number): string {
  const { r, g, b } = hexToRgb(hex);
  const a = Math.max(0, Math.min(1, alpha));
  return `rgba(${r}, ${g}, ${b}, ${Number(a.toFixed(3))})`;
}

function linearizeChannel(channel255: number): number {
  const c = Math.max(0, Math.min(255, channel255)) / 255;
  return c <= 0.04045 ? c / 12.92 : Math.pow((c + 0.055) / 1.055, 2.4);
}

export function relativeLuminance(hex: string): number {
  const { r, g, b } = hexToRgb(hex);
  return 0.2126 * linearizeChannel(r) + 0.7152 * linearizeChannel(g) + 0.0722 * linearizeChannel(b);
}

export function contrastRatio(hexA: string, hexB: string): number {
  const la = relativeLuminance(hexA);
  const lb = relativeLuminance(hexB);
  const hi = Math.max(la, lb);
  const lo = Math.min(la, lb);
  return (hi + 0.05) / (lo + 0.05);
}

export function isDarkBackground(bgHex: string): boolean {
  return relativeLuminance(bgHex) < 0.22;
}

export function assessContrast(fgHex: string, bgHex: string): ContrastAssessment {
  const ratio = contrastRatio(fgHex, bgHex);
  const rounded = Math.round(ratio * 10) / 10;
  if (ratio >= 7.0) {
    return { ratio: rounded, level: 'AAA', label: `${rounded.toFixed(1)}:1 · AAA 极佳`, isWarning: false };
  }
  if (ratio >= 4.5) {
    return { ratio: rounded, level: 'AA', label: `${rounded.toFixed(1)}:1 · AA 良好`, isWarning: false };
  }
  if (ratio >= 3.0) {
    return { ratio: rounded, level: 'LARGE', label: `${rounded.toFixed(1)}:1 · 对比度偏低，阅读易疲劳`, isWarning: true };
  }
  return { ratio: rounded, level: 'LOW', label: `${rounded.toFixed(1)}:1 · 对比度过低，阅读易疲劳`, isWarning: true };
}

export function deriveAutoTextColor(bgHex: string): string {
  const bg = normalizeHex(bgHex) ?? DEFAULT_CUSTOM_BG;
  const dark = isDarkBackground(bg);
  const { h, s } = hexToHsv(bg);

  if (!dark) {
    const textS = Math.min(s * 0.35, 0.22);
    for (let v = 0.16; v >= 0; v -= 0.02) {
      const candidate = hsvToHex(h, textS, Math.max(0, v));
      if (contrastRatio(bg, candidate) >= 7.0) return candidate;
    }
    return '#000000';
  } else {
    const baseS = Math.min(s * 0.25, 0.14);
    for (let v = 0.87; v <= 0.99; v += 0.02) {
      const adjS = v > 0.93 ? baseS * 0.5 : baseS;
      const candidate = hsvToHex(h, adjS, Math.min(1, v));
      if (contrastRatio(bg, candidate) >= 7.0) return candidate;
    }
    return '#FFFFFF';
  }
}

export function optimizeTextColorForBg(bgHex: string, currentTextHex?: string | null): string {
  const bg = normalizeHex(bgHex) ?? DEFAULT_CUSTOM_BG;
  const cur = normalizeHex(currentTextHex);
  if (!cur) return deriveAutoTextColor(bg);
  if (contrastRatio(cur, bg) >= 7.0) return cur;

  const dark = isDarkBackground(bg);
  const { h, s } = hexToHsv(cur);
  if (!dark) {
    const capS = Math.min(s, 0.45);
    for (let v = 0.26; v >= 0; v -= 0.02) {
      const candidate = hsvToHex(h, capS, Math.max(0, v));
      if (contrastRatio(bg, candidate) >= 7.0) return candidate;
    }
    return '#111111';
  } else {
    const capS = Math.min(s, 0.30);
    for (let v = 0.78; v <= 1.0; v += 0.02) {
      const adjS = v > 0.92 ? capS * 0.5 : capS;
      const candidate = hsvToHex(h, adjS, Math.min(1, v));
      if (contrastRatio(bg, candidate) >= 7.0) return candidate;
    }
    return '#F5F7F6';
  }
}

export function deriveReadableAccent(accentHex: string, bgHex: string, isDark: boolean): string {
  const norm = normalizeHex(accentHex) ?? (isDark ? '#F5F5F7' : '#111111');
  if (contrastRatio(norm, bgHex) >= 3.0) return norm;

  const { h, s, v } = hexToHsv(norm);
  if (isDark) {
    const targetS = Math.min(s, 0.52);
    for (let nextV = Math.max(v, 0.54); nextV <= 0.94; nextV += 0.05) {
      const candidate = hsvToHex(h, targetS, nextV);
      if (contrastRatio(candidate, bgHex) >= 4.8) return candidate;
    }
    return hsvToHex(h, Math.min(s, 0.38), 0.90);
  } else {
    for (let nextV = Math.min(v, 0.65); nextV >= 0.16; nextV -= 0.04) {
      const candidate = hsvToHex(h, s, nextV);
      if (contrastRatio(candidate, bgHex) >= 3.2) return candidate;
    }
    return hsvToHex(h, Math.min(s, 0.65), 0.22);
  }
}

export function deriveOnAccent(accentHex: string): string {
  const whiteContrast = contrastRatio(accentHex, '#FFFFFF');
  const inkContrast = contrastRatio(accentHex, '#111111');
  if (whiteContrast >= inkContrast) {
    return whiteContrast >= 4.5 ? '#FFFFFF' : '#000000';
  }
  return inkContrast >= 4.5 ? '#111111' : '#000000';
}

export function normalizeBgTexture(raw: string | null | undefined): BgTexture {
  if (raw === 'paper' || raw === 'parchment' || raw === 'gradient') return raw;
  return 'none';
}

export function normalizeIconStyle(raw: string | null | undefined): IconStyle {
  if (raw === 'rounded' || raw === 'twotone') return raw;
  return 'outlined';
}

export function normalizeButtonStyle(raw: string | null | undefined): ButtonStyle {
  if (raw === 'pill' || raw === 'minimal') return raw;
  return 'soft';
}

export function normalizeIconTintMode(raw: string | null | undefined): IconTintMode {
  if (raw === 'accent') return 'accent';
  return 'neutral';
}

export function normalizeThemeKey(raw: string | null | undefined): ReaderTheme {
  if (!raw) return 'day';
  const lower = raw.toLowerCase();
  if (lower === 'light' || lower === 'day') return 'day';
  if (lower === 'eyecare' || lower === 'sepia' || lower === 'eye') return 'sepia';
  if (lower === 'dark' || lower === 'night') return 'night';
  if (lower === 'bamboo') return 'bamboo';
  if (lower === 'blossom') return 'blossom';
  if (lower === 'slate') return 'slate';
  if (lower === 'pine_night') return 'pine_night';
  if (lower === 'oled') return 'oled';
  if (lower === 'custom') return 'custom';
  return 'day';
}

export function themeKeyToWire(theme: ReaderTheme): string {
  if (theme === 'day') return 'light';
  if (theme === 'sepia') return 'eyecare';
  if (theme === 'night') return 'dark';
  return theme;
}

export function getThemePreset(theme: ReaderTheme): ThemePresetSpec | null {
  return THEME_PRESETS.find(p => p.key === theme) ?? null;
}

export function getThemeDisplayName(theme: ReaderTheme): string {
  if (theme === 'custom') return '自定义';
  return getThemePreset(theme)?.name ?? '素白';
}

export function sanitizeCustomThemes(input: unknown): CustomThemePreset[] {
  if (!Array.isArray(input)) return [];
  const out: CustomThemePreset[] = [];
  const seen = new Set<string>();
  for (const item of input) {
    if (out.length >= MAX_CUSTOM_THEMES) break;
    if (!item || typeof item !== 'object') continue;
    const rec = item as Record<string, unknown>;
    const bgHex = normalizeHex(typeof rec.bgHex === 'string' ? rec.bgHex : '');
    if (!bgHex) continue;
    const rawId = typeof rec.id === 'string' && rec.id.trim() ? rec.id.trim().slice(0, 32) : `ct_${out.length + 1}`;
    if (seen.has(rawId)) continue;
    seen.add(rawId);
    const rawName = typeof rec.name === 'string' ? rec.name.trim().slice(0, 20) : '';
    const textHex = normalizeHex(typeof rec.textHex === 'string' ? rec.textHex : '') ?? '';
    const accentHex = normalizeHex(typeof rec.accentHex === 'string' ? rec.accentHex : '') ?? '';
    const texture = normalizeBgTexture(typeof rec.texture === 'string' ? rec.texture : 'none');
    out.push({
      id: rawId,
      name: rawName || `自定义方案 ${out.length + 1}`,
      bgHex,
      textHex,
      accentHex,
      texture,
    });
  }
  return out;
}

export function parseCustomThemesJson(raw: string | null | undefined): CustomThemePreset[] {
  if (!raw || !raw.trim()) return [];
  try {
    return sanitizeCustomThemes(JSON.parse(raw));
  } catch {
    return [];
  }
}

export function serializeCustomThemes(list: CustomThemePreset[]): string {
  return JSON.stringify(sanitizeCustomThemes(list));
}

export function upsertCustomTheme(
  list: CustomThemePreset[],
  incoming: { id?: string; name?: string; bgHex: string; textHex?: string; accentHex?: string; texture?: BgTexture },
): CustomThemePreset[] {
  const cleanList = sanitizeCustomThemes(list);
  const bgHex = normalizeHex(incoming.bgHex) ?? DEFAULT_CUSTOM_BG;
  const textHex = normalizeHex(incoming.textHex) ?? '';
  const accentHex = normalizeHex(incoming.accentHex) ?? '';
  const texture = normalizeBgTexture(incoming.texture);

  if (incoming.id) {
    const idx = cleanList.findIndex(item => item.id === incoming.id);
    if (idx >= 0) {
      const updated = [...cleanList];
      updated[idx] = {
        id: cleanList[idx].id,
        name: incoming.name?.trim().slice(0, 20) || cleanList[idx].name,
        bgHex,
        textHex,
        accentHex,
        texture,
      };
      return updated;
    }
  }

  if (cleanList.length >= MAX_CUSTOM_THEMES) {
    return cleanList;
  }

  const existingIds = new Set(cleanList.map(i => i.id));
  let seq = cleanList.length + 1;
  while (existingIds.has(`ct_${seq}`)) seq++;
  const id = incoming.id?.trim() || `ct_${seq}`;
  const name = incoming.name?.trim().slice(0, 20) || `自定义方案 ${seq}`;
  return [...cleanList, { id, name, bgHex, textHex, accentHex, texture }];
}

export function deleteCustomTheme(list: CustomThemePreset[], id: string): CustomThemePreset[] {
  return sanitizeCustomThemes(list).filter(item => item.id !== id);
}

/** 比较完整四字段（背景色、字色、强调色、纸纹）判断某个已保存自定义方案是否处于激活状态。 */
export function isCustomThemeActive(
  settings: Pick<
    ReadingSettings,
    'theme' | 'customBgColor' | 'customTextColor' | 'accentColor' | 'bgTexture'
  >,
  slot: CustomThemePreset,
): boolean {
  if (normalizeThemeKey(settings.theme) !== 'custom') return false;
  const app = resolveAppearanceSettings(settings);
  const currentBg = app.customBgColor || DEFAULT_CUSTOM_BG;
  const slotBg = normalizeHex(slot.bgHex) ?? '';
  const slotText = normalizeHex(slot.textHex) ?? '';
  const slotAccent = normalizeHex(slot.accentHex) ?? '';
  const slotTexture = normalizeBgTexture(slot.texture);
  return (
    currentBg === slotBg &&
    app.customTextColor === slotText &&
    app.accentColor === slotAccent &&
    app.bgTexture === slotTexture
  );
}

export function resolveAppearanceSettings(settings: Partial<ReadingSettings>): ResolvedAppearance {
  return {
    accentColor: normalizeHex(settings.accentColor) ?? '',
    customBgColor: normalizeHex(settings.customBgColor) ?? '',
    customTextColor: normalizeHex(settings.customTextColor) ?? '',
    bgTexture: normalizeBgTexture(settings.bgTexture),
    bgApplyGlobal: settings.bgApplyGlobal !== false,
    iconStyle: normalizeIconStyle(settings.iconStyle),
    buttonStyle: normalizeButtonStyle(settings.buttonStyle),
    iconTintMode: normalizeIconTintMode(settings.iconTintMode),
    customThemes: sanitizeCustomThemes(settings.customThemes),
  };
}

export function resolvePalette(
  settings: Pick<
    ReadingSettings,
    | 'theme'
    | 'accentColor'
    | 'customBgColor'
    | 'customTextColor'
    | 'bgTexture'
    | 'bgApplyGlobal'
  >,
  forReader: boolean,
): ResolvedPalette {
  const app = resolveAppearanceSettings(settings);
  const theme = normalizeThemeKey(settings.theme);

  let bgHex: string;
  let textHex: string;
  let defaultAccent: string;

  if (theme === 'custom') {
    const customBg = app.customBgColor || DEFAULT_CUSTOM_BG;
    const customDark = isDarkBackground(customBg);
    if (!forReader && !app.bgApplyGlobal) {
      // 仅阅读器应用自定义背景时，书库与设置回退到中性素白/墨砚底色，但保留全局强调色
      bgHex = customDark ? '#121214' : '#FFFFFF';
      textHex = customDark ? '#F5F5F7' : '#0F0F10';
      defaultAccent = customDark ? '#F5F5F7' : '#111111';
    } else {
      bgHex = customBg;
      textHex = app.customTextColor || deriveAutoTextColor(customBg);
      defaultAccent = customDark ? '#F5F5F7' : '#111111';
    }
  } else {
    const preset = getThemePreset(theme) ?? THEME_PRESETS[0];
    if (!forReader && !app.bgApplyGlobal) {
      bgHex = preset.isDark ? '#121214' : '#FFFFFF';
      textHex = preset.isDark ? '#F5F5F7' : '#0F0F10';
      defaultAccent = preset.accent;
    } else {
      bgHex = preset.bg;
      textHex = preset.text;
      defaultAccent = preset.accent;
    }
  }

  const dark = isDarkBackground(bgHex);
  const rawAccent = app.accentColor || defaultAccent;
  const accent = deriveReadableAccent(rawAccent, bgHex, dark);
  const onAccent = bgHex === '#F7F2E7' && accent === '#1F1D18'
    ? '#F7F2E7'
    : bgHex === '#000000' && accent === '#FFFFFF'
      ? '#000000'
      : deriveOnAccent(accent);

  // Secondary text: curated neutral tokens for core themes, contrast-enforced mix for custom
  let secondary: string;
  if (bgHex === '#FFFFFF') {
    secondary = '#6E6E73';
  } else if (bgHex === '#121214') {
    secondary = '#98989F';
  } else if (bgHex === '#F7F2E7') {
    secondary = '#6C6558';
  } else if (bgHex === '#000000') {
    secondary = '#8E8E96';
  } else {
    secondary = mixHex(textHex, bgHex, 0.36);
    for (const step of [0.36, 0.28, 0.20, 0.12, 0.0]) {
      const cand = mixHex(textHex, bgHex, step);
      if (contrastRatio(cand, bgHex) >= 4.5) {
        secondary = cand;
        break;
      }
    }
  }

  // Surface elevation relative to bg
  let surface: string;
  if (bgHex === '#000000') {
    surface = '#111113';
  } else if (bgHex === '#FFFFFF') {
    surface = '#F6F6F8';
  } else if (bgHex === '#121214') {
    surface = '#1A1A1D';
  } else if (bgHex === '#F7F2E7') {
    surface = '#EFE8D9';
  } else if (dark) {
    surface = mixHex(bgHex, '#FFFFFF', 0.055);
  } else {
    surface = mixHex(bgHex, '#000000', 0.035);
  }

  // Outer canvas backdrop
  let canvas: string;
  if (bgHex === '#000000') {
    canvas = '#000000';
  } else if (bgHex === '#FFFFFF') {
    canvas = '#F5F5F7';
  } else if (bgHex === '#121214') {
    canvas = '#0A0A0B';
  } else if (bgHex === '#F7F2E7') {
    canvas = '#EDE6D6';
  } else if (dark) {
    canvas = mixHex(bgHex, '#000000', 0.22);
  } else {
    canvas = mixHex(bgHex, '#000000', 0.055);
  }

  let line: string;
  if (bgHex === '#FFFFFF') {
    line = '#E8E8EC';
  } else if (bgHex === '#121214') {
    line = '#242428';
  } else if (bgHex === '#F7F2E7') {
    line = '#E0D7C5';
  } else if (bgHex === '#000000') {
    line = '#1E1E22';
  } else {
    line = mixHex(bgHex, textHex, dark ? 0.14 : 0.11);
  }

  const accentSoft = hexToRgba(accent, dark ? 0.095 : 0.06);
  const accentDeep = accent === '#111111'
    ? '#262629'
    : accent === '#FFFFFF' || accent === '#F5F5F7'
      ? '#E0E0E5'
      : dark
        ? mixHex(accent, '#FFFFFF', 0.14)
        : mixHex(accent, '#000000', 0.16);

  let navBg: string;
  if (bgHex === '#FFFFFF') {
    navBg = 'rgba(255, 255, 255, 0.84)';
  } else if (bgHex === '#121214') {
    navBg = 'rgba(22, 22, 25, 0.84)';
  } else if (bgHex === '#F7F2E7') {
    navBg = 'rgba(247, 242, 231, 0.86)';
  } else if (bgHex === '#000000') {
    navBg = 'rgba(14, 14, 16, 0.88)';
  } else {
    navBg = hexToRgba(bgHex, 0.86);
  }

  const danger = dark ? '#E08B7E' : '#B9382C';
  const dangerSoft = dark ? 'rgba(224, 139, 126, 0.14)' : 'rgba(185, 56, 44, 0.08)';
  const effectiveTexture: BgTexture = !forReader && !app.bgApplyGlobal ? 'none' : app.bgTexture;

  return {
    isDark: dark,
    background: bgHex,
    text: textHex,
    secondary,
    surface,
    canvas,
    line,
    accent,
    accentSoft,
    accentDeep,
    onAccent,
    navBg,
    danger,
    dangerSoft,
    effectiveTexture,
    textContrast: Math.round(contrastRatio(textHex, bgHex) * 10) / 10,
  };
}

export function buildAppearanceStyleVars(
  settings: ReadingSettings,
  scope: 'shell' | 'reader',
): CSSProperties {
  const palette = resolvePalette(settings, scope === 'reader');
  const app = resolveAppearanceSettings(settings);
  const focusRing = hexToRgba(palette.accent, palette.isDark ? 0.55 : 0.45);
  const iconColor = app.iconTintMode === 'accent' ? palette.accent : palette.secondary;

  const lineStrong = mixHex(palette.line, palette.text, palette.isDark ? 0.18 : 0.16);
  const surfaceHover = mixHex(palette.surface, palette.text, palette.isDark ? 0.08 : 0.045);

  return {
    '--accent': palette.accent,
    '--accent-deep': palette.accentDeep,
    '--accent-soft': palette.accentSoft,
    '--on-accent': palette.onAccent,
    '--ink': palette.text,
    '--muted': palette.secondary,
    '--line': palette.line,
    '--line-strong': lineStrong,
    '--surface': palette.background,
    '--surface-card': palette.surface,
    '--surface-hover': surfaceHover,
    '--canvas': palette.canvas,
    '--nav-bg': palette.navBg,
    '--danger': palette.danger,
    '--danger-soft': palette.dangerSoft,
    '--focus-ring': focusRing,
    '--icon-color': iconColor,
    '--reader-bg': palette.background,
    '--reader-text': palette.text,
    '--reader-muted': palette.secondary,
    '--reader-line': palette.line,
    '--reader-line-strong': lineStrong,
    '--reader-accent': palette.accent,
    '--reader-accent-soft': palette.accentSoft,
    '--reader-on-accent': palette.onAccent,
    '--reader-panel': palette.surface,
    '--reader-nav-bg': palette.navBg,
  } as CSSProperties;
}

export function toggleQuickDayNight(
  settings: ReadingSettings,
  lastLightTheme: ReaderTheme = 'day',
  lastDarkTheme: ReaderTheme = 'night',
): ReaderTheme {
  const palette = resolvePalette(settings, true);
  const customBg = normalizeHex(settings.customBgColor) ?? DEFAULT_CUSTOM_BG;
  const isValidLight = (theme: ReaderTheme): boolean => {
    if (theme === 'custom') {
      return settings.theme !== 'custom' && !isDarkBackground(customBg);
    }
    const preset = getThemePreset(theme);
    return preset ? !preset.isDark : false;
  };
  const isValidDark = (theme: ReaderTheme): boolean => {
    if (theme === 'custom') {
      return settings.theme !== 'custom' && isDarkBackground(customBg);
    }
    const preset = getThemePreset(theme);
    return preset ? preset.isDark : false;
  };
  if (palette.isDark) {
    return isValidLight(lastLightTheme) ? lastLightTheme : 'day';
  }
  return isValidDark(lastDarkTheme) ? lastDarkTheme : 'night';
}
