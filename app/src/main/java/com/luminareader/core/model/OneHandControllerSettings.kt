package com.luminareader.core.model

import androidx.compose.runtime.Immutable

/**
 * 单手悬浮双按键显示策略：仅横屏 / 仅竖屏 / 横竖屏全部显示。
 */
enum class OneHandVisibility(val label: String) {
    LANDSCAPE("仅横屏"),
    PORTRAIT("仅竖屏"),
    BOTH("横竖屏"),
}

/**
 * 单手按键防遮字形态（全程侧边握持，绝不放底部累手）：
 * - [SLIM_EDGE_RAIL]：侧边极窄贴边条（默认推荐：26dp 贴边半圆弧握持条 + 左右对称避让白边，0% 遮字、大拇指中下侧自然盲按）
 * - [FLOATING_KEYS]：经典悬浮双键（自由全屏拖拽，配合闲置 2.5 秒自动半隐淡化，适合漫画/PDF）
 */
enum class OneHandLayoutStyle(val label: String) {
    SLIM_EDGE_RAIL("侧边防遮字"),
    FLOATING_KEYS("经典悬浮双键"),
}

/**
 * 单手模式完整配置模型：
 * - 全局持久化：开关、左右手、防遮字形态、自动避让正文、闲置半隐、显示策略、上下键反转、透明度、尺寸、间距、横竖屏独立坐标、长按节奏与震动
 * - 单书独立覆盖：[OneHandBookOverride] 可单独覆写每本书的 enabled 与 rightHand
 */
@Immutable
data class OneHandControllerSettings(
    val enabled: Boolean = true,
    val rightHand: Boolean = true,
    val layoutStyle: OneHandLayoutStyle = OneHandLayoutStyle.SLIM_EDGE_RAIL,
    val avoidTextOverlap: Boolean = true,
    val autoFadeIdle: Boolean = true,
    /** 虚拟按键周边防误触隔离区宽度（dp）：0=关闭，24=标准（默认），36=加宽 */
    val guardPaddingDp: Int = 24,
    val visibility: OneHandVisibility = OneHandVisibility.BOTH,
    val reversed: Boolean = false,
    val opacity: Float = 0.45f,
    val sizeDp: Int = 52,
    val spacingDp: Int = 12,
    val landscapeX: Float = -1f,
    val landscapeY: Float = 0.52f,
    val portraitX: Float = -1f,
    val portraitY: Float = 0.60f,
    val holdMs: Int = 180,
    val repeatMs: Int = 125,
    val haptics: Boolean = true,
) {
    fun normalized(): OneHandControllerSettings = copy(
        guardPaddingDp = guardPaddingDp.coerceIn(0, 44),
        opacity = opacity.coerceIn(0.20f, 0.90f),
        sizeDp = sizeDp.coerceIn(48, 96),
        spacingDp = spacingDp.coerceIn(0, 48),
        landscapeX = if (landscapeX < 0f) -1f else landscapeX.coerceIn(0f, 1f),
        landscapeY = landscapeY.coerceIn(0f, 1f),
        portraitX = if (portraitX < 0f) -1f else portraitX.coerceIn(0f, 1f),
        portraitY = portraitY.coerceIn(0f, 1f),
        holdMs = holdMs.coerceIn(80, 600),
        repeatMs = repeatMs.coerceIn(50, 400),
    )

    fun savedX(isLandscape: Boolean): Float = if (isLandscape) landscapeX else portraitX
    fun savedY(isLandscape: Boolean): Float = if (isLandscape) landscapeY else portraitY

    fun withPosition(isLandscape: Boolean, normX: Float, normY: Float): OneHandControllerSettings =
        if (isLandscape) {
            copy(
                landscapeX = if (normX < 0f) -1f else normX.coerceIn(0f, 1f),
                landscapeY = normY.coerceIn(0f, 1f),
            )
        } else {
            copy(
                portraitX = if (normX < 0f) -1f else normX.coerceIn(0f, 1f),
                portraitY = normY.coerceIn(0f, 1f),
            )
        }

    /**
     * 切换左/右手时自动镜像已自定义的横向归一化坐标（1f - x），确保即使此前拖拽过位置也能立即翻转到另一侧。
     */
    fun withRightHand(newRightHand: Boolean): OneHandControllerSettings {
        if (newRightHand == rightHand) return this
        return copy(
            rightHand = newRightHand,
            portraitX = if (portraitX >= 0f) (1f - portraitX).coerceIn(0f, 1f) else -1f,
            landscapeX = if (landscapeX >= 0f) (1f - landscapeX).coerceIn(0f, 1f) else -1f,
        )
    }

    fun matchesOrientation(isLandscape: Boolean): Boolean = when (visibility) {
        OneHandVisibility.LANDSCAPE -> isLandscape
        OneHandVisibility.PORTRAIT -> !isLandscape
        OneHandVisibility.BOTH -> true
    }
}

/**
 * 单本覆盖项：仅覆写 enabled 与 rightHand，其余视觉与坐标参数走全局统一持久化。
 */
@Immutable
data class OneHandBookOverride(
    val enabled: Boolean? = null,
    val rightHand: Boolean? = null,
) {
    val hasAnyOverride: Boolean
        get() = enabled != null || rightHand != null
}
