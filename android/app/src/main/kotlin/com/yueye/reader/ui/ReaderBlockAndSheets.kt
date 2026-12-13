package com.yueye.reader.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextIndent
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.SubcomposeAsyncImage
import coil.request.ImageRequest
import com.yueye.reader.core.Block
import com.yueye.reader.core.BlockKind
import com.yueye.reader.core.BookSearchEngine
import com.yueye.reader.core.BookSearchResult
import com.yueye.reader.data.Book
import com.yueye.reader.data.HighlightColor
import com.yueye.reader.data.HighlightEntry
import com.yueye.reader.tts.stripMarkdownForSpeech
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File

internal data class SelectedBlockTarget(
    val chapterIndex: Int,
    val localBlockIndex: Int,
    val chapterTitle: String,
    val text: String
)

@Composable
internal fun ReaderBlock(
    chapter: Int,
    block: Block,
    book: Book,
    settings: ReaderSettings,
    colors: ReaderColors,
    isDark: Boolean = false,
    bodyStyle: TextStyle,
    blockCache: BlockTextCache? = null,
    slice: PageSlice? = null,
    skipIfHeadingMatches: String? = null,
    highlight: HighlightEntry? = null,
    isPulsed: Boolean = false,
    isTtsSpeaking: Boolean = false,
    ttsHighlightRange: IntRange? = null,
    ttsRemainingRange: IntRange? = null,
    pagerViewportWidthPx: Float = 0f,
    pagerLeftInRootPx: Float = 0f,
    onBodyTap: (() -> Unit)? = null,
    onBodyZoneTap: ((TapZone) -> Unit)? = null,
    onBodyLongPress: ((String) -> Unit)? = null,
    onNoteBadgeClick: ((String) -> Unit)? = null,
    onImage: (String, String) -> Unit,
    onImageZoneClick: ((TapZone, String, String) -> Unit)? = null
) {
    var text by remember(chapter, block.index, block.start, block.end, blockCache) {
        mutableStateOf(blockCache?.getIfPresent(block) ?: "")
    }
    LaunchedEffect(chapter, book.source(chapter).path, block.index, block.start, block.end, blockCache) {
        if (text.isEmpty() && block.kind != BlockKind.RULE && block.kind != BlockKind.IMAGE) {
            text = blockCache?.getOrLoad(block)
                ?: withContext(Dispatchers.IO) { readerBlockTextOrEmpty(book.source(chapter), block) }
            if (text.isEmpty()) {
                text = READER_BLOCK_READ_ERROR
            }
        }
    }
    val displayText = if (slice != null && text.isNotEmpty()) {
        val start = slice.charStart.coerceIn(0, text.length)
        val end = if (slice.charEnd < 0) text.length else slice.charEnd.coerceIn(start, text.length)
        text.substring(start, end)
    } else {
        text
    }
    val isFirstSlice = slice == null || slice.charStart == 0
    val codeBg = colors.accent.copy(alpha = 0.12f)

    // 搜索跳转脉冲高亮（约 1.2s 自动淡出；仅在 drawBehind 绘制阶段读取，零逐帧重组与零文字回流）
    val pulseAlpha = remember(chapter, block.index) { Animatable(0f) }
    LaunchedEffect(isPulsed) {
        if (isPulsed) {
            pulseAlpha.snapTo(0.30f)
            pulseAlpha.animateTo(0f, animationSpec = tween(durationMillis = 1200))
        } else if (pulseAlpha.value > 0f) {
            pulseAlpha.snapTo(0f)
        }
    }

    val supportsAnnotate = block.kind == BlockKind.PARAGRAPH || block.kind == BlockKind.QUOTE || block.kind == BlockKind.LIST_ITEM
    var blockLeftInRootPx by remember { mutableFloatStateOf(0f) }
    val latestText by rememberUpdatedState(text)
    val latestOnTap by rememberUpdatedState(onBodyTap)
    val latestOnZoneTap by rememberUpdatedState(onBodyZoneTap)
    val latestOnLongPress by rememberUpdatedState(onBodyLongPress)
    val latestPagerW by rememberUpdatedState(pagerViewportWidthPx)
    val latestPagerLeft by rememberUpdatedState(pagerLeftInRootPx)

    val annotateGestureModifier = if (supportsAnnotate && onBodyLongPress != null) {
        Modifier
            .onGloballyPositioned { coords ->
                blockLeftInRootPx = coords.positionInRoot().x
            }
            .pointerInput(chapter, block.index, slice?.charStart ?: 0) {
                detectTapGestures(
                    onTap = { localOffset ->
                        val zoneCb = latestOnZoneTap
                        if (zoneCb != null && latestPagerW > 0f) {
                            val xInPager = (blockLeftInRootPx - latestPagerLeft) + localOffset.x
                            zoneCb(resolveTapZone(xInPager, latestPagerW))
                        } else {
                            latestOnTap?.invoke()
                        }
                    },
                    onLongPress = {
                        val content = latestText.trim()
                        if (content.isNotEmpty() && content != READER_BLOCK_READ_ERROR) {
                            latestOnLongPress?.invoke(content)
                        }
                    }
                )
            }
    } else {
        Modifier
    }

    val highlightBgColor = when {
        highlight != null -> if (isDark) Color(highlight.color.darkBgArgb) else Color(highlight.color.lightBgArgb)
        else -> Color.Transparent
    }
    val ttsReadHighlightColor = colors.accent.copy(alpha = 0.12f)
    val ttsRemainingHighlightColor = colors.accent.copy(alpha = 0.26f)
    val sliceStartOffset = slice?.charStart ?: 0

    @Composable
    fun AnnotatableContainer(content: @Composable () -> Unit) {
        val showWrapper = highlightBgColor != Color.Transparent || (highlight != null && highlight.note.isNotBlank())
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .then(annotateGestureModifier)
                .drawBehind {
                    val a = pulseAlpha.value
                    if (a > 0.005f) {
                        val r = 8.dp.toPx()
                        drawRoundRect(
                            color = colors.accent.copy(alpha = a),
                            cornerRadius = CornerRadius(r, r)
                        )
                    }
                    // 1.7.0 听书左侧提示细线走 drawBehind 绘于页边距区：零水平内缩与零文字回流
                    if (isTtsSpeaking) {
                        val barW = 2.5.dp.toPx()
                        val barX = -8.dp.toPx()
                        val topY = 3.dp.toPx()
                        val barH = (size.height - 8.dp.toPx()).coerceAtLeast(12.dp.toPx())
                        drawRoundRect(
                            color = colors.accent.copy(alpha = 0.78f),
                            topLeft = Offset(barX, topY),
                            size = Size(barW, barH),
                            cornerRadius = CornerRadius(barW, barW)
                        )
                    }
                }
                .then(
                    if (showWrapper) {
                        Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(highlightBgColor)
                    } else {
                        Modifier
                    }
                )
        ) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = if (highlight != null) 6.dp else 0.dp)
            ) {
                content()
            }
            if (highlight != null && highlight.note.isNotBlank() && isFirstSlice) {
                Row(
                    modifier = Modifier
                        .padding(start = 6.dp, end = 6.dp, bottom = 6.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(Color(highlight.color.accentBarArgb).copy(alpha = 0.16f))
                        .clickable { onNoteBadgeClick?.invoke(text) }
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    AppIcon(
                        token = AppIconToken.EDIT_NOTE,
                        contentDescription = "查看批注",
                        size = 13.dp,
                        tint = Color(highlight.color.accentBarArgb),
                        forceNeutral = true
                    )
                    Text(
                        text = highlight.note,
                        fontSize = 11.5.sp,
                        color = colors.text.copy(alpha = 0.85f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }

    when (block.kind) {
        BlockKind.HEADING -> {
            if (skipIfHeadingMatches != null && displayText.trim() == skipIfHeadingMatches.trim()) return
            if (displayText.isNotBlank()) {
                val headingText = remember(displayText) { MarkdownInlineParser.unescape(displayText) }
                Text(
                    headingText,
                    Modifier.padding(top = 16.dp, bottom = 16.dp),
                    style = bodyStyle.copy(fontWeight = FontWeight.Bold, fontSize = (settings.fontSize + 2).sp)
                )
            }
        }
        BlockKind.IMAGE -> {
            val path = block.imagePath
            if (path == null || !File(book.dir, path).isFile) {
                Surface(
                    Modifier.fillMaxWidth().padding(vertical = 12.dp),
                    shape = RoundedCornerShape(8.dp),
                    color = colors.surface
                ) {
                    Text(
                        "⚠ 图片不可用：${block.imageAlt ?: path ?: "未知"}（${path ?: "路径无效"}）",
                        Modifier.padding(16.dp),
                        fontSize = 13.sp,
                        color = colors.secondary
                    )
                }
            } else {
                val altText = block.imageAlt ?: "插图"
                SampledImage(
                    file = File(book.dir, path),
                    alt = altText,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp).clip(RoundedCornerShape(6.dp)),
                    background = colors.background,
                    onClick = if (onImageZoneClick == null) ({ onImage(path, altText) }) else null,
                    onZoneClick = if (onImageZoneClick != null) ({ zone -> onImageZoneClick(zone, path, altText) }) else null
                )
            }
        }
        BlockKind.RULE -> HorizontalDivider(Modifier.padding(vertical = 20.dp), color = colors.text.copy(alpha = 0.15f))
        BlockKind.QUOTE -> {
            val quoteText = remember(displayText) { MarkdownInlineParser.stripQuotePrefix(displayText) }
            if (quoteText.isNotBlank()) {
                val parsedQuote = remember(quoteText, colors.accent, codeBg) {
                    MarkdownInlineParser.parse(quoteText, colors.accent, codeBg)
                }
                val highlightedQuote = remember(parsedQuote, text, displayText, sliceStartOffset, ttsHighlightRange, ttsRemainingRange, ttsReadHighlightColor, ttsRemainingHighlightColor) {
                    applyTtsSentenceHighlight(
                        base = parsedQuote,
                        rawFullText = text,
                        rawDisplayText = displayText,
                        sliceStart = sliceStartOffset,
                        ttsHighlightRange = ttsHighlightRange,
                        highlightColor = ttsReadHighlightColor,
                        ttsRemainingRange = ttsRemainingRange,
                        remainingHighlightColor = ttsRemainingHighlightColor
                    )
                }
                AnnotatableContainer {
                    Surface(color = colors.accent.copy(alpha = 0.08f), modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                        Row(Modifier.fillMaxWidth()) {
                            Box(Modifier.width(3.dp).heightIn(min = 32.dp).background(colors.accent.copy(alpha = 0.7f)))
                            Text(
                                highlightedQuote,
                                Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                style = bodyStyle.copy(color = colors.secondary, lineBreak = LineBreak.Paragraph)
                            )
                        }
                    }
                }
            }
        }
        BlockKind.SUBHEADING -> {
            if (displayText.isNotBlank()) {
                val subheadingText = remember(displayText) { MarkdownInlineParser.unescape(displayText) }
                val highlightedSubheading = remember(subheadingText, text, displayText, sliceStartOffset, ttsHighlightRange, ttsRemainingRange, ttsReadHighlightColor, ttsRemainingHighlightColor) {
                    applyTtsSentenceHighlight(
                        base = AnnotatedString(subheadingText),
                        rawFullText = text,
                        rawDisplayText = displayText,
                        sliceStart = sliceStartOffset,
                        ttsHighlightRange = ttsHighlightRange,
                        highlightColor = ttsReadHighlightColor,
                        ttsRemainingRange = ttsRemainingRange,
                        remainingHighlightColor = ttsRemainingHighlightColor
                    )
                }
                Text(
                    highlightedSubheading,
                    Modifier.padding(top = 14.dp, bottom = 10.dp),
                    style = bodyStyle.copy(fontWeight = FontWeight.Bold, fontSize = (settings.fontSize + 2).sp)
                )
            }
        }
        BlockKind.LIST_ITEM -> {
            val itemText = remember(displayText) { MarkdownInlineParser.stripListPrefix(displayText) }
            val parsedItem = remember(itemText, colors.accent, codeBg) {
                MarkdownInlineParser.parse(itemText, colors.accent, codeBg)
            }
            val highlightedItem = remember(parsedItem, text, displayText, sliceStartOffset, ttsHighlightRange, ttsRemainingRange, ttsReadHighlightColor, ttsRemainingHighlightColor) {
                applyTtsSentenceHighlight(
                    base = parsedItem,
                    rawFullText = text,
                    rawDisplayText = displayText,
                    sliceStart = sliceStartOffset,
                    ttsHighlightRange = ttsHighlightRange,
                    highlightColor = ttsReadHighlightColor,
                    ttsRemainingRange = ttsRemainingRange,
                    remainingHighlightColor = ttsRemainingHighlightColor
                )
            }
            AnnotatableContainer {
                Row(Modifier.fillMaxWidth().padding(start = 10.dp, bottom = (settings.paragraphSpacingDp * 0.7f).dp)) {
                    Text("•  ", style = bodyStyle.copy(color = colors.accent, fontWeight = FontWeight.Bold))
                    Text(
                        highlightedItem,
                        Modifier.weight(1f),
                        style = bodyStyle.copy(lineBreak = LineBreak.Paragraph)
                    )
                }
            }
        }
        BlockKind.PARAGRAPH -> {
            val indent = if (MarkdownInlineParser.shouldApplyFirstLineIndent(displayText, block.kind, settings.firstLineIndent, isFirstSlice)) {
                TextIndent(firstLine = (settings.fontSize * 2).sp)
            } else {
                TextIndent.None
            }
            val parsedParagraph = remember(displayText, colors.accent, codeBg) {
                MarkdownInlineParser.parse(displayText, colors.accent, codeBg)
            }
            val highlightedParagraph = remember(parsedParagraph, text, displayText, sliceStartOffset, ttsHighlightRange, ttsRemainingRange, ttsReadHighlightColor, ttsRemainingHighlightColor) {
                applyTtsSentenceHighlight(
                    base = parsedParagraph,
                    rawFullText = text,
                    rawDisplayText = displayText,
                    sliceStart = sliceStartOffset,
                    ttsHighlightRange = ttsHighlightRange,
                    highlightColor = ttsReadHighlightColor,
                    ttsRemainingRange = ttsRemainingRange,
                    remainingHighlightColor = ttsRemainingHighlightColor
                )
            }
            AnnotatableContainer {
                Text(
                    highlightedParagraph,
                    Modifier.fillMaxWidth().padding(
                        top = if (highlight != null) 4.dp else 0.dp,
                        bottom = settings.paragraphSpacingDp.dp
                    ),
                    style = bodyStyle.copy(
                        textIndent = indent,
                        lineBreak = LineBreak.Paragraph
                    )
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ReaderSettingsBottomSheet(
    settings: ReaderSettings,
    readerMode: Boolean,
    palette: ResolvedPalette,
    colors: ReaderColors,
    btnStyle: ButtonStyle,
    onSelectMode: (Boolean) -> Unit,
    onOpenAppearanceStudio: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = false)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = colors.background,
        scrimColor = Color.Black.copy(alpha = 0.25f)
    ) {
        SyncSheetSystemBars(palette.isDark)
        Column(
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp, vertical = 8.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("阅读设置", Modifier.weight(1f), fontSize = 19.sp, fontWeight = FontWeight.Bold, color = colors.text)
                TextButton(onClick = onDismiss) { Text("完成") }
            }
            // 1.5.0 阅读器独立亮度行（亮度图标 + Slider + 跟随系统开关）
            val followSystemBrightness = settings.readerBrightness < 0f
            val sliderBrightness = if (followSystemBrightness) 0.55f else settings.readerBrightness
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                AppIcon(AppIconToken.BRIGHTNESS, contentDescription = "屏幕亮度", size = 20.dp, tint = colors.accent)
                Slider(
                    value = sliderBrightness,
                    onValueChange = { settings.updateReaderBrightness(it) },
                    valueRange = 0.05f..1.0f,
                    modifier = Modifier.weight(1f)
                )
                Text("跟随系统", fontSize = 12.sp, color = colors.secondary, maxLines = 1, softWrap = false)
                Switch(
                    checked = followSystemBrightness,
                    onCheckedChange = { follow ->
                        settings.updateReaderBrightness(if (follow) -1f else sliderBrightness)
                    },
                    colors = appSwitchColors(colors)
                )
            }
            HorizontalDivider(thickness = 1.dp, color = colors.line)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("阅读模式", Modifier.weight(1f), color = colors.text)
                ReadingModeSegmentedControl(
                    scrollMode = readerMode,
                    onSelect = onSelectMode,
                    modifier = Modifier.width(210.dp)
                )
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("字号", Modifier.weight(1f), color = colors.text)
                IconButton(onClick = { settings.font(-1) }, enabled = canDecreaseFontSize(settings.fontSize)) {
                    AppIcon(AppIconToken.REMOVE, "减小字号", size = 20.dp)
                }
                Text("${settings.fontSize}sp", Modifier.width(56.dp), textAlign = TextAlign.Center, color = colors.text)
                IconButton(onClick = { settings.font(1) }, enabled = canIncreaseFontSize(settings.fontSize)) {
                    AppIcon(AppIconToken.ADD, "增大字号", size = 20.dp)
                }
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("行距", Modifier.weight(1f), color = colors.text)
                IconButton(onClick = { settings.spacing(-0.1f) }, enabled = canDecreaseLineSpacing(settings.lineSpacing)) {
                    AppIcon(AppIconToken.REMOVE, "减小行距", size = 20.dp)
                }
                Text("%.1f".format(settings.lineSpacing), Modifier.width(56.dp), textAlign = TextAlign.Center, color = colors.text)
                IconButton(onClick = { settings.spacing(0.1f) }, enabled = canIncreaseLineSpacing(settings.lineSpacing)) {
                    AppIcon(AppIconToken.ADD, "增大行距", size = 20.dp)
                }
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("段距", Modifier.weight(1f), color = colors.text)
                IconButton(onClick = { settings.paragraphSpacing(-4) }, enabled = canDecreaseParagraphSpacing(settings.paragraphSpacingDp)) {
                    AppIcon(AppIconToken.REMOVE, "减小段距", size = 20.dp)
                }
                Text("${settings.paragraphSpacingDp}dp", Modifier.width(56.dp), textAlign = TextAlign.Center, color = colors.text)
                IconButton(onClick = { settings.paragraphSpacing(4) }, enabled = canIncreaseParagraphSpacing(settings.paragraphSpacingDp)) {
                    AppIcon(AppIconToken.ADD, "增大段距", size = 20.dp)
                }
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("首行缩进", Modifier.weight(1f), color = colors.text)
                Switch(settings.firstLineIndent, settings::updateFirstLineIndent, colors = appSwitchColors(colors))
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(16 to "紧凑边距", 22 to "标准边距", 30 to "宽松边距").forEach { (dp, label) ->
                    FilterChip(
                        selected = settings.horizontalMarginDp == dp,
                        onClick = { settings.updateHorizontalMargin(dp) },
                        shape = chipShape(btnStyle),
                        modifier = Modifier.weight(1f).height(44.dp),
                        label = { Text(label, fontSize = 12.sp, maxLines = 1) }
                    )
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("sans" to "默认无衬线", "serif" to "衬线宋体").forEach { (key, label) ->
                    FilterChip(
                        selected = settings.fontFamily == key,
                        onClick = { settings.updateFontFamily(key) },
                        shape = chipShape(btnStyle),
                        modifier = Modifier.weight(1f).height(44.dp),
                        label = { Text(label, maxLines = 1) }
                    )
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(ThemeMode.DAY, ThemeMode.EYE, ThemeMode.NIGHT, ThemeMode.OLED).forEach { mode ->
                    FilterChip(
                        selected = settings.theme == mode,
                        onClick = { settings.updateTheme(mode) },
                        shape = chipShape(btnStyle),
                        modifier = Modifier.weight(1f).height(44.dp),
                        label = {
                            Text(
                                mode.displayName,
                                fontSize = 12.sp,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    )
                }
            }
            OutlinedButton(
                onClick = onOpenAppearanceStudio,
                shape = buttonShape(btnStyle),
                modifier = Modifier.fillMaxWidth()
            ) {
                AppIcon(AppIconToken.PALETTE, null, size = 18.dp, tint = colors.accent)
                Spacer(Modifier.width(6.dp))
                Text("展开全部 8 套主题、自由配色与纸纹定制")
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("屏幕常亮", Modifier.weight(1f), color = colors.text)
                Switch(settings.keepAwake, settings::setAwake, colors = appSwitchColors(colors))
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("音量键翻页", Modifier.weight(1f), color = colors.text)
                Switch(settings.volumeKeyPaging, settings::updateVolumeKeyPaging, colors = appSwitchColors(colors))
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("沉浸式全屏阅读", Modifier.weight(1f), color = colors.text)
                Switch(settings.immersiveMode, settings::updateImmersiveMode, colors = appSwitchColors(colors))
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ReaderAppearanceBottomSheet(
    settings: ReaderSettings,
    palette: ResolvedPalette,
    colors: ReaderColors,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = false)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = palette.surface,
        scrimColor = Color.Black.copy(alpha = 0.14f)
    ) {
        SyncSheetSystemBars(palette.isDark)
        Column(
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 6.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("外观与自由配色", Modifier.weight(1f), fontSize = 18.sp, fontWeight = FontWeight.Bold, color = colors.text)
                TextButton(onClick = onDismiss) { Text("完成") }
            }
            AppearanceStudioContent(settings = settings, isSheet = true)
            Spacer(Modifier.height(16.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ReaderSearchBottomSheet(
    book: Book,
    colors: ReaderColors,
    isDark: Boolean,
    btnStyle: ButtonStyle,
    onDismiss: () -> Unit,
    onJumpToHit: (chapterIndex: Int, localBlockIndex: Int) -> Unit
) {
    var query by remember { mutableStateOf("") }
    var searching by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<BookSearchResult?>(null) }

    val snapshot = rememberSavedReaderBook(book)
    LaunchedEffect(snapshot, query) {
        val clean = query.trim()
        if (clean.isEmpty()) {
            searching = false
            result = null
            return@LaunchedEffect
        }
        searching = true
        result = null
        delay(300)
        result = BookSearchEngine.search(
            source = snapshot.source(),
            chapters = snapshot.chapters,
            blocks = snapshot.blocks,
            query = clean,
            chapterSource = if (snapshot.online != null) snapshot::source else null
        )
        searching = false
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = colors.surface,
        scrimColor = Color.Black.copy(alpha = 0.25f)
    ) {
        SyncSheetSystemBars(isDark)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.76f)
                .navigationBarsPadding()
                .padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("书内全文搜索", Modifier.weight(1f), fontSize = 18.sp, fontWeight = FontWeight.Bold, color = colors.text)
                TextButton(onClick = onDismiss) { Text("关闭") }
            }
            snapshot.online?.let { online ->
                val saved = online.local + online.saved.size
                Text("仅搜索已保存的 $saved / ${snapshot.chapters.size} 章", color = colors.secondary, fontSize = 13.sp)
            }
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text("输入关键词搜索正文", fontSize = 13.5.sp) },
                leadingIcon = { AppIcon(AppIconToken.SEARCH, null, size = 20.dp, tint = colors.secondary) },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { query = "" }) {
                            AppIcon(AppIconToken.CLOSE, "清空", size = 18.dp, tint = colors.secondary)
                        }
                    }
                },
                singleLine = true,
                shape = inputShape(btnStyle)
            )
            if (searching) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            val currentResult = result
            if (currentResult != null) {
                val summary = if (currentResult.reachedLimit) {
                    "找到 ${currentResult.hits.size}+ 处匹配（显示前 ${BookSearchEngine.DEFAULT_MAX_HITS} 处）"
                } else {
                    "找到 ${currentResult.hits.size} 处匹配"
                }
                Text(summary, fontSize = 12.sp, color = colors.secondary)
                if (currentResult.hits.isEmpty()) {
                    Box(Modifier.fillMaxWidth().padding(vertical = 32.dp), contentAlignment = Alignment.Center) {
                        Text("未找到包含「${currentResult.query}」的正文", color = colors.secondary, fontSize = 13.5.sp)
                    }
                } else {
                    val grouped = remember(currentResult) { currentResult.hits.groupBy { it.chapterIndex } }
                    LazyColumn(
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(bottom = 16.dp)
                    ) {
                        grouped.forEach { (chIdx, chHits) ->
                            val chTitle = chHits.firstOrNull()?.chapterTitle ?: "第 ${chIdx + 1} 章"
                            item(key = "search-hdr-$chIdx") {
                                Text(
                                    text = "$chTitle（${chHits.size}）",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = colors.accent,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(top = 6.dp)
                                )
                            }
                            items(chHits.size, key = { idx -> "hit-$chIdx-$idx" }) { idx ->
                                val hit = chHits[idx]
                                val annotated = remember(hit, colors.accent) {
                                    buildAnnotatedString {
                                        append(hit.snippet)
                                        val s = hit.matchStartInSnippet.coerceIn(0, hit.snippet.length)
                                        val e = hit.matchEndInSnippet.coerceIn(s, hit.snippet.length)
                                        if (e > s) {
                                            addStyle(
                                                SpanStyle(
                                                    color = colors.accent,
                                                    background = colors.accent.copy(alpha = 0.20f),
                                                    fontWeight = FontWeight.SemiBold
                                                ),
                                                start = s,
                                                end = e
                                            )
                                        }
                                    }
                                }
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = colors.background,
                                    border = BorderStroke(1.dp, colors.line),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { onJumpToHit(hit.chapterIndex, hit.localBlockIndex) }
                                ) {
                                    Text(
                                        text = annotated,
                                        fontSize = 13.5.sp,
                                        lineHeight = 20.sp,
                                        color = colors.text,
                                        maxLines = 3,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            } else if (!searching) {
                Box(Modifier.fillMaxWidth().padding(vertical = 28.dp), contentAlignment = Alignment.Center) {
                    Text("输入关键词即可流式检索整本书正文", fontSize = 13.sp, color = colors.secondary)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ParagraphAnnotationBottomSheet(
    target: SelectedBlockTarget,
    existingHighlight: HighlightEntry?,
    isBookmarked: Boolean,
    colors: ReaderColors,
    isDark: Boolean,
    btnStyle: ButtonStyle,
    onDismiss: () -> Unit,
    onSaveHighlight: (HighlightColor, String) -> Unit,
    onClearHighlight: () -> Unit,
    onToggleBookmark: () -> Unit,
    onCopyText: () -> Unit,
    onStartTtsFromHere: () -> Unit
) {
    var chosenColor by remember(target) { mutableStateOf(existingHighlight?.color ?: HighlightColor.SAND) }
    var noteDraft by remember(target) { mutableStateOf(existingHighlight?.note ?: "") }
    var showNoteEditor by remember(target) { mutableStateOf(existingHighlight?.note?.isNotBlank() == true) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = colors.surface,
        scrimColor = Color.Black.copy(alpha = 0.25f)
    ) {
        SyncSheetSystemBars(isDark)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 22.dp, vertical = 6.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                text = stripMarkdownForSpeech(target.text),
                fontSize = 13.5.sp,
                lineHeight = 20.sp,
                color = colors.secondary,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis
            )

            // 4 色莫兰迪高亮圆点 + 清除高亮
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                HighlightColor.entries.forEach { colorOption ->
                    val isSelected = chosenColor == colorOption
                    val dotColor = Color(colorOption.accentBarArgb)
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(dotColor)
                            .border(
                                width = if (isSelected) 2.5.dp else 1.dp,
                                color = if (isSelected) colors.text else colors.line,
                                shape = CircleShape
                            )
                            .clickable {
                                chosenColor = colorOption
                                if (!showNoteEditor) {
                                    onSaveHighlight(colorOption, noteDraft)
                                }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        if (isSelected) {
                            AppIcon(AppIconToken.CHECK, contentDescription = colorOption.displayName, size = 16.dp, tint = Color.White, forceNeutral = true)
                        }
                    }
                }
                Spacer(Modifier.weight(1f))
                if (existingHighlight != null) {
                    TextButton(onClick = onClearHighlight) {
                        Text("清除高亮", color = MaterialTheme.colorScheme.error, fontSize = 13.sp)
                    }
                }
            }

            if (showNoteEditor) {
                OutlinedTextField(
                    value = noteDraft,
                    onValueChange = { noteDraft = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("批注内容") },
                    placeholder = { Text("写下此刻的阅读想法…") },
                    minLines = 2,
                    maxLines = 5,
                    shape = inputShape(btnStyle)
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    Button(
                        onClick = { onSaveHighlight(chosenColor, noteDraft) },
                        shape = buttonShape(btnStyle)
                    ) {
                        Text("保存划线与批注")
                    }
                }
            }

            HorizontalDivider(thickness = 1.dp, color = colors.line)

            OutlinedButton(
                onClick = onStartTtsFromHere,
                shape = buttonShape(btnStyle),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                AppIcon(AppIconToken.HEADPHONES, null, size = 17.dp, tint = colors.accent)
                Spacer(Modifier.width(6.dp))
                Text("从此处听书", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = colors.text)
            }

            Row(
                modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = { showNoteEditor = !showNoteEditor },
                    shape = buttonShape(btnStyle),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    AppIcon(AppIconToken.EDIT_NOTE, null, size = 16.dp, tint = colors.accent)
                    Spacer(Modifier.width(4.dp))
                    Text(
                        if (existingHighlight?.note?.isNotBlank() == true) "改批注" else "写批注",
                        fontSize = 12.5.sp,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                OutlinedButton(
                    onClick = onToggleBookmark,
                    shape = buttonShape(btnStyle),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    AppIcon(if (isBookmarked) AppIconToken.BOOKMARK_FILLED else AppIconToken.BOOKMARK, null, size = 16.dp, tint = colors.accent)
                    Spacer(Modifier.width(4.dp))
                    Text(
                        if (isBookmarked) "取消书签" else "存书签",
                        fontSize = 12.5.sp,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                OutlinedButton(
                    onClick = onCopyText,
                    shape = buttonShape(btnStyle),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    AppIcon(AppIconToken.COPY, null, size = 16.dp, tint = colors.secondary, forceNeutral = true)
                    Spacer(Modifier.width(4.dp))
                    Text(
                        "复制",
                        fontSize = 12.5.sp,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
internal fun SampledImage(
    file: File,
    alt: String,
    modifier: Modifier,
    background: Color,
    onClick: (() -> Unit)? = null,
    onZoneClick: ((TapZone) -> Unit)? = null
) {
    val context = LocalContext.current
    val (width, height) = readerImageDecodeSize()
    val clickModifier = when {
        onZoneClick != null -> Modifier.pointerInput(file) {
            detectTapGestures { offset ->
                onZoneClick(resolveTapZone(offset.x, size.width.toFloat()))
            }
        }
        onClick != null -> Modifier.clickable(onClick = onClick)
        else -> Modifier
    }
    if (!file.isFile) {
        Box(modifier.fillMaxWidth().height(80.dp).background(background), contentAlignment = Alignment.Center) {
            Text("⚠ 图片文件不存在：$alt", Modifier.padding(20.dp), fontSize = 12.sp)
        }
        return
    }
    Box(
        modifier
            .heightIn(min = 64.dp, max = 460.dp)
            .then(clickModifier)
            .background(background),
        contentAlignment = Alignment.Center
    ) {
        SubcomposeAsyncImage(
            model = ImageRequest.Builder(context).data(file).size(width, height).build(),
            contentDescription = alt,
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxWidth().heightIn(max = 460.dp),
            loading = { Box(Modifier.fillMaxWidth().height(80.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp) } },
            error = { Box(Modifier.fillMaxWidth().height(80.dp), contentAlignment = Alignment.Center) { Text("⚠ 图片加载失败 / 格式不支持", Modifier.padding(20.dp), fontSize = 12.sp) } }
        )
    }
}
