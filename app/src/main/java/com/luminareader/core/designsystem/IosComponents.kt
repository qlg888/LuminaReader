package com.luminareader.core.designsystem

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp

/**
 * 柔润无边界感大圆角卡片（对齐 Koodo Reader：极轻柔阴影替代硬边框）。
 */
@Composable
fun IosCard(
    modifier: Modifier = Modifier,
    containerColor: Color = LuminaThemeAccess.colors.cardSurface,
    cornerRadius: Dp = IosTokens.CardCornerRadius,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = LuminaThemeAccess.colors
    val shape = RoundedCornerShape(cornerRadius)
    Column(
        modifier = modifier
            .shadow(
                elevation = if (colors.isDark) 0.dp else 2.dp,
                shape = shape,
                ambientColor = Color.Black.copy(alpha = 0.04f),
                spotColor = Color.Black.copy(alpha = 0.05f),
            )
            .clip(shape)
            .background(containerColor)
            .then(
                if (colors.isDark) Modifier.border(IosTokens.HairlineWidth, colors.separator, shape)
                else Modifier
            ),
        content = content,
    )
}

/**
 * iOS 风格底部半屏抽屉容器（24.dp 顶部圆角 + 居中顶部拖拽小横条 Drag Handle）。
 */
@Composable
fun IosBottomSheetContainer(
    modifier: Modifier = Modifier,
    title: String? = null,
    trailingAction: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = LuminaThemeAccess.colors
    val shape = RoundedCornerShape(
        topStart = IosTokens.SheetCornerRadius,
        topEnd = IosTokens.SheetCornerRadius,
    )

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(colors.elevatedSurface)
            .border(IosTokens.HairlineWidth, colors.separator, shape)
            .navigationBarsPadding(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(modifier = Modifier.height(10.dp))
        // iOS 标准 Drag Handle
        Box(
            modifier = Modifier
                .width(36.dp)
                .height(5.dp)
                .clip(CircleShape)
                .background(colors.dragHandle),
        )
        if (title != null || trailingAction != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = title.orEmpty(),
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.labelPrimary,
                )
                trailingAction?.invoke()
            }
            IosHairlineDivider()
        } else {
            Spacer(modifier = Modifier.height(10.dp))
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 16.dp),
            content = content,
        )
    }
}

/**
 * 克制墨炭黑主按钮（与 Koodo Reader 一致的低饱和高级感，无水波纹 Spring 微缩）。
 */
@Composable
fun IosPillButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    containerColor: Color = LuminaThemeAccess.colors.accent,
    contentColor: Color = LuminaThemeAccess.colors.accentOnAccent,
    enabled: Boolean = true,
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .iosClickable(enabled = enabled, hapticOnClick = true, onClick = onClick)
            .background(containerColor)
            .padding(horizontal = 18.dp, vertical = 11.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
            color = contentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * 纯血 iOS 极细轨道滑块（3dp 细轨 + 22dp 纯白柔影圆钮，彻底告别笨重的 Material 3 Slider）。
 */
@Composable
fun IosSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    onValueChangeFinished: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    activeTrackColor: Color = LuminaThemeAccess.colors.accent,
) {
    val colors = LuminaThemeAccess.colors
    val density = LocalDensity.current
    val span = (valueRange.endInclusive - valueRange.start).coerceAtLeast(0.0001f)
    val fraction = ((value - valueRange.start) / span).coerceIn(0f, 1f)
    val thumbSize = 22.dp

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(34.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        val totalWidthPx = with(density) { maxWidth.toPx() }.coerceAtLeast(1f)
        val thumbSizePx = with(density) { thumbSize.toPx() }
        val usableWidthPx = (totalWidthPx - thumbSizePx).coerceAtLeast(1f)

        fun updateFromX(xPx: Float) {
            val f = ((xPx - thumbSizePx / 2f) / usableWidthPx).coerceIn(0f, 1f)
            onValueChange(valueRange.start + f * span)
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(34.dp)
                .pointerInput(valueRange) {
                    detectTapGestures { offset ->
                        updateFromX(offset.x)
                        onValueChangeFinished?.invoke()
                    }
                }
                .pointerInput(valueRange) {
                    detectHorizontalDragGestures(
                        onDragEnd = { onValueChangeFinished?.invoke() },
                        onDragCancel = { onValueChangeFinished?.invoke() },
                        onHorizontalDrag = { change, _ ->
                            change.consume()
                            updateFromX(change.position.x)
                        },
                    )
                },
            contentAlignment = Alignment.CenterStart,
        ) {
            // 3dp 极细底轨
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(3.dp)
                    .clip(CircleShape)
                    .background(colors.separator.copy(alpha = if (colors.isDark) 0.35f else 0.16f)),
            )
            // 已激活细轨
            Box(
                modifier = Modifier
                    .fillMaxWidth(fraction)
                    .height(3.dp)
                    .clip(CircleShape)
                    .background(activeTrackColor),
            )
            // Koodo 标志性极简空心环圆钮（22dp 纯白圆心 + 2.5dp 深炭黑描边环，轻盈利落）
            val offsetDp = with(density) { (usableWidthPx * fraction).toDp() }
            Box(
                modifier = Modifier
                    .offset(x = offsetDp)
                    .size(thumbSize)
                    .clip(CircleShape)
                    .background(if (colors.isDark) colors.elevatedSurface else Color.White)
                    .border(2.4.dp, activeTrackColor, CircleShape),
            )
        }
    }
}

/**
 * 拟 iOS 弹簧开关（无 Material 水波纹）。
 */
@Composable
fun IosSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LuminaThemeAccess.colors
    val trackColor by animateColorAsState(
        targetValue = if (checked) colors.positive else colors.separator.copy(alpha = 0.28f),
        label = "iosSwitchTrack",
    )
    val thumbOffset by animateDpAsState(
        targetValue = if (checked) 22.dp else 2.dp,
        animationSpec = androidx.compose.animation.core.spring(
            dampingRatio = 0.75f,
            stiffness = 520f,
        ),
        label = "iosSwitchThumb",
    )

    Box(
        modifier = modifier
            .requiredWidth(50.dp)
            .height(30.dp)
            .clip(CircleShape)
            .background(trackColor)
            .iosClickable(pressedScale = 0.96f, hapticOnClick = true) {
                onCheckedChange(!checked)
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(
            modifier = Modifier
                .offset { IntOffset(thumbOffset.roundToPx(), 0) }
                .size(26.dp)
                .shadow(elevation = 3.dp, shape = CircleShape)
                .clip(CircleShape)
                .background(Color.White),
        )
    }
}

/**
 * 拟 iOS 分段控制器（带 Spring 滑动滑块）。
 */
@Composable
fun IosSegmentedControl(
    items: List<String>,
    selectedIndex: Int,
    onSelected: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (items.isEmpty()) return
    val colors = LuminaThemeAccess.colors
    val safeIndex = selectedIndex.coerceIn(0, items.lastIndex)

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(36.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(colors.separator.copy(alpha = if (colors.isDark) 0.22f else 0.12f))
            .padding(2.dp),
    ) {
        val segmentWidth = maxWidth / items.size
        val indicatorOffset by animateDpAsState(
            targetValue = segmentWidth * safeIndex,
            animationSpec = androidx.compose.animation.core.spring(
                dampingRatio = 0.80f,
                stiffness = 480f,
            ),
            label = "iosSegmentedOffset",
        )

        Box(
            modifier = Modifier
                .offset { IntOffset(indicatorOffset.roundToPx(), 0) }
                .width(segmentWidth)
                .fillMaxHeight()
                .shadow(elevation = 2.dp, shape = RoundedCornerShape(8.dp))
                .clip(RoundedCornerShape(8.dp))
                .background(if (colors.isDark) colors.elevatedSurface else Color.White),
        )

        Row(modifier = Modifier.fillMaxWidth().fillMaxHeight()) {
            items.forEachIndexed { index, label ->
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .iosClickable(pressedScale = 0.98f, pressedAlpha = 0.9f) {
                            onSelected(index)
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontWeight = if (index == safeIndex) FontWeight.SemiBold else FontWeight.Medium,
                        ),
                        color = if (index == safeIndex) colors.labelPrimary else colors.labelSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}
