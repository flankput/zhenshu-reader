package com.yueye.reader.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class ThemeEngineTest {
    @Test
    fun `all 8 presets satisfy AAA body contrast, AA secondary contrast, and symmetric wire keys`() {
        assertEquals(8, ThemeEngine.PRESETS.size)
        for (preset in ThemeEngine.PRESETS) {
            val pal = ThemeEngine.resolvePaletteHex(AppearanceInput(theme = preset.mode), forReader = true)
            assertEquals(preset.bg, pal.background)
            assertEquals(preset.text, pal.text)
            assertEquals(preset.isDark, pal.isDark)
            assertTrue("body contrast for ${preset.name}", ThemeEngine.contrastRatio(pal.text, pal.background) >= 7.0)
            assertTrue("secondary contrast for ${preset.name}", ThemeEngine.contrastRatio(pal.secondary, pal.background) >= 4.5)
            assertTrue("onAccent contrast for ${preset.name}", ThemeEngine.contrastRatio(pal.onAccent, pal.accent) >= 4.5)
            assertEquals(preset.mode, ThemeEngine.wireToThemeMode(preset.mode.wireKey))
        }
        assertEquals("light", ThemeMode.DAY.wireKey)
        assertEquals("eyecare", ThemeMode.EYE.wireKey)
        assertEquals("dark", ThemeMode.NIGHT.wireKey)
        assertEquals("custom", ThemeMode.CUSTOM.wireKey)
        assertEquals(ThemeMode.EYE, ThemeEngine.wireToThemeMode("sepia"))
        assertEquals(ThemeMode.NIGHT, ThemeEngine.wireToThemeMode("night"))
    }

    @Test
    fun `WCAG luminance, contrast ratio, and warning thresholds are accurate`() {
        assertEquals(0.0, ThemeEngine.relativeLuminance("#000000"), 1e-4)
        assertEquals(1.0, ThemeEngine.relativeLuminance("#FFFFFF"), 1e-4)
        assertEquals(21.0, ThemeEngine.contrastRatio("#FFFFFF", "#000000"), 0.05)
        assertTrue(ThemeEngine.isDarkBackground("#171A19"))
        assertFalse(ThemeEngine.isDarkBackground("#FFFFFF"))

        val aaa = ThemeEngine.assessContrast("#18221D", "#FFFFFF")
        assertEquals(ContrastLevel.AAA, aaa.level)
        assertFalse(aaa.isWarning)

        val low = ThemeEngine.assessContrast("#888888", "#777777")
        assertEquals(ContrastLevel.LOW, low.level)
        assertTrue(low.isWarning)
        assertTrue(low.label.contains("阅读易疲劳"))
    }

    @Test
    fun `auto text color reaches AAA contrast on arbitrary light and dark custom backgrounds`() {
        val bgs = listOf("#FFFFFF", "#FAF6EC", "#D6E8F5", "#FDE8EA", "#142236", "#2B1B17", "#000000", "#333A42")
        for (bg in bgs) {
            val autoText = ThemeEngine.deriveAutoTextColor(bg)
            val ratio = ThemeEngine.contrastRatio(autoText, bg)
            assertTrue("bg=$bg text=$autoText ratio=$ratio", ratio >= 7.0)
        }
        val optimized = ThemeEngine.optimizeTextColorForBg("#142236", "#223344")
        assertTrue(ThemeEngine.contrastRatio(optimized, "#142236") >= 7.0)
    }

    @Test
    fun `accent color lifts on dark OLED background and produces readable onAccent`() {
        val lifted = ThemeEngine.deriveReadableAccent("#1D3B32", "#000000", isDark = true)
        assertTrue(ThemeEngine.contrastRatio(lifted, "#000000") >= 3.0)
        val onAccent = ThemeEngine.deriveOnAccent(lifted)
        assertTrue(ThemeEngine.contrastRatio(onAccent, lifted) >= 4.5)

        val darkened = ThemeEngine.deriveReadableAccent("#D8E5DD", "#FFFFFF", isDark = false)
        assertTrue(ThemeEngine.contrastRatio(darkened, "#FFFFFF") >= 3.0)
    }

    @Test
    fun `HSV and HEX roundtrip cleanly and normalizeHex validates strict 6-digit hex`() {
        val samples = listOf("#356859", "#F5EEDC", "#142236", "#B3643E", "#FFFFFF", "#000000")
        for (hex in samples) {
            val hsv = ThemeEngine.hexToHsv(hex)
            val back = ThemeEngine.hsvToHex(hsv.h, hsv.s, hsv.v)
            val orig = ThemeEngine.hexToRgb(hex)
            val conv = ThemeEngine.hexToRgb(back)
            assertTrue(abs(orig.r - conv.r) <= 2)
            assertTrue(abs(orig.g - conv.g) <= 2)
            assertTrue(abs(orig.b - conv.b) <= 2)
        }
        assertEquals("#356859", ThemeEngine.normalizeHex("356859"))
        assertEquals("#ABCDEF", ThemeEngine.normalizeHex("#abcdef"))
        assertNull(ThemeEngine.normalizeHex("#abc"))
        assertNull(ThemeEngine.normalizeHex("invalid"))
        assertNull(ThemeEngine.normalizeHex(""))
    }

    @Test
    fun `bgApplyGlobal false isolates custom bg and texture to reader while keeping accent global`() {
        val input = AppearanceInput(
            theme = ThemeMode.CUSTOM,
            customBgColor = "#142236",
            accentColor = "#B3643E",
            bgTexture = BgTexture.PARCHMENT,
            bgApplyGlobal = false
        )
        val reader = ThemeEngine.resolvePaletteHex(input, forReader = true)
        val shell = ThemeEngine.resolvePaletteHex(input, forReader = false)

        assertEquals("#142236", reader.background)
        assertEquals(BgTexture.PARCHMENT, reader.effectiveTexture)
        assertEquals("#121214", shell.background)
        assertEquals(BgTexture.NONE, shell.effectiveTexture)
        assertTrue(shell.isDark)
        assertEquals(ThemeEngine.deriveReadableAccent("#B3643E", "#121214", true), shell.accent)
    }

    @Test
    fun `custom theme slots enforce max 6 limit, overwrite, delete and handle malformed JSON`() {
        assertEquals(emptyList<CustomThemePreset>(), ThemeEngine.parseCustomThemesJson("broken-json"))
        assertEquals(emptyList<CustomThemePreset>(), ThemeEngine.parseCustomThemesJson("""[{"bgHex":"bad"}]"""))

        var list = emptyList<CustomThemePreset>()
        for (i in 1..8) {
            list = ThemeEngine.upsertCustomTheme(
                list = list,
                name = if (i == 2) "" else "方案$i",
                bgHex = "#F5EEDC",
                accentHex = "#356859",
                texture = BgTexture.PAPER
            )
        }
        assertEquals(MAX_CUSTOM_THEMES, list.size)
        assertEquals("自定义方案 2", list[1].name)

        val updated = ThemeEngine.upsertCustomTheme(
            list = list,
            id = list[0].id,
            name = "夜读蓝",
            bgHex = "#142236",
            texture = BgTexture.PARCHMENT
        )
        assertEquals(MAX_CUSTOM_THEMES, updated.size)
        assertEquals("夜读蓝", updated[0].name)
        assertEquals("#142236", updated[0].bgHex)

        val afterDel = ThemeEngine.deleteCustomTheme(updated, updated[0].id)
        assertEquals(MAX_CUSTOM_THEMES - 1, afterDel.size)

        val json = ThemeEngine.serializeCustomThemes(afterDel)
        assertEquals(afterDel, ThemeEngine.parseCustomThemesJson(json))
    }

    @Test
    fun `toggleQuickDayNight switches smoothly between light and dark families and guards custom polarity`() {
        assertEquals(ThemeMode.NIGHT, ThemeEngine.toggleQuickDayNight(AppearanceInput(theme = ThemeMode.BAMBOO)))
        assertEquals(ThemeMode.DAY, ThemeEngine.toggleQuickDayNight(AppearanceInput(theme = ThemeMode.OLED)))
        assertEquals(
            ThemeMode.DAY,
            ThemeEngine.toggleQuickDayNight(AppearanceInput(theme = ThemeMode.CUSTOM, customBgColor = "#142236"))
        )
        assertEquals(
            ThemeMode.NIGHT,
            ThemeEngine.toggleQuickDayNight(
                AppearanceInput(theme = ThemeMode.CUSTOM, customBgColor = "#FAF6EC"),
                lastLight = ThemeMode.DAY,
                lastDark = ThemeMode.CUSTOM
            )
        )
        assertEquals(
            ThemeMode.DAY,
            ThemeEngine.toggleQuickDayNight(
                AppearanceInput(theme = ThemeMode.CUSTOM, customBgColor = "#142236"),
                lastLight = ThemeMode.CUSTOM,
                lastDark = ThemeMode.NIGHT
            )
        )
        assertEquals(
            ThemeMode.NIGHT,
            ThemeEngine.toggleQuickDayNight(
                AppearanceInput(theme = ThemeMode.DAY, customBgColor = "#FAF6EC"),
                lastLight = ThemeMode.DAY,
                lastDark = ThemeMode.CUSTOM
            )
        )
        assertEquals(
            ThemeMode.CUSTOM,
            ThemeEngine.toggleQuickDayNight(
                AppearanceInput(theme = ThemeMode.DAY, customBgColor = "#142236"),
                lastLight = ThemeMode.DAY,
                lastDark = ThemeMode.CUSTOM
            )
        )
    }

    @Test
    fun `isCustomThemeActive compares all four fields strictly`() {
        val slotA = CustomThemePreset(
            id = "ct_1",
            name = "靛夜琥珀",
            bgHex = "#141A24",
            textHex = "",
            accentHex = "#8E6B32",
            texture = BgTexture.PARCHMENT
        )
        val slotB = CustomThemePreset(
            id = "ct_2",
            name = "靛夜素净",
            bgHex = "#141A24",
            textHex = "",
            accentHex = "#3B5F8A",
            texture = BgTexture.NONE
        )
        val input = AppearanceInput(
            theme = ThemeMode.CUSTOM,
            customBgColor = "#141a24",
            customTextColor = "",
            accentColor = "#8e6b32",
            bgTexture = BgTexture.PARCHMENT
        )
        assertTrue(ThemeEngine.isCustomThemeActive(input, slotA))
        assertFalse(ThemeEngine.isCustomThemeActive(input, slotB))
        assertFalse(ThemeEngine.isCustomThemeActive(input.copy(bgTexture = BgTexture.PAPER), slotA))
        assertFalse(ThemeEngine.isCustomThemeActive(input.copy(customTextColor = "#DDE4DF"), slotA))
        assertFalse(ThemeEngine.isCustomThemeActive(input.copy(theme = ThemeMode.NIGHT), slotA))
    }

    @Test
    fun `1_2_0 core monochrome themes have zero green defaults and exact surface and hairline tokens`() {
        val forbiddenGreens = setOf("#356859", "#285447", "#E7F0EC", "#EEF5F1", "#DBE9E2", "#8FC4AE", "#647650", "#F4F6F5", "#EEF1EF")

        val day = ThemeEngine.resolvePaletteHex(AppearanceInput(theme = ThemeMode.DAY), forReader = false)
        assertEquals("#FFFFFF", day.background)
        assertEquals("#0F0F10", day.text)
        assertEquals("#111111", day.accent)
        assertEquals("#FFFFFF", day.onAccent)
        assertEquals("#F6F6F8", day.surface)
        assertEquals("#E8E8EC", day.line)
        assertEquals("#6E6E73", day.secondary)

        val night = ThemeEngine.resolvePaletteHex(AppearanceInput(theme = ThemeMode.NIGHT), forReader = false)
        assertEquals("#121214", night.background)
        assertEquals("#F5F5F7", night.text)
        assertEquals("#F5F5F7", night.accent)
        assertEquals("#111111", night.onAccent)
        assertEquals("#1A1A1D", night.surface)
        assertEquals("#242428", night.line)
        assertEquals("#98989F", night.secondary)

        val sepia = ThemeEngine.resolvePaletteHex(AppearanceInput(theme = ThemeMode.EYE), forReader = true)
        assertEquals("#F7F2E7", sepia.background)
        assertEquals("#1F1D18", sepia.text)
        assertEquals("#1F1D18", sepia.accent)
        assertEquals("#F7F2E7", sepia.onAccent)
        assertEquals("#EFE8D9", sepia.surface)
        assertEquals("#E0D7C5", sepia.line)

        val oled = ThemeEngine.resolvePaletteHex(AppearanceInput(theme = ThemeMode.OLED), forReader = true)
        assertEquals("#000000", oled.background)
        assertEquals("#EAEAEF", oled.text)
        assertEquals("#FFFFFF", oled.accent)
        assertEquals("#000000", oled.onAccent)
        assertEquals("#111113", oled.surface)
        assertEquals("#1E1E22", oled.line)

        assertEquals("炭墨黑", ThemeEngine.ACCENT_PRESETS.first().name)
        assertEquals("#111111", ThemeEngine.ACCENT_PRESETS.first().hex)
        assertEquals(setOf(ThemeMode.DAY, ThemeMode.EYE, ThemeMode.NIGHT, ThemeMode.OLED), ThemeEngine.CORE_MODES)

        for (pal in listOf(day, night, sepia, oled)) {
            val allHex = listOf(pal.background, pal.text, pal.secondary, pal.surface, pal.canvas, pal.line, pal.accent, pal.accentSoft, pal.onAccent)
            for (h in allHex) {
                assertFalse("unexpected green residue $h", h in forbiddenGreens)
            }
        }
    }

    @Test
    fun `libraryViewMode normalization preserves grid default and supports list mode`() {
        assertEquals("grid", normalizeLibraryViewMode(null))
        assertEquals("grid", normalizeLibraryViewMode(""))
        assertEquals("grid", normalizeLibraryViewMode("grid"))
        assertEquals("grid", normalizeLibraryViewMode("unknown"))
        assertEquals("list", normalizeLibraryViewMode("list"))
        assertEquals("list", normalizeLibraryViewMode("LIST"))
    }

    @Test
    fun `settings slider track segments always leave hollow gap around knob`() {
        val w = 24f
        val padX = w * 0.14f
        val knobR = w * 0.135f
        for (progress in listOf(0f, 0.5f, 1f)) {
            val shift = w * 0.14f * progress
            for (knobX in listOf(w * 0.36f + shift, w * 0.64f - shift)) {
                val seg = computeSliderTrackSegments(padX, w, knobX, knobR)
                assertTrue("left segment exists for knobX=$knobX", seg.leftEnd != null)
                assertTrue("right segment exists for knobX=$knobX", seg.rightStart != null)
                assertEquals(knobX - knobR, seg.leftEnd!!, 1e-4f)
                assertEquals(knobX + knobR, seg.rightStart!!, 1e-4f)
                assertTrue("track gap equals knob diameter", (seg.rightStart!! - seg.leftEnd!!) >= knobR * 2f - 1e-4f)
            }
        }
    }
}
