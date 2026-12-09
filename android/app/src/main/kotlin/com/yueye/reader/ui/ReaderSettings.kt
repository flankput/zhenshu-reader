package com.yueye.reader.ui

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.sp

enum class ThemeMode { DAY, EYE, NIGHT }
data class ReaderColors(val background: Color, val text: Color, val secondary: Color, val surface: Color, val accent: Color)
fun colorsFor(mode: ThemeMode) = when (mode) {
    ThemeMode.DAY -> ReaderColors(Color.White, Color(0xFF18221D), Color(0xFF63736B), Color(0xFFEEF5F1), Color(0xFF356859))
    ThemeMode.EYE -> ReaderColors(Color(0xFFF5EEDC), Color(0xFF2B2A23), Color(0xFF6E6A59), Color(0xFFEAE2CC), Color(0xFF356859))
    ThemeMode.NIGHT -> ReaderColors(Color(0xFF171A19), Color(0xFFDDE4DF), Color(0xFFA7B3AC), Color(0xFF242A27), Color(0xFF8FC4AE))
}

internal fun canDecreaseFontSize(fontSize: Int): Boolean = fontSize > 14
internal fun canIncreaseFontSize(fontSize: Int): Boolean = fontSize < 30
internal fun canDecreaseLineSpacing(lineSpacing: Float): Boolean = lineSpacing > 1.31f
internal fun canIncreaseLineSpacing(lineSpacing: Float): Boolean = lineSpacing < 2.49f

class ReaderSettings(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("reader", Context.MODE_PRIVATE)
    var fontSize by mutableStateOf(prefs.getInt("fontSize", 18))
        private set
    var lineSpacing by mutableStateOf(prefs.getFloat("lineSpacing", 1.8f))
        private set
    var theme by mutableStateOf(runCatching { ThemeMode.valueOf(prefs.getString("theme", "DAY")!!) }.getOrDefault(ThemeMode.DAY))
        private set
    var keepAwake by mutableStateOf(prefs.getBoolean("keepAwake", true))
        private set
    var scrollMode by mutableStateOf(prefs.getBoolean("scrollMode", false))
        private set

    fun font(delta: Int) {
        fontSize = (fontSize + delta).coerceIn(14, 30)
        prefs.edit().putInt("fontSize", fontSize).apply()
    }

    fun spacing(delta: Float) {
        val next = ((lineSpacing + delta) * 10f).let { kotlin.math.round(it) / 10f }.coerceIn(1.3f, 2.5f)
        lineSpacing = next
        prefs.edit().putFloat("lineSpacing", lineSpacing).apply()
    }

    fun updateTheme(value: ThemeMode) {
        theme = value
        prefs.edit().putString("theme", value.name).apply()
    }

    fun setAwake(value: Boolean) {
        keepAwake = value
        prefs.edit().putBoolean("keepAwake", value).apply()
    }

    fun updateScrollMode(value: Boolean) {
        scrollMode = value
        prefs.edit().putBoolean("scrollMode", value).apply()
    }

    fun reset() {
        fontSize = 18
        lineSpacing = 1.8f
        theme = ThemeMode.DAY
        keepAwake = true
        scrollMode = false
        prefs.edit()
            .putInt("fontSize", 18)
            .putFloat("lineSpacing", 1.8f)
            .putString("theme", ThemeMode.DAY.name)
            .putBoolean("keepAwake", true)
            .putBoolean("scrollMode", false)
            .apply()
    }

    fun bodyStyle() = TextStyle(fontSize = fontSize.sp, lineHeight = (fontSize * lineSpacing).sp, color = colorsFor(theme).text)
}
