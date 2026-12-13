package com.yueye.reader.ui

import androidx.compose.ui.graphics.Color
import com.yueye.reader.core.BlockKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkdownInlineParserTest {
    @Test fun `parses inline bold italic strike code link and unescapes backslashes`() {
        val raw = """这是**粗体**、*斜体*、~~删除~~、`代码`、[链接](https://example.com)与\*转义\*。"""
        val annotated = MarkdownInlineParser.parse(raw, Color.Blue, Color.LightGray)
        assertEquals("这是粗体、斜体、删除、代码、链接与*转义*。", annotated.text)
        assertTrue(annotated.spanStyles.size >= 5)
    }

    @Test fun `shouldApplyFirstLineIndent skips non-paragraph and pre-indented or list lines`() {
        assertTrue(MarkdownInlineParser.shouldApplyFirstLineIndent("正常中文自然段。", BlockKind.PARAGRAPH, enabled = true, isFirstSlice = true))
        assertFalse(MarkdownInlineParser.shouldApplyFirstLineIndent("正常中文自然段。", BlockKind.PARAGRAPH, enabled = false, isFirstSlice = true))
        assertFalse(MarkdownInlineParser.shouldApplyFirstLineIndent("正常中文自然段。", BlockKind.PARAGRAPH, enabled = true, isFirstSlice = false))
        assertFalse(MarkdownInlineParser.shouldApplyFirstLineIndent("\u3000\u3000自带缩进。", BlockKind.PARAGRAPH, enabled = true, isFirstSlice = true))
        assertFalse(MarkdownInlineParser.shouldApplyFirstLineIndent("  空格缩进。", BlockKind.PARAGRAPH, enabled = true, isFirstSlice = true))
        assertFalse(MarkdownInlineParser.shouldApplyFirstLineIndent("1. 编号列表", BlockKind.PARAGRAPH, enabled = true, isFirstSlice = true))
        assertFalse(MarkdownInlineParser.shouldApplyFirstLineIndent("引用文本", BlockKind.QUOTE, enabled = true, isFirstSlice = true))
        assertFalse(MarkdownInlineParser.shouldApplyFirstLineIndent("小节标题", BlockKind.SUBHEADING, enabled = true, isFirstSlice = true))
    }
}
