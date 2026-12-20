package com.luminareader.feature.reader.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.luminareader.LuminaContainer
import com.luminareader.core.database.entity.BookEntity
import com.luminareader.core.database.entity.BookmarkEntity
import com.luminareader.core.database.entity.ChapterIndexEntity
import com.luminareader.core.database.entity.HighlightEntity
import com.luminareader.core.designsystem.IosBottomSheetContainer
import com.luminareader.core.designsystem.IosHairlineDivider
import com.luminareader.core.designsystem.IosSegmentedControl
import com.luminareader.core.designsystem.IosSlider
import com.luminareader.core.designsystem.IosSwitch
import com.luminareader.core.designsystem.LuminaThemeAccess
import com.luminareader.core.designsystem.ReaderThemePalette
import com.luminareader.core.designsystem.ReaderThemes
import com.luminareader.core.designsystem.iosClickable
import com.luminareader.core.model.BookFormat
import com.luminareader.core.model.ComicReadingDirection
import com.luminareader.core.model.PageFlipMode
import com.luminareader.core.model.PaperTextureStyle
import com.luminareader.core.model.ReaderThemeId
import com.luminareader.core.model.ScreenOrientationMode
import com.luminareader.feature.notes.NotesMarkdownExporter
import com.luminareader.feature.reader.ReaderUiState
import com.luminareader.feature.reader.ReaderViewModel
import com.luminareader.feature.reader.quote.QuoteCardPreviewDialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.Locale

/**
 * 1. Koodo 风格内嵌「主题 & 屏幕亮度」面板（1:1 复刻清爽间距 + 真实屏幕亮度调节 + 8 套圆胶囊纸感主题）。
 */
@Composable
fun ReaderThemePanel(
    state: ReaderUiState,
    viewModel: ReaderViewModel,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val colors = LuminaThemeAccess.colors
    val activePalette = remember(state.config) { ReaderThemes.resolve(state.config) }

    var editingColorSlot by remember { mutableStateOf<Int?>(null) } // 0=文字色, 1=背景色

    val bgImagePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                val savedPath = withContext(Dispatchers.IO) {
                    runCatching {
                        val dir = File(context.filesDir, "backgrounds").apply { mkdirs() }
                        dir.listFiles()?.forEach { old -> runCatching { old.delete() } }
                        val out = File(dir, "bg_${System.currentTimeMillis()}.jpg")
                        context.contentResolver.openInputStream(uri)?.use { input ->
                            FileOutputStream(out).use { output -> input.copyTo(output) }
                        }
                        out.absolutePath
                    }.getOrNull()
                }
                if (savedPath != null) {
                    viewModel.updateConfig { it.copy(customBackgroundImagePath = savedPath) }
                    viewModel.showToast("已应用自定义背景纹理")
                }
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 22.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // 文字颜色
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .iosClickable { editingColorSlot = if (editingColorSlot == 0) null else 0 }
                .padding(vertical = 2.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("文字颜色", fontSize = 15.sp, color = colors.labelPrimary)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(26.dp)
                        .clip(CircleShape)
                        .background(activePalette.text)
                        .border(1.5.dp, colors.separator, CircleShape),
                )
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = colors.labelTertiary, modifier = Modifier.size(18.dp))
            }
        }

        // 背景颜色
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .iosClickable { editingColorSlot = if (editingColorSlot == 1) null else 1 }
                .padding(vertical = 2.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("背景颜色", fontSize = 15.sp, color = colors.labelPrimary)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(26.dp)
                        .clip(CircleShape)
                        .background(activePalette.background)
                        .border(1.5.dp, colors.accent.copy(alpha = 0.55f), CircleShape),
                )
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = colors.labelTertiary, modifier = Modifier.size(18.dp))
            }
        }

        // 展开式轻量色板取色行
        if (editingColorSlot != null) {
            val isTextSlot = editingColorSlot == 0
            val swatches = if (isTextSlot) {
                listOf(0xFF1D1D1F, 0xFF332B24, 0xFF223326, 0xFF22303C, 0xFFB0B3B8, 0xFFD4A373)
            } else {
                listOf(0xFFFFFFFF, 0xFFF6EFE2, 0xFFEDE2CE, 0xFFCCE8CF, 0xFF151C26, 0xFF000000)
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(colors.groupedBackground)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                swatches.forEach { argb ->
                    Box(
                        modifier = Modifier
                            .size(30.dp)
                            .clip(CircleShape)
                            .background(Color(argb))
                            .border(1.dp, colors.separator, CircleShape)
                            .iosClickable(hapticOnClick = true) {
                                viewModel.updateConfig {
                                    if (isTextSlot) it.copy(themeId = ReaderThemeId.CUSTOM, customTextArgb = argb)
                                    else it.copy(themeId = ReaderThemeId.CUSTOM, customBackgroundArgb = argb)
                                }
                            },
                    )
                }
            }
        }

        // 背景图片
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .iosClickable { bgImagePicker.launch("image/*") }
                .padding(vertical = 2.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("背景图片", fontSize = 15.sp, color = colors.labelPrimary)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (!state.config.customBackgroundImagePath.isNullOrBlank()) {
                    Text(
                        text = "清除",
                        fontSize = 13.sp,
                        color = colors.destructive,
                        modifier = Modifier.iosClickable {
                            val oldPath = state.config.customBackgroundImagePath
                            viewModel.updateConfig { it.copy(customBackgroundImagePath = null) }
                            scope.launch(Dispatchers.IO) {
                                if (!oldPath.isNullOrBlank()) runCatching { File(oldPath).delete() }
                            }
                        },
                    )
                }
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = colors.labelTertiary, modifier = Modifier.size(18.dp))
            }
        }

        // 主题跟随系统深浅自动切换日/夜
        OptionToggleRow("跟随系统深浅色", state.config.followSystemDarkMode) { v ->
            viewModel.updateConfig { it.copy(followSystemDarkMode = v) }
        }

        // 屏幕亮度（- 空心环滑块 + 数值 + 一键切回跟随系统亮度）
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(modifier = Modifier.weight(1f)) {
                ReaderStepperSliderRow(
                    label = "屏幕亮度",
                    value = state.config.manualBrightness,
                    valueRange = 0.05f..1.0f,
                    step = 0.08f,
                    valueDisplay = if (state.config.autoBrightness) "自动" else "${(state.config.manualBrightness * 100).toInt()}",
                    onValueChange = { v ->
                        viewModel.updateConfig { it.copy(autoBrightness = false, manualBrightness = v.coerceIn(0.05f, 1f)) }
                    },
                )
            }
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(if (state.config.autoBrightness) colors.accent else colors.groupedBackground)
                    .iosClickable(pressedScale = 0.94f, hapticOnClick = true) {
                        viewModel.updateConfig { it.copy(autoBrightness = !it.autoBrightness) }
                    }
                    .padding(horizontal = 10.dp, vertical = 5.dp),
            ) {
                Text(
                    text = "系统",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = if (state.config.autoBrightness) Color.White else colors.labelSecondary,
                )
            }
        }

        // 自动调节屏幕亮度
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("自动调节屏幕亮度", fontSize = 15.sp, color = colors.labelPrimary)
            IosSwitch(
                checked = state.config.autoBrightness,
                onCheckedChange = { checked -> viewModel.updateConfig { it.copy(autoBrightness = checked) } },
            )
        }

        // 护眼暖光滤镜（模拟 Kindle Oasis / Apple True Tone 柔和琥珀护眼层）
        ReaderStepperSliderRow(
            label = "护眼暖光",
            value = state.config.warmFilterStrength,
            valueRange = 0f..0.42f,
            step = 0.06f,
            valueDisplay = "${((state.config.warmFilterStrength / 0.42f) * 100).toInt()}%",
            onValueChange = { v ->
                viewModel.updateConfig { it.copy(warmFilterStrength = v.coerceIn(0f, 0.42f)) }
            },
        )

        // 纸张肌理（零资源程序化宣纸纤维 / 手账微点）
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("纸张肌理", fontSize = 15.sp, color = colors.labelPrimary)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                PaperTextureStyle.entries.forEach { style ->
                    val active = state.config.paperTexture == style
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(if (active) colors.accent else colors.groupedBackground)
                            .iosClickable(pressedScale = 0.94f, hapticOnClick = true) {
                                viewModel.updateConfig { it.copy(paperTexture = style) }
                            }
                            .padding(horizontal = 11.dp, vertical = 5.dp),
                    ) {
                        Text(
                            text = style.label,
                            fontSize = 12.sp,
                            color = if (active) colors.accentOnAccent else colors.labelPrimary,
                        )
                    }
                }
            }
        }

        // 2 × 4 Koodo 标志性圆胶囊纸感主题矩阵
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("主题", fontSize = 14.sp, color = colors.labelSecondary)
            ReaderThemes.QuickEightThemes.chunked(4).forEach { rowThemes ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    rowThemes.forEach { theme ->
                        val selected = state.config.themeId == theme.id
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(38.dp)
                                .clip(CircleShape)
                                .background(theme.background)
                                .border(
                                    width = if (selected) 2.2.dp else 1.dp,
                                    color = if (selected) colors.accent else theme.pillBorder.copy(alpha = 0.72f),
                                    shape = CircleShape,
                                )
                                .iosClickable(pressedScale = 0.94f, hapticOnClick = true) {
                                    viewModel.updateConfig { it.copy(themeId = theme.id) }
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = theme.name,
                                fontSize = 13.sp,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                color = theme.text,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * 2. Koodo 风格内嵌「字体与排版设置」面板（日常干净克制，底部「∨ 更多设置」一键展开超级 Aa 控制台）。
 */
@Composable
fun ReaderTypographyPanel(
    container: LuminaContainer,
    state: ReaderUiState,
    viewModel: ReaderViewModel,
    onOpenSuperTypography: () -> Unit,
) {
    val colors = LuminaThemeAccess.colors
    val currentFontName = remember(state.config.chineseFontId) {
        container.fontManager.findFontById(state.config.chineseFontId)?.displayName
            ?.substringBefore('·')?.trim() ?: "默认"
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 22.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // 默认字体
        ReaderNavValueRow(
            label = "默认字体",
            value = currentFontName,
            onClick = onOpenSuperTypography,
        )

        // 阅读模式（单页模式 / 双栏对开模式）
        ReaderNavValueRow(
            label = "阅读模式",
            value = if (state.config.twoColumnMode) "双栏模式" else "单页模式",
            onClick = {
                viewModel.updateConfig { it.copy(twoColumnMode = !it.twoColumnMode) }
            },
        )

        // 翻页动画（点击顺滑轮换 4 种翻页模式）
        ReaderNavValueRow(
            label = "翻页动画",
            value = state.config.pageFlipMode.label,
            onClick = {
                val modes = PageFlipMode.entries
                val next = modes[(modes.indexOf(state.config.pageFlipMode) + 1) % modes.size]
                viewModel.setFlipMode(next)
            },
        )

        // 字体大小（- 空心环滑块 + 数值）
        ReaderStepperSliderRow(
            label = "字体大小",
            value = state.config.fontSizeSp,
            valueRange = 12f..36f,
            step = 1f,
            valueDisplay = "${state.config.fontSizeSp.toInt()}",
            onValueChange = { v -> viewModel.updateConfig { it.copy(fontSizeSp = v) } },
        )

        // 行间距
        ReaderStepperSliderRow(
            label = "行间距",
            value = state.config.lineHeightMultiplier,
            valueRange = 1.0f..2.5f,
            step = 0.1f,
            valueDisplay = String.format(Locale.US, "%.1f", state.config.lineHeightMultiplier),
            onValueChange = { v -> viewModel.updateConfig { it.copy(lineHeightMultiplier = v) } },
        )

        // 页边距（同步微调左右边距，独立四向边距在「更多设置」里）
        ReaderStepperSliderRow(
            label = "页边距",
            value = state.config.marginStartDp,
            valueRange = 8f..52f,
            step = 2f,
            valueDisplay = "${state.config.marginStartDp.toInt()}",
            onValueChange = { v ->
                viewModel.updateConfig { it.copy(marginStartDp = v, marginEndDp = v) }
            },
        )

        // 首行缩进
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("首行缩进", fontSize = 15.sp, color = colors.labelPrimary)
            IosSwitch(
                checked = state.config.firstLineIndentEnabled,
                onCheckedChange = { checked -> viewModel.updateConfig { it.copy(firstLineIndentEnabled = checked) } },
            )
        }

        // Koodo 标志性居中「∨ 更多设置」胶囊按钮（展开字重/描边/中英双字体/四向边距/预设方案）
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 2.dp),
            contentAlignment = Alignment.Center,
        ) {
            Row(
                modifier = Modifier
                    .clip(CircleShape)
                    .border(1.dp, colors.separator.copy(alpha = 0.25f), CircleShape)
                    .iosClickable(pressedScale = 0.96f, hapticOnClick = true, onClick = onOpenSuperTypography)
                    .padding(horizontal = 22.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(Icons.Rounded.KeyboardArrowDown, null, tint = colors.labelSecondary, modifier = Modifier.size(16.dp))
                Text("更多设置", fontSize = 13.sp, color = colors.labelPrimary)
            }
        }
    }
}

/**
 * 3. Koodo × Legado 风格内嵌「目录」面板（支持千章秒搜过滤 + 正序/倒序一键切换）。
 */
@Composable
fun ReaderTocPanel(
    chapters: List<ChapterIndexEntity>,
    currentChapterIndex: Int,
    onSelectChapter: (Int) -> Unit,
) {
    val colors = LuminaThemeAccess.colors
    var filterQuery by remember { mutableStateOf("") }
    var reversed by remember { mutableStateOf(false) }
    var showJumpNumberDialog by remember { mutableStateOf(false) }
    var jumpNumberInput by remember { mutableStateOf("") }

    val displayed = remember(chapters, filterQuery, reversed) {
        val base = if (filterQuery.isBlank()) chapters
        else chapters.filter { it.title.contains(filterQuery.trim(), ignoreCase = true) }
        if (reversed) base.asReversed() else base
    }

    val listState = rememberLazyListState()
    val tocScope = rememberCoroutineScope()
    LaunchedEffect(currentChapterIndex, reversed) {
        if (filterQuery.isBlank()) {
            val idx = displayed.indexOfFirst { it.chapterOrder == currentChapterIndex }
            if (idx >= 0) listState.scrollToItem((idx - 2).coerceAtLeast(0))
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 22.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "目录 · 共 ${chapters.size} 章",
                fontSize = 13.sp,
                color = colors.labelSecondary,
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (chapters.size > 4) {
                    Text(
                        text = "跳转",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = colors.labelPrimary,
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(colors.groupedBackground)
                            .iosClickable(pressedScale = 0.94f, hapticOnClick = true) {
                                jumpNumberInput = (currentChapterIndex + 1).toString()
                                showJumpNumberDialog = true
                            }
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                    Text(
                        text = "定位当前",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = colors.labelPrimary,
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(colors.groupedBackground)
                            .iosClickable(pressedScale = 0.94f, hapticOnClick = true) {
                                filterQuery = ""
                                tocScope.launch {
                                    val base = if (reversed) chapters.asReversed() else chapters
                                    val targetIdx = base.indexOfFirst { it.chapterOrder == currentChapterIndex }
                                    if (targetIdx >= 0) {
                                        listState.animateScrollToItem((targetIdx - 2).coerceAtLeast(0))
                                    }
                                }
                            }
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
                Text(
                    text = if (reversed) "↓ 倒序" else "↑ 正序",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = colors.accent,
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(colors.groupedBackground)
                        .iosClickable(pressedScale = 0.94f, hapticOnClick = true) { reversed = !reversed }
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
        }

        // 目录内快速筛选搜索框（长篇千章网文秒定位）
        if (chapters.size > 8) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(36.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(colors.groupedBackground)
                    .padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(Icons.Rounded.Search, null, tint = colors.labelTertiary, modifier = Modifier.size(16.dp))
                Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (filterQuery.isEmpty()) {
                        Text("筛选章节名...", fontSize = 13.sp, color = colors.labelTertiary)
                    }
                    BasicTextField(
                        value = filterQuery,
                        onValueChange = { filterQuery = it },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp, color = colors.labelPrimary),
                        cursorBrush = SolidColor(colors.accent),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (filterQuery.isNotEmpty()) {
                    Icon(
                        Icons.Rounded.Close,
                        contentDescription = "清除",
                        tint = colors.labelTertiary,
                        modifier = Modifier.size(16.dp).iosClickable { filterQuery = "" },
                    )
                }
            }
        }

        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 180.dp, max = 310.dp),
        ) {
            items(displayed, key = { it.id }) { ch ->
                val active = ch.chapterOrder == currentChapterIndex
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .iosClickable(hapticOnClick = true) { onSelectChapter(ch.chapterOrder) }
                        .padding(start = (ch.level * 16).dp, top = 12.dp, bottom = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = ch.title,
                        fontSize = 15.sp,
                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (active) colors.accent else colors.labelPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (active) {
                        Text("当前", fontSize = 12.sp, color = colors.labelTertiary)
                    }
                }
                IosHairlineDivider()
            }
        }
    }

    if (showJumpNumberDialog && chapters.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { showJumpNumberDialog = false },
            containerColor = colors.cardSurface,
            shape = RoundedCornerShape(22.dp),
            title = { Text("快速跳转", color = colors.labelPrimary) },
            text = {
                OutlinedTextField(
                    value = jumpNumberInput,
                    onValueChange = { raw -> jumpNumberInput = raw.filter { it.isDigit() }.take(5) },
                    label = { Text("序号 (1 ~ ${chapters.size})") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val num = jumpNumberInput.toIntOrNull()
                        if (num != null && num in 1..chapters.size) {
                            showJumpNumberDialog = false
                            onSelectChapter(chapters[num - 1].chapterOrder)
                        }
                    },
                ) {
                    Text("直达", color = colors.accent, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showJumpNumberDialog = false }) {
                    Text("取消", color = colors.labelSecondary)
                }
            },
        )
    }
}

/**
 * 4. Koodo 风格内嵌「笔记（划线与批注）」面板。
 */
@Composable
fun ReaderNotesPanel(
    book: BookEntity?,
    highlights: List<HighlightEntity>,
    palette: ReaderThemePalette,
    onSelectHighlight: (HighlightEntity) -> Unit,
    onDeleteHighlight: (Long) -> Unit,
    onToast: (String) -> Unit = {},
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val colors = LuminaThemeAccess.colors
    var quoteCardTarget by remember { mutableStateOf<HighlightEntity?>(null) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 22.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "本书划线与笔记 (${highlights.size})",
                fontSize = 13.sp,
                color = colors.labelSecondary,
            )
            if (highlights.isNotEmpty() && book != null) {
                Row(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(colors.groupedBackground)
                        .iosClickable(pressedScale = 0.94f, hapticOnClick = true) {
                            scope.launch {
                                NotesMarkdownExporter.exportAndShare(context, highlights, mapOf(book.id to book))
                            }
                        }
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(Icons.Rounded.IosShare, null, tint = colors.labelPrimary, modifier = Modifier.size(13.dp))
                    Text("导出MD", fontSize = 11.sp, color = colors.labelPrimary)
                }
            }
        }
        if (highlights.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(170.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text("长按正文即可划线、写笔记或生成金句卡片", fontSize = 14.sp, color = colors.labelTertiary)
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 160.dp, max = 320.dp),
            ) {
                items(highlights, key = { it.id }) { hl ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .iosClickable(hapticOnClick = true) { onSelectHighlight(hl) }
                            .padding(vertical = 11.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Box(
                            modifier = Modifier
                                .padding(top = 6.dp)
                                .size(9.dp)
                                .clip(CircleShape)
                                .background(Color(hl.color.hexArgb).copy(alpha = 1f)),
                        )
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(
                                text = hl.selectedText,
                                fontSize = 14.sp,
                                color = colors.labelPrimary,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (!hl.note.isNullOrBlank()) {
                                Text("批注：${hl.note}", fontSize = 12.sp, color = colors.labelSecondary)
                            }
                        }
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ContentCopy,
                                contentDescription = "复制",
                                tint = colors.labelTertiary,
                                modifier = Modifier
                                    .size(16.dp)
                                    .iosClickable(hapticOnClick = true) {
                                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                        cm?.setPrimaryClip(ClipData.newPlainText("LuminaQuote", hl.selectedText))
                                        onToast("已复制")
                                    },
                            )
                            Icon(
                                imageVector = Icons.Rounded.PhotoLibrary,
                                contentDescription = "金句卡",
                                tint = colors.labelTertiary,
                                modifier = Modifier
                                    .size(17.dp)
                                    .iosClickable(hapticOnClick = true) { quoteCardTarget = hl },
                            )
                            Icon(
                                imageVector = Icons.Rounded.DeleteOutline,
                                contentDescription = "删除",
                                tint = colors.labelTertiary,
                                modifier = Modifier
                                    .size(19.dp)
                                    .iosClickable { onDeleteHighlight(hl.id) },
                            )
                        }
                    }
                    IosHairlineDivider()
                }
            }
        }
    }

    quoteCardTarget?.let { hl ->
        QuoteCardPreviewDialog(
            quoteText = hl.selectedText,
            noteText = hl.note,
            bookTitle = book?.title ?: "Lumina 墨韵",
            author = book?.author.orEmpty(),
            chapterTitle = hl.chapterTitle,
            palette = palette,
            onResultToast = onToast,
            onDismiss = { quoteCardTarget = null },
        )
    }
}

/**
 * 5. Koodo 风格内嵌「书签」面板。
 */
@Composable
fun ReaderBookmarksPanel(
    bookmarks: List<BookmarkEntity>,
    onToggleCurrentBookmark: () -> Unit,
    onSelectBookmark: (BookmarkEntity) -> Unit,
    onUpdateBookmarkNote: (Long, String?) -> Unit = { _, _ -> },
    onDeleteBookmark: (Long) -> Unit,
) {
    val colors = LuminaThemeAccess.colors
    var editingBookmark by remember { mutableStateOf<BookmarkEntity?>(null) }
    var noteDraft by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 22.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("书签 (${bookmarks.size})", fontSize = 13.sp, color = colors.labelSecondary)
            Text(
                text = "+ 添加当前页",
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                color = colors.accent,
                modifier = Modifier.iosClickable(hapticOnClick = true, onClick = onToggleCurrentBookmark),
            )
        }
        if (bookmarks.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(170.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text("暂无书签", fontSize = 14.sp, color = colors.labelTertiary)
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 160.dp, max = 320.dp),
            ) {
                items(bookmarks, key = { it.id }) { bm ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .iosClickable(hapticOnClick = true) { onSelectBookmark(bm) }
                            .padding(vertical = 11.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "${bm.chapterTitle} · ${(bm.progress * 100).toInt()}%",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium,
                                color = colors.labelPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (!bm.note.isNullOrBlank()) {
                                Text(
                                    text = bm.note,
                                    fontSize = 12.sp,
                                    color = colors.accent,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (bm.excerpt.isNotBlank()) {
                                Text(
                                    text = bm.excerpt,
                                    fontSize = 12.sp,
                                    color = colors.labelSecondary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.EditNote,
                                contentDescription = "编辑书签备注",
                                tint = if (bm.note.isNullOrBlank()) colors.labelTertiary else colors.accent,
                                modifier = Modifier
                                    .size(19.dp)
                                    .iosClickable(hapticOnClick = true) {
                                        editingBookmark = bm
                                        noteDraft = bm.note.orEmpty()
                                    },
                            )
                            Icon(
                                imageVector = Icons.Rounded.DeleteOutline,
                                contentDescription = "删除书签",
                                tint = colors.labelTertiary,
                                modifier = Modifier
                                    .size(19.dp)
                                    .iosClickable { onDeleteBookmark(bm.id) },
                            )
                        }
                    }
                    IosHairlineDivider()
                }
            }
        }
    }

    editingBookmark?.let { target ->
        AlertDialog(
            onDismissRequest = { editingBookmark = null },
            containerColor = colors.cardSurface,
            shape = RoundedCornerShape(22.dp),
            title = { Text("书签备注", color = colors.labelPrimary) },
            text = {
                OutlinedTextField(
                    value = noteDraft,
                    onValueChange = { noteDraft = it.take(120) },
                    placeholder = { Text("添加备注...") },
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onUpdateBookmarkNote(target.id, noteDraft)
                        editingBookmark = null
                    },
                ) {
                    Text("保存", color = colors.accent, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { editingBookmark = null }) {
                    Text("取消", color = colors.labelSecondary)
                }
            },
        )
    }
}

/**
 * 6. 新增 Koodo 同款「🔍 书内全文搜索」抽屉（检索当前书籍全部章节正文并点击直达）。
 */
@Composable
fun InBookSearchSheet(
    container: LuminaContainer,
    state: ReaderUiState,
    onJumpChapter: (chapterOrder: Int, locateText: String, charOffset: Long) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = LuminaThemeAccess.colors
    var query by remember { mutableStateOf("") }
    var searching by remember { mutableStateOf(false) }
    var scannedChapters by remember { mutableIntStateOf(0) }
    var results by remember { mutableStateOf<List<Triple<ChapterIndexEntity, String, Int>>>(emptyList()) }

    LaunchedEffect(query, state.book?.id) {
        val q = query.trim()
        val book = state.book
        if (q.length < 2 || book == null) {
            results = emptyList()
            scannedChapters = 0
            searching = false
            return@LaunchedEffect
        }
        searching = true
        scannedChapters = 0
        results = emptyList()
        delay(220)
        val hits = mutableListOf<Triple<ChapterIndexEntity, String, Int>>()
        var lastPublishMs = 0L
        withContext(Dispatchers.IO) {
            for ((chPos, ch) in state.chapters.withIndex()) {
                ensureActive()
                if (hits.size >= 60) break
                val content = runCatching { container.bookImportManager.loadChapter(book, ch) }.getOrNull()
                if (content != null) {
                    val plain = content.plainText
                    var searchFrom = 0
                    var chapterHits = 0
                    // 每章最多采集 3 处不同命中，避免长篇大章遗漏后半段关键句
                    while (searchFrom < plain.length && chapterHits < 3 && hits.size < 60) {
                        val idx = plain.indexOf(q, startIndex = searchFrom, ignoreCase = true)
                        if (idx < 0) break
                        val s = (idx - 18).coerceAtLeast(0)
                        val e = (idx + q.length + 42).coerceAtMost(plain.length)
                        val snippet = buildString {
                            if (s > 0) append("…")
                            append(plain.substring(s, e).replace('\n', ' '))
                            if (e < plain.length) append("…")
                        }
                        hits.add(Triple(ch, snippet, idx))
                        chapterHits++
                        searchFrom = (idx + q.length + 24).coerceAtLeast(idx + 1)
                    }
                }
                val nowMs = System.currentTimeMillis()
                if (nowMs - lastPublishMs >= 120L || chPos == state.chapters.lastIndex) {
                    lastPublishMs = nowMs
                    val snapshot = hits.toList()
                    val scanned = chPos + 1
                    withContext(Dispatchers.Main.immediate) {
                        results = snapshot
                        scannedChapters = scanned
                    }
                }
            }
        }
        results = hits.toList()
        scannedChapters = state.chapters.size
        searching = false
    }

    IosBottomSheetContainer(
        title = "书内全文搜索",
        trailingAction = {
            Text(
                text = "关闭",
                fontSize = 14.sp,
                color = colors.accent,
                modifier = Modifier.iosClickable(onClick = onDismiss),
            )
        },
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(42.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(colors.groupedBackground)
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(Icons.Rounded.Search, null, tint = colors.labelTertiary, modifier = Modifier.size(18.dp))
            Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                if (query.isEmpty()) {
                    Text("输入本书正文关键词（至少 2 字）", fontSize = 14.sp, color = colors.labelTertiary)
                }
                BasicTextField(
                    value = query,
                    onValueChange = { query = it },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = colors.labelPrimary),
                    cursorBrush = SolidColor(colors.accent),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (query.isNotEmpty()) {
                Icon(
                    Icons.Rounded.Close,
                    contentDescription = "清除",
                    tint = colors.labelTertiary,
                    modifier = Modifier.size(18.dp).iosClickable { query = "" },
                )
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        Text(
            text = when {
                query.trim().length < 2 -> "支持全书 ${state.chapters.size} 章流式检索"
                searching -> "已检索 $scannedChapters / ${state.chapters.size} 章 · 找到 ${results.size} 处"
                else -> "找到 ${results.size} 处匹配"
            },
            fontSize = 12.sp,
            color = colors.labelSecondary,
        )

        Spacer(modifier = Modifier.height(8.dp))

        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 180.dp, max = 340.dp),
        ) {
            items(results, key = { "${it.first.id}_${it.third}" }) { (ch, snippet, hitOffset) ->
                val activeQuery = query.trim()
                val highlightedSnippet = remember(snippet, activeQuery, colors.tintBlue) {
                    buildAnnotatedString {
                        val matchIdx = if (activeQuery.isNotEmpty()) snippet.indexOf(activeQuery, ignoreCase = true) else -1
                        if (matchIdx >= 0) {
                            append(snippet.substring(0, matchIdx))
                            withStyle(
                                SpanStyle(
                                    color = colors.tintBlue,
                                    fontWeight = FontWeight.SemiBold,
                                    background = colors.tintBlue.copy(alpha = 0.14f),
                                )
                            ) {
                                append(snippet.substring(matchIdx, (matchIdx + activeQuery.length).coerceAtMost(snippet.length)))
                            }
                            append(snippet.substring((matchIdx + activeQuery.length).coerceAtMost(snippet.length)))
                        } else {
                            append(snippet)
                        }
                    }
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .iosClickable(hapticOnClick = true) {
                            onJumpChapter(ch.chapterOrder, activeQuery, hitOffset.toLong())
                            onDismiss()
                        }
                        .padding(vertical = 11.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Text(
                        text = ch.title,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.labelPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = highlightedSnippet,
                        fontSize = 13.sp,
                        color = colors.labelSecondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                IosHairlineDivider()
            }
        }
    }
}

/**
 * 7. Koodo 风格「阅读选项」抽屉（对应顶栏「选项」入口，集中管理阅读行为、净化规则、自动滚屏、PDF/漫画参数）。
 */
@Composable
fun ReaderOptionsSheet(
    state: ReaderUiState,
    viewModel: ReaderViewModel,
    oneHandSummary: String = "已开启",
    restTimerMinutes: Int = 0,
    onSelectRestTimerMinutes: (Int) -> Unit = {},
    onOpenOneHandSettings: () -> Unit = {},
    onOpenPurification: () -> Unit,
    onOpenTts: () -> Unit,
    onOpenTapZoneEditor: () -> Unit,
    onOpenTxtRuleSheet: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = LuminaThemeAccess.colors
    val fmt = state.book?.format

    IosBottomSheetContainer(
        title = "阅读选项",
        trailingAction = {
            Text(
                text = "完成",
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = colors.accent,
                modifier = Modifier.iosClickable(onClick = onDismiss),
            )
        },
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 460.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // 分组 1：操控与交互（参考 Anx-Reader / Legado 清晰卡片分组）
            item {
                ReaderOptionsGroupCard(title = "操控与交互") {
                    ReaderNavValueRow(
                        label = "单手模式悬浮按键",
                        value = oneHandSummary,
                        onClick = {
                            onDismiss()
                            onOpenOneHandSettings()
                        },
                    )
                    IosHairlineDivider()
                    ReaderNavValueRow(
                        label = "九宫格触摸热区",
                        value = "自定义",
                        onClick = {
                            onDismiss()
                            onOpenTapZoneEditor()
                        },
                    )
                    IosHairlineDivider()
                    OptionToggleRow("音量键上下翻页", state.config.volumeKeyTurnPage) { v ->
                        viewModel.updateConfig { it.copy(volumeKeyTurnPage = v) }
                    }
                    IosHairlineDivider()
                    OptionToggleRow("边缘上下滑动调亮度", state.config.leftEdgeBrightnessGesture) { v ->
                        viewModel.updateConfig { it.copy(leftEdgeBrightnessGesture = v) }
                    }
                    IosHairlineDivider()
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("屏幕方向锁定", fontSize = 14.sp, color = colors.labelSecondary)
                        IosSegmentedControl(
                            items = ScreenOrientationMode.entries.map { it.label },
                            selectedIndex = ScreenOrientationMode.entries.indexOf(state.config.screenOrientation),
                            onSelected = { idx ->
                                viewModel.updateConfig { it.copy(screenOrientation = ScreenOrientationMode.entries[idx]) }
                            },
                        )
                    }
                }
            }

            // 分组 2：护眼与阅读辅助
            item {
                ReaderOptionsGroupCard(title = "护眼与阅读辅助") {
                    OptionToggleRow("专注护眼尺", state.config.focusRulerEnabled) { v ->
                        viewModel.updateConfig { it.copy(focusRulerEnabled = v) }
                    }
                    IosHairlineDivider()
                    val timerChoices = listOf(0, 15, 30, 45, 60)
                    val timerLabels = listOf("关闭", "15分", "30分", "45分", "60分")
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("护眼定时休息提醒", fontSize = 14.sp, color = colors.labelSecondary)
                        IosSegmentedControl(
                            items = timerLabels,
                            selectedIndex = timerChoices.indexOf(restTimerMinutes).coerceAtLeast(0),
                            onSelected = { idx -> onSelectRestTimerMinutes(timerChoices[idx]) },
                        )
                    }
                    IosHairlineDivider()
                    ReaderStepperSliderRow(
                        label = "自动滚屏速度",
                        value = state.config.autoScrollSpeedPxPerSec,
                        valueRange = 20f..220f,
                        step = 15f,
                        valueDisplay = "${state.config.autoScrollSpeedPxPerSec.toInt()}",
                        onValueChange = { v -> viewModel.updateConfig { it.copy(autoScrollSpeedPxPerSec = v) } },
                    )
                    IosHairlineDivider()
                    OptionToggleRow("阅读时保持屏幕常亮", state.config.keepScreenOn) { v ->
                        viewModel.updateConfig { it.copy(keepScreenOn = v) }
                    }
                    IosHairlineDivider()
                    OptionToggleRow("页眉与页脚", state.config.showMinimalFooter) { v ->
                        viewModel.updateConfig { it.copy(showMinimalFooter = v) }
                    }
                }
            }

            // 分组 3：文档与工具（按书籍格式自动收敛显示）
            item {
                ReaderOptionsGroupCard(title = "文档与工具") {
                    if (fmt == BookFormat.PDF) {
                        OptionToggleRow("PDF 连续上下滚动", state.config.pageFlipMode == PageFlipMode.VERTICAL_SCROLL) { v ->
                            viewModel.updateConfig {
                                it.copy(pageFlipMode = if (v) PageFlipMode.VERTICAL_SCROLL else PageFlipMode.SLIDE_COVER)
                            }
                        }
                        IosHairlineDivider()
                        OptionToggleRow("PDF 文本重排", state.pdfReflowMode) {
                            viewModel.togglePdfReflowMode()
                        }
                        IosHairlineDivider()
                        OptionToggleRow("PDF 自动切边", state.config.pdfAutoCropMargin) { v ->
                            viewModel.updateConfig { it.copy(pdfAutoCropMargin = v) }
                        }
                        IosHairlineDivider()
                        OptionToggleRow("PDF 夜间反色", state.config.pdfNightInvert) { v ->
                            viewModel.updateConfig { it.copy(pdfNightInvert = v) }
                        }
                        IosHairlineDivider()
                    }
                    if (fmt == BookFormat.CBZ || fmt == BookFormat.CBR) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("漫画阅读方向", fontSize = 14.sp, color = colors.labelSecondary)
                            IosSegmentedControl(
                                items = ComicReadingDirection.entries.map { it.label },
                                selectedIndex = ComicReadingDirection.entries.indexOf(state.config.comicDirection),
                                onSelected = { idx ->
                                    viewModel.updateConfig { it.copy(comicDirection = ComicReadingDirection.entries[idx]) }
                                },
                            )
                        }
                        IosHairlineDivider()
                        OptionToggleRow("双页拼图（Spread）", state.config.comicDoublePageSpread) { v ->
                            viewModel.updateConfig { it.copy(comicDoublePageSpread = v) }
                        }
                        IosHairlineDivider()
                        OptionToggleRow("自动切白边", state.config.pdfAutoCropMargin) { v ->
                            viewModel.updateConfig { it.copy(pdfAutoCropMargin = v) }
                        }
                        IosHairlineDivider()
                        OptionToggleRow("夜间反色", state.config.pdfNightInvert) { v ->
                            viewModel.updateConfig { it.copy(pdfNightInvert = v) }
                        }
                        IosHairlineDivider()
                    }
                    if (fmt == BookFormat.TXT) {
                        ReaderNavValueRow(
                            label = "TXT 分章规则与编码修复",
                            value = state.book.encoding,
                            onClick = {
                                onDismiss()
                                onOpenTxtRuleSheet()
                            },
                        )
                        IosHairlineDivider()
                    }
                    ReaderNavValueRow(
                        label = "正文净化规则",
                        value = "${state.activeRules.size} 条生效",
                        onClick = {
                            onDismiss()
                            onOpenPurification()
                        },
                    )
                    IosHairlineDivider()
                    ReaderNavValueRow(
                        label = "语音听书",
                        value = String.format(Locale.US, "%.1fx", state.config.ttsSpeechRate),
                        onClick = {
                            onDismiss()
                            onOpenTts()
                        },
                    )
                    IosHairlineDivider()
                    OptionToggleRow("本书独立排版配置", state.hasPerBookConfig) { v ->
                        viewModel.togglePerBookOverride(v)
                    }
                }
            }
        }
    }
}

@Composable
private fun ReaderOptionsGroupCard(
    title: String,
    content: @Composable () -> Unit,
) {
    val colors = LuminaThemeAccess.colors
    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Text(
            text = title,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            color = colors.labelSecondary,
            modifier = Modifier.padding(start = 4.dp),
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(colors.groupedBackground)
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            content()
        }
    }
}

@Composable
private fun OptionToggleRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    val colors = LuminaThemeAccess.colors
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, fontSize = 15.sp, color = colors.labelPrimary, modifier = Modifier.weight(1f).padding(end = 12.dp))
        IosSwitch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun ReaderNavValueRow(
    label: String,
    value: String,
    onClick: () -> Unit,
) {
    val colors = LuminaThemeAccess.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .iosClickable(hapticOnClick = true, onClick = onClick)
            .padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, fontSize = 15.sp, color = colors.labelPrimary)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(value, fontSize = 14.sp, color = colors.labelSecondary)
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = null,
                tint = colors.labelTertiary,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

/**
 * Koodo 标志性「标签 + `-` + 空心环滑块 + `+` + 数值」单行微调控件。
 */
@Composable
private fun ReaderStepperSliderRow(
    label: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    step: Float,
    valueDisplay: String,
    onValueChange: (Float) -> Unit,
) {
    val colors = LuminaThemeAccess.colors
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = label,
            fontSize = 15.sp,
            color = colors.labelPrimary,
            modifier = Modifier.width(74.dp),
            maxLines = 1,
        )
        Icon(
            imageVector = Icons.Rounded.Remove,
            contentDescription = "减小",
            tint = colors.labelSecondary,
            modifier = Modifier
                .size(22.dp)
                .iosClickable(pressedScale = 0.88f, hapticOnClick = true) {
                    onValueChange((value - step).coerceIn(valueRange.start, valueRange.endInclusive))
                },
        )
        IosSlider(
            value = value,
            valueRange = valueRange,
            onValueChange = onValueChange,
            modifier = Modifier.weight(1f),
            activeTrackColor = colors.accent,
        )
        Icon(
            imageVector = Icons.Rounded.Add,
            contentDescription = "增大",
            tint = colors.labelSecondary,
            modifier = Modifier
                .size(22.dp)
                .iosClickable(pressedScale = 0.88f, hapticOnClick = true) {
                    onValueChange((value + step).coerceIn(valueRange.start, valueRange.endInclusive))
                },
        )
        Text(
            text = valueDisplay,
            fontSize = 13.sp,
            color = colors.labelSecondary,
            modifier = Modifier.width(34.dp),
        )
    }
}
