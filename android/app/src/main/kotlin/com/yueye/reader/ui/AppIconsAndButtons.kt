package com.yueye.reader.ui

import android.content.Context
import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.automirrored.outlined.Article
import androidx.compose.material.icons.automirrored.outlined.FormatListBulleted
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.automirrored.outlined.LibraryBooks
import androidx.compose.material.icons.automirrored.outlined.List
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.automirrored.outlined.MergeType
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.automirrored.outlined.Sort
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.Article
import androidx.compose.material.icons.automirrored.rounded.FormatListBulleted
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.automirrored.rounded.LibraryBooks
import androidx.compose.material.icons.automirrored.rounded.List
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.automirrored.rounded.MergeType
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.SwitchColors
import androidx.compose.material3.SwitchDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

data class AppearanceStyleState(
    val iconStyle: IconStyle = IconStyle.OUTLINED,
    val buttonStyle: ButtonStyle = ButtonStyle.SOFT,
    val iconTintMode: IconTintMode = IconTintMode.NEUTRAL,
    val palette: ResolvedPalette = ThemeEngine.resolvePalette(AppearanceInput(), forReader = false)
)

val LocalAppearanceStyle = compositionLocalOf { AppearanceStyleState() }

val LocalAnimationsEnabled = staticCompositionLocalOf { true }

fun buttonShape(style: ButtonStyle): Shape = when (style) {
    ButtonStyle.SOFT -> RoundedCornerShape(10.dp)
    ButtonStyle.PILL -> RoundedCornerShape(999.dp)
    ButtonStyle.MINIMAL -> RoundedCornerShape(4.dp)
}

fun cardShape(style: ButtonStyle): Shape = when (style) {
    ButtonStyle.SOFT -> RoundedCornerShape(14.dp)
    ButtonStyle.PILL -> RoundedCornerShape(20.dp)
    ButtonStyle.MINIMAL -> RoundedCornerShape(6.dp)
}

fun chipShape(style: ButtonStyle): Shape = when (style) {
    ButtonStyle.SOFT -> RoundedCornerShape(10.dp)
    ButtonStyle.PILL -> RoundedCornerShape(999.dp)
    ButtonStyle.MINIMAL -> RoundedCornerShape(4.dp)
}

fun inputShape(style: ButtonStyle): Shape = when (style) {
    ButtonStyle.SOFT -> RoundedCornerShape(10.dp)
    ButtonStyle.PILL -> RoundedCornerShape(16.dp)
    ButtonStyle.MINIMAL -> RoundedCornerShape(4.dp)
}

fun minimalBorder(style: ButtonStyle, lineColor: Color): BorderStroke? =
    if (style == ButtonStyle.MINIMAL) BorderStroke(1.dp, lineColor) else null

/** 主题一致的高对比度开关配色：消除 M3 默认浅紫滑轨与低对比度关闭态圆点。 */
@Composable
fun appSwitchColors(
    accent: Color,
    onAccent: Color,
    background: Color,
    secondary: Color
): SwitchColors = SwitchDefaults.colors(
    checkedThumbColor = onAccent,
    checkedTrackColor = accent,
    checkedBorderColor = accent,
    uncheckedThumbColor = secondary,
    uncheckedTrackColor = background,
    uncheckedBorderColor = secondary.copy(alpha = 0.48f),
    disabledCheckedThumbColor = onAccent.copy(alpha = 0.6f),
    disabledCheckedTrackColor = accent.copy(alpha = 0.45f),
    disabledCheckedBorderColor = accent.copy(alpha = 0.45f),
    disabledUncheckedThumbColor = secondary.copy(alpha = 0.45f),
    disabledUncheckedTrackColor = background.copy(alpha = 0.6f),
    disabledUncheckedBorderColor = secondary.copy(alpha = 0.25f)
)

@Composable
fun appSwitchColors(colors: ReaderColors): SwitchColors = appSwitchColors(
    accent = colors.accent,
    onAccent = colors.onAccent,
    background = colors.background,
    secondary = colors.secondary
)

@Composable
fun appSwitchColors(palette: ResolvedPalette): SwitchColors = appSwitchColors(
    accent = palette.accent,
    onAccent = palette.onAccent,
    background = palette.background,
    secondary = palette.secondary
)

/** 读取系统动画缩放比例，严格遵循系统「移除动画」无障碍设置。 */
fun areSystemAnimationsEnabled(context: Context): Boolean = runCatching {
    Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f
}.getOrDefault(true)

@Composable
fun rememberAnimationsEnabled(): Boolean = LocalAnimationsEnabled.current

/**
 * 1.3.0 零重组绘制层轻按阻尼缩放修饰符（Modifier.Node 实现）：
 * 仅在 GraphicsLayer 绘制阶段读取 Animatable 状态，避免 Modifier.composed 与每帧重组/重新布局。
 */
fun Modifier.pressDamping(
    interactionSource: InteractionSource,
    enabled: Boolean = true,
    pressedScale: Float = 0.96f
): Modifier = this then PressDampingElement(
    interactionSource = interactionSource,
    enabled = enabled,
    pressedScale = pressedScale
)

private data class PressDampingElement(
    val interactionSource: InteractionSource,
    val enabled: Boolean,
    val pressedScale: Float
) : ModifierNodeElement<PressDampingNode>() {
    override fun create(): PressDampingNode = PressDampingNode(
        interactionSource = interactionSource,
        enabled = enabled,
        pressedScale = pressedScale
    )

    override fun update(node: PressDampingNode) {
        node.updateParams(interactionSource, enabled, pressedScale)
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "pressDamping"
        properties["enabled"] = enabled
        properties["pressedScale"] = pressedScale
    }
}

private class PressDampingNode(
    private var interactionSource: InteractionSource,
    private var enabled: Boolean,
    private var pressedScale: Float
) : Modifier.Node(), LayoutModifierNode, CompositionLocalConsumerModifierNode {
    private val scale = Animatable(1f)
    private var collectJob: Job? = null
    private var animateJob: Job? = null
    private var isPressed = false

    override fun onAttach() {
        isPressed = false
        if (scale.value != 1f) {
            animateJob?.cancel()
            animateJob = coroutineScope.launch { scale.snapTo(1f) }
        }
        startCollecting()
    }

    override fun onDetach() {
        collectJob?.cancel()
        collectJob = null
        animateJob?.cancel()
        animateJob = null
        isPressed = false
    }

    fun updateParams(newSource: InteractionSource, newEnabled: Boolean, newPressedScale: Float) {
        val sourceChanged = interactionSource != newSource
        val targetChanged = enabled != newEnabled || pressedScale != newPressedScale
        interactionSource = newSource
        enabled = newEnabled
        pressedScale = newPressedScale
        if (sourceChanged && isAttached) {
            isPressed = false
            startCollecting()
        }
        if ((sourceChanged || targetChanged) && isAttached) {
            animateToCurrentTarget()
        }
    }

    private fun startCollecting() {
        collectJob?.cancel()
        val pressInteractions = mutableListOf<PressInteraction.Press>()
        collectJob = coroutineScope.launch {
            interactionSource.interactions.collect { interaction ->
                when (interaction) {
                    is PressInteraction.Press -> pressInteractions.add(interaction)
                    is PressInteraction.Release -> pressInteractions.remove(interaction.press)
                    is PressInteraction.Cancel -> pressInteractions.remove(interaction.press)
                }
                val pressedNow = pressInteractions.isNotEmpty()
                if (pressedNow != isPressed) {
                    isPressed = pressedNow
                    animateToCurrentTarget()
                }
            }
        }
    }

    private fun animateToCurrentTarget() {
        if (!isAttached) return
        val target = if (enabled && isPressed) pressedScale else 1f
        val animationsEnabled = currentValueOf(LocalAnimationsEnabled)
        animateJob?.cancel()
        animateJob = coroutineScope.launch {
            if (animationsEnabled) {
                scale.animateTo(
                    targetValue = target,
                    animationSpec = spring(dampingRatio = 0.78f, stiffness = 780f)
                )
            } else {
                scale.snapTo(target)
            }
        }
    }

    override fun MeasureScope.measure(measurable: Measurable, constraints: Constraints): MeasureResult {
        val placeable = measurable.measure(constraints)
        return layout(placeable.width, placeable.height) {
            placeable.placeWithLayer(0, 0) {
                val s = scale.value
                scaleX = s
                scaleY = s
            }
        }
    }
}

enum class AppIconToken {
    LIBRARY,
    IMPORT,
    SETTINGS,
    PERSON,
    SEARCH,
    SORT,
    GRID_VIEW,
    LIST_VIEW,
    MORE_VERT,
    EXPAND_MORE,
    PLAY,
    CLOUD_DOWNLOAD,
    CLOUD_DONE,
    SYNC,
    CHEVRON_RIGHT,
    DESCRIPTION,
    ARTICLE,
    PDF,
    ZIP,
    FOLDER,
    ARROW_BACK,
    TOC,
    TYPOGRAPHY,
    PALETTE,
    PAGE_MODE,
    SCROLL_MODE,
    SUN,
    MOON,
    CLOSE,
    DOWNLOAD,
    IMAGE,
    LOCATE,
    SWAP_VERT,
    REFRESH,
    ADD,
    REMOVE,
    DELETE,
    SPARKLE,
    CHECK,
    HELP,
    EMPTY_SHELF,
    BOOKMARK,
    BOOKMARK_FILLED,
    HEADPHONES,
    PAUSE,
    TIMER,
    BRIGHTNESS,
    PIN,
    FOLDER_PLUS,
    CHECKLIST,
    SHARE,
    EDIT_NOTE,
    EPUB,
    COPY,
    SKIP_PREV,
    SKIP_NEXT,
    PREV_SENTENCE,
    NEXT_SENTENCE,
    DONE_ALL,
    PUBLIC,
    ARROW_FORWARD,
    OPEN_IN_NEW,
    DRAG_HANDLE,
    ARROW_UP,
    ARROW_DOWN,
    MERGE,
    EDIT,
    VISIBILITY_OFF
}

private fun vectorFor(token: AppIconToken, rounded: Boolean): ImageVector = when (token) {
    AppIconToken.LIBRARY -> if (rounded) Icons.AutoMirrored.Rounded.MenuBook else Icons.AutoMirrored.Outlined.MenuBook
    AppIconToken.IMPORT -> if (rounded) Icons.Rounded.FileUpload else Icons.Outlined.FileUpload
    AppIconToken.SETTINGS -> if (rounded) Icons.Rounded.Tune else Icons.Outlined.Tune
    AppIconToken.PERSON -> if (rounded) Icons.Rounded.Person else Icons.Outlined.Person
    AppIconToken.SEARCH -> if (rounded) Icons.Rounded.Search else Icons.Outlined.Search
    AppIconToken.SORT -> if (rounded) Icons.AutoMirrored.Rounded.Sort else Icons.AutoMirrored.Outlined.Sort
    AppIconToken.GRID_VIEW -> if (rounded) Icons.Rounded.GridView else Icons.Outlined.GridView
    AppIconToken.LIST_VIEW -> if (rounded) Icons.AutoMirrored.Rounded.FormatListBulleted else Icons.AutoMirrored.Outlined.FormatListBulleted
    AppIconToken.MORE_VERT -> if (rounded) Icons.Rounded.MoreVert else Icons.Outlined.MoreVert
    AppIconToken.EXPAND_MORE -> if (rounded) Icons.Rounded.ExpandMore else Icons.Outlined.ExpandMore
    AppIconToken.PLAY -> if (rounded) Icons.Rounded.PlayArrow else Icons.Outlined.PlayArrow
    AppIconToken.CLOUD_DOWNLOAD -> if (rounded) Icons.Rounded.CloudDownload else Icons.Outlined.CloudDownload
    AppIconToken.CLOUD_DONE -> if (rounded) Icons.Rounded.CloudDone else Icons.Outlined.CloudDone
    AppIconToken.SYNC -> if (rounded) Icons.Rounded.Sync else Icons.Outlined.Sync
    AppIconToken.CHEVRON_RIGHT -> if (rounded) Icons.Rounded.ChevronRight else Icons.Outlined.ChevronRight
    AppIconToken.DESCRIPTION -> if (rounded) Icons.Rounded.Description else Icons.Outlined.Description
    AppIconToken.ARTICLE -> if (rounded) Icons.AutoMirrored.Rounded.Article else Icons.AutoMirrored.Outlined.Article
    AppIconToken.PDF -> if (rounded) Icons.Rounded.PictureAsPdf else Icons.Outlined.PictureAsPdf
    AppIconToken.ZIP -> if (rounded) Icons.Rounded.FolderZip else Icons.Outlined.FolderZip
    AppIconToken.FOLDER -> if (rounded) Icons.Rounded.Folder else Icons.Outlined.Folder
    AppIconToken.ARROW_BACK -> if (rounded) Icons.AutoMirrored.Rounded.ArrowBack else Icons.AutoMirrored.Outlined.ArrowBack
    AppIconToken.TOC -> if (rounded) Icons.AutoMirrored.Rounded.List else Icons.AutoMirrored.Outlined.List
    AppIconToken.TYPOGRAPHY -> if (rounded) Icons.Rounded.TextFields else Icons.Outlined.TextFields
    AppIconToken.PALETTE -> if (rounded) Icons.Rounded.Palette else Icons.Outlined.Palette
    AppIconToken.PAGE_MODE -> if (rounded) Icons.Rounded.ImportContacts else Icons.Outlined.ImportContacts
    AppIconToken.SCROLL_MODE -> if (rounded) Icons.Rounded.ViewStream else Icons.Outlined.ViewStream
    AppIconToken.SUN -> if (rounded) Icons.Rounded.WbSunny else Icons.Outlined.WbSunny
    AppIconToken.MOON -> if (rounded) Icons.Rounded.DarkMode else Icons.Outlined.DarkMode
    AppIconToken.CLOSE -> if (rounded) Icons.Rounded.Close else Icons.Outlined.Close
    AppIconToken.DOWNLOAD -> if (rounded) Icons.Rounded.Download else Icons.Outlined.Download
    AppIconToken.IMAGE -> if (rounded) Icons.Rounded.Image else Icons.Outlined.Image
    AppIconToken.LOCATE -> if (rounded) Icons.Rounded.MyLocation else Icons.Outlined.MyLocation
    AppIconToken.SWAP_VERT -> if (rounded) Icons.Rounded.SwapVert else Icons.Outlined.SwapVert
    AppIconToken.REFRESH -> if (rounded) Icons.Rounded.Refresh else Icons.Outlined.Refresh
    AppIconToken.ADD -> if (rounded) Icons.Rounded.Add else Icons.Outlined.Add
    AppIconToken.REMOVE -> if (rounded) Icons.Rounded.Remove else Icons.Outlined.Remove
    AppIconToken.DELETE -> if (rounded) Icons.Rounded.Delete else Icons.Outlined.Delete
    AppIconToken.SPARKLE -> if (rounded) Icons.Rounded.AutoAwesome else Icons.Outlined.AutoAwesome
    AppIconToken.CHECK -> if (rounded) Icons.Rounded.Check else Icons.Outlined.Check
    AppIconToken.HELP -> if (rounded) Icons.AutoMirrored.Rounded.HelpOutline else Icons.AutoMirrored.Outlined.HelpOutline
    AppIconToken.EMPTY_SHELF -> if (rounded) Icons.AutoMirrored.Rounded.LibraryBooks else Icons.AutoMirrored.Outlined.LibraryBooks
    AppIconToken.BOOKMARK -> if (rounded) Icons.Rounded.BookmarkBorder else Icons.Outlined.BookmarkBorder
    AppIconToken.BOOKMARK_FILLED -> if (rounded) Icons.Rounded.Bookmark else Icons.Outlined.Bookmark
    AppIconToken.HEADPHONES -> if (rounded) Icons.Rounded.Headphones else Icons.Outlined.Headphones
    AppIconToken.PAUSE -> if (rounded) Icons.Rounded.Pause else Icons.Outlined.Pause
    AppIconToken.TIMER -> if (rounded) Icons.Rounded.Timer else Icons.Outlined.Timer
    AppIconToken.BRIGHTNESS -> if (rounded) Icons.Rounded.Brightness6 else Icons.Outlined.Brightness6
    AppIconToken.PIN -> if (rounded) Icons.Rounded.PushPin else Icons.Outlined.PushPin
    AppIconToken.FOLDER_PLUS -> if (rounded) Icons.Rounded.CreateNewFolder else Icons.Outlined.CreateNewFolder
    AppIconToken.CHECKLIST -> if (rounded) Icons.Rounded.Checklist else Icons.Outlined.Checklist
    AppIconToken.SHARE -> if (rounded) Icons.Rounded.Share else Icons.Outlined.Share
    AppIconToken.EDIT_NOTE -> if (rounded) Icons.Rounded.EditNote else Icons.Outlined.EditNote
    AppIconToken.EPUB -> if (rounded) Icons.Rounded.AutoStories else Icons.Outlined.AutoStories
    AppIconToken.COPY -> if (rounded) Icons.Rounded.ContentCopy else Icons.Outlined.ContentCopy
    AppIconToken.SKIP_PREV -> if (rounded) Icons.Rounded.SkipPrevious else Icons.Outlined.SkipPrevious
    AppIconToken.SKIP_NEXT -> if (rounded) Icons.Rounded.SkipNext else Icons.Outlined.SkipNext
    AppIconToken.PREV_SENTENCE -> if (rounded) Icons.Rounded.FastRewind else Icons.Outlined.FastRewind
    AppIconToken.NEXT_SENTENCE -> if (rounded) Icons.Rounded.FastForward else Icons.Outlined.FastForward
    AppIconToken.DONE_ALL -> if (rounded) Icons.Rounded.CheckCircle else Icons.Outlined.CheckCircle
    AppIconToken.PUBLIC -> if (rounded) Icons.Rounded.Public else Icons.Outlined.Public
    AppIconToken.ARROW_FORWARD -> if (rounded) Icons.AutoMirrored.Rounded.ArrowForward else Icons.AutoMirrored.Outlined.ArrowForward
    AppIconToken.OPEN_IN_NEW -> if (rounded) Icons.AutoMirrored.Rounded.OpenInNew else Icons.AutoMirrored.Outlined.OpenInNew
    AppIconToken.DRAG_HANDLE -> if (rounded) Icons.Rounded.DragHandle else Icons.Outlined.DragHandle
    AppIconToken.ARROW_UP -> if (rounded) Icons.Rounded.ArrowUpward else Icons.Outlined.ArrowUpward
    AppIconToken.ARROW_DOWN -> if (rounded) Icons.Rounded.ArrowDownward else Icons.Outlined.ArrowDownward
    AppIconToken.MERGE -> if (rounded) Icons.AutoMirrored.Rounded.MergeType else Icons.AutoMirrored.Outlined.MergeType
    AppIconToken.EDIT -> if (rounded) Icons.Rounded.Edit else Icons.Outlined.Edit
    AppIconToken.VISIBILITY_OFF -> if (rounded) Icons.Rounded.VisibilityOff else Icons.Outlined.VisibilityOff
}

internal fun AppIconToken.supportsActiveMotion(): Boolean = when (this) {
    AppIconToken.LIBRARY,
    AppIconToken.IMPORT,
    AppIconToken.SETTINGS,
    AppIconToken.SEARCH,
    AppIconToken.GRID_VIEW,
    AppIconToken.LIST_VIEW,
    AppIconToken.SORT,
    AppIconToken.PALETTE,
    AppIconToken.SUN,
    AppIconToken.MOON,
    AppIconToken.EXPAND_MORE,
    AppIconToken.PLAY,
    AppIconToken.TOC,
    AppIconToken.ARROW_BACK -> true
    else -> false
}

@Composable
fun AppIcon(
    token: AppIconToken,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    size: Dp = 22.dp,
    tint: Color? = null,
    forceNeutral: Boolean = false,
    active: Boolean = false,
    onAccentBackground: Boolean = false
) {
    val styleState = LocalAppearanceStyle.current

    val resolvedTint = when {
        tint != null -> tint
        !forceNeutral && styleState.iconTintMode == IconTintMode.ACCENT -> styleState.palette.accent
        else -> LocalContentColor.current
    }

    val motionState: State<Float>? = if (token.supportsActiveMotion()) {
        val animationsEnabled = rememberAnimationsEnabled()
        val animSpec = remember(animationsEnabled) {
            if (animationsEnabled) {
                spring<Float>(dampingRatio = 0.70f, stiffness = Spring.StiffnessMedium)
            } else {
                snap()
            }
        }
        animateFloatAsState(
            targetValue = if (active) 1f else 0f,
            animationSpec = animSpec,
            label = "iconMotion"
        )
    } else {
        null
    }

    val motionModifier = if (motionState == null) {
        Modifier
    } else {
        when (token) {
            AppIconToken.LIBRARY -> Modifier.graphicsLayer {
                val p = motionState.value
                rotationZ = -4f * p
                val s = 1f + 0.06f * p
                scaleX = s
                scaleY = s
            }
            AppIconToken.IMPORT -> Modifier.graphicsLayer {
                val p = motionState.value
                translationY = 1.5.dp.toPx() * p
                val s = 1f + 0.05f * p
                scaleX = s
                scaleY = s
            }
            AppIconToken.SEARCH -> Modifier.graphicsLayer {
                val p = motionState.value
                rotationZ = -10f * p
                val s = 1f + 0.06f * p
                scaleX = s
                scaleY = s
            }
            AppIconToken.GRID_VIEW, AppIconToken.LIST_VIEW, AppIconToken.SORT -> Modifier.graphicsLayer {
                val p = motionState.value
                val s = 1f + 0.07f * p
                scaleX = s
                scaleY = s
            }
            AppIconToken.PALETTE -> Modifier.graphicsLayer {
                rotationZ = -12f * motionState.value
            }
            AppIconToken.SUN -> Modifier.graphicsLayer {
                rotationZ = 35f * motionState.value
            }
            AppIconToken.MOON -> Modifier.graphicsLayer {
                rotationZ = -14f * motionState.value
            }
            AppIconToken.EXPAND_MORE -> Modifier.graphicsLayer {
                rotationZ = 180f * motionState.value
            }
            AppIconToken.PLAY, AppIconToken.TOC, AppIconToken.ARROW_BACK -> Modifier.graphicsLayer {
                val s = 1f + 0.06f * motionState.value
                scaleX = s
                scaleY = s
            }
            else -> Modifier
        }
    }

    // 设置滑块图标采用分段滑轨 + 真透明镂空圆环绘制：滑轨在圆环边界处精确断开，
    // 无论底色是黑/白激活胶囊、半透明毛玻璃还是双色柔光衬底，圆点内腔始终 100% 通透镂空、零穿透零实心化。
    if (token == AppIconToken.SETTINGS) {
        SettingsSliderIcon(
            style = styleState.iconStyle,
            buttonStyle = styleState.buttonStyle,
            tint = resolvedTint,
            onAccentBackground = onAccentBackground,
            progressProvider = { motionState?.value ?: 0f },
            size = size,
            contentDescription = contentDescription,
            modifier = modifier
        )
        return
    }

    when (styleState.iconStyle) {
        IconStyle.OUTLINED -> {
            Icon(
                imageVector = vectorFor(token, rounded = false),
                contentDescription = contentDescription,
                modifier = modifier.then(motionModifier).size(size),
                tint = resolvedTint
            )
        }
        IconStyle.ROUNDED -> {
            Icon(
                imageVector = vectorFor(token, rounded = true),
                contentDescription = contentDescription,
                modifier = modifier.then(motionModifier).size(size),
                tint = resolvedTint
            )
        }
        IconStyle.TWOTONE -> {
            val haloBg = if (onAccentBackground) {
                resolvedTint.copy(alpha = 0.16f)
            } else {
                styleState.palette.accent.copy(alpha = 0.12f)
            }
            val haloShape = if (styleState.buttonStyle == ButtonStyle.MINIMAL) RoundedCornerShape(4.dp) else CircleShape
            Box(
                modifier = modifier
                    .clip(haloShape)
                    .background(haloBg)
                    .padding(3.dp),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = vectorFor(token, rounded = false),
                    contentDescription = contentDescription,
                    modifier = motionModifier.size((size - 4.dp).coerceAtLeast(12.dp)),
                    tint = resolvedTint
                )
            }
        }
    }
}

internal data class SliderTrackSegments(
    val leftEnd: Float?,
    val rightStart: Float?
)

/** 计算单条滑轨在镂空圆环左右两侧的精确起止点，保证圆环内腔零线条穿透。 */
internal fun computeSliderTrackSegments(
    padX: Float,
    width: Float,
    knobCenterX: Float,
    knobRadius: Float
): SliderTrackSegments {
    val leftEnd = (knobCenterX - knobRadius).takeIf { it > padX + 0.5f }
    val rightStart = (knobCenterX + knobRadius).takeIf { it < width - padX - 0.5f }
    return SliderTrackSegments(leftEnd = leftEnd, rightStart = rightStart)
}

/**
 * 1.2.0 语义设置滑块图标：上下两条分段滑轨与反向拨动镂空圆点，内腔真透明无底色假遮罩。
 */
@Composable
private fun SettingsSliderIcon(
    style: IconStyle,
    buttonStyle: ButtonStyle,
    tint: Color,
    onAccentBackground: Boolean,
    progressProvider: () -> Float,
    size: Dp,
    contentDescription: String?,
    modifier: Modifier = Modifier
) {
    val drawBody: @Composable (Dp) -> Unit = { iconSize ->
        Canvas(
            modifier = Modifier
                .size(iconSize)
                .then(
                    if (contentDescription != null) {
                        Modifier.semantics { this.contentDescription = contentDescription }
                    } else {
                        Modifier
                    }
                )
        ) {
            val progress = progressProvider()
            val w = this.size.width
            val h = this.size.height
            val strokeW = (if (style == IconStyle.ROUNDED) 2.1.dp else 1.75.dp).toPx()
            val padX = w * 0.14f
            val y1 = h * 0.33f
            val y2 = h * 0.67f
            val knobR = w * 0.135f
            val shift = w * 0.14f * progress

            // Knob centers (opposite glide on active)
            val c1 = Offset(w * 0.36f + shift, y1)
            val c2 = Offset(w * 0.64f - shift, y2)

            // 1. Split tracks cleanly around each knob so the knob interior stays 100% transparent
            listOf(c1 to y1, c2 to y2).forEach { (center, y) ->
                val seg = computeSliderTrackSegments(padX, w, center.x, knobR)
                seg.leftEnd?.let { endX ->
                    drawLine(
                        color = tint,
                        start = Offset(padX, y),
                        end = Offset(endX, y),
                        strokeWidth = strokeW,
                        cap = StrokeCap.Round
                    )
                }
                seg.rightStart?.let { startX ->
                    drawLine(
                        color = tint,
                        start = Offset(startX, y),
                        end = Offset(w - padX, y),
                        strokeWidth = strokeW,
                        cap = StrokeCap.Round
                    )
                }
            }

            // 2. Optional soft twotone inner tint (still translucent, never solid)
            if (style == IconStyle.TWOTONE) {
                drawCircle(color = tint.copy(alpha = 0.14f), radius = knobR, center = c1)
                drawCircle(color = tint.copy(alpha = 0.14f), radius = knobR, center = c2)
            }

            // 3. Crisp outer ring stroke
            drawCircle(color = tint, radius = knobR, center = c1, style = Stroke(width = strokeW))
            drawCircle(color = tint, radius = knobR, center = c2, style = Stroke(width = strokeW))
        }
    }

    if (style == IconStyle.TWOTONE) {
        val haloBg = if (onAccentBackground) tint.copy(alpha = 0.16f) else tint.copy(alpha = 0.10f)
        val haloShape = if (buttonStyle == ButtonStyle.MINIMAL) RoundedCornerShape(4.dp) else CircleShape
        Box(
            modifier = modifier
                .clip(haloShape)
                .background(haloBg)
                .padding(3.dp),
            contentAlignment = Alignment.Center
        ) {
            drawBody((size - 4.dp).coerceAtLeast(12.dp))
        }
    } else {
        Box(modifier = modifier, contentAlignment = Alignment.Center) {
            drawBody(size)
        }
    }
}

/**
 * 轻量程序化纸纹渲染修饰符：使用 drawWithCache 缓存笔刷与坐标，零图片包体增长，不阻挡触摸与文字选中。
 */
fun Modifier.paperTexture(texture: BgTexture, isDark: Boolean): Modifier = this.drawWithCache {
    when (texture) {
        BgTexture.NONE -> onDrawBehind { }
        BgTexture.PAPER -> {
            val fiberColor = if (isDark) Color.White.copy(alpha = 0.032f) else Color(0xFF111111).copy(alpha = 0.028f)
            val crossColor = if (isDark) Color.White.copy(alpha = 0.015f) else Color(0xFF111111).copy(alpha = 0.013f)
            val rowStep = 4.dp.toPx().coerceAtLeast(4f)
            val colStep = 9.dp.toPx().coerceAtLeast(9f)
            onDrawBehind {
                var y = 0f
                while (y < size.height) {
                    drawLine(fiberColor, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
                    y += rowStep
                }
                var x = 0f
                while (x < size.width) {
                    drawLine(crossColor, Offset(x, 0f), Offset(x, size.height), strokeWidth = 1f)
                    x += colStep
                }
            }
        }
        BgTexture.PARCHMENT -> {
            val radius = maxOf(size.width, size.height).coerceAtLeast(1f) * 0.78f
            val center = Offset(size.width * 0.5f, size.height * 0.5f)
            val vignette = Brush.radialGradient(
                colorStops = if (isDark) {
                    arrayOf(
                        0.0f to Color(0xFFFFF5E0).copy(alpha = 0.028f),
                        0.62f to Color.Transparent,
                        1.0f to Color.Black.copy(alpha = 0.24f)
                    )
                } else {
                    arrayOf(
                        0.0f to Color.Transparent,
                        0.58f to Color.Transparent,
                        1.0f to Color(0xFF56442A).copy(alpha = 0.09f)
                    )
                },
                center = center,
                radius = radius
            )
            val grainColor = if (isDark) Color.White.copy(alpha = 0.025f) else Color(0xFF4A3B24).copy(alpha = 0.032f)
            // Deterministic lightweight grain dots (160 points, cached per size)
            val points = List(160) { i ->
                val hx = ((i * 73 + 19) % 100) / 100f
                val hy = ((i * 137 + 43) % 100) / 100f
                Offset(hx * size.width, hy * size.height)
            }
            onDrawBehind {
                drawRect(brush = vignette)
                points.forEach { pt ->
                    drawCircle(color = grainColor, radius = 1.1f, center = pt)
                }
            }
        }
        BgTexture.GRADIENT -> {
            val grad = Brush.verticalGradient(
                colorStops = if (isDark) {
                    arrayOf(
                        0.0f to Color.White.copy(alpha = 0.045f),
                        0.48f to Color.Transparent,
                        1.0f to Color.Black.copy(alpha = 0.22f)
                    )
                } else {
                    arrayOf(
                        0.0f to Color.White.copy(alpha = 0.22f),
                        0.42f to Color.Transparent,
                        1.0f to Color(0xFF111111).copy(alpha = 0.045f)
                    )
                }
            )
            onDrawBehind {
                drawRect(brush = grad)
            }
        }
    }
}
