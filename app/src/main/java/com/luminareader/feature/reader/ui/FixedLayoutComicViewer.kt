package com.luminareader.feature.reader.ui

import android.graphics.Bitmap
import android.util.LruCache
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.luminareader.LuminaContainer
import com.luminareader.core.database.entity.BookEntity
import com.luminareader.core.designsystem.IosBottomSheetContainer
import com.luminareader.core.designsystem.LuminaThemeAccess
import com.luminareader.core.designsystem.ReaderThemePalette
import com.luminareader.core.designsystem.iosClickable
import com.luminareader.core.model.BookFormat
import com.luminareader.core.model.ComicReadingDirection
import com.luminareader.core.model.PageFlipMode
import com.luminareader.core.model.ReadingConfig
import com.luminareader.core.parser.FixedPageRenderOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import kotlin.math.abs

/**
 * 内存安全有界 LRU 位图缓存（约 48 MB 上限），对齐 Mihon / KOReader 实现 PDF 与漫画零转圈瞬切。
 */
private object FixedPageBitmapCache {
    private val maxKb = (48 * 1024).coerceAtMost((Runtime.getRuntime().maxMemory() / 1024L / 5L).toInt())
    private val cache = object : LruCache<String, Bitmap>(maxKb.coerceAtLeast(8 * 1024)) {
        override fun sizeOf(key: String, value: Bitmap): Int = (value.allocationByteCount / 1024).coerceAtLeast(1)
    }

    fun key(bookId: Long, pageIndex: Int, crop: Boolean, invert: Boolean, widthPx: Int): String =
        "${bookId}_${pageIndex}_${crop}_${invert}_${widthPx}"

    fun get(key: String): Bitmap? = cache.get(key)?.takeIf { !it.isRecycled }

    fun put(key: String, bitmap: Bitmap) {
        if (!bitmap.isRecycled) cache.put(key, bitmap)
    }

    fun evictBook(bookId: Long) {
        val prefix = "${bookId}_"
        cache.snapshot().keys.forEach { k ->
            if (k.startsWith(prefix)) cache.remove(k)
        }
    }
}

object FixedLayoutBitmapCaches {
    fun invalidateBook(bookId: Long) {
        FixedPageBitmapCache.evictBook(bookId)
        FixedThumbnailBitmapCache.evictBook(bookId)
    }
}

/**
 * 版式文档（PDF）与漫画压缩包（CBZ / CBR）沉浸浏览视图：
 * - PDF：支持高清缩放、双击放大、自动白边切边（Auto-Crop）、夜间反色（Night Invert）
 * - CBZ/CBR：支持左→右 / 右→左（日漫模式）/ 上下条漫、以及双页拼图（Spread）
 */
@Composable
fun FixedLayoutComicViewer(
    container: LuminaContainer,
    book: BookEntity,
    pageIndex: Int,
    totalPages: Int,
    config: ReadingConfig,
    palette: ReaderThemePalette,
    onPrevPage: () -> Unit,
    onNextPage: () -> Unit,
    onJumpPage: (Int) -> Unit = {},
    onPageReadyChanged: (Boolean) -> Unit = {},
    onToggleControls: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val cacheDir = remember { File(context.filesDir, "parser_cache").apply { mkdirs() } }
    val isComic = book.format == BookFormat.CBZ || book.format == BookFormat.CBR
    val isPdf = book.format == BookFormat.PDF
    val isRtlManga = isComic && config.comicDirection == ComicReadingDirection.RIGHT_TO_LEFT

    if ((isComic && config.comicDirection == ComicReadingDirection.VERTICAL_WEBTOON) ||
        (isPdf && config.pageFlipMode == PageFlipMode.VERTICAL_SCROLL)
    ) {
        VerticalWebtoonViewer(
            container = container,
            book = book,
            initialPage = pageIndex,
            totalPages = totalPages,
            cacheDir = cacheDir,
            palette = palette,
            isPdf = isPdf,
            autoCropWhiteMargin = config.pdfAutoCropMargin,
            nightInvert = config.pdfNightInvert,
            showFooter = config.showMinimalFooter,
            onPageReadyChanged = onPageReadyChanged,
            onPageVisible = onJumpPage,
            onToggleControls = onToggleControls,
            modifier = modifier,
        )
        return
    }

    val renderWidthPx = 1440
    val primaryKey = FixedPageBitmapCache.key(book.id, pageIndex, config.pdfAutoCropMargin, config.pdfNightInvert, renderWidthPx)
    var primaryBitmap by remember(primaryKey) {
        mutableStateOf<Bitmap?>(FixedPageBitmapCache.get(primaryKey))
    }
    val secondaryKey = if (isComic && config.comicDoublePageSpread && pageIndex + 1 < totalPages) {
        FixedPageBitmapCache.key(book.id, pageIndex + 1, config.pdfAutoCropMargin, config.pdfNightInvert, renderWidthPx)
    } else null
    var secondaryBitmap by remember(secondaryKey) {
        mutableStateOf<Bitmap?>(secondaryKey?.let(FixedPageBitmapCache::get))
    }
    // 保留上一帧画面（长按连翻期间新页未解码完时继续显示上一帧，彻底杜绝黑屏与转圈闪烁）
    var lastShownPrimary by remember(book.id) { mutableStateOf<Bitmap?>(primaryBitmap) }
    var lastShownSecondary by remember(book.id) { mutableStateOf<Bitmap?>(secondaryBitmap) }
    var isLoading by remember(primaryKey) { mutableStateOf(primaryBitmap == null) }

    var zoomScale by remember(pageIndex) { mutableFloatStateOf(1f) }
    var panOffset by remember(pageIndex) { mutableStateOf(Offset.Zero) }
    val animatedScale by animateFloatAsState(
        targetValue = zoomScale,
        animationSpec = spring(dampingRatio = 0.85f, stiffness = 420f),
        label = "fixedPageZoomScale",
    )
    val latestOnNextPage by rememberUpdatedState(onNextPage)
    val latestOnPrevPage by rememberUpdatedState(onPrevPage)
    val latestOnToggleControls by rememberUpdatedState(onToggleControls)
    val latestIsRtl by rememberUpdatedState(isRtlManga)

    LaunchedEffect(book.id, pageIndex, config.pdfAutoCropMargin, config.pdfNightInvert, config.comicDoublePageSpread) {
        val parser = container.parserRegistry.getParser(book.format)
        val file = File(book.filePath)
        val opts = FixedPageRenderOptions(
            targetWidthPx = renderWidthPx,
            autoCropWhiteMargin = config.pdfAutoCropMargin,
            nightInvert = config.pdfNightInvert,
        )
        suspend fun loadCachedOrRender(idx: Int): Bitmap? {
            if (idx !in 0 until totalPages) return null
            val k = FixedPageBitmapCache.key(book.id, idx, opts.autoCropWhiteMargin, opts.nightInvert, opts.targetWidthPx)
            FixedPageBitmapCache.get(k)?.let { return it }
            return withContext(Dispatchers.IO) {
                parser.renderFixedPage(file, idx, cacheDir, opts)?.also { FixedPageBitmapCache.put(k, it) }
            }
        }

        if (primaryBitmap == null) {
            isLoading = true
            onPageReadyChanged(false)
        }
        val decodedPrimary = loadCachedOrRender(pageIndex)
        val decodedSecondary = if (isComic && config.comicDoublePageSpread && pageIndex + 1 < totalPages) {
            loadCachedOrRender(pageIndex + 1)
        } else null
        primaryBitmap = decodedPrimary
        secondaryBitmap = decodedSecondary
        if (decodedPrimary != null) {
            lastShownPrimary = decodedPrimary
            lastShownSecondary = decodedSecondary
        }
        isLoading = false
        onPageReadyChanged(true)

        // 90ms 防抖预加载：长按连翻时自动取消中间页的无效预加载，让当前可见页独占 I/O 与 CPU 极速出图
        delay(90L)
        val prefetchTargets = buildList {
            if (isComic && config.comicDoublePageSpread) {
                add(pageIndex + 2)
                add(pageIndex + 3)
                add(pageIndex - 1)
            } else {
                add(pageIndex + 1)
                add(pageIndex - 1)
            }
        }
        launch(Dispatchers.IO) {
            for (target in prefetchTargets) {
                loadCachedOrRender(target)
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(if (palette.isDark) Color.Black else palette.background)
            .pointerInput(pageIndex) {
                detectTapGestures(
                    onDoubleTap = { tap ->
                        if (zoomScale > 1.1f) {
                            zoomScale = 1f
                            panOffset = Offset.Zero
                        } else {
                            val target = 2.2f
                            zoomScale = target
                            val maxX = size.width * (target - 1f) * 0.5f
                            val maxY = size.height * (target - 1f) * 0.5f
                            val focusX = ((size.width * 0.5f - tap.x) * (target - 1f)).coerceIn(-maxX, maxX)
                            val focusY = ((size.height * 0.5f - tap.y) * (target - 1f)).coerceIn(-maxY, maxY)
                            panOffset = Offset(focusX, focusY)
                        }
                    },
                    onTap = { tap ->
                        if (zoomScale > 1.05f) {
                            latestOnToggleControls()
                            return@detectTapGestures
                        }
                        val third = size.width / 3f
                        when {
                            tap.x < third -> if (latestIsRtl) latestOnNextPage() else latestOnPrevPage()
                            tap.x > third * 2f -> if (latestIsRtl) latestOnPrevPage() else latestOnNextPage()
                            else -> latestOnToggleControls()
                        }
                    },
                )
            }
            .pointerInput(pageIndex) {
                // 统一单/双指状态机：杜绝 detectHorizontalDragGestures 与 detectTransformGestures 互抢冲突
                awaitEachGesture {
                    val firstDown = awaitFirstDown(requireUnconsumed = false)
                    if (firstDown.isConsumed) return@awaitEachGesture
                    var usedMultiTouch = false
                    var totalDx = 0f
                    var totalDy = 0f

                    while (true) {
                        val event = awaitPointerEvent()
                        val pressedCount = event.changes.count { it.pressed }
                        if (pressedCount == 0) break

                        if (pressedCount >= 2) {
                            usedMultiTouch = true
                            val zoomChange = event.calculateZoom()
                            val panChange = event.calculatePan()
                            val nextScale = (zoomScale * zoomChange).coerceIn(1f, 4f)
                            zoomScale = nextScale
                            if (nextScale > 1.02f) {
                                val maxX = size.width * (nextScale - 1f) * 0.5f
                                val maxY = size.height * (nextScale - 1f) * 0.5f
                                panOffset = Offset(
                                    x = (panOffset.x + panChange.x).coerceIn(-maxX, maxX),
                                    y = (panOffset.y + panChange.y).coerceIn(-maxY, maxY),
                                )
                            } else {
                                panOffset = Offset.Zero
                            }
                            event.changes.forEach { it.consume() }
                        } else if (!usedMultiTouch) {
                            val change = event.changes.firstOrNull { it.pressed } ?: continue
                            val delta = change.positionChange()
                            if (delta != Offset.Zero) {
                                if (zoomScale > 1.02f) {
                                    // 放大态单指平滑拖图（严格限幅在内容边界内，绝不拖出大块黑屏）
                                    val maxX = size.width * (zoomScale - 1f) * 0.5f
                                    val maxY = size.height * (zoomScale - 1f) * 0.5f
                                    panOffset = Offset(
                                        x = (panOffset.x + delta.x).coerceIn(-maxX, maxX),
                                        y = (panOffset.y + delta.y).coerceIn(-maxY, maxY),
                                    )
                                    change.consume()
                                } else {
                                    totalDx += delta.x
                                    totalDy += delta.y
                                    if (abs(totalDx) > 18f && abs(totalDx) > abs(totalDy) * 1.15f) {
                                        change.consume()
                                    }
                                }
                            }
                        }
                    }

                    if (!usedMultiTouch && zoomScale <= 1.02f && abs(totalDx) > 72f && abs(totalDx) > abs(totalDy) * 1.15f) {
                        if (totalDx < 0f) {
                            if (latestIsRtl) latestOnPrevPage() else latestOnNextPage()
                        } else {
                            if (latestIsRtl) latestOnNextPage() else latestOnPrevPage()
                        }
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        val bmp1 = primaryBitmap ?: lastShownPrimary?.takeIf { !it.isRecycled }
        val bmp2 = if (primaryBitmap != null) secondaryBitmap else lastShownSecondary?.takeIf { !it.isRecycled }

        if (isLoading && bmp1 == null) {
            CircularProgressIndicator(color = palette.accent)
        } else if (bmp1 != null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = animatedScale
                        scaleY = animatedScale
                        translationX = panOffset.x
                        translationY = panOffset.y
                    },
                contentAlignment = Alignment.Center,
            ) {
                if (bmp2 != null) {
                    // 双页拼图：日漫右→左时把下一页放在左侧，当前页放在右侧
                    val leftBmp = if (isRtlManga) bmp2 else bmp1
                    val rightBmp = if (isRtlManga) bmp1 else bmp2
                    Row(
                        modifier = Modifier.fillMaxSize(),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Image(
                            bitmap = leftBmp.asImageBitmap(),
                            contentDescription = "左页",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                        )
                        Image(
                            bitmap = rightBmp.asImageBitmap(),
                            contentDescription = "右页",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                        )
                    }
                } else {
                    Image(
                        bitmap = bmp1.asImageBitmap(),
                        contentDescription = "第 ${pageIndex + 1} 页",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        } else {
            Text(
                text = "第 ${pageIndex + 1} 页渲染不可用",
                color = palette.secondaryText,
                fontSize = 14.sp,
            )
        }

        // 放大态顶部轻柔倍率胶囊（轻点即可一键还原 1.0x）
        AnimatedVisibility(
            visible = zoomScale > 1.05f,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = 12.dp),
        ) {
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(Color(0xD91C1C1E))
                    .iosClickable(pressedScale = 0.94f, hapticOnClick = true) {
                        zoomScale = 1f
                        panOffset = Offset.Zero
                    }
                    .padding(horizontal = 14.dp, vertical = 6.dp),
            ) {
                Text(
                    text = String.format(Locale.US, "%.1fx · 点击还原", zoomScale),
                    color = Color.White,
                    fontSize = 12.sp,
                )
            }
        }

        // 底部微弱页码指示
        if (config.showMinimalFooter) {
            val safeTotal = totalPages.coerceAtLeast(1)
            val isSpreadShown = isComic && config.comicDoublePageSpread && pageIndex + 1 < safeTotal
            Text(
                text = buildString {
                    if (isSpreadShown) {
                        append("${pageIndex + 1}-${pageIndex + 2} / $safeTotal")
                    } else {
                        append("${pageIndex + 1} / $safeTotal")
                    }
                    if (isComic) append(" · ${config.comicDirection.label}")
                    if (config.pdfAutoCropMargin) append(" · 已切边")
                    if (config.pdfNightInvert) append(" · 反色")
                },
                fontSize = 11.sp,
                color = palette.secondaryText.copy(alpha = 0.78f),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 12.dp),
            )
        }
    }
}

@Composable
private fun VerticalWebtoonViewer(
    container: LuminaContainer,
    book: BookEntity,
    initialPage: Int,
    totalPages: Int,
    cacheDir: File,
    palette: ReaderThemePalette,
    isPdf: Boolean = false,
    autoCropWhiteMargin: Boolean = false,
    nightInvert: Boolean = false,
    showFooter: Boolean = true,
    onPageReadyChanged: (Boolean) -> Unit = {},
    onPageVisible: (Int) -> Unit,
    onToggleControls: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = initialPage.coerceAtLeast(0))
    val pageIndices = remember(totalPages) { (0 until totalPages).toList() }
    val latestOnPageVisible by rememberUpdatedState(onPageVisible)
    var lastReportedPage by remember(book.id) { mutableStateOf(initialPage.coerceAtLeast(0)) }

    // 外部目录/进度条跳转同步到滚动位置
    LaunchedEffect(initialPage, totalPages) {
        if (totalPages > 0 && initialPage != lastReportedPage) {
            val target = initialPage.coerceIn(0, totalPages - 1)
            lastReportedPage = target
            listState.scrollToItem(target)
        }
    }

    LaunchedEffect(Unit) {
        onPageReadyChanged(true)
    }

    // 实时同步条漫 / PDF 连续滚动页码到数据库进度
    LaunchedEffect(listState, totalPages) {
        if (totalPages <= 0) return@LaunchedEffect
        snapshotFlow { listState.firstVisibleItemIndex }
            .distinctUntilChanged()
            .collect { idx ->
                val clamped = idx.coerceIn(0, totalPages - 1)
                if (clamped != lastReportedPage) {
                    lastReportedPage = clamped
                    latestOnPageVisible(clamped)
                }
            }
    }

    val bgColor = when {
        !isPdf -> Color.Black
        nightInvert || palette.isDark -> Color(0xFF121214)
        else -> Color(0xFFE5E5EA)
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(bgColor),
    ) {
        LazyColumn(
            state = listState,
            verticalArrangement = Arrangement.spacedBy(if (isPdf) 8.dp else 0.dp),
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    detectTapGestures(onTap = { onToggleControls() })
                },
        ) {
            items(pageIndices, key = { it }) { idx ->
                val renderWidth = if (isPdf) 1440 else 1200
                val key = FixedPageBitmapCache.key(
                    bookId = book.id,
                    pageIndex = idx,
                    crop = autoCropWhiteMargin,
                    invert = nightInvert,
                    widthPx = renderWidth,
                )
                var bmp by remember(key) { mutableStateOf<Bitmap?>(FixedPageBitmapCache.get(key)) }
                LaunchedEffect(key) {
                    if (bmp == null) {
                        val parser = container.parserRegistry.getParser(book.format)
                        bmp = withContext(Dispatchers.IO) {
                            parser.renderFixedPage(
                                File(book.filePath),
                                idx,
                                cacheDir,
                                FixedPageRenderOptions(
                                    targetWidthPx = renderWidth,
                                    autoCropWhiteMargin = autoCropWhiteMargin,
                                    nightInvert = nightInvert,
                                ),
                            )?.also { FixedPageBitmapCache.put(key, it) }
                        }
                    }
                }
                val current = bmp
                if (current != null) {
                    Image(
                        bitmap = current.asImageBitmap(),
                        contentDescription = if (isPdf) "第 ${idx + 1} 页" else "条漫第 ${idx + 1} 页",
                        contentScale = ContentScale.FillWidth,
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 80.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator(color = palette.accent)
                    }
                }
            }
        }

        if (showFooter && totalPages > 0) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 12.dp)
                    .clip(CircleShape)
                    .background(Color(0x991C1C1E))
                    .padding(horizontal = 10.dp, vertical = 3.dp),
            ) {
                Text(
                    text = buildString {
                        append("${(lastReportedPage + 1).coerceIn(1, totalPages)} / $totalPages")
                        if (isPdf) append(" · 连续滚动")
                    },
                    fontSize = 11.sp,
                    color = Color.White.copy(alpha = 0.88f),
                )
            }
        }
    }
}

/**
 * 缩略图独立轻量 LRU 缓存（宽 280px），与全高清 1440px 阅读位图隔离，避免翻阅缩略图时冲刷阅读主缓存。
 */
private object FixedThumbnailBitmapCache {
    private val cache = object : LruCache<String, Bitmap>(16 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = (value.allocationByteCount / 1024).coerceAtLeast(1)
    }

    fun get(key: String): Bitmap? = cache.get(key)?.takeIf { !it.isRecycled }

    fun put(key: String, bmp: Bitmap) {
        if (!bmp.isRecycled) cache.put(key, bmp)
    }

    fun evictBook(bookId: Long) {
        val prefix = "${bookId}_thumb_"
        cache.snapshot().keys.forEach { k ->
            if (k.startsWith(prefix)) cache.remove(k)
        }
    }
}

/**
 * PDF / 漫画 3 列高清页面缩略图页览网格抽屉（自动定位到当前页，一键直达目标页）。
 */
@Composable
fun FixedLayoutThumbnailGridSheet(
    container: LuminaContainer,
    book: BookEntity,
    currentPageIndex: Int,
    totalPages: Int,
    config: ReadingConfig,
    onSelectPage: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val colors = LuminaThemeAccess.colors
    val cacheDir = remember { File(context.filesDir, "parser_cache").apply { mkdirs() } }
    val pageIndices = remember(totalPages) { (0 until totalPages).toList() }
    val gridState = rememberLazyGridState(
        initialFirstVisibleItemIndex = (currentPageIndex - 3).coerceAtLeast(0),
    )

    IosBottomSheetContainer(
        title = "页览 (${currentPageIndex + 1} / ${totalPages.coerceAtLeast(1)})",
        trailingAction = {
            Text(
                text = "关闭",
                fontSize = 14.sp,
                color = colors.accent,
                modifier = Modifier.iosClickable(onClick = onDismiss),
            )
        },
    ) {
        LazyVerticalGrid(
            state = gridState,
            columns = GridCells.Fixed(3),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 240.dp, max = 460.dp),
            contentPadding = PaddingValues(vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(pageIndices, key = { it }) { idx ->
                val active = idx == currentPageIndex
                val thumbKey = "${book.id}_thumb_${idx}_${config.pdfAutoCropMargin}_${config.pdfNightInvert}"
                var bmp by remember(thumbKey) { mutableStateOf<Bitmap?>(FixedThumbnailBitmapCache.get(thumbKey)) }
                LaunchedEffect(thumbKey) {
                    if (bmp == null) {
                        val parser = container.parserRegistry.getParser(book.format)
                        bmp = withContext(Dispatchers.IO) {
                            parser.renderFixedPage(
                                File(book.filePath),
                                idx,
                                cacheDir,
                                FixedPageRenderOptions(
                                    targetWidthPx = 280,
                                    autoCropWhiteMargin = config.pdfAutoCropMargin,
                                    nightInvert = config.pdfNightInvert,
                                ),
                            )?.also { FixedThumbnailBitmapCache.put(thumbKey, it) }
                        }
                    }
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .iosClickable(pressedScale = 0.95f, hapticOnClick = true) {
                            onSelectPage(idx)
                            onDismiss()
                        },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(0.72f)
                            .clip(RoundedCornerShape(10.dp))
                            .background(colors.groupedBackground)
                            .border(
                                width = if (active) 2.dp else 0.5.dp,
                                color = if (active) colors.accent else colors.separator,
                                shape = RoundedCornerShape(10.dp),
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        val current = bmp
                        if (current != null) {
                            Image(
                                bitmap = current.asImageBitmap(),
                                contentDescription = "第 ${idx + 1} 页",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                        } else {
                            Text(
                                text = "${idx + 1}",
                                fontSize = 13.sp,
                                color = colors.labelTertiary,
                            )
                        }
                    }
                    Text(
                        text = "${idx + 1}",
                        fontSize = 11.sp,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                        color = if (active) colors.accent else colors.labelSecondary,
                    )
                }
            }
        }
    }
}
