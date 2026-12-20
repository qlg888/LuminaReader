package com.luminareader.feature.reader.ui

import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.luminareader.core.designsystem.IosPillButton
import com.luminareader.core.designsystem.ReaderThemePalette
import com.luminareader.core.model.PageFlipMode
import com.luminareader.core.model.ReadingConfig
import com.luminareader.core.model.TapZoneCommand
import com.luminareader.feature.reader.engine.PaginatedPage
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * 全功能四模式翻页动效容器：
 * 1. [PageFlipMode.CURL_SIMULATION]：拟真仿真卷页（Canvas 贝塞尔曲线折角 + 背面光影 + 落影）
 * 2. [PageFlipMode.SLIDE_COVER]：平滑左右覆盖平移（顶页阴影 + 底层微视差）
 * 3. [PageFlipMode.VERTICAL_SCROLL]：上下连续滚动（支持匀速像素级自动滚屏）
 * 4. [PageFlipMode.INSTANT]：无动画瞬切
 *
 * 统一集成自定义九宫格点击热区与水平滑动手势，并在翻页模式中也支持定时自动翻页！
 */
@Composable
fun PageFlipContainer(
    flipMode: PageFlipMode,
    pages: List<PaginatedPage>,
    currentPageIndex: Int,
    pageStep: Int = 1,
    hasPrevPage: Boolean,
    hasNextPage: Boolean,
    prevChapterTitle: String? = null,
    nextChapterTitle: String? = null,
    prevChapterLastPage: PaginatedPage? = null,
    nextChapterFirstPage: PaginatedPage? = null,
    autoScrollActive: Boolean,
    autoScrollSpeedPxPerSec: Float,
    config: ReadingConfig,
    palette: ReaderThemePalette,
    onRequestPrevPage: () -> Unit,
    onRequestNextPage: () -> Unit,
    onRequestPrevChapter: () -> Unit,
    onRequestNextChapter: () -> Unit,
    onVerticalPageSettled: ((Int) -> Unit)? = null,
    onPinchFontSize: ((Float) -> Unit)? = null,
    onBoundaryReached: ((isStart: Boolean) -> Unit)? = null,
    onAutoScrollEnded: (() -> Unit)? = null,
    onToggleControls: () -> Unit,
    onLongPressPage: (PaginatedPage) -> Unit,
    pageRenderer: @Composable (PaginatedPage?) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (flipMode == PageFlipMode.VERTICAL_SCROLL) {
        VerticalScrollReaderViewport(
            pages = pages,
            currentPageIndex = currentPageIndex,
            hasPrevChapter = prevChapterTitle != null,
            hasNextChapter = nextChapterTitle != null,
            prevChapterTitle = prevChapterTitle,
            nextChapterTitle = nextChapterTitle,
            autoScrollActive = autoScrollActive,
            autoScrollSpeedPxPerSec = autoScrollSpeedPxPerSec,
            fontSizeSp = config.fontSizeSp,
            palette = palette,
            onRequestPrevChapter = onRequestPrevChapter,
            onRequestNextChapter = onRequestNextChapter,
            onVerticalPageSettled = onVerticalPageSettled,
            onPinchFontSize = onPinchFontSize,
            onBoundaryReached = onBoundaryReached,
            onAutoScrollEnded = onAutoScrollEnded,
            onToggleControls = onToggleControls,
            onLongPressPage = onLongPressPage,
            pageRenderer = pageRenderer,
            modifier = modifier,
        )
        return
    }

    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val view = LocalView.current
    val animProgress = remember { Animatable(0f) } // 释放后的补间动画进度 (0f..1f)
    // 120Hz 实时拖拽直写 FloatState：彻底消除手指拖动时每帧 scope.launch 的协程与 Continuation 堆分配！
    var liveDragProgress by remember { mutableFloatStateOf(0f) }
    var turnDirection by remember { mutableIntStateOf(0) } // +1 = 下一页, -1 = 上一页, 0 = 无
    var isDragging by remember { mutableStateOf(false) }
    var dragTouchYRatio by remember { mutableFloatStateOf(0.55f) }
    var activeTurnJob by remember { mutableStateOf<Job?>(null) }
    val latestFontSizeSp by rememberUpdatedState(config.fontSizeSp)
    val latestOnPinchFontSize by rememberUpdatedState(onPinchFontSize)
    val latestOnBoundary by rememberUpdatedState(onBoundaryReached)
    val latestOnNextPage by rememberUpdatedState(onRequestNextPage)
    val latestOnPrevPage by rememberUpdatedState(onRequestPrevPage)
    val latestHasNext by rememberUpdatedState(hasNextPage)
    val latestHasPrev by rememberUpdatedState(hasPrevPage)
    fun currentFlipProgress(): Float = if (isDragging) liveDragProgress else animProgress.value

    // 翻页模式下开启自动滚屏 → 转为平滑定时自动翻页
    LaunchedEffect(autoScrollActive, autoScrollSpeedPxPerSec, currentPageIndex, flipMode) {
        if (!autoScrollActive) return@LaunchedEffect
        val intervalMs = (8000f * (60f / autoScrollSpeedPxPerSec.coerceIn(20f, 240f)))
            .toLong()
            .coerceIn(1800L, 14000L)
        delay(intervalMs)
        if (isActive && hasNextPage && turnDirection == 0) {
            if (flipMode == PageFlipMode.INSTANT) {
                onRequestNextPage()
            } else {
                turnDirection = 1
                dragTouchYRatio = 0.62f
                animProgress.snapTo(0f)
                animProgress.animateTo(1f, tween(420, easing = FastOutSlowInEasing))
                onRequestNextPage()
                turnDirection = 0
                animProgress.snapTo(0f)
            }
        }
    }

    fun triggerAnimatedTurn(dir: Int) {
        // 连续快速点击防吞击：若上一轮翻页补间仍在途中，立即结算并响应新点击，零卡顿手感！
        if (turnDirection != 0 && !isDragging) {
            val prevDir = turnDirection
            activeTurnJob?.cancel()
            activeTurnJob = null
            turnDirection = 0
            liveDragProgress = 0f
            if (prevDir > 0) latestOnNextPage() else latestOnPrevPage()
            // 紧接着直接完成本次快点（连点速翻模式：零等待瞬切响应）
            if (dir > 0) {
                if (latestHasNext) latestOnNextPage() else {
                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    latestOnBoundary?.invoke(false)
                }
            } else {
                if (latestHasPrev) latestOnPrevPage() else {
                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    latestOnBoundary?.invoke(true)
                }
            }
            return
        }
        if (turnDirection != 0) return
        if (dir > 0 && !latestHasNext) {
            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            latestOnBoundary?.invoke(false)
            return
        }
        if (dir < 0 && !latestHasPrev) {
            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            latestOnBoundary?.invoke(true)
            return
        }

        if (flipMode == PageFlipMode.INSTANT) {
            if (dir > 0) latestOnNextPage() else latestOnPrevPage()
            return
        }

        activeTurnJob = scope.launch {
            try {
                turnDirection = dir
                dragTouchYRatio = 0.58f
                animProgress.snapTo(0f)
                animProgress.animateTo(
                    targetValue = 1f,
                    animationSpec = tween(
                        durationMillis = if (flipMode == PageFlipMode.CURL_SIMULATION) 310 else 240,
                        easing = FastOutSlowInEasing,
                    ),
                )
                if (dir > 0) latestOnNextPage() else latestOnPrevPage()
            } finally {
                turnDirection = 0
                liveDragProgress = 0f
                animProgress.snapTo(0f)
                activeTurnJob = null
            }
        }
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(palette.background)
            .pointerInput(currentPageIndex, hasPrevPage, hasNextPage, flipMode, config.tapZoneCommands) {
                detectTapGestures(
                    onTap = { offset ->
                        val action = resolveCustomNineGridTap(
                            tapX = offset.x,
                            tapY = offset.y,
                            width = size.width.toFloat(),
                            height = size.height.toFloat(),
                            zones = config.tapZoneCommands,
                        )
                        when (action) {
                            TapZoneCommand.PREV_PAGE -> triggerAnimatedTurn(-1)
                            TapZoneCommand.NEXT_PAGE -> triggerAnimatedTurn(1)
                            TapZoneCommand.TOGGLE_MENU -> onToggleControls()
                            TapZoneCommand.NONE -> Unit
                        }
                    },
                    onLongPress = {
                        pages.getOrNull(currentPageIndex)?.let(onLongPressPage)
                    },
                )
            }
            .pointerInput(Unit) {
                // KOReader / 静读天下同款：双指捏合无级实时调字号（仅双指按下时介入，绝不干扰单指点按或滑动翻页）
                awaitEachGesture {
                    var pinching = false
                    var baseSize = latestFontSizeSp
                    var cumulativeZoom = 1f
                    var lastEmitted = baseSize
                    while (true) {
                        val ev = awaitPointerEvent()
                        val pressedCount = ev.changes.count { it.pressed }
                        if (pressedCount == 0) break
                        if (pressedCount >= 2 && latestOnPinchFontSize != null) {
                            if (!pinching) {
                                pinching = true
                                baseSize = latestFontSizeSp
                                cumulativeZoom = 1f
                                lastEmitted = baseSize
                            }
                            val zoomDelta = ev.calculateZoom()
                            if (zoomDelta != 1f) {
                                cumulativeZoom = (cumulativeZoom * zoomDelta).coerceIn(0.6f, 1.8f)
                                val rawTarget = (baseSize * cumulativeZoom).coerceIn(12f, 36f)
                                val snapped = (kotlin.math.round(rawTarget * 2f) / 2f).coerceIn(12f, 36f)
                                if (kotlin.math.abs(snapped - lastEmitted) >= 0.5f) {
                                    lastEmitted = snapped
                                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                    latestOnPinchFontSize?.invoke(snapped)
                                }
                            }
                            ev.changes.forEach { it.consume() }
                        }
                    }
                }
            }
            .pointerInput(currentPageIndex, hasPrevPage, hasNextPage, flipMode) {
                val velocityTracker = VelocityTracker()
                var dragAccumulatedProgress = 0f
                var dragStartTimeMs = 0L
                var dragLastTimeMs = 0L
                var dragTotalPx = 0f
                detectHorizontalDragGestures(
                    onDragStart = { startOffset ->
                        velocityTracker.resetTracking()
                        dragAccumulatedProgress = 0f
                        dragTotalPx = 0f
                        dragStartTimeMs = 0L
                        dragLastTimeMs = 0L
                        liveDragProgress = 0f
                        isDragging = true
                        dragTouchYRatio = (startOffset.y / size.height.coerceAtLeast(1)).coerceIn(0.18f, 0.85f)
                    },
                    onHorizontalDrag = { change, dragAmount ->
                        change.consume()
                        velocityTracker.addPosition(change.uptimeMillis, change.position)
                        if (dragStartTimeMs == 0L) dragStartTimeMs = change.uptimeMillis
                        dragLastTimeMs = change.uptimeMillis
                        dragTotalPx += dragAmount
                        val w = size.width.coerceAtLeast(1).toFloat()
                        if (turnDirection == 0) {
                            if (dragAmount < -1.5f) {
                                if (hasNextPage) {
                                    turnDirection = 1
                                } else {
                                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                    latestOnBoundary?.invoke(false)
                                }
                            } else if (dragAmount > 1.5f) {
                                if (hasPrevPage) {
                                    turnDirection = -1
                                } else {
                                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                    latestOnBoundary?.invoke(true)
                                }
                            }
                        }
                        // 零协程分配直写 liveDragProgress（120Hz 全程 0 对象分配、零帧乱序）
                        if (turnDirection == 1) {
                            dragAccumulatedProgress = (dragAccumulatedProgress - dragAmount / w).coerceIn(0f, 1f)
                            liveDragProgress = dragAccumulatedProgress
                        } else if (turnDirection == -1) {
                            dragAccumulatedProgress = (dragAccumulatedProgress + dragAmount / w).coerceIn(0f, 1f)
                            liveDragProgress = dragAccumulatedProgress
                        }
                    },
                    onDragEnd = {
                        val dir = turnDirection
                        val finalProgress = dragAccumulatedProgress
                        dragAccumulatedProgress = 0f
                        if (dir == 0) {
                            isDragging = false
                            return@detectHorizontalDragGestures
                        }
                        val trackerVx = velocityTracker.calculateVelocity().x
                        val elapsedSec = ((dragLastTimeMs - dragStartTimeMs).coerceAtLeast(16L)) / 1000f
                        val avgVx = dragTotalPx / elapsedSec
                        val effectiveVx = if (kotlin.math.abs(trackerVx) > kotlin.math.abs(avgVx)) trackerVx else avgVx
                        // 速度惯性轻拂判定：兼容 2~3 帧极短快划与 120Hz 真实手指轻拂
                        val isFastFlick = (dir > 0 && effectiveVx < -420f && finalProgress >= 0.04f) ||
                            (dir < 0 && effectiveVx > 420f && finalProgress >= 0.04f)
                        activeTurnJob?.cancel()
                        activeTurnJob = scope.launch {
                            try {
                                animProgress.snapTo(finalProgress)
                                isDragging = false
                                if (finalProgress >= 0.20f || isFastFlick) {
                                    animProgress.animateTo(1f, tween(200, easing = FastOutSlowInEasing))
                                    if (dir > 0) latestOnNextPage() else latestOnPrevPage()
                                } else {
                                    animProgress.animateTo(0f, tween(170, easing = FastOutSlowInEasing))
                                }
                            } finally {
                                turnDirection = 0
                                liveDragProgress = 0f
                                animProgress.snapTo(0f)
                                activeTurnJob = null
                            }
                        }
                    },
                    onDragCancel = {
                        val snap = dragAccumulatedProgress
                        dragAccumulatedProgress = 0f
                        scope.launch {
                            animProgress.snapTo(snap)
                            isDragging = false
                            animProgress.animateTo(0f, tween(170))
                            turnDirection = 0
                            liveDragProgress = 0f
                        }
                    },
                )
            },
    ) {
        val widthPx = with(density) { maxWidth.toPx() }.coerceAtLeast(1f)
        val safeStep = pageStep.coerceAtLeast(1)
        val currentPage = pages.getOrNull(currentPageIndex)
        val nextPage = pages.getOrNull(currentPageIndex + safeStep) ?: nextChapterFirstPage
        val prevPage = if (currentPageIndex >= safeStep) {
            pages.getOrNull(currentPageIndex - safeStep)
        } else if (currentPageIndex > 0) {
            pages.getOrNull(0)
        } else {
            prevChapterLastPage
        }
        // 复用 Path 实例，彻底消除 60/120fps 翻页动画期间的每帧堆分配与 GC 抖动
        val clipPathBuf = remember { Path() }
        val outerShadowPath = remember { Path() }
        val backLeafPath = remember { Path() }
        val backBaseColor = remember(palette.isDark, palette.surfaceOverlay, palette.background) {
            if (palette.isDark) {
                palette.surfaceOverlay
            } else {
                Color(
                    red = (palette.background.red * 0.94f).coerceIn(0f, 1f),
                    green = (palette.background.green * 0.93f).coerceIn(0f, 1f),
                    blue = (palette.background.blue * 0.91f).coerceIn(0f, 1f),
                )
            }
        }

        // 预分配静态渐变色列表与平移阴影 Brush，彻底消除 120fps 翻页绘制阶段每帧 List/Shader 分配
        val slideShadowW = with(density) { 36.dp.toPx() }
        val slideShadowBrush = remember(slideShadowW) {
            Brush.horizontalGradient(
                colors = listOf(Color.Black.copy(alpha = 0.24f), Color.Transparent),
                startX = 0f,
                endX = slideShadowW,
            )
        }
        val outerShadowColors = remember(palette.isDark) {
            listOf(Color.Black.copy(alpha = if (palette.isDark) 0.45f else 0.26f), Color.Transparent)
        }
        val backLeafColors = remember(palette.isDark, backBaseColor) {
            listOf(
                Color.Black.copy(alpha = 0.12f),
                backBaseColor,
                Color.White.copy(alpha = if (palette.isDark) 0.08f else 0.36f),
                backBaseColor.copy(alpha = 0.96f),
            )
        }
        val innerShadowColors = remember {
            listOf(Color.Transparent, Color.Black.copy(alpha = 0.16f))
        }

        // 常驻活跃页槽位架构（Zero-Teardown）：
        // - 静止态与翻页态共享同一顶层槽位，彻底消除手指起划/松手瞬间销毁重建整个当前页导致的 CPU 50ms 尖峰！
        // - 所有动画帧进度仅在 graphicsLayer / drawWithContent / Canvas 阶段读取，120fps 全程 ZERO 重组！
        val activeDir = turnDirection
        val isAnimatingTurn = activeDir != 0 && (flipMode == PageFlipMode.SLIDE_COVER || flipMode == PageFlipMode.CURL_SIMULATION)
        val underlyingPage = if (activeDir > 0) nextPage else currentPage
        val topSlotPage = when {
            !isAnimatingTurn -> currentPage
            activeDir > 0 -> currentPage
            else -> prevPage
        }

        // Layer 1：底层目标页（仅在翻页动画期间挂载；静止态不占用任何绘制与内存）
        if (isAnimatingTurn) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        if (flipMode == PageFlipMode.SLIDE_COVER) {
                            val p = currentFlipProgress()
                            val flipFraction = if (activeDir > 0) p else (1f - p)
                            translationX = -(1f - flipFraction) * widthPx * 0.12f
                        }
                    },
            ) {
                if (underlyingPage != null) {
                    pageRenderer(underlyingPage)
                } else {
                    ChapterTransitionLeaf(
                        isNext = activeDir > 0,
                        targetChapterTitle = if (activeDir > 0) nextChapterTitle else prevChapterTitle,
                        palette = palette,
                    )
                }
            }
        }

        // Layer 2：常驻顶层活跃页（静止态与翻页态复用同一节点，起划瞬间零 Dispose / 零重测算！）
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    if (isAnimatingTurn && flipMode == PageFlipMode.SLIDE_COVER) {
                        val p = currentFlipProgress()
                        val flipFraction = if (activeDir > 0) p else (1f - p)
                        translationX = -flipFraction * widthPx
                    } else {
                        translationX = 0f
                    }
                }
                .drawWithContent {
                    if (isAnimatingTurn && flipMode == PageFlipMode.CURL_SIMULATION) {
                        val p = currentFlipProgress()
                        val flipFraction = if (activeDir > 0) p else (1f - p)
                        val foldXFraction = (1f - flipFraction).coerceIn(0f, 1f)
                        val spineX = size.width * foldXFraction
                        val bow = size.width * 0.06f * kotlin.math.sin((1f - foldXFraction) * Math.PI).toFloat()
                        clipPathBuf.rewind()
                        clipPathBuf.moveTo(0f, 0f)
                        clipPathBuf.lineTo(spineX, 0f)
                        clipPathBuf.quadraticTo(spineX + bow, size.height * dragTouchYRatio, spineX, size.height)
                        clipPathBuf.lineTo(0f, size.height)
                        clipPathBuf.close()
                        clipPath(clipPathBuf) {
                            this@drawWithContent.drawContent()
                        }
                    } else {
                        drawContent()
                    }
                },
        ) {
            if (topSlotPage != null) {
                pageRenderer(topSlotPage)
            } else if (isAnimatingTurn) {
                ChapterTransitionLeaf(
                    isNext = activeDir > 0,
                    targetChapterTitle = if (activeDir > 0) nextChapterTitle else prevChapterTitle,
                    palette = palette,
                )
            } else {
                pageRenderer(null)
            }
        }

        // Layer 3：翻页光影 / 贝塞尔折角层（仅在翻页动画期间挂载）
        if (isAnimatingTurn && flipMode == PageFlipMode.SLIDE_COVER) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val p = currentFlipProgress()
                val flipFraction = if (activeDir > 0) p else (1f - p)
                val edgeX = size.width * (1f - flipFraction)
                translate(left = edgeX, top = 0f) {
                    drawRect(
                        brush = slideShadowBrush,
                        topLeft = Offset.Zero,
                        size = Size(slideShadowW.coerceAtMost((size.width - edgeX).coerceAtLeast(0f)), size.height),
                    )
                }
            }
        } else if (isAnimatingTurn && flipMode == PageFlipMode.CURL_SIMULATION) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val p = currentFlipProgress()
                val flipFraction = if (activeDir > 0) p else (1f - p)
                val foldXFraction = (1f - flipFraction).coerceIn(0f, 1f)
                val w = size.width
                val h = size.height
                val spineX = w * foldXFraction
                val curlWidth = (w * 0.22f * kotlin.math.sin(flipFraction * Math.PI).toFloat())
                    .coerceAtLeast(18f)
                val pivotY = h * dragTouchYRatio
                val bow = curlWidth * 0.32f

                // (a) 投射在下一页上的外侧落影
                outerShadowPath.rewind()
                outerShadowPath.moveTo(spineX, 0f)
                outerShadowPath.quadraticTo(spineX + bow, pivotY, spineX, h)
                outerShadowPath.lineTo((spineX + curlWidth * 1.45f).coerceAtMost(w), h)
                outerShadowPath.lineTo((spineX + curlWidth * 1.45f).coerceAtMost(w), 0f)
                outerShadowPath.close()
                drawPath(
                    path = outerShadowPath,
                    brush = Brush.horizontalGradient(
                        colors = outerShadowColors,
                        startX = spineX,
                        endX = (spineX + curlWidth * 1.45f).coerceAtLeast(spineX + 1f),
                    ),
                )

                // (b) 书页背面卷曲层（由贝塞尔折线向左微微翻卷的立体纸背）
                val backLeafLeftX = (spineX - curlWidth).coerceAtLeast(0f)
                backLeafPath.rewind()
                backLeafPath.moveTo(spineX, 0f)
                backLeafPath.quadraticTo(spineX + bow, pivotY, spineX, h)
                backLeafPath.lineTo(backLeafLeftX, h)
                backLeafPath.quadraticTo(backLeafLeftX + bow * 0.45f, pivotY, backLeafLeftX, 0f)
                backLeafPath.close()
                drawPath(
                    path = backLeafPath,
                    brush = Brush.horizontalGradient(
                        colors = backLeafColors,
                        startX = backLeafLeftX,
                        endX = (spineX + bow).coerceAtLeast(backLeafLeftX + 1f),
                    ),
                )

                // (c) 卷脊左侧细微内折阴影
                val innerShadowStart = (backLeafLeftX - 18.dp.toPx()).coerceAtLeast(0f)
                drawRect(
                    brush = Brush.horizontalGradient(
                        colors = innerShadowColors,
                        startX = innerShadowStart,
                        endX = backLeafLeftX.coerceAtLeast(innerShadowStart + 1f),
                    ),
                    topLeft = Offset(innerShadowStart, 0f),
                    size = Size((backLeafLeftX - innerShadowStart).coerceAtLeast(0f), h),
                )
            }
        }
    }
}

/**
 * 跨章仿真/平移翻页时的雅致扉页过渡，避免卷开底层露出纯空白页。
 */
@Composable
private fun ChapterTransitionLeaf(
    isNext: Boolean,
    targetChapterTitle: String?,
    palette: ReaderThemePalette,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background)
            .padding(horizontal = 36.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = if (isNext) "即将进入下一章" else "返回上一章",
                fontSize = 12.sp,
                color = palette.secondaryText.copy(alpha = 0.72f),
            )
            if (!targetChapterTitle.isNullOrBlank()) {
                Text(
                    text = targetChapterTitle,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Medium,
                    color = palette.text,
                    maxLines = 2,
                )
            }
        }
    }
}

/**
 * 上下连续滚动模式（支持平滑匀速像素级自动滚屏、触底继续上拉无缝自动接下一章、触顶下拉回上一章与双指捏合调字号）。
 */
@Composable
private fun VerticalScrollReaderViewport(
    pages: List<PaginatedPage>,
    currentPageIndex: Int,
    hasPrevChapter: Boolean,
    hasNextChapter: Boolean,
    prevChapterTitle: String?,
    nextChapterTitle: String?,
    autoScrollActive: Boolean,
    autoScrollSpeedPxPerSec: Float,
    fontSizeSp: Float,
    palette: ReaderThemePalette,
    onRequestPrevChapter: () -> Unit,
    onRequestNextChapter: () -> Unit,
    onVerticalPageSettled: ((Int) -> Unit)?,
    onPinchFontSize: ((Float) -> Unit)?,
    onBoundaryReached: ((isStart: Boolean) -> Unit)?,
    onAutoScrollEnded: (() -> Unit)?,
    onToggleControls: () -> Unit,
    onLongPressPage: (PaginatedPage) -> Unit,
    pageRenderer: @Composable (PaginatedPage?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val view = LocalView.current
    val density = LocalDensity.current
    val scrollScope = rememberCoroutineScope()
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = currentPageIndex.coerceAtLeast(0))
    val latestFontSizeSp by rememberUpdatedState(fontSizeSp)
    val latestOnPinchFontSize by rememberUpdatedState(onPinchFontSize)
    val latestHasNext by rememberUpdatedState(hasNextChapter)
    val latestHasPrev by rememberUpdatedState(hasPrevChapter)
    val latestOnNextChapter by rememberUpdatedState(onRequestNextChapter)
    val latestOnPrevChapter by rememberUpdatedState(onRequestPrevChapter)
    val latestOnVerticalPageSettled by rememberUpdatedState(onVerticalPageSettled)
    val latestOnBoundary by rememberUpdatedState(onBoundaryReached)
    val latestOnAutoScrollEnded by rememberUpdatedState(onAutoScrollEnded)
    var lastReportedVisibleIdx by remember { mutableIntStateOf(currentPageIndex.coerceAtLeast(0)) }

    // 触底/触顶过滑无缝衔接下一章/上一章（参考微信读书 & Legado 连续滚动）
    val triggerThresholdPx = with(density) { 86.dp.toPx() }
    var overscrollNextPx by remember { mutableFloatStateOf(0f) }
    var overscrollPrevPx by remember { mutableFloatStateOf(0f) }
    var thresholdHapticFired by remember { mutableStateOf(false) }

    val seamlessChapterScroll = remember(triggerThresholdPx) {
        object : NestedScrollConnection {
            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource,
            ): Offset {
                if (source != NestedScrollSource.UserInput) return Offset.Zero
                // 到达章末继续上拉（available.y < 0）→ 累积进入下一章
                if (available.y < -0.5f && latestHasNext) {
                    overscrollPrevPx = 0f
                    overscrollNextPx = (overscrollNextPx - available.y).coerceAtMost(triggerThresholdPx * 1.6f)
                    if (overscrollNextPx >= triggerThresholdPx && !thresholdHapticFired) {
                        thresholdHapticFired = true
                        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    }
                } else if (available.y > 0.5f && latestHasPrev && listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset == 0) {
                    overscrollNextPx = 0f
                    overscrollPrevPx = (overscrollPrevPx + available.y).coerceAtMost(triggerThresholdPx * 1.6f)
                    if (overscrollPrevPx >= triggerThresholdPx && !thresholdHapticFired) {
                        thresholdHapticFired = true
                        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    }
                } else if (consumed.y != 0f) {
                    overscrollNextPx = 0f
                    overscrollPrevPx = 0f
                    thresholdHapticFired = false
                }
                return Offset.Zero
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                val shouldNext = overscrollNextPx >= triggerThresholdPx && latestHasNext
                val shouldPrev = overscrollPrevPx >= triggerThresholdPx && latestHasPrev
                overscrollNextPx = 0f
                overscrollPrevPx = 0f
                thresholdHapticFired = false
                if (shouldNext) {
                    latestOnNextChapter()
                } else if (shouldPrev) {
                    latestOnPrevChapter()
                }
                return Velocity.Zero
            }
        }
    }

    // 切换章节时自动重置上下滚动位置至新章目标页
    val chapterKey = pages.firstOrNull()?.chapterOrder
    LaunchedEffect(chapterKey) {
        overscrollNextPx = 0f
        overscrollPrevPx = 0f
        thresholdHapticFired = false
        if (chapterKey != null && pages.isNotEmpty()) {
            val target = currentPageIndex.coerceIn(0, pages.lastIndex)
            lastReportedVisibleIdx = target
            listState.scrollToItem(target)
        }
    }

    // 同步外部跳页（音量键 / 单手悬浮双键 / TTS 跟读 / 书内搜索定位）至上下滚屏位置
    LaunchedEffect(currentPageIndex, chapterKey, pages.size) {
        if (chapterKey != null && pages.isNotEmpty() && currentPageIndex != lastReportedVisibleIdx) {
            val target = currentPageIndex.coerceIn(0, pages.lastIndex)
            lastReportedVisibleIdx = target
            listState.animateScrollToItem(target)
        }
    }

    // 实时同步上下滚动当前可见页码到 ViewModel（修复滚屏阅读不保存页内进度问题）
    LaunchedEffect(listState, chapterKey, pages.size) {
        if (pages.isEmpty()) return@LaunchedEffect
        snapshotFlow { listState.firstVisibleItemIndex }
            .distinctUntilChanged()
            .collect { idx ->
                val clamped = idx.coerceIn(0, pages.lastIndex)
                if (clamped != lastReportedVisibleIdx) {
                    lastReportedVisibleIdx = clamped
                    latestOnVerticalPageSettled?.invoke(clamped)
                }
            }
    }

    // 匀速像素自动滚屏协程循环（按屏幕刷新率 VSync 精确步进，滚到底部自动无缝进入下一章，全书末章自动停止）
    LaunchedEffect(autoScrollActive, autoScrollSpeedPxPerSec, chapterKey) {
        if (!autoScrollActive) return@LaunchedEffect
        var lastNanos = 0L
        while (isActive) {
            if (!listState.canScrollForward && pages.isNotEmpty()) {
                delay(1200L)
                if (isActive && autoScrollActive) {
                    if (latestHasNext) {
                        latestOnNextChapter()
                    } else {
                        latestOnAutoScrollEnded?.invoke()
                        latestOnBoundary?.invoke(false)
                    }
                }
                break
            }
            withFrameNanos { frameNanos ->
                if (lastNanos != 0L) {
                    val deltaSec = ((frameNanos - lastNanos) / 1_000_000_000f).coerceIn(0f, 0.05f)
                    val deltaPx = autoScrollSpeedPxPerSec * deltaSec
                    listState.dispatchRawDelta(deltaPx)
                }
                lastNanos = frameNanos
            }
        }
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(palette.background)
            .nestedScroll(seamlessChapterScroll)
            .pointerInput(Unit) {
                awaitEachGesture {
                    var pinching = false
                    var baseSize = latestFontSizeSp
                    var cumulativeZoom = 1f
                    var lastEmitted = baseSize
                    while (true) {
                        val ev = awaitPointerEvent()
                        val pressedCount = ev.changes.count { it.pressed }
                        if (pressedCount == 0) break
                        if (pressedCount >= 2 && latestOnPinchFontSize != null) {
                            if (!pinching) {
                                pinching = true
                                baseSize = latestFontSizeSp
                                cumulativeZoom = 1f
                                lastEmitted = baseSize
                            }
                            val zoomDelta = ev.calculateZoom()
                            if (zoomDelta != 1f) {
                                cumulativeZoom = (cumulativeZoom * zoomDelta).coerceIn(0.6f, 1.8f)
                                val rawTarget = (baseSize * cumulativeZoom).coerceIn(12f, 36f)
                                val snapped = (kotlin.math.round(rawTarget * 2f) / 2f).coerceIn(12f, 36f)
                                if (kotlin.math.abs(snapped - lastEmitted) >= 0.5f) {
                                    lastEmitted = snapped
                                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                    latestOnPinchFontSize?.invoke(snapped)
                                }
                            }
                            ev.changes.forEach { it.consume() }
                        }
                    }
                }
            },
    ) {
        val pageHeight = maxHeight
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 48.dp),
        ) {
            items(pages, key = { "${it.chapterOrder}_${it.pageIndex}" }) { page ->
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(pageHeight)
                        .pointerInput(page) {
                            detectTapGestures(
                                onTap = { tap ->
                                    val yRatio = tap.y / size.height.coerceAtLeast(1).toFloat()
                                    val stepPx = with(density) { pageHeight.toPx() } * 0.84f
                                    when {
                                        yRatio < 0.28f -> {
                                            scrollScope.launch { listState.animateScrollBy(-stepPx) }
                                        }
                                        yRatio > 0.72f -> {
                                            scrollScope.launch { listState.animateScrollBy(stepPx) }
                                        }
                                        else -> onToggleControls()
                                    }
                                },
                                onLongPress = { onLongPressPage(page) },
                            )
                        },
                ) {
                    pageRenderer(page)
                }
            }
            item(key = "chapter_nav_footer") {
                val readyNext = overscrollNextPx >= triggerThresholdPx && hasNextChapter
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp, vertical = 28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = when {
                            readyNext -> "松手自动进入下一章 ✓"
                            hasNextChapter && overscrollNextPx > 8f -> "继续上拉无缝衔接：${nextChapterTitle.orEmpty()}"
                            hasNextChapter -> "本章已读完 · 上拉或点击进入下一章"
                            else -> "全书已读完"
                        },
                        fontSize = 13.sp,
                        fontWeight = if (readyNext) FontWeight.SemiBold else FontWeight.Medium,
                        color = if (readyNext) palette.accent else palette.secondaryText,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        if (hasPrevChapter) {
                            IosPillButton(
                                text = "上一章",
                                containerColor = palette.divider.copy(alpha = 0.5f),
                                contentColor = palette.text,
                                onClick = onRequestPrevChapter,
                            )
                        }
                        if (hasNextChapter) {
                            IosPillButton(
                                text = "进入下一章",
                                containerColor = palette.accent,
                                contentColor = Color.White,
                                onClick = onRequestNextChapter,
                            )
                        }
                    }
                }
            }
        }

        // 顶部下拉回上一章悬浮提示（叠层展示，避免动态插入 LazyColumn 索引 0 导致页码偏移跳动）
        if (hasPrevChapter && overscrollPrevPx > 8f) {
            val ready = overscrollPrevPx >= triggerThresholdPx
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 42.dp)
                    .background(palette.surfaceOverlay.copy(alpha = 0.92f), androidx.compose.foundation.shape.CircleShape)
                    .padding(horizontal = 14.dp, vertical = 6.dp),
            ) {
                Text(
                    text = if (ready) "松手返回上一章 · ${prevChapterTitle.orEmpty()}" else "继续下拉返回上一章",
                    fontSize = 12.sp,
                    fontWeight = if (ready) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (ready) palette.accent else palette.secondaryText,
                )
            }
        }
    }
}

/**
 * 自定义九宫格（3×3）点击热区解析（支持 Legado / Koodo 风格的完全自定义映射）。
 */
private fun resolveCustomNineGridTap(
    tapX: Float,
    tapY: Float,
    width: Float,
    height: Float,
    zones: List<TapZoneCommand>,
): TapZoneCommand {
    if (width <= 0f || height <= 0f) return TapZoneCommand.TOGGLE_MENU
    val col = ((tapX / width) * 3f).toInt().coerceIn(0, 2)
    val row = ((tapY / height) * 3f).toInt().coerceIn(0, 2)
    val idx = row * 3 + col
    return zones.getOrElse(idx) {
        ReadingConfig.DEFAULT_TAP_ZONES[idx]
    }
}
