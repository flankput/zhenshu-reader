package com.yueye.reader.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import com.yueye.reader.core.BlockKind

/**
 * 轻量 Markdown 行内样式解析器与中文首行缩进判定：
 * 支持 ***粗斜***、**粗体**、*斜体*、~~删除线~~、`行内代码`、[文字](链接) 与反斜杠反转义。
 */
object MarkdownInlineParser {
    private val inlineToken = Regex(
        """\\([\\`*_\[\]<>!#~])|\*\*\*([^*]+?)\*\*\*|\*\*([^*]+?)\*\*|\*([^*]+?)\*|~~([^~]+?)~~|`([^`]+?)`|\[([^\]]+?)\]\(([^)]+?)\)"""
    )
    private val unescapeRegex = Regex("""\\([\\`*_\[\]<>!#~])""")
    private val leadingListPattern = Regex("""^(?:[-*+•·●▪]\s+|\d+[.、)）]\s+|「|“|——)""")

    fun unescape(text: String): String = unescapeRegex.replace(text) { it.groupValues[1] }

    fun stripQuotePrefix(text: String): String =
        text.lines().joinToString("\n") { it.replaceFirst(Regex("""^\s*>\s?"""), "") }.trim()

    fun stripListPrefix(text: String): String =
        text.trim().replaceFirst(Regex("""^\s*[-*+]\s+"""), "")

    fun shouldApplyFirstLineIndent(
        text: String,
        kind: BlockKind,
        enabled: Boolean,
        isFirstSlice: Boolean = true
    ): Boolean {
        if (!enabled || !isFirstSlice || kind != BlockKind.PARAGRAPH) return false
        if (text.isBlank()) return false
        if (text.startsWith("\u3000") || text.startsWith("  ") || text.startsWith("\t")) return false
        val trimmed = text.trimStart()
        if (leadingListPattern.containsMatchIn(trimmed)) return false
        return true
    }

    fun parse(
        raw: String,
        accentColor: Color,
        codeBackground: Color
    ): AnnotatedString = buildAnnotatedString {
        var cursor = 0
        for (match in inlineToken.findAll(raw)) {
            val start = match.range.first
            if (start > cursor) {
                append(unescape(raw.substring(cursor, start)))
            }
            val escaped = match.groups[1]?.value
            val boldItalic = match.groups[2]?.value
            val bold = match.groups[3]?.value
            val italic = match.groups[4]?.value
            val strike = match.groups[5]?.value
            val code = match.groups[6]?.value
            val linkLabel = match.groups[7]?.value

            when {
                escaped != null -> append(escaped)
                boldItalic != null -> withStyle(SpanStyle(fontWeight = FontWeight.Bold, fontStyle = FontStyle.Italic)) {
                    append(unescape(boldItalic))
                }
                bold != null -> withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
                    append(unescape(bold))
                }
                italic != null -> withStyle(SpanStyle(fontStyle = FontStyle.Italic)) {
                    append(unescape(italic))
                }
                strike != null -> withStyle(SpanStyle(textDecoration = TextDecoration.LineThrough)) {
                    append(unescape(strike))
                }
                code != null -> withStyle(SpanStyle(fontFamily = FontFamily.Monospace, background = codeBackground)) {
                    append(code)
                }
                linkLabel != null -> withStyle(SpanStyle(color = accentColor, textDecoration = TextDecoration.Underline)) {
                    append(unescape(linkLabel))
                }
            }
            cursor = match.range.last + 1
        }
        if (cursor < raw.length) {
            append(unescape(raw.substring(cursor)))
        }
    }
}
