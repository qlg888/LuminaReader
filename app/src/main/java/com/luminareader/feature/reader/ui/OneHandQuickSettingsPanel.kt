package com.luminareader.feature.reader.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.luminareader.core.designsystem.IosHairlineDivider
import com.luminareader.core.designsystem.IosPillButton
import com.luminareader.core.designsystem.IosSegmentedControl
import com.luminareader.core.designsystem.IosSlider
import com.luminareader.core.designsystem.IosSwitch
import com.luminareader.core.designsystem.LuminaThemeAccess
import com.luminareader.core.designsystem.iosClickable
import com.luminareader.core.model.OneHandBookOverride
import com.luminareader.core.model.OneHandControllerSettings
import com.luminareader.core.model.OneHandLayoutStyle
import com.luminareader.core.model.OneHandVisibility

/**
 * 单手模式侧边停靠快捷设置面板（全界面左右手镜像 + 实时所见即所得预览）：
 * - 右手模式停靠在右侧（CenterEnd），向右滑出关闭；左手模式自动镜像停靠在左侧（CenterStart），向左滑出关闭
 * - 展开期间阅读器保持悬浮按键强制可见（previewingController），拖动透明度/大小/间距滑块时实时所见即所得
 */
@Composable
fun OneHandQuickSettingsPanel(
    settings: OneHandControllerSettings,
    bookOverride: OneHandBookOverride,
    isLandscape: Boolean,
    onUpdateGlobal: ((OneHandControllerSettings) -> OneHandControllerSettings) -> Unit,
    onUpdateBookOverride: ((OneHandBookOverride) -> OneHandBookOverride) -> Unit,
    onStartEditPosition: () -> Unit,
    onResetPosition: () -> Unit,
    onDismiss: () -> Unit,
) {
    BackHandler(onBack = onDismiss)
    val colors = LuminaThemeAccess.colors
    // 竖屏采用底部半屏卡片（上半屏 100% 留空，切换左/右手与滑块时无遮挡实时看清按键移动）；
    // 横屏采用左右手自动镜像侧边抽屉（右手靠右向右滑关，左手靠左向左滑关）
    val dockAlignment = when {
        !isLandscape -> Alignment.BottomCenter
        settings.rightHand -> Alignment.CenterEnd
        else -> Alignment.CenterStart
    }
    val panelShape = when {
        !isLandscape -> RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp)
        settings.rightHand -> RoundedCornerShape(topStart = 24.dp, bottomStart = 24.dp)
        else -> RoundedCornerShape(topEnd = 24.dp, bottomEnd = 24.dp)
    }

    val panelSizeModifier = if (isLandscape) {
        Modifier
            .fillMaxHeight()
            .widthIn(min = 272.dp, max = 304.dp)
            .statusBarsPadding()
            .navigationBarsPadding()
            .displayCutoutPadding()
    } else {
        Modifier
            .fillMaxWidth()
            .heightIn(max = 470.dp)
            .navigationBarsPadding()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.20f))
            .iosClickable(pressedScale = 1f, pressedAlpha = 1f, onClick = onDismiss),
    ) {
        Column(
            modifier = Modifier
                .align(dockAlignment)
                .then(panelSizeModifier)
                .shadow(16.dp, panelShape, spotColor = Color.Black.copy(alpha = 0.18f))
                .clip(panelShape)
                .background(colors.cardSurface)
                .iosClickable(pressedScale = 1f, pressedAlpha = 1f) { /* 消费背景点击防止穿透关闭 */ }
                .padding(horizontal = 18.dp, vertical = 14.dp),
        ) {
            // 仅在顶部标题区绑定横屏滑动关闭手势，绝不与内部滑块和分段开关抢事件
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(
                        if (isLandscape) {
                            Modifier.pointerInput(settings.rightHand) {
                                var totalDx = 0f
                                detectHorizontalDragGestures(
                                    onDragStart = { totalDx = 0f },
                                    onHorizontalDrag = { _, dx -> totalDx += dx },
                                    onDragEnd = {
                                        if (settings.rightHand && totalDx > 56f) onDismiss()
                                        else if (!settings.rightHand && totalDx < -56f) onDismiss()
                                    },
                                )
                            }
                        } else {
                            Modifier
                        }
                    ),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "单手按键",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = colors.labelPrimary,
                    )
                }
                Text(
                    text = "完成",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.accent,
                    modifier = Modifier.iosClickable(hapticOnClick = true, onClick = onDismiss),
                )
            }

            Spacer(modifier = Modifier.height(12.dp))
            IosHairlineDivider()

            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                // 开关与作用域
                OneHandToggleRow(
                    title = "启用单手翻页键",
                    checked = settings.enabled,
                    onCheckedChange = { v ->
                        if (bookOverride.hasAnyOverride) {
                            onUpdateBookOverride { it.copy(enabled = v) }
                        } else {
                            onUpdateGlobal { it.copy(enabled = v) }
                        }
                    },
                )

                // 按键形态
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("按键形态", fontSize = 13.sp, color = colors.labelSecondary)
                    IosSegmentedControl(
                        items = OneHandLayoutStyle.entries.map { it.label },
                        selectedIndex = OneHandLayoutStyle.entries.indexOf(settings.layoutStyle),
                        onSelected = { idx ->
                            onUpdateGlobal { it.copy(layoutStyle = OneHandLayoutStyle.entries[idx]) }
                        },
                    )
                }

                // 左右手切换
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("握持习惯", fontSize = 13.sp, color = colors.labelSecondary)
                    IosSegmentedControl(
                        items = listOf("左手模式", "右手模式"),
                        selectedIndex = if (settings.rightHand) 1 else 0,
                        onSelected = { idx ->
                            val isRight = idx == 1
                            if (bookOverride.hasAnyOverride) {
                                onUpdateBookOverride { it.copy(rightHand = isRight) }
                            } else {
                                onUpdateGlobal { it.withRightHand(isRight) }
                            }
                        },
                    )
                }

                OneHandToggleRow(
                    title = "对称避让正文",
                    checked = settings.avoidTextOverlap,
                    onCheckedChange = { v -> onUpdateGlobal { it.copy(avoidTextOverlap = v) } },
                )

                OneHandToggleRow(
                    title = "闲置自动半隐",
                    checked = settings.autoFadeIdle,
                    onCheckedChange = { v -> onUpdateGlobal { it.copy(autoFadeIdle = v) } },
                )

                // 按键周边防误触区
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    val guardPresets = listOf(0, 24, 36)
                    val guardIdx = when {
                        settings.guardPaddingDp <= 0 -> 0
                        settings.guardPaddingDp <= 28 -> 1
                        else -> 2
                    }
                    Text(
                        text = "周边防误触区",
                        fontSize = 13.sp,
                        color = colors.labelSecondary,
                    )
                    IosSegmentedControl(
                        items = listOf("关闭", "标准", "加宽"),
                        selectedIndex = guardIdx,
                        onSelected = { idx ->
                            val dp = guardPresets[idx]
                            onUpdateGlobal { it.copy(guardPaddingDp = dp) }
                        },
                    )
                }

                OneHandToggleRow(
                    title = "本书独立设置",
                    checked = bookOverride.hasAnyOverride,
                    onCheckedChange = { enabledOverride ->
                        if (enabledOverride) {
                            onUpdateBookOverride {
                                it.copy(enabled = settings.enabled, rightHand = settings.rightHand)
                            }
                        } else {
                            onUpdateBookOverride { OneHandBookOverride() }
                        }
                    },
                )

                IosHairlineDivider()

                // 显示策略
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("显示时机", fontSize = 13.sp, color = colors.labelSecondary)
                    IosSegmentedControl(
                        items = OneHandVisibility.entries.map { it.label },
                        selectedIndex = OneHandVisibility.entries.indexOf(settings.visibility),
                        onSelected = { idx ->
                            onUpdateGlobal { it.copy(visibility = OneHandVisibility.entries[idx]) }
                        },
                    )
                }

                OneHandToggleRow(
                    title = "反转上下按键功能",
                    subtitle = if (settings.reversed) "上键上一页 / 下键下一页" else "上键下一页 / 下键上一页",
                    checked = settings.reversed,
                    onCheckedChange = { v -> onUpdateGlobal { it.copy(reversed = v) } },
                )

                IosHairlineDivider()

                // 视觉参数实时滑块
                OneHandSliderRow(
                    label = "透明度",
                    valueText = "${(settings.opacity * 100).toInt()}%",
                    value = settings.opacity,
                    range = 0.20f..0.90f,
                    onChange = { v -> onUpdateGlobal { it.copy(opacity = v) } },
                )

                OneHandSliderRow(
                    label = "按键大小",
                    valueText = "${settings.sizeDp}dp",
                    value = settings.sizeDp.toFloat(),
                    range = 48f..96f,
                    onChange = { v -> onUpdateGlobal { it.copy(sizeDp = v.toInt()) } },
                )

                OneHandSliderRow(
                    label = "按键间距",
                    valueText = "${settings.spacingDp}dp",
                    value = settings.spacingDp.toFloat(),
                    range = 0f..48f,
                    onChange = { v -> onUpdateGlobal { it.copy(spacingDp = v.toInt()) } },
                )

                IosHairlineDivider()

                // 长按连翻节奏与震动
                OneHandSliderRow(
                    label = "长按起翻延迟",
                    valueText = "${settings.holdMs}ms",
                    value = settings.holdMs.toFloat(),
                    range = 80f..600f,
                    onChange = { v -> onUpdateGlobal { it.copy(holdMs = v.toInt()) } },
                )

                OneHandSliderRow(
                    label = "连翻基础间隔",
                    valueText = "${settings.repeatMs}ms",
                    value = settings.repeatMs.toFloat(),
                    range = 50f..400f,
                    onChange = { v -> onUpdateGlobal { it.copy(repeatMs = v.toInt()) } },
                )

                OneHandToggleRow(
                    title = "翻页震动反馈",
                    checked = settings.haptics,
                    onCheckedChange = { v -> onUpdateGlobal { it.copy(haptics = v) } },
                )

                IosHairlineDivider()

                // 自由拖拽定位与重置
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    IosPillButton(
                        text = "拖拽定位",
                        modifier = Modifier.weight(1f),
                        onClick = {
                            onDismiss()
                            onStartEditPosition()
                        },
                    )
                    IosPillButton(
                        text = if (isLandscape) "重置横屏" else "重置竖屏",
                        modifier = Modifier.weight(1f),
                        containerColor = colors.heroCardSurface,
                        contentColor = colors.labelPrimary,
                        onClick = onResetPosition,
                    )
                }
            }
        }
    }
}

@Composable
private fun OneHandToggleRow(
    title: String,
    subtitle: String = "",
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    val colors = LuminaThemeAccess.colors
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(title, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = colors.labelPrimary)
            if (subtitle.isNotEmpty()) {
                Text(subtitle, fontSize = 11.sp, color = colors.labelTertiary)
            }
        }
        IosSwitch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun OneHandSliderRow(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit,
) {
    val colors = LuminaThemeAccess.colors
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(label, fontSize = 13.sp, color = colors.labelSecondary)
            Text(valueText, fontSize = 12.sp, fontWeight = FontWeight.Medium, color = colors.labelPrimary)
        }
        IosSlider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onChange,
            valueRange = range,
            activeTrackColor = colors.accent,
        )
    }
}
