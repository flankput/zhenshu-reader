package com.yueye.reader.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextIndent
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun LiveReadingPreviewCard(
    settings: ReaderSettings,
    palette: ResolvedPalette,
    modifier: Modifier = Modifier
) {
    val style = settings.buttonStyle
    val contrast = remember(palette.hex.text, palette.hex.background) {
        ThemeEngine.assessContrast(palette.hex.text, palette.hex.background)
    }
    val previewStyleState = remember(settings.iconStyle, settings.buttonStyle, settings.iconTintMode, palette) {
        AppearanceStyleState(
            iconStyle = settings.iconStyle,
            buttonStyle = settings.buttonStyle,
            iconTintMode = settings.iconTintMode,
            palette = palette
        )
    }
    CompositionLocalProvider(LocalAppearanceStyle provides previewStyleState) {
        Surface(
            shape = cardShape(style),
            color = palette.background,
            border = BorderStroke(1.dp, palette.line),
            modifier = modifier.fillMaxWidth()
        ) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .paperTexture(settings.bgTexture, palette.isDark)
                    .padding(13.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            "山水清音集 · 第一章",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.text,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = if (contrast.isWarning) palette.dangerSoft else palette.accentSoft,
                            border = BorderStroke(1.dp, if (contrast.isWarning) palette.danger.copy(alpha = 0.3f) else palette.line)
                        ) {
                            Text(
                                "${contrast.level.name} ${"%.1f".format(contrast.ratio)}:1",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (contrast.isWarning) palette.danger else palette.text,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                    }
                    Text(
                        "白纸黑字，删繁就简。所有按键与交互反馈退居秩序之中，只保留纸面与文字的宁静张力。",
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontSize = 13.sp,
                            lineHeight = 22.sp,
                            color = palette.text,
                            fontFamily = settings.composeFontFamily(),
                            textIndent = if (settings.firstLineIndent) TextIndent(firstLine = 26.sp) else TextIndent.None
                        )
                    )
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Surface(
                            shape = buttonShape(style),
                            color = palette.accent
                        ) {
                            Text(
                                "继续阅读",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.onAccent,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                            )
                        }
                        Surface(
                            shape = buttonShape(style),
                            color = palette.surface,
                            border = BorderStroke(1.dp, palette.line)
                        ) {
                            Text(
                                "目录",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                                color = palette.text,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                            )
                        }
                        Spacer(Modifier.weight(1f))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            AppIcon(AppIconToken.TOC, null, size = 15.dp)
                            AppIcon(AppIconToken.PALETTE, null, size = 15.dp)
                            AppIcon(AppIconToken.TYPOGRAPHY, null, size = 15.dp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ThemePresetTile(
    preset: ThemePresetSpec,
    active: Boolean,
    bgTexture: BgTexture,
    uiPalette: ResolvedPalette,
    style: ButtonStyle,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val swBg = remember(preset.bg) { ThemeEngine.hexToComposeColor(preset.bg) }
    val swText = remember(preset.text) { ThemeEngine.hexToComposeColor(preset.text) }
    val swAccent = remember(preset.accent) { ThemeEngine.hexToComposeColor(preset.accent) }
    Surface(
        shape = chipShape(style),
        color = uiPalette.background,
        border = BorderStroke(
            width = if (active) 1.5.dp else 1.dp,
            color = if (active) uiPalette.accent else uiPalette.line
        ),
        modifier = modifier.clickable(onClick = onClick)
    ) {
        Column(
            Modifier.padding(vertical = 8.dp, horizontal = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(
                Modifier
                    .width(42.dp)
                    .height(30.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(swBg)
                    .paperTexture(bgTexture, preset.isDark)
                    .border(
                        1.dp,
                        if (preset.isDark) Color.White.copy(alpha = 0.16f) else Color.Black.copy(alpha = 0.10f),
                        RoundedCornerShape(6.dp)
                    )
                    .padding(6.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Box(Modifier.fillMaxWidth().height(2.5.dp).clip(RoundedCornerShape(2.dp)).background(swText.copy(alpha = 0.72f)))
                    Box(Modifier.fillMaxWidth(0.68f).height(2.5.dp).clip(RoundedCornerShape(2.dp)).background(swText.copy(alpha = 0.42f)))
                }
                Box(
                    Modifier
                        .size(7.dp)
                        .align(Alignment.BottomEnd)
                        .clip(CircleShape)
                        .background(swAccent)
                )
            }
            Text(
                preset.name,
                fontSize = 11.sp,
                maxLines = 1,
                color = if (active) uiPalette.accent else uiPalette.secondary,
                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal
            )
        }
    }
}

@Stable
class AppearanceStudioState(
    initialManualTextOpen: Boolean,
    initialAdvancedOpen: Boolean
) {
    var colorTab by mutableIntStateOf(0) // 0 = 背景色, 1 = 主题强调色
    var manualTextOpen by mutableStateOf(initialManualTextOpen)
    var saveDialogOpen by mutableStateOf(false)
    var editingSlotId by mutableStateOf<String?>(null)
    var schemeNameInput by mutableStateOf("")
    var advancedOpen by mutableStateOf(initialAdvancedOpen)
    var hexError by mutableStateOf<String?>(null)
}

@Composable
fun rememberAppearanceStudioState(
    settings: ReaderSettings,
    isSheet: Boolean
): AppearanceStudioState = remember(isSheet) {
    AppearanceStudioState(
        initialManualTextOpen = settings.customTextColor.isNotBlank(),
        initialAdvancedOpen = isSheet
    )
}

internal const val APPEARANCE_STUDIO_BASE_ITEM_COUNT = 4
internal const val APPEARANCE_STUDIO_ADVANCED_ITEM_COUNT = 5

/**
 * 供设置页 LazyColumn 直接挂载的懒加载外观分区：
 * 将「实时预览」「核心主题」「图标与按键风格」「高级外观入口」及展开后的 5 个子区拆为独立 LazyColumn item，
 * 避免进入设置页时一次性实例化整棵外观工作室组件树造成点击卡顿。
 */
fun LazyListScope.appearanceStudioItems(
    settings: ReaderSettings,
    state: AppearanceStudioState
) {
    item(key = "appearance-preview") {
        LiveReadingPreviewCard(settings = settings, palette = settings.palette(forReader = true))
    }
    item(key = "appearance-core-themes") {
        val uiPalette = settings.palette(forReader = false)
        AppearanceCoreThemesSection(settings = settings, uiPalette = uiPalette, style = settings.buttonStyle)
    }
    item(key = "appearance-icon-button-style") {
        val uiPalette = settings.palette(forReader = false)
        AppearanceIconAndButtonSection(settings = settings, uiPalette = uiPalette, style = settings.buttonStyle)
    }
    item(key = "appearance-advanced-toggle") {
        val uiPalette = settings.palette(forReader = false)
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            HorizontalDivider(color = uiPalette.line)
            AppearanceAdvancedToggleCard(
                uiPalette = uiPalette,
                style = settings.buttonStyle,
                advancedOpen = state.advancedOpen,
                onToggle = { state.advancedOpen = !state.advancedOpen }
            )
        }
    }
    if (state.advancedOpen) {
        item(key = "appearance-extra-themes") {
            val uiPalette = settings.palette(forReader = false)
            AppearanceExtraThemesSection(settings = settings, uiPalette = uiPalette, style = settings.buttonStyle)
        }
        item(key = "appearance-custom-slots") {
            val uiPalette = settings.palette(forReader = false)
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                HorizontalDivider(color = uiPalette.line)
                AppearanceCustomSlotsSection(
                    settings = settings,
                    uiPalette = uiPalette,
                    style = settings.buttonStyle,
                    state = state
                )
            }
        }
        item(key = "appearance-color-picker") {
            val readerPalette = settings.palette(forReader = true)
            val uiPalette = settings.palette(forReader = false)
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                HorizontalDivider(color = uiPalette.line)
                AppearanceColorPickerSection(
                    settings = settings,
                    readerPalette = readerPalette,
                    uiPalette = uiPalette,
                    style = settings.buttonStyle,
                    state = state
                )
            }
        }
        item(key = "appearance-textures") {
            val readerPalette = settings.palette(forReader = true)
            val uiPalette = settings.palette(forReader = false)
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                HorizontalDivider(color = uiPalette.line)
                AppearanceTextureSection(
                    settings = settings,
                    readerPalette = readerPalette,
                    uiPalette = uiPalette,
                    style = settings.buttonStyle
                )
            }
        }
        item(key = "appearance-icon-tint") {
            val uiPalette = settings.palette(forReader = false)
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                HorizontalDivider(color = uiPalette.line)
                AppearanceIconTintSection(
                    settings = settings,
                    uiPalette = uiPalette,
                    style = settings.buttonStyle
                )
            }
        }
    }
}

@Composable
fun AppearanceSaveThemeDialog(
    settings: ReaderSettings,
    state: AppearanceStudioState
) {
    if (!state.saveDialogOpen) return
    val dialogPalette = settings.palette(forReader = false)
    AlertDialog(
        onDismissRequest = { state.saveDialogOpen = false },
        containerColor = dialogPalette.surface,
        title = { Text(if (state.editingSlotId != null) "覆盖更新方案" else "保存自定义方案", color = dialogPalette.text) },
        text = {
            OutlinedTextField(
                value = state.schemeNameInput,
                onValueChange = { state.schemeNameInput = it.take(20) },
                singleLine = true,
                label = { Text("方案名称（留空自动命名）") },
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            TextButton(onClick = {
                settings.saveCustomTheme(id = state.editingSlotId, name = state.schemeNameInput)
                state.saveDialogOpen = false
            }) {
                Text(if (state.editingSlotId != null) "覆盖更新" else "保存")
            }
        },
        dismissButton = {
            TextButton(onClick = { state.saveDialogOpen = false }) { Text("取消") }
        }
    )
}

@Composable
fun AppearanceStudioContent(
    settings: ReaderSettings,
    isSheet: Boolean = false,
    hidePreview: Boolean = false
) {
    val readerPalette = settings.palette(forReader = true)
    val uiPalette = if (isSheet) readerPalette else settings.palette(forReader = false)
    val style = settings.buttonStyle
    val state = rememberAppearanceStudioState(settings = settings, isSheet = isSheet)

    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        if (!isSheet && !hidePreview) {
            LiveReadingPreviewCard(settings = settings, palette = readerPalette)
        }

        AppearanceCoreThemesSection(settings = settings, uiPalette = uiPalette, style = style)
        AppearanceIconAndButtonSection(settings = settings, uiPalette = uiPalette, style = style)

        HorizontalDivider(color = uiPalette.line)

        AppearanceAdvancedToggleCard(
            uiPalette = uiPalette,
            style = style,
            advancedOpen = state.advancedOpen,
            onToggle = { state.advancedOpen = !state.advancedOpen }
        )

        val animationsEnabled = rememberAnimationsEnabled()
        AnimatedVisibility(
            visible = state.advancedOpen,
            enter = if (animationsEnabled) expandVertically() + fadeIn() else EnterTransition.None,
            exit = if (animationsEnabled) shrinkVertically() + fadeOut() else ExitTransition.None
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                AppearanceExtraThemesSection(settings = settings, uiPalette = uiPalette, style = style)
                HorizontalDivider(color = uiPalette.line)
                AppearanceCustomSlotsSection(settings = settings, uiPalette = uiPalette, style = style, state = state)
                HorizontalDivider(color = uiPalette.line)
                AppearanceColorPickerSection(
                    settings = settings,
                    readerPalette = readerPalette,
                    uiPalette = uiPalette,
                    style = style,
                    state = state
                )
                HorizontalDivider(color = uiPalette.line)
                AppearanceTextureSection(
                    settings = settings,
                    readerPalette = readerPalette,
                    uiPalette = uiPalette,
                    style = style
                )
                HorizontalDivider(color = uiPalette.line)
                AppearanceIconTintSection(settings = settings, uiPalette = uiPalette, style = style)
            }
        }
    }

    AppearanceSaveThemeDialog(settings = settings, state = state)
}

@Composable
private fun AppearanceCoreThemesSection(
    settings: ReaderSettings,
    uiPalette: ResolvedPalette,
    style: ButtonStyle
) {
    val corePresets = remember { ThemeEngine.PRESETS.filter { it.mode in ThemeEngine.CORE_MODES } }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                "阅读主题",
                fontWeight = FontWeight.SemiBold,
                fontSize = 15.sp,
                color = uiPalette.text,
                modifier = Modifier.weight(1f)
            )
            Text(
                settings.theme.displayName,
                fontSize = 12.sp,
                color = uiPalette.accent,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                softWrap = false
            )
        }
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            corePresets.forEach { preset ->
                ThemePresetTile(
                    preset = preset,
                    active = settings.theme == preset.mode,
                    bgTexture = settings.bgTexture,
                    uiPalette = uiPalette,
                    style = style,
                    modifier = Modifier.weight(1f),
                    onClick = { settings.updateTheme(preset.mode) }
                )
            }
        }
    }
}

@Composable
private fun AppearanceIconAndButtonSection(
    settings: ReaderSettings,
    uiPalette: ResolvedPalette,
    style: ButtonStyle
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("图标风格", fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = uiPalette.text)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            IconStyle.entries.forEach { opt ->
                FilterChip(
                    selected = settings.iconStyle == opt,
                    onClick = { settings.updateIconStyle(opt) },
                    shape = chipShape(style),
                    label = {
                        Text(
                            opt.label,
                            fontSize = 12.sp,
                            maxLines = 1,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth()
                        )
                    },
                    modifier = Modifier.weight(1f).heightIn(min = 40.dp)
                )
            }
        }

        Text("按键形态", fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = uiPalette.text)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ButtonStyle.entries.forEach { opt ->
                FilterChip(
                    selected = settings.buttonStyle == opt,
                    onClick = { settings.updateButtonStyle(opt) },
                    shape = chipShape(style),
                    label = {
                        Text(
                            opt.label,
                            fontSize = 12.sp,
                            maxLines = 1,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth()
                        )
                    },
                    modifier = Modifier.weight(1f).heightIn(min = 40.dp)
                )
            }
        }
    }
}

@Composable
private fun AppearanceAdvancedToggleCard(
    uiPalette: ResolvedPalette,
    style: ButtonStyle,
    advancedOpen: Boolean,
    onToggle: () -> Unit
) {
    Surface(
        shape = chipShape(style),
        color = uiPalette.surface,
        border = BorderStroke(1.dp, uiPalette.line),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onToggle)
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 50.dp)
                .padding(horizontal = 14.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "高级外观定制",
                fontWeight = FontWeight.SemiBold,
                fontSize = 14.sp,
                color = uiPalette.text,
                modifier = Modifier.weight(1f)
            )
            AppIcon(
                token = AppIconToken.EXPAND_MORE,
                contentDescription = if (advancedOpen) "收起高级外观定制" else "展开高级外观定制",
                size = 20.dp,
                tint = uiPalette.secondary,
                active = advancedOpen
            )
        }
    }
}

@Composable
private fun AppearanceExtraThemesSection(
    settings: ReaderSettings,
    uiPalette: ResolvedPalette,
    style: ButtonStyle
) {
    val extraPresets = remember { ThemeEngine.PRESETS.filter { it.mode !in ThemeEngine.CORE_MODES } }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("更多氛围主题", fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = uiPalette.text)
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            extraPresets.forEach { preset ->
                ThemePresetTile(
                    preset = preset,
                    active = settings.theme == preset.mode,
                    bgTexture = settings.bgTexture,
                    uiPalette = uiPalette,
                    style = style,
                    modifier = Modifier.weight(1f),
                    onClick = { settings.updateTheme(preset.mode) }
                )
            }
        }
    }
}

@Composable
private fun AppearanceCustomSlotsSection(
    settings: ReaderSettings,
    uiPalette: ResolvedPalette,
    style: ButtonStyle,
    state: AppearanceStudioState
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                "自定义方案",
                fontWeight = FontWeight.SemiBold,
                fontSize = 14.sp,
                color = uiPalette.text,
                modifier = Modifier.weight(1f)
            )
            OutlinedButton(
                onClick = {
                    state.editingSlotId = null
                    state.schemeNameInput = ""
                    state.saveDialogOpen = true
                },
                enabled = settings.customThemes.size < MAX_CUSTOM_THEMES,
                shape = buttonShape(style),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
            ) {
                AppIcon(AppIconToken.ADD, null, size = 16.dp, tint = uiPalette.accent)
                Spacer(Modifier.width(4.dp))
                Text(
                    if (settings.customThemes.size >= MAX_CUSTOM_THEMES) "已满 ($MAX_CUSTOM_THEMES/$MAX_CUSTOM_THEMES)" else "保存当前",
                    fontSize = 12.sp
                )
            }
        }
        if (settings.customThemes.isNotEmpty()) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(settings.customThemes, key = { it.id }) { slot ->
                    val isCurrent = ThemeEngine.isCustomThemeActive(settings.appearanceInput(), slot)
                    val slotBg = remember(slot.bgHex) { ThemeEngine.hexToComposeColor(slot.bgHex) }
                    val slotAccent = remember(slot.accentHex, uiPalette.accent) {
                        if (slot.accentHex.isNotBlank()) ThemeEngine.hexToComposeColor(slot.accentHex) else uiPalette.accent
                    }
                    Surface(
                        shape = chipShape(style),
                        color = uiPalette.background,
                        border = BorderStroke(if (isCurrent) 1.5.dp else 1.dp, if (isCurrent) uiPalette.accent else uiPalette.line)
                    ) {
                        Row(
                            Modifier.padding(start = 8.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                Modifier.clickable {
                                    settings.applyCustomTheme(slot)
                                    state.manualTextOpen = slot.textHex.isNotBlank()
                                },
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Box(
                                    Modifier
                                        .size(18.dp)
                                        .clip(CircleShape)
                                        .background(slotBg)
                                        .border(1.dp, uiPalette.line, CircleShape)
                                ) {
                                    Box(
                                        Modifier
                                            .size(7.dp)
                                            .align(Alignment.BottomEnd)
                                            .clip(CircleShape)
                                            .background(slotAccent)
                                    )
                                }
                                Text(
                                    slot.name,
                                    fontSize = 12.sp,
                                    color = if (isCurrent) uiPalette.accent else uiPalette.text,
                                    fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                                    maxLines = 1
                                )
                            }
                            IconButton(
                                onClick = {
                                    state.editingSlotId = slot.id
                                    state.schemeNameInput = slot.name
                                    state.saveDialogOpen = true
                                },
                                modifier = Modifier.size(28.dp)
                            ) {
                                AppIcon(AppIconToken.REFRESH, "更新方案 ${slot.name}", size = 14.dp, tint = uiPalette.secondary)
                            }
                            IconButton(
                                onClick = { settings.deleteCustomTheme(slot.id) },
                                modifier = Modifier.size(28.dp)
                            ) {
                                AppIcon(AppIconToken.DELETE, "删除方案 ${slot.name}", size = 14.dp, tint = uiPalette.secondary)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AppearanceColorPickerSection(
    settings: ReaderSettings,
    readerPalette: ResolvedPalette,
    uiPalette: ResolvedPalette,
    style: ButtonStyle,
    state: AppearanceStudioState
) {
    val activeBgHex = if (settings.theme == ThemeMode.CUSTOM) {
        ThemeEngine.normalizeHex(settings.customBgColor) ?: DEFAULT_CUSTOM_BG
    } else {
        readerPalette.hex.background
    }
    val activeAccentHex = settings.accentColor.ifBlank { readerPalette.hex.accent }
    val activeTextHex = readerPalette.hex.text

    var bgHexDraft by remember(activeBgHex) { mutableStateOf(activeBgHex) }
    var accentHexDraft by remember(activeAccentHex) { mutableStateOf(activeAccentHex) }
    var textHexDraft by remember(activeTextHex) { mutableStateOf(activeTextHex) }

    val (bgHsv, setBgHsv) = rememberStableHsv(activeBgHex)
    val (accentHsv, setAccentHsv) = rememberStableHsv(activeAccentHex)
    val (textHsv, setTextHsv) = rememberStableHsv(activeTextHex)

    val contrast = remember(activeTextHex, activeBgHex) {
        ThemeEngine.assessContrast(activeTextHex, activeBgHex)
    }
    val activeBgColor = remember(activeBgHex) { ThemeEngine.hexToComposeColor(activeBgHex) }
    val activeAccentColor = remember(activeAccentHex) { ThemeEngine.hexToComposeColor(activeAccentHex) }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = state.colorTab == 0,
                onClick = { state.colorTab = 0; state.hexError = null },
                shape = chipShape(style),
                label = {
                    Text(
                        if (settings.theme == ThemeMode.CUSTOM) "背景色 · $activeBgHex" else "自由背景色",
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                modifier = Modifier.weight(1f).height(40.dp)
            )
            FilterChip(
                selected = state.colorTab == 1,
                onClick = { state.colorTab = 1; state.hexError = null },
                shape = chipShape(style),
                label = {
                    Text(
                        if (settings.accentColor.isNotBlank()) "强调色 · ${settings.accentColor}" else "主题强调色",
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                modifier = Modifier.weight(1f).height(40.dp)
            )
        }

        if (state.colorTab == 0) {
            ThemeEngine.QUICK_BG_SWATCHES.chunked(6).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { sw ->
                        val selected = settings.theme == ThemeMode.CUSTOM && activeBgHex == sw.hex
                        val swColor = remember(sw.hex) { ThemeEngine.hexToComposeColor(sw.hex) }
                        Box(
                            Modifier
                                .weight(1f)
                                .height(30.dp)
                                .clip(chipShape(style))
                                .background(swColor)
                                .border(
                                    width = if (selected) 2.dp else 1.dp,
                                    color = if (selected) uiPalette.accent else uiPalette.line,
                                    shape = chipShape(style)
                                )
                                .clickable { settings.updateCustomBgColor(sw.hex) }
                        )
                    }
                }
            }

            GradientHsvSliders(
                hsv = bgHsv,
                accentColor = uiPalette.accent,
                labelColor = uiPalette.secondary,
                borderColor = uiPalette.line,
                onHsvChange = { h, s, v ->
                    setBgHsv(HsvColor(h, s, v))
                    settings.updateCustomBgColor(ThemeEngine.hsvToHex(h, s, v))
                }
            )

            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    Modifier
                        .size(32.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(activeBgColor)
                        .border(1.dp, uiPalette.line, RoundedCornerShape(8.dp))
                )
                OutlinedTextField(
                    value = bgHexDraft,
                    onValueChange = { raw ->
                        val clean = raw.trim()
                        val withHash = if (clean.isNotEmpty() && !clean.startsWith("#")) "#$clean" else clean
                        bgHexDraft = withHash.take(7).uppercase()
                        val norm = ThemeEngine.normalizeHex(bgHexDraft)
                        if (norm != null) {
                            state.hexError = null
                            settings.updateCustomBgColor(norm)
                        } else if (bgHexDraft.length >= 7) {
                            state.hexError = "请输入 6 位 HEX 色值，例如 #F7F2E7"
                        } else {
                            state.hexError = null
                        }
                    },
                    singleLine = true,
                    shape = inputShape(style),
                    label = { Text("背景 HEX", fontSize = 11.sp) },
                    modifier = Modifier.width(126.dp)
                )
                Surface(
                    shape = RoundedCornerShape(99.dp),
                    color = if (contrast.isWarning) uiPalette.dangerSoft else uiPalette.accentSoft,
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        contrast.label,
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (contrast.isWarning) uiPalette.danger else uiPalette.accent,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
                    )
                }
            }
            state.hexError?.let { Text(it, fontSize = 11.sp, color = uiPalette.danger) }

            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .toggleable(
                        value = settings.bgApplyGlobal,
                        role = Role.Switch,
                        onValueChange = settings::updateBgApplyGlobal
                    ),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "背景色同步应用于书库与设置",
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = uiPalette.text,
                    modifier = Modifier.weight(1f).padding(end = 10.dp)
                )
                Switch(
                    checked = settings.bgApplyGlobal,
                    onCheckedChange = null,
                    colors = appSwitchColors(uiPalette)
                )
            }

            Surface(
                shape = chipShape(style),
                color = uiPalette.background,
                border = BorderStroke(1.dp, uiPalette.line),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable { state.manualTextOpen = !state.manualTextOpen },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("手动微调正文字色", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = uiPalette.text)
                            Text(
                                settings.customTextColor.ifBlank { "自动" },
                                fontSize = 11.sp,
                                color = uiPalette.secondary
                            )
                        }
                        if (contrast.isWarning || settings.customTextColor.isNotBlank()) {
                            Button(
                                onClick = {
                                    val optimized = ThemeEngine.optimizeTextColorForBg(activeBgHex, settings.customTextColor)
                                    settings.updateCustomTextColor(optimized)
                                },
                                shape = buttonShape(style),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                            ) {
                                AppIcon(AppIconToken.SPARKLE, null, size = 14.dp, tint = uiPalette.onAccent)
                                Spacer(Modifier.width(4.dp))
                                Text("一键优化", fontSize = 11.sp)
                            }
                        }
                    }

                    if (state.manualTextOpen) {
                        GradientHsvSliders(
                            hsv = textHsv,
                            accentColor = uiPalette.accent,
                            labelColor = uiPalette.secondary,
                            borderColor = uiPalette.line,
                            onHsvChange = { h, s, v ->
                                setTextHsv(HsvColor(h, s, v))
                                settings.updateCustomTextColor(ThemeEngine.hsvToHex(h, s, v))
                            }
                        )
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedTextField(
                                value = textHexDraft,
                                onValueChange = { raw ->
                                    val clean = raw.trim()
                                    val withHash = if (clean.isNotEmpty() && !clean.startsWith("#")) "#$clean" else clean
                                    textHexDraft = withHash.take(7).uppercase()
                                    val norm = ThemeEngine.normalizeHex(textHexDraft)
                                    if (norm != null) settings.updateCustomTextColor(norm)
                                },
                                singleLine = true,
                                shape = inputShape(style),
                                label = { Text("文字 HEX", fontSize = 11.sp) },
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedButton(
                                onClick = { settings.updateCustomTextColor("") },
                                shape = buttonShape(style)
                            ) {
                                Text("恢复自动", fontSize = 12.sp)
                            }
                        }
                    }
                }
            }
        } else {
            Row(
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = settings.accentColor.isBlank(),
                    onClick = { settings.updateAccentColor("") },
                    shape = chipShape(style),
                    label = { Text("跟随主题", fontSize = 12.sp) }
                )
                ThemeEngine.ACCENT_PRESETS.forEach { preset ->
                    val swatchColor = remember(preset.hex) { ThemeEngine.hexToComposeColor(preset.hex) }
                    FilterChip(
                        selected = settings.accentColor == preset.hex,
                        onClick = { settings.updateAccentColor(preset.hex) },
                        shape = chipShape(style),
                        leadingIcon = {
                            Box(
                                Modifier
                                    .size(12.dp)
                                    .clip(CircleShape)
                                    .background(swatchColor)
                            )
                        },
                        label = { Text(preset.name, fontSize = 12.sp) }
                    )
                }
            }

            GradientHsvSliders(
                hsv = accentHsv,
                accentColor = uiPalette.accent,
                labelColor = uiPalette.secondary,
                borderColor = uiPalette.line,
                onHsvChange = { h, s, v ->
                    setAccentHsv(HsvColor(h, s, v))
                    settings.updateAccentColor(ThemeEngine.hsvToHex(h, s, v))
                }
            )

            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    Modifier
                        .size(32.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(activeAccentColor)
                        .border(1.dp, uiPalette.line, RoundedCornerShape(8.dp))
                )
                OutlinedTextField(
                    value = accentHexDraft,
                    onValueChange = { raw ->
                        val clean = raw.trim()
                        val withHash = if (clean.isNotEmpty() && !clean.startsWith("#")) "#$clean" else clean
                        accentHexDraft = withHash.take(7).uppercase()
                        val norm = ThemeEngine.normalizeHex(accentHexDraft)
                        if (norm != null) {
                            state.hexError = null
                            settings.updateAccentColor(norm)
                        } else if (accentHexDraft.isEmpty()) {
                            state.hexError = null
                            settings.updateAccentColor("")
                        } else if (accentHexDraft.length >= 7) {
                            state.hexError = "请输入 6 位 HEX 色值，例如 #111111"
                        }
                    },
                    singleLine = true,
                    shape = inputShape(style),
                    label = { Text("强调色 HEX", fontSize = 11.sp) },
                    modifier = Modifier.weight(1f)
                )
            }
            state.hexError?.let { Text(it, fontSize = 11.sp, color = uiPalette.danger) }
        }
    }
}

@Composable
private fun AppearanceTextureSection(
    settings: ReaderSettings,
    readerPalette: ResolvedPalette,
    uiPalette: ResolvedPalette,
    style: ButtonStyle
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("纸纹质感", fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = uiPalette.text, modifier = Modifier.weight(1f))
            Text(
                settings.bgTexture.label,
                fontSize = 12.sp,
                color = uiPalette.accent,
                maxLines = 1,
                softWrap = false
            )
        }
        BgTexture.entries.chunked(2).forEach { pair ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                pair.forEach { tex ->
                    val active = settings.bgTexture == tex
                    Surface(
                        shape = chipShape(style),
                        color = uiPalette.background,
                        border = BorderStroke(if (active) 1.5.dp else 1.dp, if (active) uiPalette.accent else uiPalette.line),
                        modifier = Modifier
                            .weight(1f)
                            .clickable { settings.updateBgTexture(tex) }
                    ) {
                        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .height(24.dp)
                                    .clip(RoundedCornerShape(5.dp))
                                    .background(readerPalette.background)
                                    .paperTexture(tex, readerPalette.isDark)
                                    .border(1.dp, uiPalette.line, RoundedCornerShape(5.dp))
                            )
                            Text(tex.label, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = if (active) uiPalette.accent else uiPalette.text)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AppearanceIconTintSection(
    settings: ReaderSettings,
    uiPalette: ResolvedPalette,
    style: ButtonStyle
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("图标色彩", fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = uiPalette.text)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            IconTintMode.entries.forEach { opt ->
                FilterChip(
                    selected = settings.iconTintMode == opt,
                    onClick = { settings.updateIconTintMode(opt) },
                    shape = chipShape(style),
                    label = {
                        Text(
                            opt.label,
                            fontSize = 12.sp,
                            maxLines = 1,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth()
                        )
                    },
                    modifier = Modifier.weight(1f).heightIn(min = 40.dp)
                )
            }
        }
    }
}

@Composable
private fun rememberStableHsv(hex: String): Pair<HsvColor, (HsvColor) -> Unit> {
    var hsv by remember { mutableStateOf(ThemeEngine.hexToHsv(hex)) }
    LaunchedEffect(hex) {
        if (ThemeEngine.hsvToHex(hsv.h, hsv.s, hsv.v) != hex) {
            val next = ThemeEngine.hexToHsv(hex)
            hsv = HsvColor(
                h = if (next.s == 0f) hsv.h else next.h,
                s = if (next.v == 0f) hsv.s else next.s,
                v = next.v
            )
        }
    }
    return hsv to { updated -> hsv = updated }
}

@Composable
private fun GradientHsvSliders(
    hsv: HsvColor,
    accentColor: Color,
    labelColor: Color,
    borderColor: Color,
    onHsvChange: (Float, Float, Float) -> Unit
) {
    val hueColors = remember {
        listOf(
            Color(0xFFFF0000),
            Color(0xFFFFFF00),
            Color(0xFF00FF00),
            Color(0xFF00FFFF),
            Color(0xFF0000FF),
            Color(0xFFFF00FF),
            Color(0xFFFF0000)
        )
    }
    val satColors = remember(hsv.h, hsv.v) {
        val vFloor = hsv.v.coerceAtLeast(0.25f)
        listOf(
            ThemeEngine.hexToComposeColor(ThemeEngine.hsvToHex(hsv.h, 0f, vFloor)),
            ThemeEngine.hexToComposeColor(ThemeEngine.hsvToHex(hsv.h, 1f, vFloor))
        )
    }
    val valColors = remember(hsv.h, hsv.s) {
        listOf(
            Color.Black,
            ThemeEngine.hexToComposeColor(ThemeEngine.hsvToHex(hsv.h, hsv.s, 1f))
        )
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        GradientSliderRow(
            label = "色相",
            valueText = "${hsv.h.toInt()}°",
            fraction = (hsv.h / 360f).coerceIn(0f, 1f),
            colors = hueColors,
            accentColor = accentColor,
            labelColor = labelColor,
            borderColor = borderColor,
            onFractionChange = { f -> onHsvChange(f * 360f, hsv.s, hsv.v) }
        )
        GradientSliderRow(
            label = "饱和度",
            valueText = "${(hsv.s * 100f).toInt()}%",
            fraction = hsv.s.coerceIn(0f, 1f),
            colors = satColors,
            accentColor = accentColor,
            labelColor = labelColor,
            borderColor = borderColor,
            onFractionChange = { f -> onHsvChange(hsv.h, f, hsv.v) }
        )
        GradientSliderRow(
            label = "明度",
            valueText = "${(hsv.v * 100f).toInt()}%",
            fraction = hsv.v.coerceIn(0f, 1f),
            colors = valColors,
            accentColor = accentColor,
            labelColor = labelColor,
            borderColor = borderColor,
            onFractionChange = { f -> onHsvChange(hsv.h, hsv.s, f) }
        )
    }
}

@Composable
private fun GradientSliderRow(
    label: String,
    valueText: String,
    fraction: Float,
    colors: List<Color>,
    accentColor: Color,
    labelColor: Color,
    borderColor: Color,
    onFractionChange: (Float) -> Unit
) {
    val latestOnChange by rememberUpdatedState(onFractionChange)
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(label, fontSize = 11.5.sp, color = labelColor, modifier = Modifier.width(42.dp))
        Canvas(
            modifier = Modifier
                .weight(1f)
                .height(26.dp)
                .pointerInput(Unit) {
                    detectTapGestures { offset ->
                        val f = (offset.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                        latestOnChange(f)
                    }
                }
                .pointerInput(Unit) {
                    detectHorizontalDragGestures { change, _ ->
                        change.consume()
                        val f = (change.position.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                        latestOnChange(f)
                    }
                }
        ) {
            val trackHeight = 12.dp.toPx()
            val top = (size.height - trackHeight) / 2f
            val corner = CornerRadius(trackHeight / 2f, trackHeight / 2f)
            drawRoundRect(
                brush = Brush.horizontalGradient(colors),
                topLeft = Offset(0f, top),
                size = androidx.compose.ui.geometry.Size(size.width, trackHeight),
                cornerRadius = corner
            )
            drawRoundRect(
                color = borderColor,
                topLeft = Offset(0f, top),
                size = androidx.compose.ui.geometry.Size(size.width, trackHeight),
                cornerRadius = corner,
                style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.dp.toPx())
            )
            val thumbRadius = 9.dp.toPx()
            val thumbX = (fraction * size.width).coerceIn(thumbRadius, (size.width - thumbRadius).coerceAtLeast(thumbRadius))
            val center = Offset(thumbX, size.height / 2f)
            drawCircle(color = Color.Black.copy(alpha = 0.22f), radius = thumbRadius + 1.5f, center = center + Offset(0f, 1.5f))
            drawCircle(color = Color.White, radius = thumbRadius, center = center)
            drawCircle(color = accentColor, radius = thumbRadius - 2.dp.toPx(), center = center, style = androidx.compose.ui.graphics.drawscope.Stroke(width = 2.dp.toPx()))
        }
        Text(
            valueText,
            fontSize = 11.sp,
            color = labelColor,
            textAlign = TextAlign.End,
            modifier = Modifier.width(36.dp)
        )
    }
}

/**
 * 阅读器底部紧凑快捷主题条：左侧一键切日/夜 · 中间横滑直选 8 套预设与自定义方案 · 右侧「更多定制」
 */
@Composable
fun ReaderQuickThemeStrip(
    settings: ReaderSettings,
    palette: ResolvedPalette,
    lastLightTheme: ThemeMode,
    lastDarkTheme: ThemeMode,
    onSelectTheme: (ThemeMode) -> Unit,
    onApplyCustom: (CustomThemePreset) -> Unit,
    onOpenStudio: () -> Unit
) {
    val style = settings.buttonStyle
    Surface(
        color = palette.navBg,
        border = BorderStroke(1.dp, palette.line),
        shape = RoundedCornerShape(20.dp),
        shadowElevation = 6.dp,
        modifier = Modifier
            .widthIn(max = 440.dp)
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 4.dp)
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // 左侧：一键切日/夜
            Surface(
                shape = chipShape(style),
                color = palette.background,
                border = BorderStroke(1.dp, palette.line),
                modifier = Modifier.clickable {
                    onSelectTheme(
                        ThemeEngine.toggleQuickDayNight(
                            settings.appearanceInput(),
                            lastLight = lastLightTheme,
                            lastDark = lastDarkTheme
                        )
                    )
                }
            ) {
                Row(
                    Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    AppIcon(
                        if (palette.isDark) AppIconToken.SUN else AppIconToken.MOON,
                        if (palette.isDark) "切换日间" else "切换夜间",
                        size = 16.dp,
                        tint = palette.accent
                    )
                    Text(
                        if (palette.isDark) "日间" else "夜间",
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.text,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }

            // 中间：横滑直选 8 套预设 + 已保存自定义方案
            LazyRow(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                items(ThemeEngine.PRESETS, key = { it.mode.name }) { preset ->
                    val selected = settings.theme == preset.mode
                    val presetBg = remember(preset.bg) { ThemeEngine.hexToComposeColor(preset.bg) }
                    val presetAccent = remember(preset.accent) { ThemeEngine.hexToComposeColor(preset.accent) }
                    Surface(
                        shape = chipShape(style),
                        color = palette.background,
                        border = BorderStroke(
                            if (selected) 1.5.dp else 1.dp,
                            if (selected) palette.accent else palette.line
                        ),
                        modifier = Modifier.clickable { onSelectTheme(preset.mode) }
                    ) {
                        Row(
                            Modifier.padding(horizontal = 8.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Box(
                                Modifier
                                    .size(14.dp)
                                    .clip(CircleShape)
                                    .background(presetBg)
                                    .border(1.5.dp, presetAccent, CircleShape)
                            )
                            Text(
                                preset.name,
                                fontSize = 11.sp,
                                color = if (selected) palette.accent else palette.text,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                maxLines = 1
                            )
                        }
                    }
                }
                items(settings.customThemes, key = { "custom-${it.id}" }) { slot ->
                    val selected = ThemeEngine.isCustomThemeActive(settings.appearanceInput(), slot)
                    val slotBg = remember(slot.bgHex) { ThemeEngine.hexToComposeColor(slot.bgHex) }
                    val slotAccent = remember(slot.accentHex, palette.accent) {
                        if (slot.accentHex.isNotBlank()) ThemeEngine.hexToComposeColor(slot.accentHex) else palette.accent
                    }
                    Surface(
                        shape = chipShape(style),
                        color = palette.background,
                        border = BorderStroke(
                            if (selected) 1.5.dp else 1.dp,
                            if (selected) palette.accent else palette.line
                        ),
                        modifier = Modifier.clickable { onApplyCustom(slot) }
                    ) {
                        Row(
                            Modifier.padding(horizontal = 8.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Box(
                                Modifier
                                    .size(14.dp)
                                    .clip(CircleShape)
                                    .background(slotBg)
                                    .border(1.5.dp, slotAccent, CircleShape)
                            )
                            Text(
                                slot.name,
                                fontSize = 11.sp,
                                color = if (selected) palette.accent else palette.text,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                maxLines = 1
                            )
                        }
                    }
                }
            }

            // 右侧：「更多定制」
            Surface(
                shape = buttonShape(style),
                color = palette.accent,
                modifier = Modifier.clickable(onClick = onOpenStudio)
            ) {
                Text(
                    "更多定制",
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.onAccent,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                )
            }
        }
    }
}
