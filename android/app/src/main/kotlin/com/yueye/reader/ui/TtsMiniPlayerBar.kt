package com.yueye.reader.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yueye.reader.tts.TtsPlaybackState

/**
 * 1.7.0 书架/导入/设置页全局听书迷你胶囊条：
 * - 显式绑定 colors.surface 与 colors.line 描边，杜绝深色主题 M3 紫偏；
 * - 点击主体直达正在听的书籍进入阅读器；右侧支持播放/暂停与关闭。
 */
@Composable
fun TtsMiniPlayerBar(
    state: TtsPlaybackState,
    colors: ReaderColors,
    onOpenBook: (String) -> Unit,
    onTogglePlayPause: () -> Unit,
    onStop: () -> Unit,
    modifier: Modifier = Modifier
) {
    val activeBookId = state.bookId ?: return
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = colors.surface,
        border = BorderStroke(1.dp, colors.line),
        shadowElevation = 6.dp,
        modifier = modifier
            .widthIn(max = 420.dp)
            .fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { onOpenBook(activeBookId) }
                .padding(start = 14.dp, end = 6.dp, top = 7.dp, bottom = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            AppIcon(
                token = AppIconToken.HEADPHONES,
                contentDescription = "正在听书",
                size = 18.dp,
                tint = colors.accent
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(1.dp)
            ) {
                Text(
                    text = state.bookTitle.ifBlank { "离线听书" },
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val sub = buildString {
                    if (state.chapterTitle.isNotBlank()) {
                        append(state.chapterTitle)
                        append(" · ")
                    }
                    append(if (state.isPlaying) "朗读中" else "已暂停")
                }
                Text(
                    text = sub,
                    fontSize = 11.sp,
                    color = colors.secondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(
                onClick = onTogglePlayPause,
                modifier = Modifier.size(34.dp)
            ) {
                AppIcon(
                    token = if (state.isPlaying) AppIconToken.PAUSE else AppIconToken.PLAY,
                    contentDescription = if (state.isPlaying) "暂停听书" else "继续听书",
                    size = 19.dp,
                    tint = colors.accent
                )
            }
            IconButton(
                onClick = onStop,
                modifier = Modifier.size(32.dp)
            ) {
                AppIcon(
                    token = AppIconToken.CLOSE,
                    contentDescription = "关闭听书",
                    size = 16.dp,
                    tint = colors.secondary,
                    forceNeutral = true
                )
            }
        }
    }
}
