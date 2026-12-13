package com.yueye.reader.ui

import android.content.Context
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.sp
import androidx.core.content.edit

internal fun canDecreaseFontSize(fontSize: Int): Boolean = fontSize > 14
internal fun canIncreaseFontSize(fontSize: Int): Boolean = fontSize < 30
internal fun canDecreaseLineSpacing(lineSpacing: Float): Boolean = lineSpacing > 1.31f
internal fun canIncreaseLineSpacing(lineSpacing: Float): Boolean = lineSpacing < 2.49f
internal fun canDecreaseParagraphSpacing(dp: Int): Boolean = dp > 4
internal fun canIncreaseParagraphSpacing(dp: Int): Boolean = dp < 28

internal val HORIZONTAL_MARGIN_PRESETS = listOf(16, 22, 30)

internal fun normalizeHorizontalMargin(dp: Int): Int =
    HORIZONTAL_MARGIN_PRESETS.minByOrNull { kotlin.math.abs(it - dp) } ?: 22

internal fun normalizeFontFamily(value: String): String =
    if (value.equals("serif", ignoreCase = true)) "serif" else "sans"

internal fun normalizeLibraryViewMode(value: String?): String =
    if (value.equals("list", ignoreCase = true)) "list" else "grid"

class ReaderSettings(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("reader", Context.MODE_PRIVATE)
    var fontSize by mutableIntStateOf(prefs.getInt("fontSize", 18))
        private set
    var lineSpacing by mutableFloatStateOf(prefs.getFloat("lineSpacing", 1.8f))
        private set
    var theme by mutableStateOf(
        runCatching { ThemeMode.valueOf(prefs.getString("theme", "DAY") ?: "DAY") }
            .getOrElse { ThemeEngine.wireToThemeMode(prefs.getString("theme", "light")) }
    )
        private set
    var keepAwake by mutableStateOf(prefs.getBoolean("keepAwake", true))
        private set
    var scrollMode by mutableStateOf(prefs.getBoolean("scrollMode", false))
        private set
    var firstLineIndent by mutableStateOf(prefs.getBoolean("firstLineIndent", true))
        private set
    var paragraphSpacingDp by mutableIntStateOf(prefs.getInt("paragraphSpacingDp", 12).coerceIn(4, 28))
        private set
    var horizontalMarginDp by mutableIntStateOf(normalizeHorizontalMargin(prefs.getInt("horizontalMarginDp", 22)))
        private set
    var fontFamily by mutableStateOf(normalizeFontFamily(prefs.getString("fontFamily", "sans") ?: "sans"))
        private set
    var volumeKeyPaging by mutableStateOf(prefs.getBoolean("volumeKeyPaging", true))
        private set
    var immersiveMode by mutableStateOf(prefs.getBoolean("immersiveMode", true))
        private set

    // 1.1.0 多元主题、自由配色、程序化纸纹与按键图标系统
    var accentColor by mutableStateOf(ThemeEngine.normalizeHex(prefs.getString("accentColor", "")) ?: "")
        private set
    var customBgColor by mutableStateOf(ThemeEngine.normalizeHex(prefs.getString("customBgColor", "")) ?: "")
        private set
    var customTextColor by mutableStateOf(ThemeEngine.normalizeHex(prefs.getString("customTextColor", "")) ?: "")
        private set
    var bgTexture by mutableStateOf(ThemeEngine.parseBgTexture(prefs.getString("bgTexture", "none")))
        private set
    var bgApplyGlobal by mutableStateOf(prefs.getBoolean("bgApplyGlobal", true))
        private set
    var iconStyle by mutableStateOf(ThemeEngine.parseIconStyle(prefs.getString("iconStyle", "outlined")))
        private set
    var buttonStyle by mutableStateOf(ThemeEngine.parseButtonStyle(prefs.getString("buttonStyle", "soft")))
        private set
    var iconTintMode by mutableStateOf(ThemeEngine.parseIconTintMode(prefs.getString("iconTintMode", "neutral")))
        private set
    var customThemes by mutableStateOf(ThemeEngine.parseCustomThemesJson(prefs.getString("customThemesJson", "[]")))
        private set

    // 1.2.0 书库视图模式（grid 画廊 / list 清单）
    var libraryViewMode by mutableStateOf(normalizeLibraryViewMode(prefs.getString("libraryViewMode", "grid")))
        private set

    // 1.5.0 / 1.7.0 离线听书（0.5x..2.5x 语速 + 0.7x..1.4x 音调）与阅读器独立亮度（-1f 表示跟随系统，0.05f..1.0f 为独立亮度）
    var ttsSpeechRate by mutableFloatStateOf(prefs.getFloat("ttsSpeechRate", 1.0f).coerceIn(0.5f, 2.5f))
        private set
    var ttsPitch by mutableFloatStateOf(prefs.getFloat("ttsPitch", 1.0f).coerceIn(0.7f, 1.4f))
        private set
    var ttsVoiceName by mutableStateOf(prefs.getString("ttsVoiceName", "") ?: "")
        private set
    var readerBrightness by mutableFloatStateOf(
        prefs.getFloat("readerBrightness", -1f).let { if (it < 0f) -1f else it.coerceIn(0.05f, 1.0f) }
    )
        private set

    var updatedAt by mutableLongStateOf(prefs.getLong("settingsUpdatedAt", 0L))
        private set
    var onLocalChange: (() -> Unit)? = null

    val customThemesJson: String
        get() = ThemeEngine.serializeCustomThemes(customThemes)

    fun appearanceInput(): AppearanceInput = AppearanceInput(
        theme = theme,
        accentColor = accentColor,
        customBgColor = customBgColor,
        customTextColor = customTextColor,
        bgTexture = bgTexture,
        bgApplyGlobal = bgApplyGlobal,
        iconStyle = iconStyle,
        buttonStyle = buttonStyle,
        iconTintMode = iconTintMode
    )

    private val cachedUiPalette by derivedStateOf {
        ThemeEngine.resolvePalette(appearanceInput(), forReader = false)
    }

    private val cachedReaderPalette by derivedStateOf {
        ThemeEngine.resolvePalette(appearanceInput(), forReader = true)
    }

    private val cachedBodyStyle by derivedStateOf {
        TextStyle(
            fontSize = fontSize.sp,
            lineHeight = (fontSize * lineSpacing).sp,
            color = cachedReaderPalette.text,
            fontFamily = composeFontFamily()
        )
    }

    fun palette(forReader: Boolean): ResolvedPalette =
        if (forReader) cachedReaderPalette else cachedUiPalette

    private fun markLocalChanged() {
        val now = System.currentTimeMillis()
        updatedAt = now
        prefs.edit { putLong("settingsUpdatedAt", now) }
        onLocalChange?.invoke()
    }

    fun font(delta: Int) {
        fontSize = (fontSize + delta).coerceIn(14, 30)
        prefs.edit { putInt("fontSize", fontSize) }
        markLocalChanged()
    }

    fun spacing(delta: Float) {
        val next = ((lineSpacing + delta) * 10f).let { kotlin.math.round(it) / 10f }.coerceIn(1.3f, 2.5f)
        lineSpacing = next
        prefs.edit { putFloat("lineSpacing", lineSpacing) }
        markLocalChanged()
    }

    fun updateTheme(value: ThemeMode) {
        theme = value
        prefs.edit { putString("theme", value.name) }
        markLocalChanged()
    }

    fun updateAccentColor(hex: String) {
        val clean = if (hex.isBlank()) "" else (ThemeEngine.normalizeHex(hex) ?: return)
        accentColor = clean
        prefs.edit { putString("accentColor", clean) }
        markLocalChanged()
    }

    fun updateCustomBgColor(hex: String) {
        val clean = ThemeEngine.normalizeHex(hex) ?: return
        theme = ThemeMode.CUSTOM
        customBgColor = clean
        prefs.edit {
            putString("theme", ThemeMode.CUSTOM.name)
            putString("customBgColor", clean)
        }
        markLocalChanged()
    }

    fun updateCustomTextColor(hex: String) {
        val clean = if (hex.isBlank()) "" else (ThemeEngine.normalizeHex(hex) ?: return)
        if (clean.isNotEmpty() && theme != ThemeMode.CUSTOM) {
            val activeBg = palette(forReader = true).hex.background
            theme = ThemeMode.CUSTOM
            customBgColor = activeBg
            prefs.edit {
                putString("theme", ThemeMode.CUSTOM.name)
                putString("customBgColor", activeBg)
            }
        }
        customTextColor = clean
        prefs.edit { putString("customTextColor", clean) }
        markLocalChanged()
    }

    fun updateBgTexture(value: BgTexture) {
        bgTexture = value
        prefs.edit { putString("bgTexture", value.wireKey) }
        markLocalChanged()
    }

    fun updateBgApplyGlobal(value: Boolean) {
        bgApplyGlobal = value
        prefs.edit { putBoolean("bgApplyGlobal", value) }
        markLocalChanged()
    }

    fun updateIconStyle(value: IconStyle) {
        iconStyle = value
        prefs.edit { putString("iconStyle", value.wireKey) }
        markLocalChanged()
    }

    fun updateButtonStyle(value: ButtonStyle) {
        buttonStyle = value
        prefs.edit { putString("buttonStyle", value.wireKey) }
        markLocalChanged()
    }

    fun updateIconTintMode(value: IconTintMode) {
        iconTintMode = value
        prefs.edit { putString("iconTintMode", value.wireKey) }
        markLocalChanged()
    }

    fun saveCustomTheme(id: String? = null, name: String = "") {
        val activeBg = if (theme == ThemeMode.CUSTOM) {
            ThemeEngine.normalizeHex(customBgColor) ?: DEFAULT_CUSTOM_BG
        } else {
            palette(forReader = true).hex.background
        }
        val next = ThemeEngine.upsertCustomTheme(
            list = customThemes,
            id = id,
            name = name,
            bgHex = activeBg,
            textHex = customTextColor,
            accentHex = accentColor,
            texture = bgTexture
        )
        theme = ThemeMode.CUSTOM
        customBgColor = activeBg
        customThemes = next
        prefs.edit {
            putString("theme", ThemeMode.CUSTOM.name)
            putString("customBgColor", activeBg)
            putString("customThemesJson", ThemeEngine.serializeCustomThemes(next))
        }
        markLocalChanged()
    }

    fun applyCustomTheme(slot: CustomThemePreset) {
        theme = ThemeMode.CUSTOM
        customBgColor = slot.bgHex
        customTextColor = slot.textHex
        accentColor = slot.accentHex
        bgTexture = slot.texture
        prefs.edit {
            putString("theme", ThemeMode.CUSTOM.name)
            putString("customBgColor", slot.bgHex)
            putString("customTextColor", slot.textHex)
            putString("accentColor", slot.accentHex)
            putString("bgTexture", slot.texture.wireKey)
        }
        markLocalChanged()
    }

    fun deleteCustomTheme(id: String) {
        val next = ThemeEngine.deleteCustomTheme(customThemes, id)
        customThemes = next
        prefs.edit { putString("customThemesJson", ThemeEngine.serializeCustomThemes(next)) }
        markLocalChanged()
    }

    fun setAwake(value: Boolean) {
        keepAwake = value
        prefs.edit { putBoolean("keepAwake", value) }
        markLocalChanged()
    }

    fun updateScrollMode(value: Boolean) {
        scrollMode = value
        prefs.edit { putBoolean("scrollMode", value) }
        markLocalChanged()
    }

    fun updateFirstLineIndent(value: Boolean) {
        firstLineIndent = value
        prefs.edit { putBoolean("firstLineIndent", value) }
        markLocalChanged()
    }

    fun paragraphSpacing(delta: Int) {
        paragraphSpacingDp = (paragraphSpacingDp + delta).coerceIn(4, 28)
        prefs.edit { putInt("paragraphSpacingDp", paragraphSpacingDp) }
        markLocalChanged()
    }

    fun updateHorizontalMargin(dp: Int) {
        val normalized = normalizeHorizontalMargin(dp)
        horizontalMarginDp = normalized
        prefs.edit { putInt("horizontalMarginDp", normalized) }
        markLocalChanged()
    }

    fun updateFontFamily(value: String) {
        val normalized = normalizeFontFamily(value)
        fontFamily = normalized
        prefs.edit { putString("fontFamily", normalized) }
        markLocalChanged()
    }

    fun updateVolumeKeyPaging(value: Boolean) {
        volumeKeyPaging = value
        prefs.edit { putBoolean("volumeKeyPaging", value) }
        markLocalChanged()
    }

    fun updateImmersiveMode(value: Boolean) {
        immersiveMode = value
        prefs.edit { putBoolean("immersiveMode", value) }
        markLocalChanged()
    }

    fun updateLibraryViewMode(mode: String) {
        val normalized = normalizeLibraryViewMode(mode)
        libraryViewMode = normalized
        prefs.edit { putString("libraryViewMode", normalized) }
    }

    fun updateTtsSpeechRate(rate: Float) {
        val normalized = (kotlin.math.round(rate * 10f) / 10f).coerceIn(0.5f, 2.5f)
        ttsSpeechRate = normalized
        prefs.edit { putFloat("ttsSpeechRate", normalized) }
    }

    fun updateTtsPitch(pitch: Float) {
        val normalized = (kotlin.math.round(pitch * 10f) / 10f).coerceIn(0.7f, 1.4f)
        ttsPitch = normalized
        prefs.edit { putFloat("ttsPitch", normalized) }
    }

    fun updateTtsVoiceName(name: String) {
        ttsVoiceName = name
        prefs.edit { putString("ttsVoiceName", name) }
    }

    fun updateReaderBrightness(value: Float) {
        val normalized = if (value < 0f) -1f else value.coerceIn(0.05f, 1.0f)
        readerBrightness = normalized
        prefs.edit { putFloat("readerBrightness", normalized) }
    }

    fun applyRemote(
        fontSize: Int,
        lineSpacing: Float,
        theme: ThemeMode,
        scrollMode: Boolean,
        keepAwake: Boolean,
        firstLineIndent: Boolean = this.firstLineIndent,
        paragraphSpacingDp: Int = this.paragraphSpacingDp,
        horizontalMarginDp: Int = this.horizontalMarginDp,
        fontFamily: String = this.fontFamily,
        accentColor: String? = null,
        customBgColor: String? = null,
        customTextColor: String? = null,
        bgTexture: String? = null,
        bgApplyGlobal: Boolean? = null,
        iconStyle: String? = null,
        buttonStyle: String? = null,
        iconTintMode: String? = null,
        customThemesJson: String? = null,
        remoteUpdatedAt: Long
    ) {
        if (remoteUpdatedAt <= updatedAt) return
        this.fontSize = fontSize.coerceIn(14, 30)
        this.lineSpacing = (kotlin.math.round(lineSpacing * 10f) / 10f).coerceIn(1.3f, 2.5f)
        this.theme = theme
        this.scrollMode = scrollMode
        this.keepAwake = keepAwake
        this.firstLineIndent = firstLineIndent
        this.paragraphSpacingDp = paragraphSpacingDp.coerceIn(4, 28)
        this.horizontalMarginDp = normalizeHorizontalMargin(horizontalMarginDp)
        this.fontFamily = normalizeFontFamily(fontFamily)
        if (accentColor != null) this.accentColor = ThemeEngine.normalizeHex(accentColor) ?: ""
        if (customBgColor != null) this.customBgColor = ThemeEngine.normalizeHex(customBgColor) ?: ""
        if (customTextColor != null) this.customTextColor = ThemeEngine.normalizeHex(customTextColor) ?: ""
        if (bgTexture != null) this.bgTexture = ThemeEngine.parseBgTexture(bgTexture)
        if (bgApplyGlobal != null) this.bgApplyGlobal = bgApplyGlobal
        if (iconStyle != null) this.iconStyle = ThemeEngine.parseIconStyle(iconStyle)
        if (buttonStyle != null) this.buttonStyle = ThemeEngine.parseButtonStyle(buttonStyle)
        if (iconTintMode != null) this.iconTintMode = ThemeEngine.parseIconTintMode(iconTintMode)
        if (customThemesJson != null) this.customThemes = ThemeEngine.parseCustomThemesJson(customThemesJson)
        this.updatedAt = remoteUpdatedAt
        prefs.edit {
            putInt("fontSize", this@ReaderSettings.fontSize)
            putFloat("lineSpacing", this@ReaderSettings.lineSpacing)
            putString("theme", this@ReaderSettings.theme.name)
            putBoolean("keepAwake", this@ReaderSettings.keepAwake)
            putBoolean("scrollMode", this@ReaderSettings.scrollMode)
            putBoolean("firstLineIndent", this@ReaderSettings.firstLineIndent)
            putInt("paragraphSpacingDp", this@ReaderSettings.paragraphSpacingDp)
            putInt("horizontalMarginDp", this@ReaderSettings.horizontalMarginDp)
            putString("fontFamily", this@ReaderSettings.fontFamily)
            putString("accentColor", this@ReaderSettings.accentColor)
            putString("customBgColor", this@ReaderSettings.customBgColor)
            putString("customTextColor", this@ReaderSettings.customTextColor)
            putString("bgTexture", this@ReaderSettings.bgTexture.wireKey)
            putBoolean("bgApplyGlobal", this@ReaderSettings.bgApplyGlobal)
            putString("iconStyle", this@ReaderSettings.iconStyle.wireKey)
            putString("buttonStyle", this@ReaderSettings.buttonStyle.wireKey)
            putString("iconTintMode", this@ReaderSettings.iconTintMode.wireKey)
            putString("customThemesJson", ThemeEngine.serializeCustomThemes(this@ReaderSettings.customThemes))
            putLong("settingsUpdatedAt", remoteUpdatedAt)
        }
    }

    fun reset() {
        fontSize = 18
        lineSpacing = 1.8f
        theme = ThemeMode.DAY
        keepAwake = true
        scrollMode = false
        firstLineIndent = true
        paragraphSpacingDp = 12
        horizontalMarginDp = 22
        fontFamily = "sans"
        volumeKeyPaging = true
        immersiveMode = true
        accentColor = ""
        customBgColor = ""
        customTextColor = ""
        bgTexture = BgTexture.NONE
        bgApplyGlobal = true
        iconStyle = IconStyle.OUTLINED
        buttonStyle = ButtonStyle.SOFT
        iconTintMode = IconTintMode.NEUTRAL
        val now = System.currentTimeMillis()
        updatedAt = now
        prefs.edit {
            putInt("fontSize", 18)
            putFloat("lineSpacing", 1.8f)
            putString("theme", ThemeMode.DAY.name)
            putBoolean("keepAwake", true)
            putBoolean("scrollMode", false)
            putBoolean("firstLineIndent", true)
            putInt("paragraphSpacingDp", 12)
            putInt("horizontalMarginDp", 22)
            putString("fontFamily", "sans")
            putBoolean("volumeKeyPaging", true)
            putBoolean("immersiveMode", true)
            putString("accentColor", "")
            putString("customBgColor", "")
            putString("customTextColor", "")
            putString("bgTexture", BgTexture.NONE.wireKey)
            putBoolean("bgApplyGlobal", true)
            putString("iconStyle", IconStyle.OUTLINED.wireKey)
            putString("buttonStyle", ButtonStyle.SOFT.wireKey)
            putString("iconTintMode", IconTintMode.NEUTRAL.wireKey)
            putLong("settingsUpdatedAt", now)
        }
        onLocalChange?.invoke()
    }

    fun composeFontFamily(): FontFamily =
        if (fontFamily == "serif") FontFamily.Serif else FontFamily.SansSerif

    fun bodyStyle(): TextStyle = cachedBodyStyle
}
