package com.yueye.reader.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import com.yueye.reader.core.Chapter
import kotlin.math.roundToInt

internal fun catalogTarget(fraction: Float, count: Int): Int? {
    if (count <= 0 || !fraction.isFinite()) return null
    return (fraction.coerceIn(0f, 1f) * (count - 1)).roundToInt()
}

// No reader callbacks here: a drag can only scroll the currently displayed list.
@Composable
internal fun CatalogRail(chapters: List<Chapter>, state: LazyListState, colors: ReaderColors) {
    var preview by remember(chapters) { mutableStateOf<Int?>(null) }
    val density = LocalDensity.current
    val visibleIndex by remember(state, chapters.size) {
        derivedStateOf {
            if (!state.canScrollForward) chapters.lastIndex
            else state.firstVisibleItemIndex.coerceIn(chapters.indices)
        }
    }
    val index = preview ?: visibleIndex
    val fraction = index.toFloat() / chapters.lastIndex.coerceAtLeast(1)
    BoxWithConstraints(
        Modifier.width(36.dp).fillMaxHeight()
            .semantics {
                contentDescription = "目录快速定位"
                progressBarRangeInfo = ProgressBarRangeInfo(fraction, 0f..1f)
                setProgress { progress ->
                    catalogTarget(progress, chapters.size)?.let { state.requestScrollToItem(it); true } ?: false
                }
            }
            .pointerInput(chapters, state) {
                awaitEachGesture {
                    val half = 22.dp.toPx().coerceAtMost(size.height / 4f)
                    val down = awaitFirstDown()
                    down.consume()
                    fun update(y: Float) {
                        val target = catalogTarget((y - half) / (size.height - 2 * half), chapters.size) ?: return
                        if (preview != target) {
                            preview = target
                            state.requestScrollToItem(target)
                        }
                    }
                    try {
                        update(down.position.y)
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (change.isConsumed) break
                            change.consume()
                            if (!change.pressed) break
                            update(change.position.y)
                        }
                    } finally {
                        preview = null
                    }
                }
            },
        contentAlignment = Alignment.TopCenter
    ) {
        val thumb = minOf(44.dp, maxHeight / 2)
        val top = (maxHeight - thumb) * fraction
        Box(Modifier.width(2.dp).fillMaxHeight().background(colors.line))
        Box(Modifier.offset(y = top).width(if (preview == null) 6.dp else 10.dp).height(thumb)
            .background(colors.accent, RoundedCornerShape(8.dp))) {
            val chapter = preview?.let { chapters.getOrNull(it) }
            if (chapter != null) {
                Popup(alignment = Alignment.CenterEnd, offset = IntOffset(with(density) { (-24).dp.roundToPx() }, 0),
                    properties = PopupProperties(focusable = false)) {
                    Text("目录位置 ${index + 1} / ${chapters.size}\n${chapter.title}",
                        Modifier.widthIn(max = 210.dp).background(colors.accent, RoundedCornerShape(10.dp))
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        color = colors.onAccent, fontSize = 14.sp, lineHeight = 20.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}
