package com.luminareader.feature.reader.ui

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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.luminareader.LuminaContainer
import com.luminareader.core.database.entity.ReplaceRuleEntity
import com.luminareader.core.designsystem.IosBottomSheetContainer
import com.luminareader.core.designsystem.IosHairlineDivider
import com.luminareader.core.designsystem.IosSlider
import com.luminareader.core.designsystem.IosSwitch
import com.luminareader.core.designsystem.IosTokens
import com.luminareader.core.designsystem.LuminaThemeAccess
import com.luminareader.core.designsystem.iosClickable
import com.luminareader.core.tts.TtsUiState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * 可视化「正则净化与文本替换规则管理器」底部抽屉：
 * 实时管理 Room 中的 [ReplaceRuleEntity]，开关或新建规则后阅读正文立刻实时净化重排。
 */
@Composable
fun PurificationManagerSheet(
    container: LuminaContainer,
    currentBookId: Long?,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val colors = LuminaThemeAccess.colors
    val allRules by container.database.replaceRuleDao().observeAllRules()
        .collectAsState(initial = emptyList())
    val visibleRules = remember(allRules, currentBookId) {
        if (currentBookId == null) allRules
        else allRules.filter { it.scopeBookId == null || it.scopeBookId == currentBookId }
    }

    var showAddDialog by remember { mutableStateOf(false) }
    var editingRule by remember { mutableStateOf<ReplaceRuleEntity?>(null) }

    IosBottomSheetContainer(
        title = "正文净化规则",
        trailingAction = {
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(colors.accentSoft)
                        .iosClickable(hapticOnClick = true) { showAddDialog = true }
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Icon(Icons.Rounded.Add, null, tint = colors.accent, modifier = Modifier.size(15.dp))
                    Text("新建", fontSize = 12.sp, color = colors.accent, fontWeight = FontWeight.SemiBold)
                }
                Text(
                    text = "完成",
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = colors.accent,
                    modifier = Modifier.iosClickable(onClick = onDismiss),
                )
            }
        },
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 220.dp, max = 380.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(visibleRules, key = { it.id }) { rule ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(colors.cardSurface)
                        .border(IosTokens.HairlineWidth, colors.separator, RoundedCornerShape(14.dp))
                        .iosClickable(pressedScale = 0.99f, hapticOnClick = true) { editingRule = rule }
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = rule.name,
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = colors.labelPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = if (rule.isRegex) "正则" else "文本",
                                fontSize = 10.sp,
                                color = colors.accent,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(5.dp))
                                    .background(colors.accentSoft)
                                    .padding(horizontal = 5.dp, vertical = 1.dp),
                            )
                            if (rule.scopeBookId != null) {
                                Text(
                                    text = "仅本书",
                                    fontSize = 10.sp,
                                    color = colors.positive,
                                )
                            }
                        }
                        Text(
                            text = "匹配：${rule.pattern}",
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.labelSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "替换为：${rule.replacement.ifEmpty { "（删除）" }}",
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.labelTertiary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }

                    IosSwitch(
                        checked = rule.isEnabled,
                        onCheckedChange = { enabled ->
                            scope.launch(Dispatchers.IO) {
                                container.database.replaceRuleDao().setEnabled(rule.id, enabled)
                            }
                        },
                    )
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = "删除规则",
                        tint = colors.labelTertiary,
                        modifier = Modifier
                            .size(20.dp)
                            .iosClickable {
                                scope.launch(Dispatchers.IO) {
                                    container.database.replaceRuleDao().deleteById(rule.id)
                                }
                            },
                    )
                }
            }
        }
    }

    if (showAddDialog || editingRule != null) {
        val target = editingRule
        ReplaceRuleEditorDialog(
            initialRule = target,
            currentBookId = currentBookId,
            onDismiss = {
                showAddDialog = false
                editingRule = null
            },
            onSave = { entity ->
                scope.launch(Dispatchers.IO) {
                    if (target != null) {
                        container.database.replaceRuleDao().update(entity)
                    } else {
                        container.database.replaceRuleDao().insert(entity)
                    }
                }
                showAddDialog = false
                editingRule = null
            },
        )
    }
}

@Composable
private fun ReplaceRuleEditorDialog(
    initialRule: ReplaceRuleEntity?,
    currentBookId: Long?,
    onDismiss: () -> Unit,
    onSave: (ReplaceRuleEntity) -> Unit,
) {
    val colors = LuminaThemeAccess.colors
    var name by remember(initialRule?.id) { mutableStateOf(initialRule?.name.orEmpty()) }
    var pattern by remember(initialRule?.id) { mutableStateOf(initialRule?.pattern.orEmpty()) }
    var replacement by remember(initialRule?.id) { mutableStateOf(initialRule?.replacement.orEmpty()) }
    var isRegex by remember(initialRule?.id) { mutableStateOf(initialRule?.isRegex ?: true) }
    var onlyCurrentBook by remember(initialRule?.id) { mutableStateOf(initialRule?.scopeBookId != null) }
    var sampleInput by remember { mutableStateOf("测试文本：手机版阅读网址 www.example.com 请收藏本站") }

    val regexError = remember(pattern, isRegex) {
        if (!isRegex || pattern.isBlank()) null
        else runCatching { Regex(pattern); null }.getOrElse { it.message ?: "正则语法无效" }
    }

    val previewOutput = remember(sampleInput, pattern, replacement, isRegex, regexError) {
        if (pattern.isBlank() || regexError != null) sampleInput
        else if (isRegex) runCatching { Regex(pattern).replace(sampleInput, replacement) }.getOrDefault(sampleInput)
        else sampleInput.replace(pattern, replacement)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.elevatedSurface,
        shape = RoundedCornerShape(IosTokens.CardCornerRadius),
        title = { Text(if (initialRule != null) "编辑净化规则" else "新建净化规则", color = colors.labelPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("规则名称") },
                    placeholder = { Text("如：去除章节广告水印") },
                    singleLine = true,
                )
                OutlinedTextField(
                    value = pattern,
                    onValueChange = { pattern = it },
                    label = { Text(if (isRegex) "正则表达式" else "匹配文本") },
                    isError = regexError != null,
                    supportingText = regexError?.let { err -> { Text(err, color = colors.destructive) } },
                    singleLine = true,
                )
                OutlinedTextField(
                    value = replacement,
                    onValueChange = { replacement = it },
                    label = { Text("替换为（留空即删除）") },
                    singleLine = true,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("启用正则表达式", style = MaterialTheme.typography.bodyMedium, color = colors.labelPrimary)
                    IosSwitch(checked = isRegex, onCheckedChange = { isRegex = it })
                }
                if (currentBookId != null) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("仅作用于当前书籍", style = MaterialTheme.typography.bodyMedium, color = colors.labelPrimary)
                        IosSwitch(checked = onlyCurrentBook, onCheckedChange = { onlyCurrentBook = it })
                    }
                }
                OutlinedTextField(
                    value = sampleInput,
                    onValueChange = { sampleInput = it },
                    label = { Text("实时测试文本") },
                    singleLine = true,
                )
                Text(
                    text = "净化预览：$previewOutput",
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.positive,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = name.isNotBlank() && pattern.isNotBlank() && regexError == null,
                onClick = {
                    val saved = if (initialRule != null) {
                        initialRule.copy(
                            name = name.trim(),
                            pattern = pattern,
                            replacement = replacement,
                            isRegex = isRegex,
                            scopeBookId = if (onlyCurrentBook) (currentBookId ?: initialRule.scopeBookId) else null,
                        )
                    } else {
                        ReplaceRuleEntity(
                            name = name.trim(),
                            pattern = pattern,
                            replacement = replacement,
                            isRegex = isRegex,
                            isEnabled = true,
                            scopeBookId = if (onlyCurrentBook) currentBookId else null,
                        )
                    }
                    onSave(saved)
                },
            ) {
                Text("保存生效", color = colors.accent, fontWeight = FontWeight.SemiBold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消", color = colors.labelSecondary)
            }
        },
    )
}

/**
 * Android 原生离线语音朗读（TTS）控制抽屉：
 * - 播放/暂停/上下句跳转/停止
 * - 语速（0.5x~2.2x）与音调（0.6x~1.6x）实时滑块
 * - 定时关闭倒计时（15/30/45/60 分或播完本章）
 */
@Composable
fun TtsControlSheet(
    ttsState: TtsUiState,
    speechRate: Float,
    pitch: Float,
    selectedVoiceName: String = "",
    onEnsureEngine: () -> Unit = {},
    onSelectVoice: (String) -> Unit = {},
    onTogglePlayPause: () -> Unit,
    onSkipPrevSentence: () -> Unit,
    onSkipNextSentence: () -> Unit,
    onStop: () -> Unit,
    onRatePitchChange: (Float, Float) -> Unit,
    onSelectSleepMinutes: (Int) -> Unit,
    onToggleStopAfterChapter: () -> Unit,
    onDismiss: () -> Unit,
) {
    LaunchedEffect(Unit) { onEnsureEngine() }
    val colors = LuminaThemeAccess.colors
    IosBottomSheetContainer(
        title = "语音朗读",
        trailingAction = {
            Text(
                text = "收起",
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                color = colors.accent,
                modifier = Modifier.iosClickable(onClick = onDismiss),
            )
        },
    ) {
        // 当前朗读句实时预览卡片
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(colors.cardSurface)
                .border(IosTokens.HairlineWidth, colors.separator, RoundedCornerShape(14.dp))
                .padding(14.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = when {
                        ttsState.isSpeaking -> "正在朗读（第 ${ttsState.currentSentenceIndex + 1}/${ttsState.totalSentences.coerceAtLeast(1)} 句）"
                        ttsState.isPaused -> "已暂停朗读"
                        else -> "准备就绪"
                    },
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = colors.accent,
                )
                Text(
                    text = ttsState.currentSentenceText ?: ttsState.statusMessage ?: "点击播放开始朗读",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.labelPrimary,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        // 播控大按钮栏
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TtsCircleButton(Icons.Rounded.SkipPrevious, "上一句", onClick = onSkipPrevSentence)
            Box(
                modifier = Modifier
                    .size(58.dp)
                    .clip(CircleShape)
                    .background(colors.accent)
                    .iosClickable(pressedScale = 0.94f, hapticOnClick = true, onClick = onTogglePlayPause),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = if (ttsState.isSpeaking) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = "播放/暂停",
                    tint = Color.White,
                    modifier = Modifier.size(30.dp),
                )
            }
            TtsCircleButton(Icons.Rounded.SkipNext, "下一句", onClick = onSkipNextSentence)
            TtsCircleButton(Icons.Rounded.Stop, "停止", tint = colors.destructive, onClick = onStop)
        }

        Spacer(modifier = Modifier.height(14.dp))
        IosHairlineDivider()
        Spacer(modifier = Modifier.height(12.dp))

        // 语速与音调调节
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("朗读语速", style = MaterialTheme.typography.bodyMedium, color = colors.labelPrimary)
            Text(String.format(Locale.US, "%.2fx", speechRate), color = colors.accent, fontWeight = FontWeight.SemiBold)
        }
        IosSlider(
            value = speechRate,
            onValueChange = { onRatePitchChange(it, pitch) },
            valueRange = 0.5f..2.2f,
            activeTrackColor = colors.accent,
        )

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("声音音调", style = MaterialTheme.typography.bodyMedium, color = colors.labelPrimary)
            Text(String.format(Locale.US, "%.2f", pitch), color = colors.accent, fontWeight = FontWeight.SemiBold)
        }
        IosSlider(
            value = pitch,
            onValueChange = { onRatePitchChange(speechRate, it) },
            valueRange = 0.6f..1.6f,
            activeTrackColor = colors.accent,
        )

        // 发声人切换（自动扫描系统可用中英文语音）
        if (ttsState.availableVoices.isNotEmpty()) {
            IosHairlineDivider()
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = "发声人",
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                color = colors.labelPrimary,
            )
            Spacer(modifier = Modifier.height(8.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item(key = "voice_default") {
                    val active = selectedVoiceName.isBlank()
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(if (active) colors.accent else colors.cardSurface)
                            .border(IosTokens.HairlineWidth, if (active) Color.Transparent else colors.separator, CircleShape)
                            .iosClickable(pressedScale = 0.95f, hapticOnClick = true) { onSelectVoice("") }
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        Text(
                            text = "系统默认",
                            fontSize = 12.sp,
                            color = if (active) Color.White else colors.labelPrimary,
                        )
                    }
                }
                items(ttsState.availableVoices, key = { it.name }) { voice ->
                    val active = selectedVoiceName == voice.name
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(if (active) colors.accent else colors.cardSurface)
                            .border(IosTokens.HairlineWidth, if (active) Color.Transparent else colors.separator, CircleShape)
                            .iosClickable(pressedScale = 0.95f, hapticOnClick = true) { onSelectVoice(voice.name) }
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        Text(
                            text = voice.label,
                            fontSize = 12.sp,
                            color = if (active) Color.White else colors.labelPrimary,
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.height(10.dp))
        }

        IosHairlineDivider()
        Spacer(modifier = Modifier.height(12.dp))

        // 定时关闭
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("定时关闭", style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold), color = colors.labelPrimary)
            val timerBadge = when {
                ttsState.stopAfterChapter -> "播完本章停止"
                ttsState.sleepTimerRemainingSec > 0 -> {
                    val m = ttsState.sleepTimerRemainingSec / 60
                    val s = ttsState.sleepTimerRemainingSec % 60
                    String.format(Locale.US, "剩余 %02d:%02d", m, s)
                }
                else -> "未开启"
            }
            Text(timerBadge, style = MaterialTheme.typography.labelMedium, color = colors.accent)
        }

        Spacer(modifier = Modifier.height(8.dp))

        // 3×2 均分对称网格：6 个定时选项在任意屏幕宽度下一眼完整呈现，零边缘截断
        val timerOptions = listOf(
            0 to "关闭",
            15 to "15 分钟",
            30 to "30 分钟",
            45 to "45 分钟",
            60 to "60 分钟",
            -1 to "播完本章",
        )
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            timerOptions.chunked(3).forEach { rowItems ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    rowItems.forEach { (mins, label) ->
                        val active = when (mins) {
                            -1 -> ttsState.stopAfterChapter
                            0 -> ttsState.sleepTimerRemainingSec == 0 && !ttsState.stopAfterChapter
                            else -> !ttsState.stopAfterChapter &&
                                ttsState.sleepTimerRemainingSec in ((mins - 1) * 60 + 1)..(mins * 60)
                        }
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (active) colors.accent else colors.cardSurface)
                                .border(
                                    IosTokens.HairlineWidth,
                                    if (active) Color.Transparent else colors.separator,
                                    RoundedCornerShape(12.dp),
                                )
                                .iosClickable(pressedScale = 0.96f, hapticOnClick = true) {
                                    if (mins == -1) onToggleStopAfterChapter() else onSelectSleepMinutes(mins)
                                }
                                .padding(vertical = 8.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = label,
                                fontSize = 12.sp,
                                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (active) Color.White else colors.labelPrimary,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TtsCircleButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    tint: Color = LuminaThemeAccess.colors.labelPrimary,
    onClick: () -> Unit,
) {
    val colors = LuminaThemeAccess.colors
    Box(
        modifier = Modifier
            .size(44.dp)
            .clip(CircleShape)
            .background(colors.cardSurface)
            .border(IosTokens.HairlineWidth, colors.separator, CircleShape)
            .iosClickable(pressedScale = 0.92f, hapticOnClick = true, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = contentDescription, tint = tint, modifier = Modifier.size(22.dp))
    }
}
