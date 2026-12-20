package com.luminareader.feature.reader.ui

import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.OpenWith
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.luminareader.core.designsystem.ReaderThemePalette
import com.luminareader.core.model.OneHandControllerSettings
import com.luminareader.core.model.OneHandLayoutStyle
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * 侧边防遮字单手翻页控制器（统一复用「按下即翻 + 两段式加速连翻 + 解码门控 + 闲置半隐」内核）：
 * 1. [OneHandLayoutStyle.SLIM_EDGE_RAIL]：侧边 26dp 贴边半圆弧握持条（默认停靠中下侧 60% 大拇指自然区 + 左右对称白边 0% 压字 + 可自由上下拖调高度）
 * 2. [OneHandLayoutStyle.FLOATING_KEYS]：经典自由全屏拖拽悬浮双键（支持闲置 2.5s 自动半隐淡化至 15%）
 */
@Composable
fun OneHandReaderControllerOverlay(
    settings: OneHandControllerSettings,
    isLandscape: Boolean,
    isEditingPosition: Boolean,
    isPreviewOnly: Boolean,
    palette: ReaderThemePalette,
    canTurnNext: Boolean,
    canTurnPrev: Boolean,
    isPageReady: () -> Boolean,
    onTurnNext: () -> Unit,
    onTurnPrev: () -> Unit,
    onPositionCommitted: (normX: Float, normY: Float) -> Unit,
    toolMenuActions: OneHandToolMenuActions,
    modifier: Modifier = Modifier,
) {
    // 闲置自动半隐（2.5 秒无操作自动柔淡至 ~15%，按下瞬间立刻唤醒）
    var lastInteractionMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var isIdleFaded by remember { mutableStateOf(false) }

    LaunchedEffect(lastInteractionMs, settings.autoFadeIdle, isEditingPosition, isPreviewOnly) {
        if (!settings.autoFadeIdle || isEditingPosition || isPreviewOnly) {
            isIdleFaded = false
            return@LaunchedEffect
        }
        isIdleFaded = false
        delay(2_500L)
        isIdleFaded = true
    }

    val idleAlphaScale by animateFloatAsState(
        targetValue = if (isIdleFaded) 0.34f else 1f,
        animationSpec = tween(durationMillis = if (isIdleFaded) 420 else 120),
        label = "oneHandIdleFade",
    )

    val effectiveBaseOpacity = (settings.opacity * idleAlphaScale).coerceIn(0.14f, 0.90f)
    val onWake: () -> Unit = { lastInteractionMs = System.currentTimeMillis() }

    when (settings.layoutStyle) {
        OneHandLayoutStyle.SLIM_EDGE_RAIL -> {
            SlimEdgeRailController(
                settings = settings,
                isLandscape = isLandscape,
                baseOpacity = effectiveBaseOpacity,
                isEditingPosition = isEditingPosition,
                isPreviewOnly = isPreviewOnly,
                palette = palette,
                canTurnNext = canTurnNext,
                canTurnPrev = canTurnPrev,
                isPageReady = isPageReady,
                onTurnNext = {
                    onWake()
                    onTurnNext()
                },
                onTurnPrev = {
                    onWake()
                    onTurnPrev()
                },
                onPositionCommitted = onPositionCommitted,
                toolMenuActions = toolMenuActions,
                modifier = modifier,
            )
        }

        OneHandLayoutStyle.FLOATING_KEYS -> {
            FloatingDualKeysController(
                settings = settings,
                isLandscape = isLandscape,
                baseOpacity = effectiveBaseOpacity,
                isEditingPosition = isEditingPosition,
                isPreviewOnly = isPreviewOnly,
                palette = palette,
                canTurnNext = canTurnNext,
                canTurnPrev = canTurnPrev,
                isPageReady = isPageReady,
                onTurnNext = {
                    onWake()
                    onTurnNext()
                },
                onTurnPrev = {
                    onWake()
                    onTurnPrev()
                },
                onPositionCommitted = onPositionCommitted,
                toolMenuActions = toolMenuActions,
                modifier = modifier,
            )
        }
    }
}

/**
 * 形态 ①（默认）：侧边 26dp 贴边半圆弧握持条：
 * - 紧贴屏幕最外缘（0dp 缝隙，内侧圆角 14dp），与正文左右对称留白间始终保留 ~8dp 呼吸空隙，0% 压字！
 * - 单键高度 72~108dp（默认 76dp）形成大拇指中下侧自然长触区，盲按极省力，且支持自由上下拖动调节高度。
 */
@Composable
private fun SlimEdgeRailController(
    settings: OneHandControllerSettings,
    isLandscape: Boolean,
    baseOpacity: Float,
    isEditingPosition: Boolean,
    isPreviewOnly: Boolean,
    palette: ReaderThemePalette,
    canTurnNext: Boolean,
    canTurnPrev: Boolean,
    isPageReady: () -> Boolean,
    onTurnNext: () -> Unit,
    onTurnPrev: () -> Unit,
    onPositionCommitted: (normX: Float, normY: Float) -> Unit,
    toolMenuActions: OneHandToolMenuActions,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val railWidthDp = 26.dp
    val keyHeightDp = (settings.sizeDp * 1.45f).coerceIn(72f, 108f).dp
    val gapDp = (settings.spacingDp * 0.7f).coerceIn(6f, 18f).dp
    val toolSizeDp = 26.dp
    val tabShape = if (settings.rightHand) {
        RoundedCornerShape(topStart = 14.dp, bottomStart = 14.dp, topEnd = 0.dp, bottomEnd = 0.dp)
    } else {
        RoundedCornerShape(topStart = 0.dp, bottomStart = 0.dp, topEnd = 14.dp, bottomEnd = 14.dp)
    }

    val topIsNext = !settings.reversed
    val topIcon = if (topIsNext) Icons.Rounded.KeyboardArrowDown else Icons.Rounded.KeyboardArrowUp
    val bottomIcon = if (topIsNext) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown
    val topCanTurn = if (topIsNext) canTurnNext else canTurnPrev
    val bottomCanTurn = if (topIsNext) canTurnPrev else canTurnNext
    val topAction = if (topIsNext) onTurnNext else onTurnPrev
    val bottomAction = if (topIsNext) onTurnPrev else onTurnNext

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .displayCutoutPadding()
            .navigationBarsPadding(),
    ) {
        val widthPx = with(density) { maxWidth.toPx() }
        val heightPx = with(density) { maxHeight.toPx() }
        val railWidthPx = with(density) { railWidthDp.toPx() }
        val groupHeightPx = with(density) { (keyHeightDp * 2 + gapDp + 10.dp + toolSizeDp).toPx() }
        val maxY = (heightPx - groupHeightPx).coerceAtLeast(0f)

        val targetX = if (settings.rightHand) (widthPx - railWidthPx).coerceAtLeast(0f) else 0f
        val rawTargetY = (settings.savedY(isLandscape) * maxY).coerceIn(0f, maxY)
        // 竖屏实时预览态：若按键默认偏下会被半屏设置抽屉遮挡，预览时自动平滑上移至上方可见空白区
        val targetY = if (isPreviewOnly && !isLandscape) {
            rawTargetY.coerceAtMost((heightPx * 0.16f).coerceIn(0f, maxY))
        } else {
            rawTargetY
        }

        var dragY by remember { mutableFloatStateOf(targetY) }
        var isDragging by remember { mutableStateOf(false) }

        val animatedX by animateFloatAsState(
            targetValue = targetX,
            animationSpec = spring(dampingRatio = 0.82f, stiffness = 520f),
            label = "slimRailX",
        )
        val animatedY by animateFloatAsState(
            targetValue = if (isDragging) dragY else targetY,
            animationSpec = spring(dampingRatio = 0.82f, stiffness = 520f),
            label = "slimRailY",
        )

        val latestOnCommit by rememberUpdatedState(onPositionCommitted)
        val latestMaxY by rememberUpdatedState(maxY)
        val latestTargetY by rememberUpdatedState(rawTargetY)

        val dragModifier = if (isEditingPosition) {
            Modifier.pointerInput(isEditingPosition, maxY) {
                detectDragGestures(
                    onDragStart = {
                        dragY = latestTargetY
                        isDragging = true
                    },
                    onDrag = { change, dragAmount ->
                        change.consume()
                        dragY = (dragY + dragAmount.y).coerceIn(0f, latestMaxY)
                    },
                    onDragEnd = {
                        isDragging = false
                        val ny = if (latestMaxY > 0f) (dragY / latestMaxY).coerceIn(0f, 1f) else 0.60f
                        latestOnCommit(-1f, ny)
                    },
                    onDragCancel = { isDragging = false },
                )
            }
        } else {
            Modifier
        }

        val guardDp = settings.guardPaddingDp.coerceIn(0, 44).dp
        val shieldStartDp = if (settings.rightHand) guardDp else 0.dp
        val shieldEndDp = if (settings.rightHand) 0.dp else guardDp
        val shieldTopDp = guardDp
        val shieldBottomDp = guardDp
        val shieldStartPx = with(density) { shieldStartDp.toPx() }
        val shieldTopPx = with(density) { shieldTopDp.toPx() }
        val shieldShape = if (settings.rightHand) {
            RoundedCornerShape(topStart = 22.dp, bottomStart = 22.dp, topEnd = 0.dp, bottomEnd = 0.dp)
        } else {
            RoundedCornerShape(topStart = 0.dp, bottomStart = 0.dp, topEnd = 22.dp, bottomEnd = 22.dp)
        }
        val showGuardPreview = (isPreviewOnly || isEditingPosition) && settings.guardPaddingDp > 0

        Box(
            modifier = Modifier
                .offset {
                    val y = if (isDragging) dragY else animatedY
                    IntOffset((animatedX - shieldStartPx).roundToInt(), (y - shieldTopPx).roundToInt())
                }
                .then(
                    if (showGuardPreview) {
                        Modifier
                            .clip(shieldShape)
                            .background(Color(0x224BA3FF))
                            .border(1.dp, Color(0x804BA3FF), shieldShape)
                    } else {
                        Modifier
                    }
                )
                .oneHandMistouchShield(enabled = !isEditingPosition && !isPreviewOnly && settings.guardPaddingDp > 0)
                .then(dragModifier)
                .padding(
                    start = shieldStartDp,
                    top = shieldTopDp,
                    end = shieldEndDp,
                    bottom = shieldBottomDp,
                ),
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                OneHandActionSurface(
                    icon = if (isEditingPosition) Icons.Rounded.OpenWith else topIcon,
                    contentDescription = if (topIsNext) "下一页" else "上一页",
                    widthDp = railWidthDp,
                    heightDp = keyHeightDp,
                    shape = tabShape,
                    baseOpacity = baseOpacity,
                    holdMs = settings.holdMs,
                    repeatMs = settings.repeatMs,
                    hapticsEnabled = settings.haptics,
                    isEditing = isEditingPosition,
                    isPreviewOnly = isPreviewOnly,
                    canTurn = topCanTurn,
                    isPageReady = isPageReady,
                    palette = palette,
                    onTurn = topAction,
                )
                Spacer(modifier = Modifier.height(gapDp))
                OneHandActionSurface(
                    icon = if (isEditingPosition) Icons.Rounded.OpenWith else bottomIcon,
                    contentDescription = if (topIsNext) "上一页" else "下一页",
                    widthDp = railWidthDp,
                    heightDp = keyHeightDp,
                    shape = tabShape,
                    baseOpacity = baseOpacity,
                    holdMs = settings.holdMs,
                    repeatMs = settings.repeatMs,
                    hapticsEnabled = settings.haptics,
                    isEditing = isEditingPosition,
                    isPreviewOnly = isPreviewOnly,
                    canTurn = bottomCanTurn,
                    isPageReady = isPageReady,
                    palette = palette,
                    onTurn = bottomAction,
                )
                if (!isEditingPosition && !isPreviewOnly) {
                    Spacer(modifier = Modifier.height(8.dp))
                    OneHandToolMenuButton(
                        sizeDp = toolSizeDp,
                        heightDp = 34.dp,
                        shape = tabShape,
                        baseOpacity = baseOpacity,
                        rightHand = settings.rightHand,
                        palette = palette,
                        actions = toolMenuActions,
                    )
                }
            }
        }
    }
}

/**
 * 形态 ③：经典全屏自由拖拽悬浮双键（适合漫画/PDF 及自由定位偏好，配合闲置自动半隐淡化不遮字）。
 */
@Composable
private fun FloatingDualKeysController(
    settings: OneHandControllerSettings,
    isLandscape: Boolean,
    baseOpacity: Float,
    isEditingPosition: Boolean,
    isPreviewOnly: Boolean,
    palette: ReaderThemePalette,
    canTurnNext: Boolean,
    canTurnPrev: Boolean,
    isPageReady: () -> Boolean,
    onTurnNext: () -> Unit,
    onTurnPrev: () -> Unit,
    onPositionCommitted: (normX: Float, normY: Float) -> Unit,
    toolMenuActions: OneHandToolMenuActions,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val buttonDp = settings.sizeDp.dp
    val spacingDp = settings.spacingDp.dp
    val toolBtnDp = (settings.sizeDp * 0.78f).coerceIn(40f, 56f).dp
    val toolGapDp = 10.dp

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .displayCutoutPadding()
            .navigationBarsPadding(),
    ) {
        val widthPx = with(density) { maxWidth.toPx() }
        val heightPx = with(density) { maxHeight.toPx() }
        val buttonPx = with(density) { buttonDp.toPx() }
        val spacingPx = with(density) { spacingDp.toPx() }
        val toolPx = with(density) { toolBtnDp.toPx() }
        val toolGapPx = with(density) { toolGapDp.toPx() }
        val edgeMarginPx = with(density) { 12.dp.toPx() }

        val groupHeightPx = buttonPx * 2f + spacingPx + toolGapPx + toolPx
        val maxX = (widthPx - buttonPx).coerceAtLeast(0f)
        val maxY = (heightPx - groupHeightPx).coerceAtLeast(0f)

        val savedX = settings.savedX(isLandscape)
        val savedY = settings.savedY(isLandscape)

        val targetX = if (savedX < 0f) {
            if (settings.rightHand) (maxX - edgeMarginPx).coerceIn(0f, maxX)
            else edgeMarginPx.coerceIn(0f, maxX)
        } else {
            (savedX * maxX).coerceIn(0f, maxX)
        }
        val targetY = (savedY * maxY).coerceIn(0f, maxY)

        var dragX by remember { mutableFloatStateOf(targetX) }
        var dragY by remember { mutableFloatStateOf(targetY) }
        var isDraggingGroup by remember { mutableStateOf(false) }

        val animatedX by animateFloatAsState(
            targetValue = if (isDraggingGroup) dragX else targetX,
            animationSpec = spring(dampingRatio = 0.82f, stiffness = 520f),
            label = "oneHandX",
        )
        val animatedY by animateFloatAsState(
            targetValue = if (isDraggingGroup) dragY else targetY,
            animationSpec = spring(dampingRatio = 0.82f, stiffness = 520f),
            label = "oneHandY",
        )

        val latestOnCommit by rememberUpdatedState(onPositionCommitted)
        val latestMaxX by rememberUpdatedState(maxX)
        val latestMaxY by rememberUpdatedState(maxY)
        val latestTargetX by rememberUpdatedState(targetX)
        val latestTargetY by rememberUpdatedState(targetY)

        val topIsNext = !settings.reversed
        val topIcon = if (topIsNext) Icons.Rounded.KeyboardArrowDown else Icons.Rounded.KeyboardArrowUp
        val bottomIcon = if (topIsNext) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown
        val topDesc = if (topIsNext) "下一页" else "上一页"
        val bottomDesc = if (topIsNext) "上一页" else "下一页"
        val topCanTurn = if (topIsNext) canTurnNext else canTurnPrev
        val bottomCanTurn = if (topIsNext) canTurnPrev else canTurnNext
        val topAction = if (topIsNext) onTurnNext else onTurnPrev
        val bottomAction = if (topIsNext) onTurnPrev else onTurnNext

        val dragModifier = if (isEditingPosition) {
            Modifier.pointerInput(isEditingPosition, maxX, maxY) {
                detectDragGestures(
                    onDragStart = {
                        dragX = latestTargetX
                        dragY = latestTargetY
                        isDraggingGroup = true
                    },
                    onDrag = { change, dragAmount ->
                        change.consume()
                        dragX = (dragX + dragAmount.x).coerceIn(0f, latestMaxX)
                        dragY = (dragY + dragAmount.y).coerceIn(0f, latestMaxY)
                    },
                    onDragEnd = {
                        isDraggingGroup = false
                        val nx = if (latestMaxX > 0f) (dragX / latestMaxX).coerceIn(0f, 1f) else 0f
                        val ny = if (latestMaxY > 0f) (dragY / latestMaxY).coerceIn(0f, 1f) else 0.5f
                        latestOnCommit(nx, ny)
                    },
                    onDragCancel = { isDraggingGroup = false },
                )
            }
        } else {
            Modifier
        }

        val guardDp = settings.guardPaddingDp.coerceIn(0, 44).dp
        val guardPx = with(density) { guardDp.toPx() }
        val shieldShape = RoundedCornerShape(24.dp)
        val showGuardPreview = (isPreviewOnly || isEditingPosition) && settings.guardPaddingDp > 0

        Box(
            modifier = Modifier
                .offset {
                    val x = if (isDraggingGroup) dragX else animatedX
                    val y = if (isDraggingGroup) dragY else animatedY
                    IntOffset((x - guardPx).roundToInt(), (y - guardPx).roundToInt())
                }
                .then(
                    if (showGuardPreview) {
                        Modifier
                            .clip(shieldShape)
                            .background(Color(0x224BA3FF))
                            .border(1.dp, Color(0x804BA3FF), shieldShape)
                    } else {
                        Modifier
                    }
                )
                .oneHandMistouchShield(enabled = !isEditingPosition && !isPreviewOnly && settings.guardPaddingDp > 0)
                .then(dragModifier)
                .padding(guardDp),
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                OneHandActionSurface(
                    icon = if (isEditingPosition) Icons.Rounded.OpenWith else topIcon,
                    contentDescription = if (isEditingPosition) "拖动调整单手按键位置" else topDesc,
                    widthDp = buttonDp,
                    heightDp = buttonDp,
                    shape = RoundedCornerShape(16.dp),
                    baseOpacity = baseOpacity,
                    holdMs = settings.holdMs,
                    repeatMs = settings.repeatMs,
                    hapticsEnabled = settings.haptics,
                    isEditing = isEditingPosition,
                    isPreviewOnly = isPreviewOnly,
                    canTurn = topCanTurn,
                    isPageReady = isPageReady,
                    palette = palette,
                    onTurn = topAction,
                )

                Spacer(modifier = Modifier.height(spacingDp))

                OneHandActionSurface(
                    icon = if (isEditingPosition) Icons.Rounded.OpenWith else bottomIcon,
                    contentDescription = if (isEditingPosition) "拖动调整单手按键位置" else bottomDesc,
                    widthDp = buttonDp,
                    heightDp = buttonDp,
                    shape = RoundedCornerShape(16.dp),
                    baseOpacity = baseOpacity,
                    holdMs = settings.holdMs,
                    repeatMs = settings.repeatMs,
                    hapticsEnabled = settings.haptics,
                    isEditing = isEditingPosition,
                    isPreviewOnly = isPreviewOnly,
                    canTurn = bottomCanTurn,
                    isPageReady = isPageReady,
                    palette = palette,
                    onTurn = bottomAction,
                )

                if (!isEditingPosition && !isPreviewOnly) {
                    Spacer(modifier = Modifier.height(toolGapDp))
                    OneHandToolMenuButton(
                        sizeDp = toolBtnDp,
                        baseOpacity = baseOpacity,
                        rightHand = settings.rightHand,
                        palette = palette,
                        actions = toolMenuActions,
                    )
                }
            }
        }
    }
}

/**
 * 虚拟按键周边防误触屏蔽层：
 * - 落点命中内部真实按键时，子组件已在 Main 阶段 consume，此处直接放行零干扰；
 * - 落点偏出按键边缘落在周边隔离区或上下键缝隙内时，立即吞掉整个单指按下/滑动/抬起事件，
 *   彻底阻断穿透到底层阅读画布引发的误翻页、误拖卷页或误呼出控制栏（双指缩放时自动让出）。
 */
private fun Modifier.oneHandMistouchShield(enabled: Boolean): Modifier =
    if (!enabled) this
    else pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            if (down.isConsumed) return@awaitEachGesture
            down.consume()
            val pointerId = down.id
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Main)
                if (event.changes.count { it.pressed } > 1) break
                val own = event.changes.firstOrNull { it.id == pointerId } ?: break
                own.consume()
                if (!own.pressed) break
            }
        }
    }

/**
 * 统一「按下即翻」低延迟翻页按键核心（三种形态共用）：
 * - awaitFirstDown 立即 consume + 触发第 1 次翻页与 CLOCK_TICK 轻震，零抬手延迟
 * - 两段式加速连翻（前 4 步 repeatMs，第 5 步起 ×0.76 硬下限 70ms）+ 140ms 震动节流
 * - 解码就绪门控 isPageReady()（16ms 轮询上限 400ms，等待后额外停留 65ms 让肉眼看清画面）
 * - 多指缩放立即取消 + 24dp 边界容错 + rememberUpdatedState 防闭包陈旧 + 无障碍 semantics
 */
@Composable
private fun OneHandActionSurface(
    icon: ImageVector,
    contentDescription: String,
    widthDp: Dp,
    heightDp: Dp,
    shape: Shape,
    baseOpacity: Float,
    holdMs: Int,
    repeatMs: Int,
    hapticsEnabled: Boolean,
    isEditing: Boolean,
    isPreviewOnly: Boolean,
    canTurn: Boolean,
    isPageReady: () -> Boolean,
    palette: ReaderThemePalette,
    onTurn: () -> Unit,
) {
    val view = LocalView.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()

    val latestOnTurn by rememberUpdatedState(onTurn)
    val latestCanTurn by rememberUpdatedState(canTurn)
    val latestIsPageReady by rememberUpdatedState(isPageReady)
    val latestHoldMs by rememberUpdatedState(holdMs)
    val latestRepeatMs by rememberUpdatedState(repeatMs)
    val latestHaptics by rememberUpdatedState(hapticsEnabled)

    var isPressed by remember { mutableStateOf(false) }

    val effectiveAlpha = when {
        isEditing -> 0.88f
        isPressed -> (baseOpacity * 1.45f).coerceIn(0.45f, 0.85f)
        else -> baseOpacity.coerceIn(0.14f, 0.90f)
    }

    // 随当前阅读纸张自动融合色调（羊皮暖咖 / 护眼深松 / 黑夜静炭），视觉更克制优雅
    val containerColor = if (palette.isDark) {
        Color(0xFF2C2C32).copy(alpha = effectiveAlpha)
    } else {
        palette.text.copy(alpha = (effectiveAlpha * 0.56f).coerceIn(0.10f, 0.72f))
    }
    val borderColor = if (isEditing) {
        Color(0xFF4BA3FF)
    } else {
        Color.White.copy(alpha = (effectiveAlpha * 0.45f).coerceIn(0.10f, 0.40f))
    }
    val iconTint = Color.White.copy(alpha = (effectiveAlpha + 0.34f).coerceAtMost(0.96f))

    val gestureModifier = if (!isEditing && !isPreviewOnly) {
        Modifier.pointerInput(Unit) {
            val slopPx = with(density) { 24.dp.toPx() }
            val hitMarginPx = with(density) { 4.dp.toPx() }
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                // 防止 Compose 对窄按键自动扩展 48dp 隐形热区导致键旁偏移点击误触发：
                // 落点超出可见按键 4dp 以上时直接不消费，交给外层防误触屏蔽层彻底吞掉拦截
                val downPos = down.position
                val insideStrictBounds = downPos.x >= -hitMarginPx &&
                    downPos.x <= size.width + hitMarginPx &&
                    downPos.y >= -hitMarginPx &&
                    downPos.y <= size.height + hitMarginPx
                if (!insideStrictBounds) return@awaitEachGesture
                down.consume()
                isPressed = true

                var lastHapticMs = 0L
                fun pulseHaptic() {
                    if (!latestHaptics) return
                    val now = System.currentTimeMillis()
                    if (now - lastHapticMs >= 140L) {
                        lastHapticMs = now
                        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    }
                }

                if (latestCanTurn) {
                    latestOnTurn()
                    pulseHaptic()
                }

                val repeatJob: Job = scope.launch {
                    delay(latestHoldMs.toLong().coerceIn(80L, 600L))
                    var step = 0
                    while (isActive && latestCanTurn) {
                        var waited = 0L
                        while (isActive && !latestIsPageReady() && waited < 400L) {
                            delay(16L)
                            waited += 16L
                        }
                        if (!isActive || !latestCanTurn) break
                        if (waited > 0L) {
                            delay(65L)
                        }
                        if (!isActive || !latestCanTurn) break

                        latestOnTurn()
                        pulseHaptic()
                        step++

                        val baseInt = latestRepeatMs.toLong().coerceIn(50L, 400L)
                        val interval = if (step >= 4) {
                            (baseInt * 0.76f).toLong().coerceAtLeast(70L)
                        } else {
                            baseInt
                        }
                        delay(interval)
                    }
                }

                try {
                    val pointerId = down.id
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Main)
                        if (event.changes.count { it.pressed } > 1) break
                        val own = event.changes.firstOrNull { it.id == pointerId } ?: break
                        if (!own.pressed) break
                        val pos = own.position
                        val outOfBounds = pos.x < -slopPx || pos.x > size.width + slopPx ||
                            pos.y < -slopPx || pos.y > size.height + slopPx
                        if (outOfBounds) break
                        own.consume()
                    }
                } finally {
                    repeatJob.cancel()
                    isPressed = false
                }
            }
        }
    } else {
        Modifier
    }

    Box(
        modifier = Modifier
            .width(widthDp)
            .height(heightDp)
            .shadow(if (isEditing) 8.dp else 2.dp, shape, spotColor = Color.Black.copy(alpha = 0.20f))
            .clip(shape)
            .background(containerColor)
            .border(
                width = if (isEditing) 2.dp else 0.6.dp,
                color = borderColor,
                shape = shape,
            )
            .semantics {
                this.contentDescription = contentDescription
                this.role = Role.Button
                onClick(label = contentDescription) {
                    if (!isEditing && !isPreviewOnly && latestCanTurn) {
                        latestOnTurn()
                    }
                    true
                }
            }
            .then(gestureModifier),
        contentAlignment = Alignment.Center,
    ) {
        val iconSize = minOf(widthDp, heightDp) * 0.56f
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = iconTint,
            modifier = Modifier.size(iconSize.coerceIn(16.dp, 34.dp)),
        )
    }
}
