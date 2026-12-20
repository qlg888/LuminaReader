package com.luminareader.feature.reader.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.luminareader.core.designsystem.IosBottomSheetContainer
import com.luminareader.core.designsystem.IosHairlineDivider
import com.luminareader.core.designsystem.IosPillButton
import com.luminareader.core.designsystem.LuminaThemeAccess
import com.luminareader.core.designsystem.iosClickable
import com.luminareader.core.model.ReadingConfig
import com.luminareader.core.model.TapZoneCommand

/**
 * 1. 参考 Legado & Koodo Reader 的「3×3 可视化自定义触摸热区编辑器」：
 * 点击任意九宫格区域循环切换（上一页 / 下一页 / 唤出菜单 / 无操作），并支持 3 套经典单手/全屏预设一键套用。
 */
@Composable
fun TapZoneEditorSheet(
    currentZones: List<TapZoneCommand>,
    onUpdateZones: (List<TapZoneCommand>) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = LuminaThemeAccess.colors
    val zones = if (currentZones.size == 9) currentZones else ReadingConfig.DEFAULT_TAP_ZONES

    IosBottomSheetContainer(
        title = "自定义触摸区域与功能",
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
        Text(
            text = "点击下方 3×3 屏幕示意区域循环切换点击功能，即时保存生效。",
            fontSize = 13.sp,
            color = colors.labelSecondary,
        )
        Spacer(modifier = Modifier.height(12.dp))

        // 预设一键切换
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            listOf(
                "标准三列" to ReadingConfig.DEFAULT_TAP_ZONES,
                "单手右手" to ReadingConfig.RIGHT_HAND_ONE_THUMB_ZONES,
                "全屏下翻" to ReadingConfig.ALL_NEXT_CENTER_MENU_ZONES,
            ).forEach { (label, preset) ->
                val isMatch = zones == preset
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(CircleShape)
                        .background(if (isMatch) colors.accent else colors.groupedBackground)
                        .iosClickable(pressedScale = 0.95f, hapticOnClick = true) {
                            onUpdateZones(preset)
                        }
                        .padding(vertical = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = label,
                        fontSize = 12.sp,
                        fontWeight = if (isMatch) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (isMatch) colors.accentOnAccent else colors.labelPrimary,
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        // 3 × 3 可视化交互九宫格
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(colors.groupedBackground)
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            for (row in 0..2) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    for (col in 0..2) {
                        val idx = row * 3 + col
                        val cmd = zones[idx]
                        val cellBg = when (cmd) {
                            TapZoneCommand.PREV_PAGE -> if (colors.isDark) Color(0xFF1E2D36) else Color(0xFFDFECF3)
                            TapZoneCommand.NEXT_PAGE -> if (colors.isDark) Color(0xFF1C302B) else Color(0xFFD7EFEA)
                            TapZoneCommand.TOGGLE_MENU -> if (colors.isDark) Color(0xFF342C1D) else Color(0xFFFAF0D7)
                            TapZoneCommand.NONE -> colors.cardSurface
                        }
                        val cellText = when (cmd) {
                            TapZoneCommand.PREV_PAGE -> if (colors.isDark) Color(0xFF7BC2E6) else Color(0xFF23668B)
                            TapZoneCommand.NEXT_PAGE -> if (colors.isDark) Color(0xFF56C9A8) else Color(0xFF16785E)
                            TapZoneCommand.TOGGLE_MENU -> if (colors.isDark) Color(0xFFEBC066) else Color(0xFF9C6D1E)
                            TapZoneCommand.NONE -> colors.labelTertiary
                        }
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .aspectRatio(1.25f)
                                .clip(RoundedCornerShape(12.dp))
                                .background(cellBg)
                                .border(0.5.dp, cellText.copy(alpha = 0.25f), RoundedCornerShape(12.dp))
                                .iosClickable(pressedScale = 0.94f, hapticOnClick = true) {
                                    val all = TapZoneCommand.entries
                                    val nextCmd = all[(all.indexOf(cmd) + 1) % all.size]
                                    val updated = zones.toMutableList().apply { this[idx] = nextCmd }
                                    onUpdateZones(updated)
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = cmd.label,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                color = cellText,
                            )
                        }
                    }
                }
            }
        }
    }
}

private data class TxtRulePreset(
    val name: String,
    val regex: String,
    val example: String,
)

private val LegadoTxtPresets = listOf(
    TxtRulePreset(
        name = "标准中英章节（默认）",
        regex = "",
        example = "第一章 / 第12回 / 卷二 / Chapter 1",
    ),
    TxtRulePreset(
        name = "纯数字/正文序号",
        regex = "^(?:正文\\s*)?[0-9]{1,5}[\\s\\.、：:-].{0,36}$",
        example = "001 初入江湖 / 正文 12 启程",
    ),
    TxtRulePreset(
        name = "方括号/星号网文格式",
        regex = "^[【\\[\\(（☆★◆].{1,36}[】\\]\\)）]?.*$",
        example = "【第一章】风云再起 / ☆、楔子",
    ),
    TxtRulePreset(
        name = "中文数字序号",
        regex = "^[零一二三四五六七八九十百千万]{1,6}[、\\.\\s].{0,32}$",
        example = "一、雪夜故人 / 十二、归途",
    ),
)

/**
 * 2. 参考 Legado「TXT 目录规则 & 字符编码切换」抽屉：
 * 遇到特殊网文格式或乱码编码 TXT 时，支持选择预设正则 / 手写自定义正则 / 强制切换编码并一键原子重新分章！
 */
@Composable
fun TxtChapterRuleSheet(
    currentEncoding: String,
    onApplyReparse: (customRegex: String?, forcedEncoding: String?) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = LuminaThemeAccess.colors
    var selectedEncoding by remember { mutableStateOf("自动探测") }
    var customRegex by remember { mutableStateOf("") }
    var testLine by remember { mutableStateOf("【第001章】破晓之时") }

    val encodings = listOf("自动探测", "UTF-8", "GB18030", "Big5", "UTF-16LE", "UTF-16BE")
    val regexError = remember(customRegex) {
        if (customRegex.isBlank()) null
        else runCatching { Regex(customRegex); null }.getOrElse { it.message ?: "正则无效" }
    }
    val testMatched = remember(customRegex, testLine, regexError) {
        if (customRegex.isBlank() || regexError != null) null
        else runCatching { Regex(customRegex).matches(testLine.trim()) }.getOrDefault(false)
    }

    IosBottomSheetContainer(
        title = "TXT 分章规则与编码修复",
        trailingAction = {
            Text(
                text = "取消",
                fontSize = 14.sp,
                color = colors.labelSecondary,
                modifier = Modifier.iosClickable(onClick = onDismiss),
            )
        },
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 440.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "文件编码（当前：$currentEncoding）",
                        fontSize = 13.sp,
                        color = colors.labelSecondary,
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(encodings) { enc ->
                            val active = selectedEncoding == enc
                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(if (active) colors.accent else colors.groupedBackground)
                                    .iosClickable(pressedScale = 0.95f) { selectedEncoding = enc }
                                    .padding(horizontal = 13.dp, vertical = 7.dp),
                            ) {
                                Text(
                                    text = enc,
                                    fontSize = 12.sp,
                                    color = if (active) colors.accentOnAccent else colors.labelPrimary,
                                )
                            }
                        }
                    }
                }
            }

            item { IosHairlineDivider() }

            item {
                Text("常用分章正则预设", fontSize = 13.sp, color = colors.labelSecondary)
            }

            items(LegadoTxtPresets) { preset ->
                val active = customRegex == preset.regex
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (active) colors.heroCardSurface else colors.groupedBackground)
                        .border(
                            width = if (active) 1.dp else 0.5.dp,
                            color = if (active) colors.accent else colors.separator,
                            shape = RoundedCornerShape(12.dp),
                        )
                        .iosClickable(hapticOnClick = true) { customRegex = preset.regex }
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = preset.name,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        color = colors.labelPrimary,
                    )
                    Text(
                        text = "示例：${preset.example}",
                        fontSize = 12.sp,
                        color = colors.labelSecondary,
                    )
                }
            }

            item {
                OutlinedTextField(
                    value = customRegex,
                    onValueChange = { customRegex = it },
                    label = { Text("自定义章节正则表达式（留空使用智能默认）") },
                    isError = regexError != null,
                    supportingText = regexError?.let { err -> { Text(err, color = colors.destructive) } },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            if (customRegex.isNotBlank() && regexError == null) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedTextField(
                            value = testLine,
                            onValueChange = { testLine = it },
                            label = { Text("测试单行标题") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Text(
                            text = if (testMatched == true) "✓ 匹配成功，可识别为章节标题" else "✕ 当前测试行未匹配",
                            fontSize = 12.sp,
                            color = if (testMatched == true) colors.positive else colors.destructive,
                        )
                    }
                }
            }

            item {
                IosPillButton(
                    text = "立即应用并重新分章",
                    enabled = regexError == null,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = {
                        val enc = selectedEncoding.takeUnless { it == "自动探测" }
                        onApplyReparse(customRegex.takeIf { it.isNotBlank() }, enc)
                        onDismiss()
                    },
                )
            }
        }
    }
}
