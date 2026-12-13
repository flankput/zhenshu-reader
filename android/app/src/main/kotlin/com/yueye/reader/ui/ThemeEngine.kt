package com.yueye.reader.ui

import androidx.compose.ui.graphics.Color
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * 枕书（Zhenshu）1.2.0 语义色彩与外观引擎（Android 纯函数核心）
 * 默认采用纯白画布 + 炭黑主按键的现代画廊极简色系，彻底去绿，
 * 与 Web `src/lib/themeEngine.ts` 保持 100% 算法对称、枚举对称、默认值对称。
 */

const val MAX_CUSTOM_THEMES = 6
const val DEFAULT_CUSTOM_BG = "#F7F2E7"

enum class ThemeMode(val wireKey: String, val displayName: String) {
    DAY("light", "素白"),
    EYE("eyecare", "羊皮纸"),
    BAMBOO("bamboo", "竹韵青"),
    BLOSSOM("blossom", "暮霞笺"),
    SLATE("slate", "晴岚灰"),
    NIGHT("dark", "墨砚"),
    PINE_NIGHT("pine_night", "暗夜松"),
    OLED("oled", "极夜黑"),
    CUSTOM("custom", "自定义")
}

enum class BgTexture(val wireKey: String, val label: String, val desc: String) {
    NONE("none", "纯净无纹", "纯色无干扰"),
    PAPER("paper", "素纸细纹", "微弱横向纸纤"),
    PARCHMENT("parchment", "羊皮纸感", "柔晕暗角肌理"),
    GRADIENT("gradient", "柔和微渐变", "上柔下静光感")
}

enum class IconStyle(val wireKey: String, val label: String, val desc: String) {
    OUTLINED("outlined", "清雅线框", "细线条书卷感"),
    ROUNDED("rounded", "温润实心", "饱满圆润醒目"),
    TWOTONE("twotone", "双色柔光", "强调色柔光衬底")
}

enum class ButtonStyle(val wireKey: String, val label: String, val desc: String) {
    SOFT("soft", "现代圆角", "温和平衡"),
    PILL("pill", "圆润胶囊", "轻快流线"),
    MINIMAL("minimal", "书卷方正", "细描边墨水屏感")
}

enum class IconTintMode(val wireKey: String, val label: String) {
    NEUTRAL("neutral", "中性素雅"),
    ACCENT("accent", "主题染色")
}

data class ThemePresetSpec(
    val mode: ThemeMode,
    val name: String,
    val isDark: Boolean,
    val bg: String,
    val text: String,
    val accent: String
)

data class NamedSwatch(val name: String, val hex: String)

data class CustomThemePreset(
    val id: String,
    val name: String,
    val bgHex: String,
    val textHex: String = "",
    val accentHex: String = "",
    val texture: BgTexture = BgTexture.NONE
)

data class RgbColor(val r: Int, val g: Int, val b: Int)
data class HsvColor(val h: Float, val s: Float, val v: Float)

enum class ContrastLevel { AAA, AA, LARGE, LOW }

data class ContrastAssessment(
    val ratio: Double,
    val level: ContrastLevel,
    val label: String,
    val isWarning: Boolean
)

data class AppearanceInput(
    val theme: ThemeMode = ThemeMode.DAY,
    val accentColor: String = "",
    val customBgColor: String = "",
    val customTextColor: String = "",
    val bgTexture: BgTexture = BgTexture.NONE,
    val bgApplyGlobal: Boolean = true,
    val iconStyle: IconStyle = IconStyle.OUTLINED,
    val buttonStyle: ButtonStyle = ButtonStyle.SOFT,
    val iconTintMode: IconTintMode = IconTintMode.NEUTRAL
)

data class ResolvedPaletteHex(
    val isDark: Boolean,
    val background: String,
    val text: String,
    val secondary: String,
    val surface: String,
    val canvas: String,
    val line: String,
    val accent: String,
    val accentSoft: String,
    val accentDeep: String,
    val onAccent: String,
    val danger: String,
    val dangerSoft: String,
    val effectiveTexture: BgTexture,
    val textContrast: Double
)

data class ResolvedPalette(
    val isDark: Boolean,
    val background: Color,
    val text: Color,
    val secondary: Color,
    val surface: Color,
    val canvas: Color,
    val line: Color,
    val accent: Color,
    val accentSoft: Color,
    val accentDeep: Color,
    val onAccent: Color,
    val navBg: Color,
    val danger: Color,
    val dangerSoft: Color,
    val effectiveTexture: BgTexture,
    val textContrast: Double,
    val hex: ResolvedPaletteHex
) {
    fun toReaderColors(): ReaderColors = ReaderColors(
        background = background,
        text = text,
        secondary = secondary,
        surface = surface,
        accent = accent,
        line = line,
        accentSoft = accentSoft,
        onAccent = onAccent,
        isDark = isDark
    )
}

data class ReaderColors(
    val background: Color,
    val text: Color,
    val secondary: Color,
    val surface: Color,
    val accent: Color,
    val line: Color = text.copy(alpha = 0.12f),
    val accentSoft: Color = accent.copy(alpha = 0.14f),
    val onAccent: Color = Color.White,
    val isDark: Boolean = false
)

object ThemeEngine {
    val CORE_MODES: Set<ThemeMode> = setOf(
        ThemeMode.DAY,
        ThemeMode.EYE,
        ThemeMode.NIGHT,
        ThemeMode.OLED
    )

    val PRESETS: List<ThemePresetSpec> = listOf(
        ThemePresetSpec(ThemeMode.DAY, "素白", false, "#FFFFFF", "#0F0F10", "#111111"),
        ThemePresetSpec(ThemeMode.EYE, "羊皮纸", false, "#F7F2E7", "#1F1D18", "#1F1D18"),
        ThemePresetSpec(ThemeMode.BAMBOO, "竹韵青", false, "#EBF3EC", "#1C2B22", "#2E6F5E"),
        ThemePresetSpec(ThemeMode.BLOSSOM, "暮霞笺", false, "#FBF0EC", "#352522", "#A4524C"),
        ThemePresetSpec(ThemeMode.SLATE, "晴岚灰", false, "#EFEFF1", "#23262B", "#466380"),
        ThemePresetSpec(ThemeMode.NIGHT, "墨砚", true, "#121214", "#F5F5F7", "#F5F5F7"),
        ThemePresetSpec(ThemeMode.PINE_NIGHT, "暗夜松", true, "#131D1A", "#D7E4DD", "#74B89D"),
        ThemePresetSpec(ThemeMode.OLED, "极夜黑", true, "#000000", "#EAEAEF", "#FFFFFF")
    )

    val ACCENT_PRESETS: List<NamedSwatch> = listOf(
        NamedSwatch("炭墨黑", "#111111"),
        NamedSwatch("石墨灰", "#4A4A4F"),
        NamedSwatch("靛青蓝", "#3B5F8A"),
        NamedSwatch("陶土橙", "#B3643E"),
        NamedSwatch("茶梅红", "#A44A54"),
        NamedSwatch("藤萝紫", "#6C5893"),
        NamedSwatch("琥珀棕", "#8E6B32"),
        NamedSwatch("碧玉青", "#2E7873")
    )

    val QUICK_BG_SWATCHES: List<NamedSwatch> = listOf(
        NamedSwatch("素宣", "#FFFFFF"),
        NamedSwatch("暖纸", "#F7F2E7"),
        NamedSwatch("羊皮", "#F5EEDC"),
        NamedSwatch("冷灰", "#F5F5F7"),
        NamedSwatch("晴岚", "#EEF2F5"),
        NamedSwatch("暮霞", "#FBF0EC"),
        NamedSwatch("杏仁", "#F3E7D3"),
        NamedSwatch("浅藕", "#F2EEF5"),
        NamedSwatch("墨砚", "#121214"),
        NamedSwatch("暗夜松", "#131D1A"),
        NamedSwatch("靛夜", "#141A24"),
        NamedSwatch("极夜黑", "#000000")
    )

    private val hex6Regex = Regex("^[0-9a-fA-F]{6}$")

    fun normalizeHex(raw: String?): String? {
        if (raw == null) return null
        var cleaned = raw.trim()
        if (cleaned.isEmpty()) return null
        if (cleaned.startsWith("#")) cleaned = cleaned.substring(1)
        if (!hex6Regex.matches(cleaned)) return null
        return "#${cleaned.uppercase()}"
    }

    fun hexToRgb(hex: String): RgbColor {
        val norm = normalizeHex(hex) ?: "#FFFFFF"
        val value = norm.substring(1).toInt(16)
        return RgbColor(
            r = (value shr 16) and 0xFF,
            g = (value shr 8) and 0xFF,
            b = value and 0xFF
        )
    }

    fun rgbToHex(r: Int, g: Int, b: Int): String {
        val cr = r.coerceIn(0, 255)
        val cg = g.coerceIn(0, 255)
        val cb = b.coerceIn(0, 255)
        return "#%02X%02X%02X".format(cr, cg, cb)
    }

    fun hexToComposeColor(hex: String, alpha: Float = 1f): Color {
        val rgb = hexToRgb(hex)
        return Color(red = rgb.r / 255f, green = rgb.g / 255f, blue = rgb.b / 255f, alpha = alpha.coerceIn(0f, 1f))
    }

    fun rgbToHsv(r: Int, g: Int, b: Int): HsvColor {
        val rn = r.coerceIn(0, 255) / 255f
        val gn = g.coerceIn(0, 255) / 255f
        val bn = b.coerceIn(0, 255) / 255f
        val maxV = max(rn, max(gn, bn))
        val minV = min(rn, min(gn, bn))
        val d = maxV - minV
        var h = 0f
        if (d != 0f) {
            h = when (maxV) {
                rn -> 60f * (((gn - bn) / d) % 6f)
                gn -> 60f * ((bn - rn) / d + 2f)
                else -> 60f * ((rn - gn) / d + 4f)
            }
        }
        if (h < 0f) h += 360f
        val s = if (maxV == 0f) 0f else d / maxV
        return HsvColor(h, s, maxV)
    }

    fun hsvToRgb(h: Float, s: Float, v: Float): RgbColor {
        val hn = ((h % 360f) + 360f) % 360f
        val sn = s.coerceIn(0f, 1f)
        val vn = v.coerceIn(0f, 1f)
        val c = vn * sn
        val x = c * (1f - abs((hn / 60f) % 2f - 1f))
        val m = vn - c
        val (r1, g1, b1) = when {
            hn < 60f -> Triple(c, x, 0f)
            hn < 120f -> Triple(x, c, 0f)
            hn < 180f -> Triple(0f, c, x)
            hn < 240f -> Triple(0f, x, c)
            hn < 300f -> Triple(x, 0f, c)
            else -> Triple(c, 0f, x)
        }
        return RgbColor(
            r = ((r1 + m) * 255f).roundToInt().coerceIn(0, 255),
            g = ((g1 + m) * 255f).roundToInt().coerceIn(0, 255),
            b = ((b1 + m) * 255f).roundToInt().coerceIn(0, 255)
        )
    }

    fun hexToHsv(hex: String): HsvColor {
        val rgb = hexToRgb(hex)
        return rgbToHsv(rgb.r, rgb.g, rgb.b)
    }

    fun hsvToHex(h: Float, s: Float, v: Float): String {
        val rgb = hsvToRgb(h, s, v)
        return rgbToHex(rgb.r, rgb.g, rgb.b)
    }

    fun mixHex(hexA: String, hexB: String, ratioB: Double): String {
        val t = ratioB.coerceIn(0.0, 1.0)
        val a = hexToRgb(hexA)
        val b = hexToRgb(hexB)
        return rgbToHex(
            (a.r + (b.r - a.r) * t).roundToInt(),
            (a.g + (b.g - a.g) * t).roundToInt(),
            (a.b + (b.b - a.b) * t).roundToInt()
        )
    }

    private fun linearizeChannel(channel255: Int): Double {
        val c = channel255.coerceIn(0, 255) / 255.0
        return if (c <= 0.04045) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
    }

    fun relativeLuminance(hex: String): Double {
        val rgb = hexToRgb(hex)
        return 0.2126 * linearizeChannel(rgb.r) +
            0.7152 * linearizeChannel(rgb.g) +
            0.0722 * linearizeChannel(rgb.b)
    }

    fun contrastRatio(hexA: String, hexB: String): Double {
        val la = relativeLuminance(hexA)
        val lb = relativeLuminance(hexB)
        val hi = max(la, lb)
        val lo = min(la, lb)
        return (hi + 0.05) / (lo + 0.05)
    }

    fun isDarkBackground(bgHex: String): Boolean = relativeLuminance(bgHex) < 0.22

    fun assessContrast(fgHex: String, bgHex: String): ContrastAssessment {
        val ratio = contrastRatio(fgHex, bgHex)
        val rounded = (ratio * 10.0).roundToInt() / 10.0
        val textVal = "%.1f:1".format(rounded)
        return when {
            ratio >= 7.0 -> ContrastAssessment(rounded, ContrastLevel.AAA, "$textVal · AAA 极佳", false)
            ratio >= 4.5 -> ContrastAssessment(rounded, ContrastLevel.AA, "$textVal · AA 良好", false)
            ratio >= 3.0 -> ContrastAssessment(rounded, ContrastLevel.LARGE, "$textVal · 对比度偏低，阅读易疲劳", true)
            else -> ContrastAssessment(rounded, ContrastLevel.LOW, "$textVal · 对比度过低，阅读易疲劳", true)
        }
    }

    fun deriveAutoTextColor(bgHex: String): String {
        val bg = normalizeHex(bgHex) ?: DEFAULT_CUSTOM_BG
        val dark = isDarkBackground(bg)
        val hsv = hexToHsv(bg)
        return if (!dark) {
            val textS = min(hsv.s * 0.35f, 0.22f)
            var v = 0.16f
            while (v >= -0.001f) {
                val candidate = hsvToHex(hsv.h, textS, v.coerceAtLeast(0f))
                if (contrastRatio(bg, candidate) >= 7.0) return candidate
                v -= 0.02f
            }
            "#000000"
        } else {
            val baseS = min(hsv.s * 0.25f, 0.14f)
            var v = 0.87f
            while (v <= 0.991f) {
                val adjS = if (v > 0.93f) baseS * 0.5f else baseS
                val candidate = hsvToHex(hsv.h, adjS, v.coerceAtMost(1f))
                if (contrastRatio(bg, candidate) >= 7.0) return candidate
                v += 0.02f
            }
            "#FFFFFF"
        }
    }

    fun optimizeTextColorForBg(bgHex: String, currentTextHex: String?): String {
        val bg = normalizeHex(bgHex) ?: DEFAULT_CUSTOM_BG
        val cur = normalizeHex(currentTextHex) ?: return deriveAutoTextColor(bg)
        if (contrastRatio(cur, bg) >= 7.0) return cur

        val dark = isDarkBackground(bg)
        val hsv = hexToHsv(cur)
        return if (!dark) {
            val capS = min(hsv.s, 0.45f)
            var v = 0.26f
            while (v >= -0.001f) {
                val candidate = hsvToHex(hsv.h, capS, v.coerceAtLeast(0f))
                if (contrastRatio(bg, candidate) >= 7.0) return candidate
                v -= 0.02f
            }
            "#111111"
        } else {
            val capS = min(hsv.s, 0.30f)
            var v = 0.78f
            while (v <= 1.001f) {
                val adjS = if (v > 0.92f) capS * 0.5f else capS
                val candidate = hsvToHex(hsv.h, adjS, v.coerceAtMost(1f))
                if (contrastRatio(bg, candidate) >= 7.0) return candidate
                v += 0.02f
            }
            "#F5F7F6"
        }
    }

    fun deriveReadableAccent(accentHex: String, bgHex: String, isDark: Boolean): String {
        val norm = normalizeHex(accentHex) ?: if (isDark) "#F5F5F7" else "#111111"
        if (contrastRatio(norm, bgHex) >= 3.0) return norm
        val hsv = hexToHsv(norm)
        return if (isDark) {
            val targetS = min(hsv.s, 0.52f)
            var nextV = max(hsv.v, 0.54f)
            while (nextV <= 0.941f) {
                val candidate = hsvToHex(hsv.h, targetS, nextV)
                if (contrastRatio(candidate, bgHex) >= 4.8) return candidate
                nextV += 0.05f
            }
            hsvToHex(hsv.h, min(hsv.s, 0.38f), 0.90f)
        } else {
            var nextV = min(hsv.v, 0.65f)
            while (nextV >= 0.159f) {
                val candidate = hsvToHex(hsv.h, hsv.s, nextV)
                if (contrastRatio(candidate, bgHex) >= 3.2) return candidate
                nextV -= 0.04f
            }
            hsvToHex(hsv.h, min(hsv.s, 0.65f), 0.22f)
        }
    }

    fun deriveOnAccent(accentHex: String): String {
        val whiteContrast = contrastRatio(accentHex, "#FFFFFF")
        val inkContrast = contrastRatio(accentHex, "#111111")
        return if (whiteContrast >= inkContrast) {
            if (whiteContrast >= 4.5) "#FFFFFF" else "#000000"
        } else {
            if (inkContrast >= 4.5) "#111111" else "#000000"
        }
    }

    fun wireToThemeMode(wire: String?): ThemeMode = when (wire?.lowercase()?.trim()) {
        "eyecare", "eye", "sepia" -> ThemeMode.EYE
        "bamboo" -> ThemeMode.BAMBOO
        "blossom" -> ThemeMode.BLOSSOM
        "slate" -> ThemeMode.SLATE
        "dark", "night" -> ThemeMode.NIGHT
        "pine_night" -> ThemeMode.PINE_NIGHT
        "oled" -> ThemeMode.OLED
        "custom" -> ThemeMode.CUSTOM
        else -> ThemeMode.DAY
    }

    fun parseBgTexture(raw: String?): BgTexture =
        BgTexture.entries.firstOrNull { it.wireKey.equals(raw, ignoreCase = true) || it.name.equals(raw, ignoreCase = true) }
            ?: BgTexture.NONE

    fun parseIconStyle(raw: String?): IconStyle =
        IconStyle.entries.firstOrNull { it.wireKey.equals(raw, ignoreCase = true) || it.name.equals(raw, ignoreCase = true) }
            ?: IconStyle.OUTLINED

    fun parseButtonStyle(raw: String?): ButtonStyle =
        ButtonStyle.entries.firstOrNull { it.wireKey.equals(raw, ignoreCase = true) || it.name.equals(raw, ignoreCase = true) }
            ?: ButtonStyle.SOFT

    fun parseIconTintMode(raw: String?): IconTintMode =
        IconTintMode.entries.firstOrNull { it.wireKey.equals(raw, ignoreCase = true) || it.name.equals(raw, ignoreCase = true) }
            ?: IconTintMode.NEUTRAL

    fun presetFor(mode: ThemeMode): ThemePresetSpec? = PRESETS.firstOrNull { it.mode == mode }

    fun resolvePaletteHex(input: AppearanceInput, forReader: Boolean): ResolvedPaletteHex {
        val bgHex: String
        val textHex: String
        val defaultAccent: String

        if (input.theme == ThemeMode.CUSTOM) {
            val customBg = normalizeHex(input.customBgColor) ?: DEFAULT_CUSTOM_BG
            val customDark = isDarkBackground(customBg)
            if (!forReader && !input.bgApplyGlobal) {
                bgHex = if (customDark) "#121214" else "#FFFFFF"
                textHex = if (customDark) "#F5F5F7" else "#0F0F10"
                defaultAccent = if (customDark) "#F5F5F7" else "#111111"
            } else {
                bgHex = customBg
                textHex = normalizeHex(input.customTextColor) ?: deriveAutoTextColor(customBg)
                defaultAccent = if (customDark) "#F5F5F7" else "#111111"
            }
        } else {
            val preset = presetFor(input.theme) ?: PRESETS.first()
            if (!forReader && !input.bgApplyGlobal) {
                bgHex = if (preset.isDark) "#121214" else "#FFFFFF"
                textHex = if (preset.isDark) "#F5F5F7" else "#0F0F10"
                defaultAccent = preset.accent
            } else {
                bgHex = preset.bg
                textHex = preset.text
                defaultAccent = preset.accent
            }
        }

        val dark = isDarkBackground(bgHex)
        val rawAccent = normalizeHex(input.accentColor) ?: defaultAccent
        val accent = deriveReadableAccent(rawAccent, bgHex, dark)
        val onAccent = when {
            bgHex == "#F7F2E7" && accent == "#1F1D18" -> "#F7F2E7"
            bgHex == "#000000" && accent == "#FFFFFF" -> "#000000"
            else -> deriveOnAccent(accent)
        }

        val secondary = when (bgHex) {
            "#FFFFFF" -> "#6E6E73"
            "#121214" -> "#98989F"
            "#F7F2E7" -> "#6C6558"
            "#000000" -> "#8E8E96"
            else -> {
                var resolved = mixHex(textHex, bgHex, 0.36)
                for (step in doubleArrayOf(0.36, 0.28, 0.20, 0.12, 0.0)) {
                    val cand = mixHex(textHex, bgHex, step)
                    if (contrastRatio(cand, bgHex) >= 4.5) {
                        resolved = cand
                        break
                    }
                }
                resolved
            }
        }

        val surface = when {
            bgHex == "#000000" -> "#111113"
            bgHex == "#FFFFFF" -> "#F6F6F8"
            bgHex == "#121214" -> "#1A1A1D"
            bgHex == "#F7F2E7" -> "#EFE8D9"
            dark -> mixHex(bgHex, "#FFFFFF", 0.055)
            else -> mixHex(bgHex, "#000000", 0.035)
        }

        val canvas = when {
            bgHex == "#000000" -> "#000000"
            bgHex == "#FFFFFF" -> "#F5F5F7"
            bgHex == "#121214" -> "#0A0A0B"
            bgHex == "#F7F2E7" -> "#EDE6D6"
            dark -> mixHex(bgHex, "#000000", 0.22)
            else -> mixHex(bgHex, "#000000", 0.055)
        }

        val line = when (bgHex) {
            "#FFFFFF" -> "#E8E8EC"
            "#121214" -> "#242428"
            "#F7F2E7" -> "#E0D7C5"
            "#000000" -> "#1E1E22"
            else -> mixHex(bgHex, textHex, if (dark) 0.14 else 0.11)
        }
        val accentSoft = mixHex(bgHex, accent, if (dark) 0.10 else 0.06)
        val accentDeep = when {
            accent == "#111111" -> "#262629"
            accent == "#FFFFFF" || accent == "#F5F5F7" -> "#E0E0E5"
            dark -> mixHex(accent, "#FFFFFF", 0.14)
            else -> mixHex(accent, "#000000", 0.16)
        }
        val danger = if (dark) "#E08B7E" else "#B9382C"
        val dangerSoft = if (dark) "#3D2926" else "#FBEFED"
        val effectiveTexture = if (!forReader && !input.bgApplyGlobal) BgTexture.NONE else input.bgTexture
        val contrast = (contrastRatio(textHex, bgHex) * 10.0).roundToInt() / 10.0

        return ResolvedPaletteHex(
            isDark = dark,
            background = bgHex,
            text = textHex,
            secondary = secondary,
            surface = surface,
            canvas = canvas,
            line = line,
            accent = accent,
            accentSoft = accentSoft,
            accentDeep = accentDeep,
            onAccent = onAccent,
            danger = danger,
            dangerSoft = dangerSoft,
            effectiveTexture = effectiveTexture,
            textContrast = contrast
        )
    }

    fun resolvePalette(input: AppearanceInput, forReader: Boolean): ResolvedPalette {
        val hex = resolvePaletteHex(input, forReader)
        val navBgColor = when (hex.background) {
            "#FFFFFF" -> hexToComposeColor("#FFFFFF", 0.92f)
            "#121214" -> hexToComposeColor("#161619", 0.92f)
            "#F7F2E7" -> hexToComposeColor("#F7F2E7", 0.93f)
            "#000000" -> hexToComposeColor("#0E0E10", 0.94f)
            else -> hexToComposeColor(hex.background, 0.92f)
        }
        return ResolvedPalette(
            isDark = hex.isDark,
            background = hexToComposeColor(hex.background),
            text = hexToComposeColor(hex.text),
            secondary = hexToComposeColor(hex.secondary),
            surface = hexToComposeColor(hex.surface),
            canvas = hexToComposeColor(hex.canvas),
            line = hexToComposeColor(hex.line),
            accent = hexToComposeColor(hex.accent),
            accentSoft = hexToComposeColor(hex.accentSoft),
            accentDeep = hexToComposeColor(hex.accentDeep),
            onAccent = hexToComposeColor(hex.onAccent),
            navBg = navBgColor,
            danger = hexToComposeColor(hex.danger),
            dangerSoft = hexToComposeColor(hex.dangerSoft),
            effectiveTexture = hex.effectiveTexture,
            textContrast = hex.textContrast,
            hex = hex
        )
    }

    fun parseCustomThemesJson(raw: String?): List<CustomThemePreset> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            val out = mutableListOf<CustomThemePreset>()
            val seen = mutableSetOf<String>()
            for (i in 0 until arr.length()) {
                if (out.size >= MAX_CUSTOM_THEMES) break
                val obj = arr.optJSONObject(i) ?: continue
                val bgHex = normalizeHex(obj.optString("bgHex", "")) ?: continue
                val id = obj.optString("id", "").trim().take(32).ifBlank { "ct_${out.size + 1}" }
                if (!seen.add(id)) continue
                val name = obj.optString("name", "").trim().take(20).ifBlank { "自定义方案 ${out.size + 1}" }
                val textHex = normalizeHex(obj.optString("textHex", "")) ?: ""
                val accentHex = normalizeHex(obj.optString("accentHex", "")) ?: ""
                val texture = parseBgTexture(obj.optString("texture", "none"))
                out += CustomThemePreset(id, name, bgHex, textHex, accentHex, texture)
            }
            out.toList()
        }.getOrDefault(emptyList())
    }

    fun serializeCustomThemes(list: List<CustomThemePreset>): String {
        val arr = JSONArray()
        list.take(MAX_CUSTOM_THEMES).forEach { item ->
            val bg = normalizeHex(item.bgHex) ?: return@forEach
            arr.put(
                JSONObject()
                    .put("id", item.id.take(32))
                    .put("name", item.name.take(20))
                    .put("bgHex", bg)
                    .put("textHex", normalizeHex(item.textHex) ?: "")
                    .put("accentHex", normalizeHex(item.accentHex) ?: "")
                    .put("texture", item.texture.wireKey)
            )
        }
        return arr.toString()
    }

    fun upsertCustomTheme(
        list: List<CustomThemePreset>,
        id: String? = null,
        name: String = "",
        bgHex: String,
        textHex: String = "",
        accentHex: String = "",
        texture: BgTexture = BgTexture.NONE
    ): List<CustomThemePreset> {
        val cleanBg = normalizeHex(bgHex) ?: DEFAULT_CUSTOM_BG
        val cleanText = normalizeHex(textHex) ?: ""
        val cleanAccent = normalizeHex(accentHex) ?: ""

        if (!id.isNullOrBlank()) {
            val idx = list.indexOfFirst { it.id == id }
            if (idx >= 0) {
                val mutable = list.toMutableList()
                val old = mutable[idx]
                mutable[idx] = old.copy(
                    name = name.trim().take(20).ifBlank { old.name },
                    bgHex = cleanBg,
                    textHex = cleanText,
                    accentHex = cleanAccent,
                    texture = texture
                )
                return mutable.toList()
            }
        }

        if (list.size >= MAX_CUSTOM_THEMES) return list
        val existingIds = list.map { it.id }.toSet()
        var seq = list.size + 1
        while ("ct_$seq" in existingIds) seq++
        val nextId = id?.trim()?.takeIf { it.isNotBlank() } ?: "ct_$seq"
        val nextName = name.trim().take(20).ifBlank { "自定义方案 $seq" }
        return list + CustomThemePreset(nextId, nextName, cleanBg, cleanText, cleanAccent, texture)
    }

    fun deleteCustomTheme(list: List<CustomThemePreset>, id: String): List<CustomThemePreset> =
        list.filterNot { it.id == id }

    /** 比较完整四字段（背景色、字色、强调色、纸纹）判断已保存自定义方案是否处于激活状态。 */
    fun isCustomThemeActive(input: AppearanceInput, slot: CustomThemePreset): Boolean {
        if (input.theme != ThemeMode.CUSTOM) return false
        val currentBg = normalizeHex(input.customBgColor) ?: DEFAULT_CUSTOM_BG
        val currentText = normalizeHex(input.customTextColor) ?: ""
        val currentAccent = normalizeHex(input.accentColor) ?: ""
        val slotBg = normalizeHex(slot.bgHex) ?: ""
        val slotText = normalizeHex(slot.textHex) ?: ""
        val slotAccent = normalizeHex(slot.accentHex) ?: ""
        return currentBg == slotBg &&
            currentText == slotText &&
            currentAccent == slotAccent &&
            input.bgTexture == slot.texture
    }

    fun toggleQuickDayNight(
        input: AppearanceInput,
        lastLight: ThemeMode = ThemeMode.DAY,
        lastDark: ThemeMode = ThemeMode.NIGHT
    ): ThemeMode {
        val palette = resolvePaletteHex(input, forReader = true)
        val customBg = normalizeHex(input.customBgColor) ?: DEFAULT_CUSTOM_BG
        fun isValidLight(mode: ThemeMode): Boolean {
            if (mode == ThemeMode.CUSTOM) {
                return input.theme != ThemeMode.CUSTOM && !isDarkBackground(customBg)
            }
            val preset = presetFor(mode)
            return preset != null && !preset.isDark
        }
        fun isValidDark(mode: ThemeMode): Boolean {
            if (mode == ThemeMode.CUSTOM) {
                return input.theme != ThemeMode.CUSTOM && isDarkBackground(customBg)
            }
            val preset = presetFor(mode)
            return preset != null && preset.isDark
        }
        return if (palette.isDark) {
            if (isValidLight(lastLight)) lastLight else ThemeMode.DAY
        } else {
            if (isValidDark(lastDark)) lastDark else ThemeMode.NIGHT
        }
    }
}

fun colorsFor(mode: ThemeMode): ReaderColors =
    ThemeEngine.resolvePalette(AppearanceInput(theme = mode), forReader = true).toReaderColors()
