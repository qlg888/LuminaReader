package com.luminareader.feature.reader.ui

import android.app.Activity
import android.content.Context
import android.content.pm.ActivityInfo
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.luminareader.LuminaContainer
import com.luminareader.core.designsystem.IosTokens
import com.luminareader.core.designsystem.LuminaTheme
import com.luminareader.core.designsystem.LuminaThemeAccess
import com.luminareader.core.designsystem.ReaderThemes
import com.luminareader.core.designsystem.iosClickable
import com.luminareader.core.model.OneHandBookOverride
import com.luminareader.core.model.OneHandControllerSettings
import com.luminareader.core.model.OneHandLayoutStyle
import com.luminareader.core.model.ReaderThemeId
import com.luminareader.core.model.ScreenOrientationMode
import com.luminareader.feature.reader.ReaderViewModel
import com.luminareader.feature.reader.engine.ChapterPaginator
import com.luminareader.feature.reader.engine.PaginatedPage
import com.luminareader.feature.reader.engine.PaginationCacheKey
import com.luminareader.widget.ContinueReadingWidgetProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import kotlin.math.roundToInt

class VolumeKeyDispatcher {
    var handler: ((isVolumeUp: Boolean) -> Boolean)? = null
}

val LocalVolumeKeyDispatcher = staticCompositionLocalOf { VolumeKeyDispatcher() }

/**
 * 参考 Koodo Reader 打造的极简高质感沉浸阅读器：
 * - 全屏无干扰阅读 + 纸书极淡页眉与手绘电池页脚
 * - 呼出控制栏后呈现 Koodo 标志性布局：
 *   · 顶部纯白清爽栏（← 返回 / 选项 / 🔍 书内搜索 / 净化 / ⋮ 更多）
 *   · 右侧三枚莫兰迪悬浮快捷圆球（🎧 听书 / 滚屏 / 🔖 书签）
 *   · 底部纯白圆角一体化控制台（上方无缝展开 目录/笔记/书签/主题亮度/排版设置 面板 + 固定 5 图标栏 + Koodo 空心环进度滑块）
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReaderScreen(
    container: LuminaContainer,
    viewModel: ReaderViewModel,
    onNavigateBack: () -> Unit,
    customAaSheetContent: (@Composable (dismiss: () -> Unit) -> Unit)? = null,
    onLongPressPageAction: ((PaginatedPage) -> Unit)? = null,
) {
    val state by viewModel.uiState.collectAsState()
    val ttsState by container.ttsManager.state.collectAsState()
    val allFonts by container.fontManager.allFonts.collectAsState()
    val context = LocalContext.current
    val view = LocalView.current
    val density = LocalDensity.current
    val layoutDirection = LocalLayoutDirection.current
    val uiScope = rememberCoroutineScope()
    val textMeasurer = rememberTextMeasurer(cacheSize = 0)
    val volumeDispatcher = LocalVolumeKeyDispatcher.current

    val currentBookId = state.book?.id ?: -1L
    val oneHandSettings by remember(currentBookId) {
        if (currentBookId > 0L) {
            container.preferencesRepository.observeEffectiveOneHandSettings(currentBookId)
        } else {
            container.preferencesRepository.globalOneHandSettingsFlow
        }
    }.collectAsState(initial = OneHandControllerSettings())
    val oneHandBookOverride by remember(currentBookId) {
        container.preferencesRepository.observeOneHandBookOverride(currentBookId)
    }.collectAsState(initial = OneHandBookOverride())

    val systemIsDark = isSystemInDarkTheme()
    val palette = remember(state.config, systemIsDark) {
        val resolvedConfig = if (state.config.followSystemDarkMode) {
            val basePalette = ReaderThemes.resolve(state.config)
            when {
                systemIsDark && !basePalette.isDark -> state.config.copy(themeId = ReaderThemeId.SERENE_MIDNIGHT_BLUE)
                !systemIsDark && basePalette.isDark -> state.config.copy(themeId = ReaderThemeId.APPLE_WARM_PAPER)
                else -> state.config
            }
        } else {
            state.config
        }
        ReaderThemes.resolve(resolvedConfig)
    }
    val zhFontFamily = remember(state.config.chineseFontId, state.config.fontWeight, allFonts) {
        container.fontManager.resolveComposeFontFamily(state.config.chineseFontId, state.config.fontWeight)
    }
    val latinFontFamily = remember(state.config.latinFontId, state.config.fontWeight, allFonts) {
        container.fontManager.resolveComposeFontFamily(state.config.latinFontId, state.config.fontWeight)
    }
    // 若本书配置选用了系统字体而尚未扫描，则在后台按需触发一次扫描恢复字体渲染
    LaunchedEffect(state.config.chineseFontId, state.config.latinFontId) {
        val needsSystemFont = state.config.chineseFontId.startsWith("sys_") || state.config.latinFontId.startsWith("sys_")
        if (needsSystemFont && container.fontManager.systemFonts.value.isEmpty()) {
            container.fontManager.scanSystemFonts()
        }
    }
    // 在后台 IO 线程校验自定义背景图存在性，杜绝主线程同步 File.exists() 磁盘调用
    val bgImageFile by produceState<File?>(initialValue = null, key1 = state.config.customBackgroundImagePath) {
        val rawPath = state.config.customBackgroundImagePath
        value = if (rawPath.isNullOrBlank()) null else withContext(Dispatchers.IO) {
            File(rawPath).takeIf { it.exists() }
        }
    }

    var controlsVisible by remember { mutableStateOf(false) }
    var activePanel by remember { mutableStateOf<DockedReaderPanel?>(null) }

    var showSuperTypographySheet by remember { mutableStateOf(false) }
    var showInBookSearchSheet by remember { mutableStateOf(false) }
    var showOptionsSheet by remember { mutableStateOf(false) }
    var showTapZoneEditorSheet by remember { mutableStateOf(false) }
    var showTxtRuleSheet by remember { mutableStateOf(false) }
    var showPurificationSheet by remember { mutableStateOf(false) }
    var showTtsSheet by remember { mutableStateOf(false) }
    var showThumbnailGridSheet by remember { mutableStateOf(false) }
    var latestPaginatedPages by remember { mutableStateOf<List<PaginatedPage>>(emptyList()) }
    var selectionOverlayPage by remember { mutableStateOf<PaginatedPage?>(null) }
    var lightboxImage by remember { mutableStateOf<Pair<String, String?>?>(null) }
    var edgeBrightnessHudValue by remember { mutableStateOf<Float?>(null) }
    var pinchFontHudValue by remember { mutableStateOf<Float?>(null) }
    var isTempHiddenOneHand by remember { mutableStateOf(false) }
    var isEditingOneHandPosition by remember { mutableStateOf(false) }
    var showOneHandQuickPanel by remember { mutableStateOf(false) }
    var isLeavingReader by remember { mutableStateOf(false) }
    var isFixedPageReady by remember { mutableStateOf(true) }
    var restTimerConfiguredMin by remember { mutableIntStateOf(0) }
    var restTimerRemainingSec by remember { mutableIntStateOf(0) }
    var showRestReminderDialog by remember { mutableStateOf(false) }

    // 护眼专注定时提醒倒计时（开启后在阅读时静默计时，到点温和提醒休息眼睛）
    LaunchedEffect(restTimerConfiguredMin, showRestReminderDialog) {
        if (restTimerConfiguredMin <= 0 || showRestReminderDialog) return@LaunchedEffect
        while (restTimerRemainingSec > 0) {
            delay(1_000L)
            restTimerRemainingSec -= 1
        }
        if (restTimerConfiguredMin > 0 && restTimerRemainingSec <= 0) {
            showRestReminderDialog = true
        }
    }

    fun exitReaderSafely() {
        isLeavingReader = true
        onNavigateBack()
    }

    // 拦截系统返回手势：优先逐级关闭大图灯箱 / 定位模式 / 单手面板 / 划词浮层 / 底部子面板 / 控制栏，最后才退出阅读页
    BackHandler(
        enabled = lightboxImage != null || isEditingOneHandPosition || showOneHandQuickPanel || selectionOverlayPage != null || activePanel != null || controlsVisible
    ) {
        when {
            lightboxImage != null -> lightboxImage = null
            isEditingOneHandPosition -> isEditingOneHandPosition = false
            showOneHandQuickPanel -> showOneHandQuickPanel = false
            selectionOverlayPage != null -> selectionOverlayPage = null
            activePanel != null -> activePanel = null
            controlsVisible -> controlsVisible = false
        }
    }

    // 生命周期精准感知（参考 Anx-Reader / Legado）：切去回微信或息屏时立即落盘阅读时长并暂停自动滚屏，杜绝后台虚增挂机分钟数
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> viewModel.onLifecyclePause()
                Lifecycle.Event.ON_RESUME -> viewModel.onLifecycleResume()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(pinchFontHudValue) {
        if (pinchFontHudValue != null) {
            delay(900L)
            pinchFontHudValue = null
        }
    }

    // 跳转历史浮标 8 秒后自动隐藏
    LaunchedEffect(state.previousJumpAnchor) {
        if (state.previousJumpAnchor != null) {
            delay(8_000L)
            viewModel.dismissJumpAnchor()
        }
    }

    // 屏幕方向锁定（支持 跟随系统 / 锁定竖屏 / 锁定横屏，退出阅读器自动恢复系统默认方向）
    LaunchedEffect(state.config.screenOrientation) {
        val activity = context as? Activity ?: return@LaunchedEffect
        activity.requestedOrientation = when (state.config.screenOrientation) {
            ScreenOrientationMode.SYSTEM -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            ScreenOrientationMode.PORTRAIT -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            ScreenOrientationMode.LANDSCAPE -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            (context as? Activity)?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            container.webDavSyncManager.triggerAutoUploadOnReaderExit()
            ContinueReadingWidgetProvider.requestUpdate(context)
        }
    }

    var clockText by remember { mutableStateOf(currentTimeString()) }
    var batteryPercent by remember { mutableIntStateOf(readBatteryPercent(context)) }
    LaunchedEffect(Unit) {
        while (true) {
            clockText = currentTimeString()
            batteryPercent = readBatteryPercent(context)
            delay(30_000L)
        }
    }

    // 锁定进场时的安全区高度（含横屏左右挖孔对称补齐），避免隐藏/显示状态栏时正文跳动或左右不对称
    val cutoutPadding = WindowInsets.displayCutout.asPaddingValues()
    val rawTopInset = WindowInsets.statusBars.union(WindowInsets.displayCutout).asPaddingValues().calculateTopPadding()
    val rawBottomInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val symmetricHorizCutoutDp = maxOf(
        cutoutPadding.calculateStartPadding(layoutDirection),
        cutoutPadding.calculateEndPadding(layoutDirection),
    )
    var stableTopSafeDp by remember { mutableStateOf(if (rawTopInset > 0.dp) rawTopInset else 32.dp) }
    var stableBottomSafeDp by remember { mutableStateOf(if (rawBottomInset > 0.dp) rawBottomInset else 18.dp) }
    LaunchedEffect(rawTopInset, rawBottomInset) {
        if (rawTopInset > stableTopSafeDp) stableTopSafeDp = rawTopInset
        if (rawBottomInset > stableBottomSafeDp) stableBottomSafeDp = rawBottomInset
    }

    // 沉浸式状态栏延迟隐藏 + 夜间阅读自动切暗色 HUD（杜绝夜间黑底阅读呼出刺眼纯白菜单！）
    val isAppDark = LuminaThemeAccess.colors.isDark
    val effectiveHudDark = palette.isDark || isAppDark
    var hasCompletedInitialEnter by remember { mutableStateOf(false) }
    LaunchedEffect(controlsVisible, effectiveHudDark) {
        val window = (context as? Activity)?.window ?: return@LaunchedEffect
        val controller = WindowCompat.getInsetsController(window, view)
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        val useDarkIcons = !effectiveHudDark
        controller.isAppearanceLightStatusBars = useDarkIcons
        controller.isAppearanceLightNavigationBars = useDarkIcons
        if (controlsVisible) {
            controller.show(WindowInsetsCompat.Type.systemBars())
        } else {
            if (!hasCompletedInitialEnter) {
                delay(280L)
                hasCompletedInitialEnter = true
            }
            controller.hide(WindowInsetsCompat.Type.systemBars())
        }
    }

    // 屏幕常亮与 Koodo 同款真实屏幕亮度调节
    DisposableEffect(
        state.config.keepScreenOn,
        state.config.autoBrightness,
        state.config.manualBrightness,
    ) {
        val window = (context as? Activity)?.window
        if (window != null) {
            if (state.config.keepScreenOn) {
                window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            } else {
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
            val lp = window.attributes
            lp.screenBrightness = if (state.config.autoBrightness) {
                WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
            } else {
                state.config.manualBrightness.coerceIn(0.05f, 1.0f)
            }
            window.attributes = lp
        }
        onDispose { }
    }

    // 退出阅读器时平滑恢复系统栏与屏幕方向（主线程 post 避免打断退出动画帧）
    DisposableEffect(Unit) {
        onDispose {
            val activity = context as? Activity
            val window = activity?.window
            if (window != null) {
                view.post {
                    WindowCompat.getInsetsController(window, view)
                        .show(WindowInsetsCompat.Type.systemBars())
                    window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    val lp = window.attributes
                    lp.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                    window.attributes = lp
                    activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                }
            }
        }
    }

    LuminaTheme(darkTheme = effectiveHudDark) {
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background),
    ) {
        val isLandscape = maxWidth > maxHeight
        val isDualColumn = state.config.twoColumnMode && !state.isFixedLayoutActive
        val oneHandAvoidActive = oneHandSettings.enabled &&
            !isTempHiddenOneHand &&
            oneHandSettings.avoidTextOverlap &&
            oneHandSettings.matchesOrientation(isLandscape) &&
            !state.isFixedLayoutActive
        val oneHandBottomReserveDp = 0.dp
        val oneHandSymmetricSideReserveDp = if (oneHandAvoidActive && oneHandSettings.layoutStyle == OneHandLayoutStyle.SLIM_EDGE_RAIL) {
            10.dp
        } else {
            0.dp
        }

        val symmetricSideMarginDp = ((state.config.marginStartDp + state.config.marginEndDp) / 2f).dp
        val singleColumnWidthDp = if (isDualColumn) {
            ((maxWidth - (symmetricHorizCutoutDp + oneHandSymmetricSideReserveDp) * 2f - 12.dp) / 2f) - symmetricSideMarginDp * 2f
        } else {
            val cappedContainerWidth = minOf(maxWidth, 680.dp)
            cappedContainerWidth - (symmetricSideMarginDp + symmetricHorizCutoutDp + oneHandSymmetricSideReserveDp) * 2f
        }
        val viewportWidthPx = with(density) { singleColumnWidthDp.roundToPx() }.coerceAtLeast(100)
        val balancedTopSafeDp = maxOf(stableTopSafeDp, 24.dp)
        val balancedBottomSafeDp = maxOf(stableBottomSafeDp, 18.dp)
        val effectiveTopPadDp = balancedTopSafeDp + if (state.config.showMinimalFooter) 30.dp else 14.dp
        val effectiveBottomPadDp = balancedBottomSafeDp + (if (state.config.showMinimalFooter) 32.dp else 14.dp) + oneHandBottomReserveDp
        val totalVerticalPadDp = effectiveTopPadDp +
            (state.config.marginTopDp - 36f).coerceAtLeast(0f).dp +
            effectiveBottomPadDp +
            (state.config.marginBottomDp - 32f).coerceAtLeast(0f).dp
        val viewportHeightPx = with(density) { (maxHeight - totalVerticalPadDp).roundToPx() }
            .coerceAtLeast(120)

        // 异步后台线程分页测量（Dispatchers.Default）+ 10 章 LRU 缓存 + 下一章静默预分页！
        val bookIdForCache = state.book?.id ?: -1L
        val typographySig = remember(state.config) { ChapterPaginator.buildTypographySignature(state.config) }
        val rulesSig = remember(state.activeRules) {
            state.activeRules.fold(1) { acc, r ->
                31 * acc + (r.pattern.hashCode() * 31 + r.replacement.hashCode() + if (r.isEnabled) 1 else 0)
            }
        }
        val currentCacheKey = remember(
            bookIdForCache,
            state.currentChapterIndex,
            typographySig,
            rulesSig,
            viewportWidthPx,
            viewportHeightPx,
        ) {
            PaginationCacheKey(
                bookId = bookIdForCache,
                chapterOrder = state.currentChapterIndex,
                typographySignature = typographySig,
                rulesSignature = rulesSig,
                viewportWidthPx = viewportWidthPx,
                viewportHeightPx = viewportHeightPx,
            )
        }

        var pages by remember(bookIdForCache, state.currentChapterIndex) {
            mutableStateOf(
                if (bookIdForCache > 0L && !state.isFixedLayoutActive) {
                    ChapterPaginator.getCached(currentCacheKey).orEmpty()
                } else {
                    emptyList()
                }
            )
        }
        // 跨章真页缓存：卷开章末最后一页时底层直接呈现下一章第 1 页真实排版（告别“即将进入下一章”白屏扉页）
        var nextChapterCachedPages by remember(currentCacheKey) {
            mutableStateOf(
                if (bookIdForCache > 0L && !state.isFixedLayoutActive && state.currentChapterIndex + 1 < state.chapters.size) {
                    ChapterPaginator.getCached(currentCacheKey.copy(chapterOrder = state.currentChapterIndex + 1)).orEmpty()
                } else {
                    emptyList()
                }
            )
        }
        var prevChapterCachedPages by remember(currentCacheKey) {
            mutableStateOf(
                if (bookIdForCache > 0L && !state.isFixedLayoutActive && state.currentChapterIndex > 0) {
                    ChapterPaginator.getCached(currentCacheKey.copy(chapterOrder = state.currentChapterIndex - 1)).orEmpty()
                } else {
                    emptyList()
                }
            )
        }

        LaunchedEffect(
            currentCacheKey,
            state.currentBlocks,
            state.isFixedLayoutActive,
            state.isLoadingChapter,
            zhFontFamily,
            latinFontFamily,
        ) {
            if (state.isFixedLayoutActive || state.isLoadingChapter) return@LaunchedEffect
            val isSameChapterRepaginate = pages.isNotEmpty() &&
                pages.firstOrNull()?.chapterOrder == state.currentChapterIndex
            // 记录调参前的精准字符锚点，重排后自动回到同一行，绝不跳页丢行！
            val anchorCharOffset = if (isSameChapterRepaginate) {
                pages.getOrNull(state.currentPageIndex.coerceIn(0, pages.lastIndex))?.startCharOffset
            } else {
                null
            }
            val cachedPages = if (bookIdForCache > 0L) ChapterPaginator.getCached(currentCacheKey) else null
            // 仅在同章调参（滑块连续拖动字号/行距/边距）且未命中缓存时做 65ms 防抖，既保留旧页零闪烁又杜绝高频重排掉帧
            if (cachedPages == null && isSameChapterRepaginate) {
                delay(65L)
            }
            val computed = cachedPages ?: try {
                withContext(Dispatchers.Default) {
                    ChapterPaginator.paginate(
                        chapterOrder = state.currentChapterIndex,
                        chapterTitle = state.currentChapterTitle,
                        blocks = state.currentBlocks,
                        config = state.config,
                        chineseFontFamily = zhFontFamily,
                        latinFontFamily = latinFontFamily,
                        textMeasurer = textMeasurer,
                        density = density,
                        viewportWidthPx = viewportWidthPx,
                        viewportHeightPx = viewportHeightPx,
                        replacePipeline = { raw -> viewModel.applyReplaceRules(raw, state.activeRules) },
                    )
                }
            } catch (_: Throwable) {
                ChapterPaginator.paginate(
                    chapterOrder = state.currentChapterIndex,
                    chapterTitle = state.currentChapterTitle,
                    blocks = state.currentBlocks,
                    config = state.config,
                    chineseFontFamily = zhFontFamily,
                    latinFontFamily = latinFontFamily,
                    textMeasurer = textMeasurer,
                    density = density,
                    viewportWidthPx = viewportWidthPx,
                    viewportHeightPx = viewportHeightPx,
                    replacePipeline = { raw -> viewModel.applyReplaceRules(raw, state.activeRules) },
                )
            }
            if (bookIdForCache > 0L && cachedPages == null) {
                ChapterPaginator.putCached(currentCacheKey, computed)
            }
            pages = computed
            latestPaginatedPages = computed
            if (computed.isNotEmpty()) {
                val initialSavedChar = state.pendingInitialCharOffset
                if (initialSavedChar != null && initialSavedChar > 0L && !state.pendingJumpToLastPage && state.pendingLocateText == null) {
                    val matchedIdx = computed.indexOfLast { it.startCharOffset.toLong() <= initialSavedChar }
                        .coerceIn(0, computed.lastIndex)
                    viewModel.consumePendingInitialCharOffset(matchedIdx, computed.size)
                } else if (anchorCharOffset != null && anchorCharOffset > 0 && !state.pendingJumpToLastPage && state.pendingLocateText == null) {
                    val matchedIdx = computed.indexOfLast { it.startCharOffset <= anchorCharOffset }
                        .coerceIn(0, computed.lastIndex)
                    viewModel.onPageSettled(matchedIdx, computed.size)
                } else {
                    viewModel.onChapterPaginated(computed.size)
                }
            }

            // 空闲静默预分页相邻上下章：等 320ms 确保当前章首帧完全稳定后，在后台排好写入 LRU 缓存并刷新跨章预览页
            if (bookIdForCache > 0L) {
                delay(320L)
                val adjacentTargets = listOf(state.currentChapterIndex + 1, state.currentChapterIndex - 1)
                    .filter { it in state.chapters.indices }
                for (adjIdx in adjacentTargets) {
                    val adjKey = currentCacheKey.copy(chapterOrder = adjIdx)
                    val existing = ChapterPaginator.getCached(adjKey)
                    val adjPages = existing ?: run {
                        val prefetched = viewModel.getPrefetchedChapter(adjIdx)
                        if (prefetched != null && prefetched.blocks.isNotEmpty()) {
                            runCatching {
                                withContext(Dispatchers.Default) {
                                    ChapterPaginator.paginate(
                                        chapterOrder = adjIdx,
                                        chapterTitle = prefetched.title,
                                        blocks = prefetched.blocks,
                                        config = state.config,
                                        chineseFontFamily = zhFontFamily,
                                        latinFontFamily = latinFontFamily,
                                        textMeasurer = textMeasurer,
                                        density = density,
                                        viewportWidthPx = viewportWidthPx,
                                        viewportHeightPx = viewportHeightPx,
                                        replacePipeline = { raw -> viewModel.applyReplaceRules(raw, state.activeRules) },
                                    )
                                }
                            }.getOrNull()?.also { ChapterPaginator.putCached(adjKey, it) }
                        } else null
                    }
                    if (!adjPages.isNullOrEmpty()) {
                        if (adjIdx == state.currentChapterIndex + 1) {
                            nextChapterCachedPages = adjPages
                        } else if (adjIdx == state.currentChapterIndex - 1) {
                            prevChapterCachedPages = adjPages
                        }
                    }
                }
            }
        }

        LaunchedEffect(pages.size, state.pendingJumpToLastPage) {
            if (state.pendingJumpToLastPage && pages.isNotEmpty()) {
                viewModel.consumePendingJumpToLastPage(pages.size)
            }
        }

        // 将当前稳定页的字符锚点同步持久化到 Room，跨字号/横竖屏/设备重开精准回到同一行
        LaunchedEffect(pages, state.currentPageIndex, state.currentChapterIndex, state.isFixedLayoutActive) {
            if (!state.isFixedLayoutActive && pages.isNotEmpty() && !state.pendingJumpToLastPage && state.pendingInitialCharOffset == null) {
                val safeIdx = state.currentPageIndex.coerceIn(0, pages.lastIndex)
                val pageOffset = pages.getOrNull(safeIdx)?.startCharOffset?.toLong() ?: 0L
                viewModel.syncCurrentPageCharOffset(pageOffset)
            }
        }

        // 书内搜索/划线笔记跳转后，在分页完成瞬间结合字符偏移 + 关键词精准定位至目标页（支持同章多处命中直达各自页），并保留 6 秒琥珀高亮
        var activeSearchHighlightText by remember { mutableStateOf<String?>(null) }
        LaunchedEffect(pages, state.pendingLocateText, state.pendingInitialCharOffset) {
            val needle = state.pendingLocateText
            if (!needle.isNullOrBlank() && pages.isNotEmpty()) {
                val targetPage = ReaderViewModel.resolveTargetPageForLocate(
                    pagePlainTexts = pages.map { it.plainText },
                    pageCharRanges = pages.map { it.startCharOffset..it.endCharOffset },
                    needle = needle,
                    preferredCharOffset = state.pendingInitialCharOffset,
                )
                if (targetPage != null && targetPage >= 0) {
                    activeSearchHighlightText = needle
                }
                viewModel.consumePendingLocateText(
                    matchedPageIndex = targetPage,
                    totalPagesInChapter = pages.size,
                )
            }
        }
        LaunchedEffect(activeSearchHighlightText) {
            if (activeSearchHighlightText != null) {
                delay(6_000L)
                activeSearchHighlightText = null
            }
        }
        LaunchedEffect(state.currentChapterIndex) {
            if (state.pendingLocateText == null) {
                activeSearchHighlightText = null
            }
        }

        val safePageIndex = state.currentPageIndex.coerceIn(0, (pages.size - 1).coerceAtLeast(0))
        val currentPageObj = pages.getOrNull(safePageIndex)
        val chapterHighlights = remember(state.highlights, state.currentChapterIndex) {
            state.highlights.filter { it.chapterIndex == state.currentChapterIndex }
        }

        // 章节切换完毕后，若正在连续听书则自动续播新章
        var lastAutoSpokenChapter by remember { mutableIntStateOf(-1) }
        LaunchedEffect(state.currentChapterIndex, state.isLoadingChapter, state.currentPlainText) {
            if (!state.isLoadingChapter && ttsState.isSpeaking &&
                lastAutoSpokenChapter != -1 && lastAutoSpokenChapter != state.currentChapterIndex &&
                state.currentPlainText.isNotBlank()
            ) {
                val cleaned = viewModel.applyReplaceRules(state.currentPlainText, state.activeRules)
                container.ttsManager.startReadingText(
                    chapterText = cleaned,
                    bookTitle = state.book?.title.orEmpty(),
                    speechRate = state.config.ttsSpeechRate,
                    pitch = state.config.ttsPitch,
                    voiceName = state.config.ttsVoiceName,
                    onChapterFinished = {
                        if (!viewModel.goToNextChapterIfPossible()) {
                            container.ttsManager.stop()
                        }
                    },
                )
            }
            lastAutoSpokenChapter = if (ttsState.isSpeaking) state.currentChapterIndex else -1
        }

        // TTS 自动跟随当前朗读句翻页
        LaunchedEffect(ttsState.currentSentenceText, pages) {
            val speaking = ttsState.currentSentenceText?.trim()
            if (ttsState.isSpeaking && !speaking.isNullOrEmpty() && pages.isNotEmpty()) {
                val targetPage = pages.indexOfFirst { it.plainText.contains(speaking) }
                if (targetPage >= 0 && targetPage != safePageIndex) {
                    viewModel.onPageSettled(targetPage, pages.size)
                }
            }
        }

        // 硬件音量键翻页
        DisposableEffect(state.config.volumeKeyTurnPage, pages.size, state.currentChapterIndex, safePageIndex) {
            volumeDispatcher.handler = { isVolumeUp ->
                if (!state.config.volumeKeyTurnPage) false
                else {
                    if (isVolumeUp) viewModel.goToPrevPage(pages.size)
                    else viewModel.goToNextPage(pages.size)
                    true
                }
            }
            onDispose { volumeDispatcher.handler = null }
        }

        val book = state.book
        if (book == null || (pages.isEmpty() && !state.isFixedLayoutActive)) {
            // 极速过渡态仅展示纯净纸张底色（无刺眼转圈闪屏），配合进场动画丝滑无缝
            Box(modifier = Modifier.fillMaxSize().background(palette.background))
        } else if (state.isFixedLayoutActive) {
            FixedLayoutComicViewer(
                container = container,
                book = book,
                pageIndex = state.currentChapterIndex,
                totalPages = state.chapters.size.coerceAtLeast(1),
                config = state.config,
                palette = palette,
                onPrevPage = { viewModel.goToPrevPage(1) },
                onNextPage = { viewModel.goToNextPage(1) },
                onJumpPage = { idx -> viewModel.loadChapter(idx, initialPage = 0) },
                onPageReadyChanged = { ready -> isFixedPageReady = ready },
                onToggleControls = {
                    if (activePanel != null) activePanel = null
                    else controlsVisible = !controlsVisible
                },
            )
        } else {
            val pageStep = if (isDualColumn) 2 else 1
            val hasPrev = safePageIndex > 0 || state.currentChapterIndex > 0
            val hasNext = safePageIndex + pageStep < pages.size || state.currentChapterIndex + 1 < state.chapters.size

            PageFlipContainer(
                flipMode = state.config.pageFlipMode,
                pages = pages,
                currentPageIndex = safePageIndex,
                pageStep = pageStep,
                hasPrevPage = hasPrev,
                hasNextPage = hasNext,
                prevChapterTitle = state.prevChapterTitle,
                nextChapterTitle = state.nextChapterTitle,
                prevChapterLastPage = if (isDualColumn) null else prevChapterCachedPages.lastOrNull(),
                nextChapterFirstPage = if (isDualColumn) null else nextChapterCachedPages.firstOrNull(),
                autoScrollActive = state.autoScrollActive,
                autoScrollSpeedPxPerSec = state.config.autoScrollSpeedPxPerSec,
                config = state.config,
                palette = palette,
                onRequestPrevPage = {
                    if (isDualColumn && safePageIndex >= 2) {
                        viewModel.onPageSettled(safePageIndex - 2, pages.size)
                    } else if (isDualColumn && safePageIndex > 0) {
                        viewModel.onPageSettled(0, pages.size)
                    } else {
                        viewModel.goToPrevPage(pages.size)
                    }
                },
                onRequestNextPage = {
                    if (isDualColumn && safePageIndex + 2 < pages.size) {
                        viewModel.onPageSettled(safePageIndex + 2, pages.size)
                    } else if (isDualColumn) {
                        viewModel.goToNextChapter()
                    } else {
                        viewModel.goToNextPage(pages.size)
                    }
                },
                onRequestPrevChapter = viewModel::goToPrevChapter,
                onRequestNextChapter = viewModel::goToNextChapter,
                onVerticalPageSettled = { settledIdx ->
                    if (settledIdx != safePageIndex) {
                        viewModel.onPageSettled(settledIdx, pages.size)
                    }
                },
                onPinchFontSize = { newSp ->
                    pinchFontHudValue = newSp
                    viewModel.updateConfig { it.copy(fontSizeSp = newSp) }
                },
                onBoundaryReached = { isStart ->
                    viewModel.showToast(if (isStart) "已是全书第一页" else "已读完本书")
                },
                onAutoScrollEnded = {
                    viewModel.setAutoScroll(false)
                },
                onToggleControls = {
                    if (activePanel != null) {
                        activePanel = null
                    } else {
                        controlsVisible = !controlsVisible
                    }
                },
                onLongPressPage = { page ->
                    if (onLongPressPageAction != null) {
                        onLongPressPageAction(page)
                    } else {
                        controlsVisible = false
                        activePanel = null
                        selectionOverlayPage = page
                    }
                },
                pageRenderer = { page ->
                    if (isDualColumn) {
                        val rightIdx = (page?.pageIndex ?: 0) + 1
                        val rightPageObj = pages.getOrNull(rightIdx)
                        val spreadBookmarked = listOfNotNull(page, rightPageObj).any { p ->
                            state.bookmarks.any { bm ->
                                ReaderViewModel.matchesBookmarkOnPage(
                                    bookmark = bm,
                                    chapterIndex = state.currentChapterIndex,
                                    pageIndex = p.pageIndex,
                                    pageStartCharOffset = p.startCharOffset.toLong(),
                                    pageEndCharOffset = p.endCharOffset.toLong(),
                                    isFixedLayout = false,
                                )
                            }
                        }
                        ReaderDualPageSpreadCanvas(
                            leftPage = page,
                            rightPage = rightPageObj,
                            bookTitle = state.book?.title.orEmpty(),
                            totalPagesInChapter = pages.size.coerceAtLeast(1),
                            overallProgressPercent = state.overallProgressPercent,
                            clockText = clockText,
                            batteryPercent = batteryPercent,
                            config = state.config,
                            palette = palette,
                            chineseFontFamily = zhFontFamily,
                            topSafeInsetDp = stableTopSafeDp,
                            bottomSafeInsetDp = stableBottomSafeDp,
                            horizontalCutoutInsetDp = symmetricHorizCutoutDp,
                            extraSymmetricSideClearanceDp = oneHandSymmetricSideReserveDp,
                            extraBottomClearanceDp = oneHandBottomReserveDp,
                            backgroundImageFile = bgImageFile,
                            chapterHighlights = chapterHighlights,
                            ttsHighlightSentence = if (ttsState.isSpeaking || ttsState.isPaused) ttsState.currentSentenceText else null,
                            searchHighlightQuery = activeSearchHighlightText,
                            isBookmarked = spreadBookmarked,
                            onImageClick = { path, caption -> lightboxImage = path to caption },
                        )
                    } else {
                        val pageTotalForFooter = when (page?.chapterOrder) {
                            state.currentChapterIndex + 1 -> nextChapterCachedPages.size.coerceAtLeast(1)
                            state.currentChapterIndex - 1 -> prevChapterCachedPages.size.coerceAtLeast(1)
                            else -> pages.size.coerceAtLeast(1)
                        }
                        val isAdjacentChapterPreview = page != null && page.chapterOrder != state.currentChapterIndex
                        val pageBookmarked = !isAdjacentChapterPreview && page != null && state.bookmarks.any { bm ->
                            ReaderViewModel.matchesBookmarkOnPage(
                                bookmark = bm,
                                chapterIndex = state.currentChapterIndex,
                                pageIndex = page.pageIndex,
                                pageStartCharOffset = page.startCharOffset.toLong(),
                                pageEndCharOffset = page.endCharOffset.toLong(),
                                isFixedLayout = false,
                            )
                        }
                        ReaderSinglePageCanvas(
                            page = page,
                            bookTitle = state.book?.title.orEmpty(),
                            totalPagesInChapter = pageTotalForFooter,
                            overallProgressPercent = state.overallProgressPercent,
                            clockText = clockText,
                            batteryPercent = batteryPercent,
                            config = state.config,
                            palette = palette,
                            chineseFontFamily = zhFontFamily,
                            topSafeInsetDp = stableTopSafeDp,
                            bottomSafeInsetDp = stableBottomSafeDp,
                            horizontalCutoutInsetDp = symmetricHorizCutoutDp,
                            extraSymmetricSideClearanceDp = oneHandSymmetricSideReserveDp,
                            extraBottomClearanceDp = oneHandBottomReserveDp,
                            backgroundImageFile = bgImageFile,
                            chapterHighlights = if (isAdjacentChapterPreview) emptyList() else chapterHighlights,
                            ttsHighlightSentence = if (!isAdjacentChapterPreview && (ttsState.isSpeaking || ttsState.isPaused)) ttsState.currentSentenceText else null,
                            searchHighlightQuery = if (isAdjacentChapterPreview) null else activeSearchHighlightText,
                            isBookmarked = pageBookmarked,
                            onImageClick = { path, caption -> lightboxImage = path to caption },
                        )
                    }
                },
            )
        }

        // 护眼暖光滤镜叠层（柔和琥珀防蓝光，对 TXT/EPUB/PDF/漫画全部生效，不拦截任何手势）
        if (state.config.warmFilterStrength > 0.01f) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xFFFFA838).copy(alpha = state.config.warmFilterStrength.coerceIn(0f, 0.42f))),
            )
        }

        // 专注行聚焦护眼尺（防串行阅读辅助：上下轻柔压暗、中间 3 行高亮聚焦，远离单手键一侧可顺手上下拖动位置）
        if (state.config.focusRulerEnabled && !state.isFixedLayoutActive && !controlsVisible && selectionOverlayPage == null && lightboxImage == null) {
            var rulerRatioY by remember { mutableFloatStateOf(0.46f) }
            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val totalH = constraints.maxHeight.toFloat().coerceAtLeast(1f)
                val bandH = with(density) { (state.config.fontSizeSp * state.config.lineHeightMultiplier * 3.1f).dp.toPx() }
                    .coerceIn(with(density) { 84.dp.toPx() }, totalH * 0.42f)
                val centerY = (rulerRatioY * totalH).coerceIn(bandH * 0.5f, totalH - bandH * 0.5f)
                val topY = (centerY - bandH * 0.5f).coerceAtLeast(0f)
                val bottomY = (centerY + bandH * 0.5f).coerceAtMost(totalH)
                val scrimColor = if (palette.isDark) Color.Black.copy(alpha = 0.36f) else Color.Black.copy(alpha = 0.16f)
                val lineColor = palette.accent.copy(alpha = 0.34f)

                Canvas(modifier = Modifier.fillMaxSize()) {
                    if (topY > 0f) {
                        drawRect(color = scrimColor, topLeft = Offset.Zero, size = Size(size.width, topY))
                    }
                    if (bottomY < size.height) {
                        drawRect(color = scrimColor, topLeft = Offset(0f, bottomY), size = Size(size.width, size.height - bottomY))
                    }
                    drawLine(lineColor, Offset(0f, topY), Offset(size.width, topY), strokeWidth = 1.dp.toPx())
                    drawLine(lineColor, Offset(0f, bottomY), Offset(size.width, bottomY), strokeWidth = 1.dp.toPx())
                }

                // 放置在远离单手握持键的一侧边缘，轻拖即可上下微调聚焦区，绝不干扰翻页与单手按键
                val handleH = 54.dp
                val handleHPx = with(density) { handleH.toPx() }
                Box(
                    modifier = Modifier
                        .align(if (oneHandSettings.rightHand) Alignment.TopStart else Alignment.TopEnd)
                        .offset { IntOffset(0, (centerY - handleHPx * 0.5f).roundToInt()) }
                        .padding(horizontal = 4.dp)
                        .width(18.dp)
                        .height(handleH)
                        .clip(CircleShape)
                        .background(palette.text.copy(alpha = 0.24f))
                        .pointerInput(totalH) {
                            detectVerticalDragGestures { change, dragAmount ->
                                change.consume()
                                rulerRatioY = (rulerRatioY + dragAmount / totalH).coerceIn(0.14f, 0.86f)
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .width(3.dp)
                            .height(22.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.85f)),
                    )
                }
            }
        }

        // KOReader / Legado 风格：远离单手按键一侧的边缘上下滑动实时调节屏幕亮度（免呼出菜单，不干扰单手键与翻页）
        if (!controlsVisible && selectionOverlayPage == null && !isEditingOneHandPosition && !showOneHandQuickPanel && state.config.leftEdgeBrightnessGesture) {
            Box(
                modifier = Modifier
                    .align(if (oneHandSettings.rightHand) Alignment.CenterStart else Alignment.CenterEnd)
                    .width(24.dp)
                    .fillMaxHeight(0.76f)
                    .pointerInput(state.config.manualBrightness, state.config.autoBrightness) {
                        var liveBrightness = if (state.config.autoBrightness) 0.5f else state.config.manualBrightness
                        detectVerticalDragGestures(
                            onDragStart = {
                                val winBright = (context as? Activity)?.window?.attributes?.screenBrightness
                                liveBrightness = if (winBright != null && winBright > 0f) winBright else state.config.manualBrightness
                                edgeBrightnessHudValue = liveBrightness
                            },
                            onVerticalDrag = { change, dragAmount ->
                                change.consume()
                                val h = size.height.coerceAtLeast(300).toFloat()
                                liveBrightness = (liveBrightness - dragAmount / h).coerceIn(0.05f, 1.0f)
                                edgeBrightnessHudValue = liveBrightness
                                val window = (context as? Activity)?.window
                                if (window != null) {
                                    val lp = window.attributes
                                    lp.screenBrightness = liveBrightness
                                    window.attributes = lp
                                }
                            },
                            onDragEnd = {
                                val committed = liveBrightness
                                viewModel.updateConfig {
                                    it.copy(autoBrightness = false, manualBrightness = committed)
                                }
                                edgeBrightnessHudValue = null
                            },
                            onDragCancel = { edgeBrightnessHudValue = null },
                        )
                    },
            )
        }

        // 双指捏合实时调字号悬浮胶囊 HUD（KOReader / 静读天下风格）
        AnimatedVisibility(
            visible = pinchFontHudValue != null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.Center)
                .padding(bottom = 120.dp),
        ) {
            val spVal = pinchFontHudValue ?: state.config.fontSizeSp
            Row(
                modifier = Modifier
                    .shadow(10.dp, CircleShape)
                    .clip(CircleShape)
                    .background(Color(0xE81C1C1E))
                    .padding(horizontal = 18.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(Icons.Rounded.TextFields, null, tint = Color.White, modifier = Modifier.size(18.dp))
                Text(
                    text = String.format(Locale.US, "字号 %.1f", spVal),
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                )
            }
        }

        // 实时亮度滑动磨砂胶囊 HUD
        AnimatedVisibility(
            visible = edgeBrightnessHudValue != null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.Center)
                .padding(bottom = 120.dp),
        ) {
            val pct = ((edgeBrightnessHudValue ?: 0.5f) * 100f).toInt().coerceIn(5, 100)
            Row(
                modifier = Modifier
                    .shadow(10.dp, CircleShape)
                    .clip(CircleShape)
                    .background(Color(0xE81C1C1E))
                    .padding(horizontal = 18.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(Icons.Rounded.LightMode, null, tint = Color(0xFFFFD60A), modifier = Modifier.size(18.dp))
                Text("亮度 $pct%", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            }
        }

        // KOReader / Koodo 风格：跨章跳转后「返回原位置」悬浮胶囊（8 秒自动退隐）
        AnimatedVisibility(
            visible = state.previousJumpAnchor != null && !controlsVisible,
            enter = fadeIn() + slideInVertically { it / 2 },
            exit = fadeOut() + slideOutVertically { it / 2 },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 44.dp),
        ) {
            val anchor = state.previousJumpAnchor
            if (anchor != null) {
                Row(
                    modifier = Modifier
                        .shadow(8.dp, CircleShape)
                        .clip(CircleShape)
                        .background(Color(0xEB222225))
                        .padding(start = 14.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier.iosClickable(pressedScale = 0.95f, hapticOnClick = true) {
                            viewModel.returnToPreviousJumpPosition()
                        },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.Undo, null, tint = Color.White, modifier = Modifier.size(16.dp))
                        Text(
                            text = "返回「${anchor.chapterTitle.take(10)}」",
                            color = Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                    Box(
                        modifier = Modifier
                            .size(22.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.14f))
                            .iosClickable(pressedScale = 0.9f) { viewModel.dismissJumpAnchor() },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Rounded.Close, "关闭", tint = Color.White.copy(alpha = 0.8f), modifier = Modifier.size(13.dp))
                    }
                }
            }
        }

        // 当展开底部子面板（主题/设置/目录等）时，上半区柔暗遮罩，点击空白处平滑收起（对齐 Koodo）
        AnimatedVisibility(
            visible = controlsVisible && activePanel != null,
            enter = fadeIn(),
            exit = fadeOut(),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.34f))
                    .iosClickable(pressedScale = 1f, pressedAlpha = 1f) {
                        activePanel = null
                    },
            )
        }

        // 自动滚屏运行时的极简悬浮实时调速与暂停胶囊（底部居中避让侧边单手条，免进菜单随时变速）
        AnimatedVisibility(
            visible = state.autoScrollActive && !controlsVisible,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 44.dp),
        ) {
            val speedPx = state.config.autoScrollSpeedPxPerSec.toInt()
            Row(
                modifier = Modifier
                    .shadow(6.dp, CircleShape)
                    .clip(CircleShape)
                    .background(LuminaThemeAccess.colors.cardSurface)
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(LuminaThemeAccess.colors.heroCardSurface)
                        .iosClickable(pressedScale = 0.9f, hapticOnClick = true) {
                            viewModel.updateConfig {
                                it.copy(autoScrollSpeedPxPerSec = (it.autoScrollSpeedPxPerSec - 15f).coerceIn(20f, 220f))
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.Remove, "减速", tint = LuminaThemeAccess.colors.labelPrimary, modifier = Modifier.size(16.dp))
                }
                Row(
                    modifier = Modifier
                        .clip(CircleShape)
                        .iosClickable(pressedScale = 0.94f, hapticOnClick = true) { viewModel.toggleAutoScroll() }
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Icon(Icons.Rounded.Pause, null, tint = LuminaThemeAccess.colors.accent, modifier = Modifier.size(16.dp))
                    Text("滚屏 $speedPx · 暂停", fontSize = 12.sp, fontWeight = FontWeight.Medium, color = LuminaThemeAccess.colors.labelPrimary)
                }
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(LuminaThemeAccess.colors.heroCardSurface)
                        .iosClickable(pressedScale = 0.9f, hapticOnClick = true) {
                            viewModel.updateConfig {
                                it.copy(autoScrollSpeedPxPerSec = (it.autoScrollSpeedPxPerSec + 15f).coerceIn(20f, 220f))
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.Add, "加速", tint = LuminaThemeAccess.colors.labelPrimary, modifier = Modifier.size(16.dp))
                }
            }
        }

        // TTS 朗读运行中的悬浮迷你播放条（免开抽屉一键暂停/续播/跳下句，点中间进入调速面板）
        AnimatedVisibility(
            visible = (ttsState.isSpeaking || ttsState.isPaused) && !controlsVisible,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomStart)
                .navigationBarsPadding()
                .padding(start = 18.dp, bottom = 98.dp),
        ) {
            ReaderTtsMiniCapsule(
                isSpeaking = ttsState.isSpeaking,
                onTogglePlayPause = {
                    if (ttsState.isSpeaking) container.ttsManager.pause() else container.ttsManager.resume()
                },
                onOpenTtsSheet = { showTtsSheet = true },
                onSkipNext = { container.ttsManager.skipSentence(1) },
            )
        }

        // 1. Koodo 风格极简纯白顶栏（展开子面板时自动退隐，让出更多预览正文空间）
        AnimatedVisibility(
            visible = controlsVisible && activePanel == null,
            enter = fadeIn() + slideInVertically { -it / 2 },
            exit = fadeOut() + slideOutVertically { -it / 2 },
            modifier = Modifier.align(Alignment.TopCenter),
        ) {
            ReaderTopBar(
                isOneHandActive = oneHandSettings.enabled && !isTempHiddenOneHand,
                isTempHiddenOneHand = isTempHiddenOneHand,
                isDarkPalette = palette.isDark,
                isFixedLayout = state.isFixedLayoutActive,
                onExit = { exitReaderSafely() },
                onClickOneHand = {
                    if (isTempHiddenOneHand) {
                        isTempHiddenOneHand = false
                        viewModel.showToast("已恢复显示单手悬浮双键")
                    } else {
                        controlsVisible = false
                        activePanel = null
                        showOneHandQuickPanel = true
                    }
                },
                onClickOptions = { showOptionsSheet = true },
                onToggleDayNight = { viewModel.toggleDayNightTheme() },
                onClickSearchOrGrid = {
                    if (state.isFixedLayoutActive) showThumbnailGridSheet = true else showInBookSearchSheet = true
                },
                onClickPurification = { showPurificationSheet = true },
                onClickSuperTypography = { showSuperTypographySheet = true },
            )
        }

        // 2. Koodo 标志性三枚莫兰迪悬浮快捷圆球（随左右手习惯全界面自动镜像停靠）
        AnimatedVisibility(
            visible = controlsVisible && activePanel == null,
            enter = fadeIn() + slideInHorizontally { if (oneHandSettings.rightHand) it else -it },
            exit = fadeOut() + slideOutHorizontally { if (oneHandSettings.rightHand) it else -it },
            modifier = Modifier
                .align(if (oneHandSettings.rightHand) Alignment.CenterEnd else Alignment.CenterStart)
                .padding(
                    start = if (oneHandSettings.rightHand) 0.dp else 14.dp,
                    end = if (oneHandSettings.rightHand) 14.dp else 0.dp,
                    top = 72.dp,
                ),
        ) {
            val isBookmarked = state.bookmarks.any { bm ->
                ReaderViewModel.matchesBookmarkOnPage(
                    bookmark = bm,
                    chapterIndex = state.currentChapterIndex,
                    pageIndex = safePageIndex,
                    pageStartCharOffset = currentPageObj?.startCharOffset?.toLong() ?: 0L,
                    pageEndCharOffset = currentPageObj?.endCharOffset?.toLong() ?: 0L,
                    isFixedLayout = state.isFixedLayoutActive,
                )
            }
            ReaderSideQuickOrbs(
                isTtsSpeaking = ttsState.isSpeaking,
                isAutoScrolling = state.autoScrollActive,
                isBookmarked = isBookmarked,
                onOpenTts = { showTtsSheet = true },
                onToggleAutoScroll = { viewModel.toggleAutoScroll() },
                onToggleBookmark = {
                    viewModel.toggleBookmark(
                        excerpt = currentPageObj?.plainText ?: state.currentChapterTitle,
                        pageStartCharOffset = currentPageObj?.startCharOffset?.toLong() ?: 0L,
                        pageEndCharOffset = currentPageObj?.endCharOffset?.toLong() ?: 0L,
                    )
                },
            )
        }

        // 3. Koodo 风格底部纯白一体化控制台（上方无缝展开面板 + 固定 5 图标栏 + 空心环进度滑块）
        AnimatedVisibility(
            visible = controlsVisible,
            enter = fadeIn() + slideInVertically { it / 2 },
            exit = fadeOut() + slideOutVertically { it / 2 },
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            ReaderUnifiedBottomDock(
                container = container,
                state = state,
                viewModel = viewModel,
                currentPageIndex = safePageIndex,
                totalPagesInChapter = pages.size.coerceAtLeast(1),
                activePanel = activePanel,
                onSelectPanel = { panel ->
                    activePanel = if (activePanel == panel) null else panel
                },
                onToggleCurrentBookmark = {
                    viewModel.toggleBookmark(
                        excerpt = currentPageObj?.plainText ?: state.currentChapterTitle,
                        pageStartCharOffset = currentPageObj?.startCharOffset?.toLong() ?: 0L,
                        pageEndCharOffset = currentPageObj?.endCharOffset?.toLong() ?: 0L,
                    )
                },
                onOpenSuperTypography = {
                    activePanel = null
                    showSuperTypographySheet = true
                },
                onClosePanel = { activePanel = null },
            )
        }

        // 长按正文呼出的 iOS 黑底胶囊划线/批注/词典/金句分享浮层
        selectionOverlayPage?.let { targetPage ->
            val currentPageHighlights = remember(chapterHighlights, targetPage.plainText) {
                chapterHighlights.filter { hl ->
                    hl.selectedText.isNotBlank() && targetPage.plainText.contains(hl.selectedText)
                }
            }
            SelectionHighlightOverlay(
                page = targetPage,
                bookTitle = state.book?.title.orEmpty(),
                author = state.book?.author.orEmpty(),
                palette = palette,
                pageHighlights = currentPageHighlights,
                onSaveHighlight = { selectedText, note, color, style ->
                    val idxInPage = targetPage.plainText.indexOf(selectedText.trim()).coerceAtLeast(0)
                    val chapterStart = targetPage.startCharOffset.toLong() + idxInPage.toLong()
                    val chapterEnd = chapterStart + selectedText.trim().length.toLong()
                    viewModel.addHighlight(
                        selectedText = selectedText,
                        note = note,
                        color = color,
                        style = style,
                        startOffset = chapterStart,
                        endOffset = chapterEnd,
                    )
                },
                onUpdateHighlight = viewModel::updateHighlight,
                onDeleteHighlight = viewModel::deleteHighlight,
                onToast = viewModel::showToast,
                onDismiss = { selectionOverlayPage = null },
            )
        }

        // 单手模式：侧边停靠快捷设置面板（全界面左右手镜像 + 实时所见即所得预览）
        if (showOneHandQuickPanel) {
            OneHandQuickSettingsPanel(
                settings = oneHandSettings,
                bookOverride = oneHandBookOverride,
                isLandscape = isLandscape,
                onUpdateGlobal = { transform ->
                    uiScope.launch { container.preferencesRepository.updateGlobalOneHandSettings(transform) }
                },
                onUpdateBookOverride = { transform ->
                    if (currentBookId > 0L) {
                        uiScope.launch {
                            container.preferencesRepository.updateOneHandBookOverride(currentBookId, transform)
                        }
                    }
                },
                onStartEditPosition = {
                    controlsVisible = false
                    activePanel = null
                    isEditingOneHandPosition = true
                },
                onResetPosition = {
                    uiScope.launch {
                        container.preferencesRepository.updateGlobalOneHandSettings {
                            it.withPosition(isLandscape, -1f, if (isLandscape) 0.52f else 0.60f)
                        }
                    }
                    viewModel.showToast(if (isLandscape) "已重置横屏按键位置" else "已重置竖屏按键位置")
                },
                onDismiss = { showOneHandQuickPanel = false },
            )
        }

        // 单手模式显隐状态机：
        // - 正常阅读：enabled && !tempHidden && 匹配当前横竖屏 && HUD未展开 && 无弹窗 && 未离开
        // - 定位编辑：强制显示并高亮拖拽框 + 仅保留「完成定位」胶囊
        // - 实时预览：打开单手设置面板期间强制露出悬浮键，拖动透明度/尺寸/间距所见即所得
        val noBlockingSheets = !showSuperTypographySheet && !showInBookSearchSheet &&
            !showOptionsSheet && !showTapZoneEditorSheet && !showTxtRuleSheet &&
            !showPurificationSheet && !showTtsSheet && !showThumbnailGridSheet &&
            selectionOverlayPage == null && lightboxImage == null
        val previewingOneHand = showOneHandQuickPanel
        val normalOneHandVisible = oneHandSettings.enabled &&
            !isTempHiddenOneHand &&
            oneHandSettings.matchesOrientation(isLandscape) &&
            !controlsVisible &&
            noBlockingSheets &&
            !isLeavingReader

        if (isEditingOneHandPosition || previewingOneHand || normalOneHandVisible) {
            val oneHandStep = if (isDualColumn) 2 else 1
            val canTurnNext = !isLeavingReader && !state.isLoadingChapter && (
                if (state.isFixedLayoutActive) state.currentChapterIndex + 1 < state.chapters.size
                else (safePageIndex + oneHandStep < pages.size || state.currentChapterIndex + 1 < state.chapters.size)
            )
            val canTurnPrev = !isLeavingReader && !state.isLoadingChapter && (
                if (state.isFixedLayoutActive) state.currentChapterIndex > 0
                else (safePageIndex > 0 || state.currentChapterIndex > 0)
            )

            OneHandReaderControllerOverlay(
                settings = oneHandSettings,
                isLandscape = isLandscape,
                isEditingPosition = isEditingOneHandPosition,
                isPreviewOnly = previewingOneHand,
                palette = palette,
                canTurnNext = canTurnNext,
                canTurnPrev = canTurnPrev,
                isPageReady = {
                    if (state.isFixedLayoutActive) isFixedPageReady
                    else (!state.isLoadingChapter && pages.isNotEmpty())
                },
                onTurnNext = {
                    if (isDualColumn && !state.isFixedLayoutActive) {
                        if (safePageIndex + 2 < pages.size) {
                            viewModel.onPageSettled(safePageIndex + 2, pages.size)
                        } else {
                            viewModel.goToNextChapter()
                        }
                    } else {
                        viewModel.goToNextPage(pages.size.coerceAtLeast(1))
                    }
                },
                onTurnPrev = {
                    if (isDualColumn && !state.isFixedLayoutActive) {
                        if (safePageIndex >= 2) {
                            viewModel.onPageSettled(safePageIndex - 2, pages.size)
                        } else if (safePageIndex > 0) {
                            viewModel.onPageSettled(0, pages.size)
                        } else {
                            viewModel.goToPrevPage(pages.size.coerceAtLeast(1))
                        }
                    } else {
                        viewModel.goToPrevPage(pages.size.coerceAtLeast(1))
                    }
                },
                onPositionCommitted = { nx, ny ->
                    uiScope.launch {
                        container.preferencesRepository.updateGlobalOneHandSettings {
                            it.withPosition(isLandscape, nx, ny)
                        }
                    }
                },
                toolMenuActions = OneHandToolMenuActions(
                    onOpenFullHud = { controlsVisible = true },
                    onOpenToc = {
                        controlsVisible = true
                        activePanel = DockedReaderPanel.TOC
                    },
                    onToggleBookmark = {
                        viewModel.toggleBookmark(
                            excerpt = currentPageObj?.plainText ?: state.currentChapterTitle,
                            pageStartCharOffset = currentPageObj?.startCharOffset?.toLong() ?: 0L,
                            pageEndCharOffset = currentPageObj?.endCharOffset?.toLong() ?: 0L,
                        )
                    },
                    onToggleDayNight = { viewModel.toggleDayNightTheme() },
                    onOpenQuickSettings = {
                        controlsVisible = false
                        activePanel = null
                        showOneHandQuickPanel = true
                    },
                    onStartEditPosition = {
                        controlsVisible = false
                        activePanel = null
                        isEditingOneHandPosition = true
                    },
                    onSwitchHand = {
                        val nextRight = !oneHandSettings.rightHand
                        uiScope.launch {
                            if (oneHandBookOverride.hasAnyOverride && currentBookId > 0L) {
                                container.preferencesRepository.updateOneHandBookOverride(currentBookId) {
                                    it.copy(rightHand = nextRight)
                                }
                            } else {
                                container.preferencesRepository.updateGlobalOneHandSettings {
                                    it.withRightHand(nextRight)
                                }
                            }
                        }
                        viewModel.showToast(if (nextRight) "已切换为右手模式" else "已切换为左手模式")
                    },
                    onTempHide = {
                        isTempHiddenOneHand = true
                        viewModel.showToast("已暂时隐藏悬浮键，可在顶栏一键恢复")
                    },
                    onExitReader = { exitReaderSafely() },
                ),
            )
        }

        // 定位编辑模式顶部唯一悬浮「完成定位」胶囊（随左右手自动停靠）
        if (isEditingOneHandPosition) {
            Box(
                modifier = Modifier
                    .align(if (oneHandSettings.rightHand) Alignment.TopEnd else Alignment.TopStart)
                    .statusBarsPadding()
                    .displayCutoutPadding()
                    .padding(horizontal = 18.dp, vertical = 14.dp)
                    .shadow(8.dp, CircleShape)
                    .clip(CircleShape)
                    .background(Color(0xF0222225))
                    .iosClickable(pressedScale = 0.94f, hapticOnClick = true) {
                        isEditingOneHandPosition = false
                        viewModel.showToast("已保存单手按键位置 ✓")
                    }
                    .padding(horizontal = 18.dp, vertical = 10.dp),
            ) {
                Text(
                    text = "拖动按键定位 · 完成定位",
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }

        // 正文高清插图全屏灯箱（双击/双指无级缩放 + 保存原图至系统相册）
        lightboxImage?.let { (imgPath, imgCaption) ->
            ReaderImageLightbox(
                imagePath = imgPath,
                caption = imgCaption,
                onToast = viewModel::showToast,
                onDismiss = { lightboxImage = null },
            )
        }

        // 极简悬浮提示胶囊
        AnimatedVisibility(
            visible = !state.toastMessage.isNullOrBlank(),
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = 66.dp),
        ) {
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(Color(0xE6222225))
                    .padding(horizontal = 16.dp, vertical = 9.dp),
            ) {
                Text(state.toastMessage.orEmpty(), color = Color.White, fontSize = 13.sp)
            }
        }
    }

    // 护眼定时提醒柔和弹窗
    if (showRestReminderDialog) {
        val uiColors = LuminaThemeAccess.colors
        AlertDialog(
            onDismissRequest = {
                showRestReminderDialog = false
                restTimerConfiguredMin = 0
                restTimerRemainingSec = 0
            },
            containerColor = uiColors.elevatedSurface,
            shape = RoundedCornerShape(IosTokens.CardCornerRadius),
            title = { Text("护眼休息时间到", color = uiColors.labelPrimary) },
            text = {
                Text(
                    text = "你已连续专注阅读 $restTimerConfiguredMin 分钟，建议远眺放松一下眼睛。",
                    color = uiColors.labelSecondary,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showRestReminderDialog = false
                        restTimerConfiguredMin = 15
                        restTimerRemainingSec = 15 * 60
                        viewModel.showToast("已延后 15 分钟再次提醒")
                    },
                ) {
                    Text("再读 15 分钟", color = uiColors.accent, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                Row {
                    TextButton(
                        onClick = {
                            showRestReminderDialog = false
                            restTimerConfiguredMin = 0
                            restTimerRemainingSec = 0
                        },
                    ) {
                        Text("关闭提醒", color = uiColors.labelSecondary)
                    }
                    TextButton(
                        onClick = {
                            showRestReminderDialog = false
                            restTimerConfiguredMin = 0
                            restTimerRemainingSec = 0
                            exitReaderSafely()
                        },
                    ) {
                        Text("退出休息", color = uiColors.positive, fontWeight = FontWeight.SemiBold)
                    }
                }
            },
        )
    }

    // 扩展抽屉 1：超级 Aa 完整排版/字体管家/预设/自定义取色控制台（点「更多设置」或「默认字体」进入）
    if (showSuperTypographySheet) {
        ModalBottomSheet(
            onDismissRequest = { showSuperTypographySheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = Color.Transparent,
            dragHandle = null,
        ) {
            if (customAaSheetContent != null) {
                customAaSheetContent { showSuperTypographySheet = false }
            } else {
                SuperTypographySheet(
                    container = container,
                    state = state,
                    viewModel = viewModel,
                    onDismiss = { showSuperTypographySheet = false },
                )
            }
        }
    }

    // 扩展抽屉 2：🔍 书内全文搜索
    if (showInBookSearchSheet) {
        ModalBottomSheet(
            onDismissRequest = { showInBookSearchSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = Color.Transparent,
            dragHandle = null,
        ) {
            InBookSearchSheet(
                container = container,
                state = state,
                onJumpChapter = { idx, locateText, charOffset ->
                    viewModel.jumpToChapterWithHistory(
                        chapterIndex = idx,
                        initialPage = 0,
                        locateText = locateText,
                        targetCharOffset = charOffset,
                    )
                },
                onDismiss = { showInBookSearchSheet = false },
            )
        }
    }

    // 扩展抽屉 3：顶栏「选项」阅读行为与 PDF/漫画设置
    if (showOptionsSheet) {
        ModalBottomSheet(
            onDismissRequest = { showOptionsSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = Color.Transparent,
            dragHandle = null,
        ) {
            ReaderOptionsSheet(
                state = state,
                viewModel = viewModel,
                oneHandSummary = if (!oneHandSettings.enabled) "已关闭"
                else "${if (oneHandSettings.rightHand) "右手" else "左手"} · ${oneHandSettings.visibility.label}",
                restTimerMinutes = restTimerConfiguredMin,
                onSelectRestTimerMinutes = { mins ->
                    restTimerConfiguredMin = mins
                    restTimerRemainingSec = mins * 60
                    showRestReminderDialog = false
                    viewModel.showToast(
                        if (mins <= 0) "已关闭护眼定时提醒" else "已开启护眼定时：$mins 分钟后提醒休息"
                    )
                },
                onOpenOneHandSettings = {
                    controlsVisible = false
                    activePanel = null
                    showOneHandQuickPanel = true
                },
                onOpenPurification = { showPurificationSheet = true },
                onOpenTts = { showTtsSheet = true },
                onOpenTapZoneEditor = { showTapZoneEditorSheet = true },
                onOpenTxtRuleSheet = { showTxtRuleSheet = true },
                onDismiss = { showOptionsSheet = false },
            )
        }
    }

    // 扩展抽屉 3B：自定义 3×3 九宫格触摸热区可视化编辑器
    if (showTapZoneEditorSheet) {
        ModalBottomSheet(
            onDismissRequest = { showTapZoneEditorSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = Color.Transparent,
            dragHandle = null,
        ) {
            TapZoneEditorSheet(
                currentZones = state.config.tapZoneCommands,
                onUpdateZones = { zones -> viewModel.updateConfig { it.copy(tapZoneCommands = zones) } },
                onDismiss = { showTapZoneEditorSheet = false },
            )
        }
    }

    // 扩展抽屉 3C：Legado 风格 TXT 分章规则与编码修复
    if (showTxtRuleSheet) {
        ModalBottomSheet(
            onDismissRequest = { showTxtRuleSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = Color.Transparent,
            dragHandle = null,
        ) {
            TxtChapterRuleSheet(
                currentEncoding = state.book?.encoding ?: "UTF-8",
                onApplyReparse = { regex, encoding ->
                    viewModel.reparseCurrentBookWithOptions(regex, encoding)
                },
                onDismiss = { showTxtRuleSheet = false },
            )
        }
    }

    // 扩展抽屉 4：可视化正文净化规则管理器
    if (showPurificationSheet) {
        ModalBottomSheet(
            onDismissRequest = { showPurificationSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = Color.Transparent,
            dragHandle = null,
        ) {
            PurificationManagerSheet(
                container = container,
                currentBookId = state.book?.id,
                onDismiss = { showPurificationSheet = false },
            )
        }
    }

    // 扩展抽屉 5B：PDF / 漫画 3 列缩略图页览网格
    val thumbnailTargetBook = state.book
    if (showThumbnailGridSheet && thumbnailTargetBook != null && state.isFixedLayoutActive) {
        ModalBottomSheet(
            onDismissRequest = { showThumbnailGridSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = Color.Transparent,
            dragHandle = null,
        ) {
            FixedLayoutThumbnailGridSheet(
                container = container,
                book = thumbnailTargetBook,
                currentPageIndex = state.currentChapterIndex,
                totalPages = state.chapters.size.coerceAtLeast(1),
                config = state.config,
                onSelectPage = { idx ->
                    viewModel.jumpToChapterWithHistory(idx, initialPage = 0)
                },
                onDismiss = { showThumbnailGridSheet = false },
            )
        }
    }

    // 扩展抽屉 5：离线 TTS 语音听书控制面板
    if (showTtsSheet) {
        ModalBottomSheet(
            onDismissRequest = { showTtsSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = Color.Transparent,
            dragHandle = null,
        ) {
            TtsControlSheet(
                ttsState = ttsState,
                speechRate = state.config.ttsSpeechRate,
                pitch = state.config.ttsPitch,
                selectedVoiceName = state.config.ttsVoiceName,
                onEnsureEngine = { container.ttsManager.ensureInitialized() },
                onSelectVoice = { voiceName ->
                    viewModel.updateConfig { it.copy(ttsVoiceName = voiceName) }
                    container.ttsManager.selectVoice(voiceName)
                },
                onTogglePlayPause = {
                    when {
                        ttsState.isSpeaking -> container.ttsManager.pause()
                        ttsState.isPaused -> container.ttsManager.resume()
                        else -> {
                            // 精准从当前正在阅读的页面起播（而非每次都从本章第 1 页重头朗读），读完本章自动续播下一章
                            val snapPages = latestPaginatedPages
                            val curPg = state.currentPageIndex.coerceIn(0, (snapPages.size - 1).coerceAtLeast(0))
                            val remainingFromCurrentPage = if (!state.isFixedLayoutActive && snapPages.isNotEmpty() && curPg in snapPages.indices) {
                                snapPages.subList(curPg, snapPages.size)
                                    .joinToString("\n") { it.plainText }
                                    .ifBlank { viewModel.applyReplaceRules(state.currentPlainText, state.activeRules) }
                            } else {
                                viewModel.applyReplaceRules(state.currentPlainText, state.activeRules)
                            }
                            container.ttsManager.startReadingText(
                                chapterText = remainingFromCurrentPage,
                                bookTitle = state.book?.title.orEmpty(),
                                speechRate = state.config.ttsSpeechRate,
                                pitch = state.config.ttsPitch,
                                voiceName = state.config.ttsVoiceName,
                                onChapterFinished = {
                                    if (state.currentChapterIndex + 1 < state.chapters.size) {
                                        viewModel.goToNextChapter()
                                    } else {
                                        container.ttsManager.stop()
                                    }
                                },
                            )
                        }
                    }
                },
                onSkipPrevSentence = { container.ttsManager.skipSentence(-1) },
                onSkipNextSentence = { container.ttsManager.skipSentence(1) },
                onStop = { container.ttsManager.stop() },
                onRatePitchChange = { rate, pitch ->
                    viewModel.updateConfig { it.copy(ttsSpeechRate = rate, ttsPitch = pitch) }
                    container.ttsManager.updateRateAndPitch(rate, pitch)
                },
                onSelectSleepMinutes = { mins -> container.ttsManager.setSleepTimerMinutes(mins) },
                onToggleStopAfterChapter = {
                    container.ttsManager.setStopAfterCurrentChapter(!ttsState.stopAfterChapter)
                },
                onDismiss = { showTtsSheet = false },
            )
        }
    }
    }
}
