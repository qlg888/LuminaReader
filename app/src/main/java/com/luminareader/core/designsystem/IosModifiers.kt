package com.luminareader.core.designsystem

import android.os.Build
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * 统一 iOS Spring 弹簧物理曲线规格。
 */
object IosSpringSpecs {
    val PressScale: SpringSpec<Float> = spring(
        dampingRatio = 0.72f,
        stiffness = 620f,
    )
    val PressAlpha: SpringSpec<Float> = spring(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = 700f,
    )
    val ControlSpring: SpringSpec<Float> = spring(
        dampingRatio = 0.78f,
        stiffness = 460f,
    )
    val SheetSpring: SpringSpec<Float> = spring(
        dampingRatio = 0.84f,
        stiffness = 380f,
    )
}

/**
 * 去安卓化核心交互修饰符：
 * - 彻底移除 Material 水波纹（`indication = null`）
 * - 按压时执行 iOS 风格微缩（默认 `0.97f`）与透明度柔变（`0.84f`），松手弹簧回弹。
 */
fun Modifier.iosClickable(
    enabled: Boolean = true,
    pressedScale: Float = 0.97f,
    pressedAlpha: Float = 0.84f,
    hapticOnClick: Boolean = false,
    role: Role? = null,
    onClick: () -> Unit,
): Modifier = composed {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val haptic = LocalHapticFeedback.current

    val scale by animateFloatAsState(
        targetValue = if (enabled && isPressed) pressedScale else 1f,
        animationSpec = IosSpringSpecs.PressScale,
        label = "iosPressScale",
    )
    val alpha by animateFloatAsState(
        targetValue = if (!enabled) 0.42f else if (isPressed) pressedAlpha else 1f,
        animationSpec = IosSpringSpecs.PressAlpha,
        label = "iosPressAlpha",
    )

    this
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
            this.alpha = alpha
        }
        .clickable(
            interactionSource = interactionSource,
            indication = null,
            enabled = enabled,
            role = role,
            onClick = {
                if (hapticOnClick) {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                }
                onClick()
            },
        )
}

@OptIn(ExperimentalFoundationApi::class)
fun Modifier.iosCombinedClickable(
    enabled: Boolean = true,
    pressedScale: Float = 0.96f,
    pressedAlpha: Float = 0.84f,
    hapticOnClick: Boolean = false,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit,
): Modifier = composed {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val haptic = LocalHapticFeedback.current

    val scale by animateFloatAsState(
        targetValue = if (enabled && isPressed) pressedScale else 1f,
        animationSpec = IosSpringSpecs.PressScale,
        label = "iosCombinedPressScale",
    )
    val alpha by animateFloatAsState(
        targetValue = if (!enabled) 0.42f else if (isPressed) pressedAlpha else 1f,
        animationSpec = IosSpringSpecs.PressAlpha,
        label = "iosCombinedPressAlpha",
    )

    this
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
            this.alpha = alpha
        }
        .combinedClickable(
            interactionSource = interactionSource,
            indication = null,
            enabled = enabled,
            onLongClick = onLongClick?.let { cb ->
                {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    cb()
                }
            },
            onClick = {
                if (hapticOnClick) {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                }
                onClick()
            },
        )
}

/**
 * iOS 高斯模糊毛玻璃浮层容器：
 * - Android 12+ (API 31+)：使用底层 `Modifier.blur()` 渲染真实高斯模糊光晕叠加半透明磨砂色 + 0.5dp 高光描边；
 * - Android 11 及以下：自动降级为高质感半透明磨砂遮罩，保证文字可读性与零性能抖动。
 */
@Composable
fun IosGlassSurface(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(IosTokens.CardCornerRadius),
    blurRadius: Dp = 20.dp,
    tintColor: Color = LuminaThemeAccess.colors.glassFill,
    fallbackTintColor: Color = LuminaThemeAccess.colors.glassFallbackFill,
    borderColor: Color = LuminaThemeAccess.colors.glassBorder,
    content: @Composable BoxScope.() -> Unit,
) {
    val supportsNativeBlur = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

    Box(
        modifier = modifier
            .clip(shape)
            .border(width = IosTokens.HairlineWidth, color = borderColor, shape = shape),
    ) {
        if (supportsNativeBlur) {
            // 仅对背板渲染层执行 Modifier.blur，确保前景文字与图标始终锐利清晰
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .blur(radius = blurRadius, edgeTreatment = BlurredEdgeTreatment.Unbounded)
                    .background(tintColor),
            )
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(tintColor.copy(alpha = (tintColor.alpha * 0.72f).coerceIn(0.35f, 0.88f))),
            )
        } else {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(fallbackTintColor),
            )
        }

        content()
    }
}

/**
 * 0.5dp iOS 极细分割线。
 */
@Composable
fun IosHairlineDivider(
    modifier: Modifier = Modifier,
    color: Color = LuminaThemeAccess.colors.separator,
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(IosTokens.HairlineWidth)
            .background(color),
    )
}
