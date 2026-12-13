import { describe, expect, it } from 'vitest';
import {
  ACCENT_PRESETS,
  MAX_CUSTOM_THEMES,
  THEME_PRESETS,
  assessContrast,
  buildAppearanceStyleVars,
  contrastRatio,
  deleteCustomTheme,
  deriveAutoTextColor,
  deriveOnAccent,
  deriveReadableAccent,
  hexToHsv,
  hsvToHex,
  isCustomThemeActive,
  isDarkBackground,
  normalizeHex,
  normalizeThemeKey,
  optimizeTextColorForBg,
  parseCustomThemesJson,
  relativeLuminance,
  resolvePalette,
  serializeCustomThemes,
  themeKeyToWire,
  toggleQuickDayNight,
  upsertCustomTheme,
} from './themeEngine';
import { DEFAULT_READING_SETTINGS } from '../types';

describe('themeEngine', () => {
  it('defines all 8 presets with AAA/AA readable contrast and symmetric wire keys', () => {
    expect(THEME_PRESETS).toHaveLength(8);
    for (const preset of THEME_PRESETS) {
      const palette = resolvePalette({ ...DEFAULT_READING_SETTINGS, theme: preset.key }, true);
      expect(palette.background).toBe(preset.bg);
      expect(palette.text).toBe(preset.text);
      expect(palette.isDark).toBe(preset.isDark);
      expect(contrastRatio(palette.text, palette.background)).toBeGreaterThanOrEqual(7.0);
      expect(contrastRatio(palette.secondary, palette.background)).toBeGreaterThanOrEqual(4.5);
      expect(contrastRatio(palette.onAccent, palette.accent)).toBeGreaterThanOrEqual(4.5);
      expect(normalizeThemeKey(themeKeyToWire(preset.key))).toBe(preset.key);
    }
    expect(themeKeyToWire('day')).toBe('light');
    expect(themeKeyToWire('sepia')).toBe('eyecare');
    expect(themeKeyToWire('night')).toBe('dark');
    expect(themeKeyToWire('custom')).toBe('custom');
  });

  it('computes WCAG 2.1 luminance, contrast ratios and warning thresholds accurately', () => {
    expect(relativeLuminance('#000000')).toBeCloseTo(0, 5);
    expect(relativeLuminance('#FFFFFF')).toBeCloseTo(1, 5);
    expect(contrastRatio('#FFFFFF', '#000000')).toBeCloseTo(21, 1);
    expect(isDarkBackground('#171A19')).toBe(true);
    expect(isDarkBackground('#FFFFFF')).toBe(false);

    const aaa = assessContrast('#18221D', '#FFFFFF');
    expect(aaa.level).toBe('AAA');
    expect(aaa.isWarning).toBe(false);

    const low = assessContrast('#888888', '#777777');
    expect(low.level).toBe('LOW');
    expect(low.isWarning).toBe(true);
    expect(low.label).toContain('阅读易疲劳');
  });

  it('derives AAA (>= 7:1) auto text color for arbitrary light and dark custom backgrounds', () => {
    const testBgs = ['#FFFFFF', '#FAF6EC', '#D6E8F5', '#FDE8EA', '#142236', '#2B1B17', '#000000', '#333A42'];
    for (const bg of testBgs) {
      const autoText = deriveAutoTextColor(bg);
      expect(contrastRatio(autoText, bg)).toBeGreaterThanOrEqual(7.0);
    }
    const optimized = optimizeTextColorForBg('#142236', '#223344');
    expect(contrastRatio(optimized, '#142236')).toBeGreaterThanOrEqual(7.0);
  });

  it('lifts dark-mode unreadable accent colors automatically and computes readable onAccent', () => {
    const darkAccent = deriveReadableAccent('#1D3B32', '#000000', true);
    expect(contrastRatio(darkAccent, '#000000')).toBeGreaterThanOrEqual(3.0);
    expect(contrastRatio(deriveOnAccent(darkAccent), darkAccent)).toBeGreaterThanOrEqual(4.5);

    const lightAccent = deriveReadableAccent('#D8E5DD', '#FFFFFF', false);
    expect(contrastRatio(lightAccent, '#FFFFFF')).toBeGreaterThanOrEqual(3.0);
  });

  it('roundtrips HSV <-> HEX accurately and normalizes valid/invalid hex strings', () => {
    const samples = ['#356859', '#F5EEDC', '#142236', '#B3643E', '#FFFFFF', '#000000'];
    for (const hex of samples) {
      const hsv = hexToHsv(hex);
      const back = hsvToHex(hsv.h, hsv.s, hsv.v);
      const a = parseInt(hex.slice(1, 3), 16);
      const b = parseInt(back.slice(1, 3), 16);
      expect(Math.abs(a - b)).toBeLessThanOrEqual(2);
    }
    expect(normalizeHex('356859')).toBe('#356859');
    expect(normalizeHex('#abcdef')).toBe('#ABCDEF');
    expect(normalizeHex('#abc')).toBeNull();
    expect(normalizeHex('invalid')).toBeNull();
    expect(normalizeHex('')).toBeNull();
  });

  it('respects bgApplyGlobal = false by isolating custom bg & texture to reader while keeping accent global', () => {
    const settings = {
      ...DEFAULT_READING_SETTINGS,
      theme: 'custom' as const,
      customBgColor: '#142236',
      accentColor: '#B3643E',
      bgTexture: 'parchment' as const,
      bgApplyGlobal: false,
    };
    const readerPal = resolvePalette(settings, true);
    const shellPal = resolvePalette(settings, false);

    expect(readerPal.background).toBe('#142236');
    expect(readerPal.effectiveTexture).toBe('parchment');
    expect(shellPal.background).toBe('#121214'); // 1.2.0 dark custom bg falls back to neutral dark
    expect(shellPal.effectiveTexture).toBe('none');
    expect(shellPal.isDark).toBe(true);
    expect(shellPal.accent).toBe(deriveReadableAccent('#B3643E', '#121214', true));

    const vars = buildAppearanceStyleVars(settings, 'reader') as Record<string, string>;
    expect(vars['--reader-bg']).toBe('#142236');
  });

  it('enforces max 6 custom theme slots and tolerates malformed JSON safely', () => {
    expect(parseCustomThemesJson('not-json')).toEqual([]);
    expect(parseCustomThemesJson('[{"bgHex":"bad"}]')).toEqual([]);

    let list = parseCustomThemesJson('[]');
    for (let i = 1; i <= 8; i++) {
      list = upsertCustomTheme(list, {
        name: i === 2 ? '' : `方案${i}`,
        bgHex: '#F5EEDC',
        accentHex: '#356859',
        texture: 'paper',
      });
    }
    expect(list).toHaveLength(MAX_CUSTOM_THEMES);
    expect(list[1].name).toBe('自定义方案 2');

    // Overwrite existing slot
    const updated = upsertCustomTheme(list, {
      id: list[0].id,
      name: '新名称',
      bgHex: '#142236',
      texture: 'parchment',
    });
    expect(updated).toHaveLength(MAX_CUSTOM_THEMES);
    expect(updated[0].name).toBe('新名称');
    expect(updated[0].bgHex).toBe('#142236');

    const afterDel = deleteCustomTheme(updated, updated[0].id);
    expect(afterDel).toHaveLength(MAX_CUSTOM_THEMES - 1);

    const json = serializeCustomThemes(afterDel);
    expect(parseCustomThemesJson(json)).toEqual(afterDel);
  });

  it('toggles day/night cleanly from any light or dark theme including custom polarity switches', () => {
    expect(toggleQuickDayNight({ ...DEFAULT_READING_SETTINGS, theme: 'bamboo' })).toBe('night');
    expect(toggleQuickDayNight({ ...DEFAULT_READING_SETTINGS, theme: 'oled' })).toBe('day');
    expect(toggleQuickDayNight({ ...DEFAULT_READING_SETTINGS, theme: 'custom', customBgColor: '#142236' })).toBe('day');
    // Must never return 'custom' when already on 'custom' or when custom polarity no longer matches target
    expect(toggleQuickDayNight({ ...DEFAULT_READING_SETTINGS, theme: 'custom', customBgColor: '#FAF6EC' }, 'day', 'custom')).toBe('night');
    expect(toggleQuickDayNight({ ...DEFAULT_READING_SETTINGS, theme: 'custom', customBgColor: '#142236' }, 'custom', 'night')).toBe('day');
    expect(toggleQuickDayNight({ ...DEFAULT_READING_SETTINGS, theme: 'day', customBgColor: '#FAF6EC' }, 'day', 'custom')).toBe('night');
    expect(toggleQuickDayNight({ ...DEFAULT_READING_SETTINGS, theme: 'day', customBgColor: '#142236' }, 'day', 'custom')).toBe('custom');
  });

  it('matches active custom theme strictly across all four fields (bg, text, accent, texture)', () => {
    const slotA = {
      id: 'ct_1',
      name: '靛夜琥珀',
      bgHex: '#141A24',
      textHex: '',
      accentHex: '#8E6B32',
      texture: 'parchment' as const,
    };
    const slotB = {
      id: 'ct_2',
      name: '靛夜素净',
      bgHex: '#141A24',
      textHex: '',
      accentHex: '#3B5F8A',
      texture: 'none' as const,
    };
    const activeSettings = {
      ...DEFAULT_READING_SETTINGS,
      theme: 'custom' as const,
      customBgColor: '#141a24',
      customTextColor: '',
      accentColor: '#8e6b32',
      bgTexture: 'parchment' as const,
    };
    expect(isCustomThemeActive(activeSettings, slotA)).toBe(true);
    expect(isCustomThemeActive(activeSettings, slotB)).toBe(false);
    expect(isCustomThemeActive({ ...activeSettings, bgTexture: 'paper' }, slotA)).toBe(false);
    expect(isCustomThemeActive({ ...activeSettings, customTextColor: '#DDE4DF' }, slotA)).toBe(false);
    expect(isCustomThemeActive({ ...activeSettings, theme: 'night' }, slotA)).toBe(false);
  });

  it('uses 1.2.0 minimalist black-and-white default tokens with zero green defaults and preserves legacy compatibility', () => {
    expect(ACCENT_PRESETS[0]).toEqual({ name: '炭墨黑', hex: '#111111' });
    expect(ACCENT_PRESETS.some(p => p.hex === '#356859')).toBe(false);

    const day = resolvePalette({ ...DEFAULT_READING_SETTINGS, theme: 'day' }, false);
    expect(day.background).toBe('#FFFFFF');
    expect(day.text).toBe('#0F0F10');
    expect(day.surface).toBe('#F6F6F8');
    expect(day.line).toBe('#E8E8EC');
    expect(day.accent).toBe('#111111');
    expect(day.onAccent).toBe('#FFFFFF');

    const night = resolvePalette({ ...DEFAULT_READING_SETTINGS, theme: 'night' }, false);
    expect(night.background).toBe('#121214');
    expect(night.text).toBe('#F5F5F7');
    expect(night.accent).toBe('#F5F5F7');
    expect(night.onAccent).toBe('#111111');

    const sepia = resolvePalette({ ...DEFAULT_READING_SETTINGS, theme: 'sepia' }, false);
    expect(sepia.background).toBe('#F7F2E7');
    expect(sepia.text).toBe('#1F1D18');
    expect(sepia.accent).toBe('#1F1D18');

    const oled = resolvePalette({ ...DEFAULT_READING_SETTINGS, theme: 'oled' }, false);
    expect(oled.background).toBe('#000000');
    expect(oled.text).toBe('#EAEAEF');
    expect(oled.accent).toBe('#FFFFFF');
    expect(oled.onAccent).toBe('#000000');

    // Legacy 1.1.0 wire keys & custom accent remain compatible
    expect(normalizeThemeKey('light')).toBe('day');
    expect(normalizeThemeKey('dark')).toBe('night');
    expect(normalizeThemeKey('eyecare')).toBe('sepia');
    const legacyCustomAccent = resolvePalette({ ...DEFAULT_READING_SETTINGS, theme: 'day', accentColor: '#3B5F8A' }, false);
    expect(legacyCustomAccent.accent).toBe('#3B5F8A');
  });
});
