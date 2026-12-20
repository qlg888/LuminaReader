package com.luminareader.feature.reader.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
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
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.luminareader.LuminaContainer
import com.luminareader.core.designsystem.IosBottomSheetContainer
import com.luminareader.core.designsystem.IosHairlineDivider
import com.luminareader.core.designsystem.IosPillButton
import com.luminareader.core.designsystem.IosSegmentedControl
import com.luminareader.core.designsystem.IosSlider
import com.luminareader.core.designsystem.IosSwitch
import com.luminareader.core.designsystem.IosTokens
import com.luminareader.core.designsystem.LuminaThemeAccess
import com.luminareader.core.designsystem.ReaderThemes
import com.luminareader.core.designsystem.iosClickable
import com.luminareader.core.font.FontSourceType
import com.luminareader.core.model.ChineseConversionMode
import com.luminareader.core.model.ReaderThemeId
import com.luminareader.core.model.TypographyPreset
import com.luminareader.feature.reader.ReaderUiState
import com.luminareader.feature.reader.ReaderViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.Locale

/**
 * 静读天下级超级「Aa 排版、字体管家与主题控制台」（iOS 半屏抽屉）：
 * - Tab 0 排版：单书独立配置、预设方案保存与切换、字号/行距/段距/字距、四向页边距独立调节、首行缩进
 * - Tab 1 字体：中英混排独立字体、300~700 字重滑块、描边加粗、盘古之白、简繁转换、SAF 导入与系统字体扫描（自身 FontFamily 渲染预览）
 * - Tab 2 主题：6 套内置高质感主题 + 自定义背景/文字颜色取色器 + 自定义背景图/纹理
 */
@Composable
fun SuperTypographySheet(
    container: LuminaContainer,
    state: ReaderUiState,
    viewModel: ReaderViewModel,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val colors = LuminaThemeAccess.colors
    val presets by container.preferencesRepository.presetsFlow.collectAsState(initial = emptyList())
    val allFonts by container.fontManager.allFonts.collectAsState()
    val systemFonts by container.fontManager.systemFonts.collectAsState()

    var activeTab by remember { mutableIntStateOf(0) } // 0=排版, 1=字体, 2=主题
    var showSavePresetDialog by remember { mutableStateOf(false) }
    var presetNameInput by remember { mutableStateOf("") }
    var fontTargetSlot by remember { mutableIntStateOf(0) } // 0=中文字体, 1=西文/数字字体
    var fontFilter by remember { mutableIntStateOf(0) } // 0=全部 1=内置 2=导入 3=系统
    var colorEditTarget by remember { mutableIntStateOf(0) } // 0=背景色, 1=文字色

    // SAF 导入外部字体
    val fontPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                container.fontManager.importFontFromUri(uri)
                    .onSuccess { font ->
                        viewModel.updateConfig {
                            if (fontTargetSlot == 0) it.copy(chineseFontId = font.id)
                            else it.copy(latinFontId = font.id)
                        }
                        viewModel.showToast("已导入并应用字体：${font.displayName}")
                    }
                    .onFailure { err ->
                        viewModel.showToast("字体导入失败：${err.message}")
                    }
            }
        }
    }

    // SAF 选取自定义背景图片/纹理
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
                    viewModel.showToast("已应用自定义纸张背景图")
                } else {
                    viewModel.showToast("背景图读取失败")
                }
            }
        }
    }

    IosBottomSheetContainer(
        title = "Aa 排版与字体控制台",
        trailingAction = {
            Text(
                text = "完成",
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                color = colors.accent,
                modifier = Modifier.iosClickable(onClick = onDismiss),
            )
        },
    ) {
        IosSegmentedControl(
            items = listOf("排版与边距", "字体管家", "主题与纹理"),
            selectedIndex = activeTab,
            onSelected = { activeTab = it },
        )

        Spacer(modifier = Modifier.height(12.dp))

        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 280.dp, max = 440.dp),
            contentPadding = PaddingValues(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            when (activeTab) {
                0 -> {
                    // === Tab 0: 全方位排版、预设与四向页边距 ===
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("单书独立排版配置", style = MaterialTheme.typography.bodyLarge, color = colors.labelPrimary)
                                Text(
                                    text = if (state.hasPerBookConfig) "当前仅对本书独立生效" else "当前跟随全局默认配置",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = colors.labelSecondary,
                                )
                            }
                            IosSwitch(
                                checked = state.hasPerBookConfig,
                                onCheckedChange = viewModel::togglePerBookOverride,
                            )
                        }
                    }

                    item { IosHairlineDivider() }

                    // 排版预设方案一键切换与保存
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text("排版预设方案", style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold), color = colors.labelPrimary)
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = "恢复默认",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = colors.labelSecondary,
                                        modifier = Modifier
                                            .clip(CircleShape)
                                            .background(colors.groupedBackground)
                                            .iosClickable(hapticOnClick = true) {
                                                viewModel.updateConfig { cur ->
                                                    cur.copy(
                                                        fontSizeSp = 18.5f,
                                                        lineHeightMultiplier = 1.65f,
                                                        paragraphSpacingDp = 12f,
                                                        letterSpacingEm = 0.02f,
                                                        marginTopDp = 44f,
                                                        marginBottomDp = 36f,
                                                        marginStartDp = 22f,
                                                        marginEndDp = 22f,
                                                        firstLineIndentEnabled = true,
                                                        fontWeight = 400,
                                                        textStrokeWidthPx = 0f,
                                                    )
                                                }
                                                viewModel.showToast("已恢复默认排版参数")
                                            }
                                            .padding(horizontal = 10.dp, vertical = 5.dp),
                                    )
                                    Row(
                                        modifier = Modifier
                                            .clip(CircleShape)
                                            .background(colors.accentSoft)
                                            .iosClickable(hapticOnClick = true) {
                                                presetNameInput = ""
                                                showSavePresetDialog = true
                                            }
                                            .padding(horizontal = 10.dp, vertical = 5.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                                    ) {
                                        Icon(Icons.Rounded.Add, null, tint = colors.accent, modifier = Modifier.size(14.dp))
                                        Text("存为预设", fontSize = 12.sp, color = colors.accent, fontWeight = FontWeight.Medium)
                                    }
                                }
                            }
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(presets, key = { it.id }) { preset ->
                                    Row(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(colors.cardSurface)
                                            .border(IosTokens.HairlineWidth, colors.separator, RoundedCornerShape(12.dp))
                                            .iosClickable(hapticOnClick = true) {
                                                viewModel.updateConfig { preset.config }
                                                viewModel.showToast("已切换至「${preset.name}」预设")
                                            }
                                            .padding(horizontal = 12.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Text(preset.name, fontSize = 13.sp, color = colors.labelPrimary, fontWeight = FontWeight.Medium)
                                        if (!preset.id.startsWith("preset_")) {
                                            Icon(
                                                imageVector = Icons.Rounded.DeleteOutline,
                                                contentDescription = "删除预设",
                                                tint = colors.labelTertiary,
                                                modifier = Modifier
                                                    .size(15.dp)
                                                    .iosClickable {
                                                        scope.launch { container.preferencesRepository.deletePreset(preset.id) }
                                                    },
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    item { IosHairlineDivider() }

                    // 字号 / 行距 / 段距 / 字距
                    item {
                        LabeledSliderRow(
                            label = "字号",
                            valueText = "${String.format(Locale.US, "%.1f", state.config.fontSizeSp)} sp",
                            value = state.config.fontSizeSp,
                            valueRange = 12f..36f,
                            onValueChange = { v -> viewModel.updateConfig { it.copy(fontSizeSp = v) } },
                        )
                    }
                    item {
                        LabeledSliderRow(
                            label = "行间距",
                            valueText = "${String.format(Locale.US, "%.2f", state.config.lineHeightMultiplier)}x",
                            value = state.config.lineHeightMultiplier,
                            valueRange = 1.0f..2.5f,
                            onValueChange = { v -> viewModel.updateConfig { it.copy(lineHeightMultiplier = v) } },
                        )
                    }
                    item {
                        LabeledSliderRow(
                            label = "段间距",
                            valueText = "${state.config.paragraphSpacingDp.toInt()} dp",
                            value = state.config.paragraphSpacingDp,
                            valueRange = 0f..32f,
                            onValueChange = { v -> viewModel.updateConfig { it.copy(paragraphSpacingDp = v) } },
                        )
                    }
                    item {
                        LabeledSliderRow(
                            label = "字间距",
                            valueText = "${String.format(Locale.US, "%.2f", state.config.letterSpacingEm)} em",
                            value = state.config.letterSpacingEm,
                            valueRange = -0.02f..0.15f,
                            onValueChange = { v -> viewModel.updateConfig { it.copy(letterSpacingEm = v) } },
                        )
                    }

                    item { IosHairlineDivider() }

                    // 四向页边距独立调节
                    item {
                        Text(
                            text = "上下左右四向页边距独立调节",
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = colors.labelPrimary,
                        )
                    }
                    item {
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Box(modifier = Modifier.weight(1f)) {
                                LabeledSliderRow(
                                    label = "上边距",
                                    valueText = "${state.config.marginTopDp.toInt()}dp",
                                    value = state.config.marginTopDp,
                                    valueRange = 12f..88f,
                                    onValueChange = { v -> viewModel.updateConfig { it.copy(marginTopDp = v) } },
                                )
                            }
                            Box(modifier = Modifier.weight(1f)) {
                                LabeledSliderRow(
                                    label = "下边距",
                                    valueText = "${state.config.marginBottomDp.toInt()}dp",
                                    value = state.config.marginBottomDp,
                                    valueRange = 12f..88f,
                                    onValueChange = { v -> viewModel.updateConfig { it.copy(marginBottomDp = v) } },
                                )
                            }
                        }
                    }
                    item {
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Box(modifier = Modifier.weight(1f)) {
                                LabeledSliderRow(
                                    label = "左边距",
                                    valueText = "${state.config.marginStartDp.toInt()}dp",
                                    value = state.config.marginStartDp,
                                    valueRange = 8f..56f,
                                    onValueChange = { v -> viewModel.updateConfig { it.copy(marginStartDp = v) } },
                                )
                            }
                            Box(modifier = Modifier.weight(1f)) {
                                LabeledSliderRow(
                                    label = "右边距",
                                    valueText = "${state.config.marginEndDp.toInt()}dp",
                                    value = state.config.marginEndDp,
                                    valueRange = 8f..56f,
                                    onValueChange = { v -> viewModel.updateConfig { it.copy(marginEndDp = v) } },
                                )
                            }
                        }
                    }

                    item { IosHairlineDivider() }

                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("首行缩进两字符", style = MaterialTheme.typography.bodyLarge, color = colors.labelPrimary)
                            IosSwitch(
                                checked = state.config.firstLineIndentEnabled,
                                onCheckedChange = { checked -> viewModel.updateConfig { it.copy(firstLineIndentEnabled = checked) } },
                            )
                        }
                    }
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("阅读时保持屏幕常亮", style = MaterialTheme.typography.bodyLarge, color = colors.labelPrimary)
                            IosSwitch(
                                checked = state.config.keepScreenOn,
                                onCheckedChange = { checked -> viewModel.updateConfig { it.copy(keepScreenOn = checked) } },
                            )
                        }
                    }
                }

                1 -> {
                    // === Tab 1: 超级字体管家（字重/描边/盘古/简繁/中英混排/自身 FontFamily 渲染） ===
                    item {
                        LabeledSliderRow(
                            label = "字重微调（300~700 防细体发虚）",
                            valueText = "${state.config.fontWeight}",
                            value = state.config.fontWeight.toFloat(),
                            valueRange = 300f..700f,
                            steps = 7,
                            onValueChange = { v -> viewModel.updateConfig { it.copy(fontWeight = v.toInt()) } },
                        )
                    }
                    item {
                        LabeledSliderRow(
                            label = "文字描边加粗（墨水感增强）",
                            valueText = "${String.format(Locale.US, "%.1f", state.config.textStrokeWidthPx)} px",
                            value = state.config.textStrokeWidthPx,
                            valueRange = 0f..2.0f,
                            onValueChange = { v -> viewModel.updateConfig { it.copy(textStrokeWidthPx = v) } },
                        )
                    }
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("盘古之白（中英文/数字自动加空格）", style = MaterialTheme.typography.bodyMedium, color = colors.labelPrimary)
                            IosSwitch(
                                checked = state.config.panguSpacingEnabled,
                                onCheckedChange = { checked -> viewModel.updateConfig { it.copy(panguSpacingEnabled = checked) } },
                            )
                        }
                    }
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("简体 ↔ 繁体无损实时转换", style = MaterialTheme.typography.labelMedium, color = colors.labelSecondary)
                            IosSegmentedControl(
                                items = ChineseConversionMode.entries.map { it.label },
                                selectedIndex = ChineseConversionMode.entries.indexOf(state.config.chineseConversionMode),
                                onSelected = { idx ->
                                    viewModel.updateConfig { it.copy(chineseConversionMode = ChineseConversionMode.entries[idx]) }
                                },
                            )
                        }
                    }

                    item { IosHairlineDivider() }

                    item {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            IosPillButton(
                                text = "导入外部字体",
                                modifier = Modifier.weight(1f),
                                onClick = { fontPicker.launch(arrayOf("*/*")) },
                            )
                            IosPillButton(
                                text = "扫描系统字体 (${systemFonts.size})",
                                modifier = Modifier.weight(1f),
                                containerColor = colors.accentSoft,
                                contentColor = colors.accent,
                                onClick = {
                                    scope.launch {
                                        val scanned = container.fontManager.scanSystemFonts()
                                        viewModel.showToast("已扫描 /system/fonts：${scanned.size} 款")
                                        fontFilter = 3
                                    }
                                },
                            )
                        }
                    }

                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            IosSegmentedControl(
                                items = listOf("中文字体槽位", "西文/数字字体槽位"),
                                selectedIndex = fontTargetSlot,
                                onSelected = { fontTargetSlot = it },
                            )
                            IosSegmentedControl(
                                items = listOf("全部", "内置", "外部导入", "系统"),
                                selectedIndex = fontFilter,
                                onSelected = { fontFilter = it },
                            )
                        }
                    }

                    val filtered = when (fontFilter) {
                        1 -> allFonts.filter { it.source == FontSourceType.BUILT_IN }
                        2 -> allFonts.filter { it.source == FontSourceType.IMPORTED }
                        3 -> allFonts.filter { it.source == FontSourceType.SYSTEM }
                        else -> allFonts
                    }

                    items(filtered, key = { it.id }) { font ->
                        val selected = if (fontTargetSlot == 0) {
                            state.config.chineseFontId == font.id
                        } else {
                            state.config.latinFontId == font.id
                        }
                        val previewFamily = remember(font.id) {
                            container.fontManager.resolvePreviewFontFamily(font)
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (selected) colors.accentSoft else colors.cardSurface)
                                .border(
                                    width = if (selected) 1.dp else IosTokens.HairlineWidth,
                                    color = if (selected) colors.accent else colors.separator,
                                    shape = RoundedCornerShape(12.dp),
                                )
                                .iosClickable(hapticOnClick = true) {
                                    viewModel.updateConfig {
                                        if (fontTargetSlot == 0) it.copy(chineseFontId = font.id)
                                        else it.copy(latinFontId = font.id)
                                    }
                                }
                                .padding(horizontal = 14.dp, vertical = 11.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                // 使用该字体自身 FontFamily 渲染名称，所见即所得
                                Text(
                                    text = font.displayName,
                                    fontFamily = previewFamily,
                                    fontSize = 17.sp,
                                    color = if (selected) colors.accent else colors.labelPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "墨韵排版 · Typography 2026 (${font.source.label})",
                                    fontFamily = previewFamily,
                                    fontSize = 12.sp,
                                    color = colors.labelSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (font.source == FontSourceType.IMPORTED) {
                                Icon(
                                    imageVector = Icons.Rounded.DeleteOutline,
                                    contentDescription = "删除导入字体",
                                    tint = colors.labelTertiary,
                                    modifier = Modifier
                                        .size(20.dp)
                                        .iosClickable {
                                            scope.launch { container.fontManager.deleteImportedFont(font) }
                                        },
                                )
                            } else if (selected) {
                                Text("✓", color = colors.accent, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }

                2 -> {
                    // === Tab 2: 6 套高质感主题 + 自定义取色器 + 自定义背景纹理图 ===
                    item {
                        Text("内置 6 套高质感阅读主题", style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold), color = colors.labelPrimary)
                    }
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            ReaderThemes.BuiltInThemes.chunked(3).forEach { row ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    row.forEach { theme ->
                                        val selected = state.config.themeId == theme.id
                                        Column(
                                            modifier = Modifier
                                                .weight(1f)
                                                .clip(RoundedCornerShape(14.dp))
                                                .background(theme.background)
                                                .border(
                                                    width = if (selected) 2.dp else 0.5.dp,
                                                    color = if (selected) colors.accent else colors.separator,
                                                    shape = RoundedCornerShape(14.dp),
                                                )
                                                .iosClickable(hapticOnClick = true) {
                                                    viewModel.updateConfig { it.copy(themeId = theme.id) }
                                                }
                                                .padding(vertical = 12.dp, horizontal = 8.dp),
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.spacedBy(4.dp),
                                        ) {
                                            Text("Aa", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = theme.text)
                                            Text(
                                                text = theme.name,
                                                fontSize = 11.sp,
                                                color = theme.secondaryText,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    item { IosHairlineDivider() }

                    // 自定义背景图 / 纸张纹理
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(Icons.Rounded.Image, null, tint = colors.accent, modifier = Modifier.size(20.dp))
                                Text("自定义背景图 / 纸张纹理", style = MaterialTheme.typography.bodyMedium, color = colors.labelPrimary)
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (!state.config.customBackgroundImagePath.isNullOrBlank()) {
                                    Text(
                                        text = "清除",
                                        fontSize = 13.sp,
                                        color = colors.destructive,
                                        modifier = Modifier
                                            .clip(CircleShape)
                                            .iosClickable {
                                                viewModel.updateConfig { it.copy(customBackgroundImagePath = null) }
                                            }
                                            .padding(horizontal = 8.dp, vertical = 5.dp),
                                    )
                                }
                                IosPillButton(
                                    text = "从相册选择",
                                    containerColor = colors.accentSoft,
                                    contentColor = colors.accent,
                                    onClick = { bgImagePicker.launch("image/*") },
                                )
                            }
                        }
                    }

                    item { IosHairlineDivider() }

                    // 自定义颜色取色器（背景色 / 文字色）
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("自定义颜色取色器", style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold), color = colors.labelPrimary)
                            IosSegmentedControl(
                                items = listOf("自定义背景色", "自定义文字色"),
                                selectedIndex = colorEditTarget,
                                onSelected = { colorEditTarget = it },
                            )

                            val currentColor = Color(
                                if (colorEditTarget == 0) state.config.customBackgroundArgb
                                else state.config.customTextArgb
                            )
                            val swatches = if (colorEditTarget == 0) {
                                listOf(0xFFFDFBF7, 0xFFF4ECD8, 0xFFE6EFE9, 0xFFE9EEF5, 0xFF1B1F23, 0xFF0D0D0F)
                            } else {
                                listOf(0xFF1D1D1F, 0xFF3A2E25, 0xFF213527, 0xFFB8C4D4, 0xFFE5E5EA, 0xFFD4A373)
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                swatches.forEach { argb ->
                                    Box(
                                        modifier = Modifier
                                            .size(38.dp)
                                            .clip(CircleShape)
                                            .background(Color(argb))
                                            .border(1.dp, colors.separator, CircleShape)
                                            .iosClickable(hapticOnClick = true) {
                                                viewModel.updateConfig {
                                                    if (colorEditTarget == 0) {
                                                        it.copy(themeId = ReaderThemeId.CUSTOM, customBackgroundArgb = argb)
                                                    } else {
                                                        it.copy(themeId = ReaderThemeId.CUSTOM, customTextArgb = argb)
                                                    }
                                                }
                                            },
                                    )
                                }
                            }

                            val r = (currentColor.red * 255f)
                            val g = (currentColor.green * 255f)
                            val b = (currentColor.blue * 255f)
                            fun updateRgb(nr: Float, ng: Float, nb: Float) {
                                val argb = Color(nr / 255f, ng / 255f, nb / 255f, 1f).toArgb().toLong() and 0xFFFFFFFFL
                                viewModel.updateConfig {
                                    if (colorEditTarget == 0) {
                                        it.copy(themeId = ReaderThemeId.CUSTOM, customBackgroundArgb = argb)
                                    } else {
                                        it.copy(themeId = ReaderThemeId.CUSTOM, customTextArgb = argb)
                                    }
                                }
                            }
                            LabeledSliderRow("R 红", "${r.toInt()}", r, 0f..255f) { updateRgb(it, g, b) }
                            LabeledSliderRow("G 绿", "${g.toInt()}", g, 0f..255f) { updateRgb(r, it, b) }
                            LabeledSliderRow("B 蓝", "${b.toInt()}", b, 0f..255f) { updateRgb(r, g, it) }
                        }
                    }
                }
            }
        }
    }

    if (showSavePresetDialog) {
        AlertDialog(
            onDismissRequest = { showSavePresetDialog = false },
            containerColor = colors.elevatedSurface,
            shape = RoundedCornerShape(IosTokens.CardCornerRadius),
            title = { Text("保存当前排版为预设方案", color = colors.labelPrimary) },
            text = {
                OutlinedTextField(
                    value = presetNameInput,
                    onValueChange = { presetNameInput = it },
                    placeholder = { Text("例如：午后阳光、通勤护眼") },
                    singleLine = true,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val name = presetNameInput.trim()
                        if (name.isNotEmpty()) {
                            scope.launch {
                                container.preferencesRepository.savePreset(
                                    TypographyPreset(
                                        id = "user_${System.currentTimeMillis()}",
                                        name = name,
                                        config = state.config,
                                    )
                                )
                                viewModel.showToast("已保存排版预设「$name」")
                            }
                            showSavePresetDialog = false
                        }
                    }
                ) {
                    Text("保存", color = colors.accent, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showSavePresetDialog = false }) {
                    Text("取消", color = colors.labelSecondary)
                }
            },
        )
    }
}

@Composable
private fun LabeledSliderRow(
    label: String,
    valueText: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    steps: Int = 0,
    onValueChange: (Float) -> Unit,
) {
    val colors = LuminaThemeAccess.colors
    Column {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(label, style = MaterialTheme.typography.bodyMedium, color = colors.labelPrimary)
            Text(valueText, style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold), color = colors.accent)
        }
        IosSlider(
            value = value.coerceIn(valueRange.start, valueRange.endInclusive),
            onValueChange = onValueChange,
            valueRange = valueRange,
            activeTrackColor = colors.accent,
        )
    }
}
