package com.luminareader.navigation

import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.LibraryBooks
import androidx.compose.material.icons.automirrored.rounded.LibraryBooks
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.luminareader.LuminaContainer
import com.luminareader.MainActivity
import com.luminareader.core.datastore.AppAppearanceMode
import com.luminareader.core.datastore.ProceduralCoverStyle
import com.luminareader.core.designsystem.IosHairlineDivider
import com.luminareader.core.designsystem.LuminaThemeAccess
import com.luminareader.core.designsystem.iosClickable
import com.luminareader.feature.home.HomeScreen
import com.luminareader.feature.library.LibraryScreen
import com.luminareader.feature.library.LibraryViewModel
import com.luminareader.feature.library.LocalProceduralCoverStyle
import com.luminareader.feature.notes.NotesScreen
import com.luminareader.feature.reader.ReaderViewModel
import com.luminareader.feature.reader.ui.ReaderScreen
import com.luminareader.feature.settings.SettingsScreen
import com.luminareader.feature.settings.WifiTransferSheet
import com.luminareader.feature.stats.StatsViewModel
import kotlinx.coroutines.delay

private enum class TopLevelTab(
    val route: String,
    val label: String,
    val activeIcon: ImageVector,
    val inactiveIcon: ImageVector,
) {
    HOME("home", "首页", Icons.Rounded.Home, Icons.Outlined.Home),
    LIBRARY("library", "书架", Icons.AutoMirrored.Rounded.LibraryBooks, Icons.AutoMirrored.Outlined.LibraryBooks),
    NOTES("notes", "笔记", Icons.Rounded.Bookmark, Icons.Outlined.BookmarkBorder),
    SETTINGS("settings", "设置", Icons.Rounded.Settings, Icons.Outlined.Settings),
}

private const val ROUTE_READER = "reader/{bookId}?chapter={chapter}&locate={locate}&offset={offset}"

private fun readerRoute(
    bookId: Long,
    chapterOrder: Int? = null,
    locateText: String? = null,
    charOffset: Long? = null,
): String {
    val ch = chapterOrder ?: -1
    val encodedLocate = locateText?.trim()?.take(40)?.takeIf { it.length >= 2 }?.let { Uri.encode(it) }.orEmpty()
    val off = charOffset?.takeIf { it > 0L } ?: -1L
    return "reader/$bookId?chapter=$ch&locate=$encodedLocate&offset=$off"
}

/**
 * Lumina 主导航宿主：
 * - 首页 / 书架 / 笔记 / 设置 之间采用 160ms 极速轻柔淡入淡出
 * - 进出阅读器采用丝滑 iOS 视差推入/弹出转场（280ms FastOutSlowIn + 底栏平滑滑出/滑回）
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LuminaAppShell(
    container: LuminaContainer,
    appearanceMode: AppAppearanceMode,
    onSelectAppearanceMode: (AppAppearanceMode) -> Unit,
    incomingExternalUris: List<Uri> = emptyList(),
    onExternalUrisConsumed: () -> Unit = {},
    shortcutAction: String? = null,
    onShortcutActionConsumed: () -> Unit = {},
) {
    val context = LocalContext.current
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route ?: TopLevelTab.HOME.route
    val isInReader = currentRoute.startsWith("reader/")

    val libraryViewModel: LibraryViewModel = viewModel(
        factory = LibraryViewModel.factory(context, container)
    )
    val statsViewModel: StatsViewModel = viewModel(
        factory = StatsViewModel.factory(container)
    )

    var notesInitialTab by remember { mutableIntStateOf(0) }
    var externalImportBanner by remember { mutableStateOf<String?>(null) }
    var showGlobalWifiSheet by remember { mutableStateOf(false) }
    val libraryState by libraryViewModel.uiState.collectAsState()

    fun openReaderSafely(bookId: Long, chapterOrder: Int? = null, locateText: String? = null) {
        val route = readerRoute(bookId, chapterOrder, locateText)
        val currentlyInReader = navController.currentBackStackEntry?.destination?.route?.startsWith("reader/") == true
        val currentBookId = navController.currentBackStackEntry?.arguments?.getLong("bookId")
        if (currentlyInReader && currentBookId == bookId && chapterOrder == null && locateText.isNullOrBlank()) {
            return
        }
        navController.navigate(route) {
            if (currentlyInReader) {
                popUpTo(ROUTE_READER) { inclusive = true }
            }
            launchSingleTop = true
        }
    }

    // 处理桌面长按快捷方式（继续阅读上一本书 / Wi-Fi 传书）；先完成异步查询与跳转再清空状态，避免 LaunchedEffect 被提前取消
    LaunchedEffect(shortcutAction) {
        val action = shortcutAction ?: return@LaunchedEffect
        when (action) {
            MainActivity.ACTION_WIFI_TRANSFER -> {
                showGlobalWifiSheet = true
            }
            MainActivity.ACTION_CONTINUE_READING -> {
                val latest = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    container.database.bookDao().getAllSnapshot()
                        .maxByOrNull { it.lastReadAtEpochMs.takeIf { ts -> ts > 0L } ?: it.addedAtEpochMs }
                }
                if (latest != null) {
                    openReaderSafely(latest.id)
                }
            }
        }
        onShortcutActionConsumed()
    }

    fun navigateToTab(tab: TopLevelTab) {
        navController.navigate(tab.route) {
            popUpTo(navController.graph.findStartDestination().id) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }

    // 处理系统「用其他应用打开」/「分享到 Lumina 墨韵」传来的电子书 URI：先完成导入再清空状态防协程取消
    LaunchedEffect(incomingExternalUris) {
        if (incomingExternalUris.isEmpty()) return@LaunchedEffect
        val uris = incomingExternalUris.toList()
        externalImportBanner = if (uris.size == 1) "正在导入外部书籍..." else "正在导入 ${uris.size} 本外部书籍..."
        var firstOpenedBookId: Long? = null
        var importedCount = 0
        var lastError: String? = null

        for (uri in uris) {
            container.bookImportManager.importFromUri(uri)
                .onSuccess { res ->
                    importedCount++
                    if (firstOpenedBookId == null) firstOpenedBookId = res.book.id
                }
                .onFailure { err ->
                    lastError = err.message
                }
        }

        when {
            uris.size == 1 && firstOpenedBookId != null -> {
                externalImportBanner = null
                openReaderSafely(firstOpenedBookId)
            }
            importedCount > 0 -> {
                externalImportBanner = "已导入 $importedCount 本外部书籍到书架"
                navigateToTab(TopLevelTab.LIBRARY)
                delay(2400L)
                externalImportBanner = null
            }
            else -> {
                externalImportBanner = "导入失败：${lastError ?: "不支持的文件格式"}"
                delay(2600L)
                externalImportBanner = null
            }
        }
        onExternalUrisConsumed()
    }

    val topLevelExit: androidx.compose.animation.AnimatedContentTransitionScope<androidx.navigation.NavBackStackEntry>.() -> androidx.compose.animation.ExitTransition = {
        if (targetState.destination.route?.startsWith("reader/") == true) {
            slideOutHorizontally(tween(280, easing = FastOutSlowInEasing)) { -it / 6 } +
                fadeOut(tween(220), targetAlpha = 0.88f)
        } else {
            fadeOut(tween(150))
        }
    }

    val topLevelPopEnter: androidx.compose.animation.AnimatedContentTransitionScope<androidx.navigation.NavBackStackEntry>.() -> androidx.compose.animation.EnterTransition = {
        if (initialState.destination.route?.startsWith("reader/") == true) {
            slideInHorizontally(tween(260, easing = FastOutSlowInEasing)) { -it / 6 } +
                fadeIn(tween(200), initialAlpha = 0.88f)
        } else {
            fadeIn(tween(150))
        }
    }

    val coverStyle by container.preferencesRepository.proceduralCoverStyleFlow
        .collectAsState(initial = ProceduralCoverStyle.MODERN_EDITORIAL)

    // WebDAV 启动自动静默拉取同步（开启后在后台无损合并云端最新进度与批注）
    LaunchedEffect(Unit) {
        val summary = runCatching { container.webDavSyncManager.autoDownloadOnAppStartIfEnabled() }.getOrNull()
        if (summary != null && (summary.restoredProgressCount > 0 || summary.restoredHighlightsCount > 0 || summary.restoredBookmarksCount > 0)) {
            externalImportBanner = "云端同步完成：更新 ${summary.restoredProgressCount} 本进度 · ${summary.restoredHighlightsCount} 条划线"
            delay(2_600L)
            externalImportBanner = null
        }
    }

    CompositionLocalProvider(LocalProceduralCoverStyle provides coverStyle) {
    Box(modifier = Modifier.fillMaxSize()) {
        NavHost(
            navController = navController,
            startDestination = TopLevelTab.HOME.route,
            enterTransition = { fadeIn(tween(150)) },
            exitTransition = topLevelExit,
            popEnterTransition = topLevelPopEnter,
            popExitTransition = { fadeOut(tween(150)) },
            modifier = Modifier.fillMaxSize(),
        ) {
            composable(TopLevelTab.HOME.route) {
                HomeScreen(
                    viewModel = libraryViewModel,
                    onOpenBook = { book, chapterOrder ->
                        navController.navigate(readerRoute(book.id, chapterOrder))
                    },
                    onOpenStats = {
                        notesInitialTab = 2
                        navigateToTab(TopLevelTab.NOTES)
                    },
                    onOpenWifiTransfer = { showGlobalWifiSheet = true },
                )
            }
            composable(TopLevelTab.LIBRARY.route) {
                LibraryScreen(
                    viewModel = libraryViewModel,
                    onOpenBook = { book, chapterOrder, locateText ->
                        navController.navigate(readerRoute(book.id, chapterOrder, locateText))
                    },
                    onOpenWifiTransfer = { showGlobalWifiSheet = true },
                )
            }
            composable(TopLevelTab.NOTES.route) {
                NotesScreen(
                    container = container,
                    statsViewModel = statsViewModel,
                    initialTab = notesInitialTab,
                    onOpenBook = { book, chapterOrder, locateText ->
                        navController.navigate(readerRoute(book.id, chapterOrder, locateText))
                    },
                    onOpenBookmark = { book, chapterOrder, charOffset, locateText ->
                        navController.navigate(readerRoute(book.id, chapterOrder, locateText, charOffset))
                    },
                )
            }
            composable(TopLevelTab.SETTINGS.route) {
                SettingsScreen(
                    container = container,
                    appearanceMode = appearanceMode,
                    onSelectAppearanceMode = onSelectAppearanceMode,
                    onOpenStats = {
                        notesInitialTab = 2
                        navigateToTab(TopLevelTab.NOTES)
                    },
                )
            }
            composable(
                route = ROUTE_READER,
                arguments = listOf(
                    navArgument("bookId") { type = NavType.LongType },
                    navArgument("chapter") {
                        type = NavType.IntType
                        defaultValue = -1
                    },
                    navArgument("locate") {
                        type = NavType.StringType
                        defaultValue = ""
                    },
                    navArgument("offset") {
                        type = NavType.LongType
                        defaultValue = -1L
                    },
                ),
                enterTransition = {
                    slideInHorizontally(tween(280, easing = FastOutSlowInEasing)) { it / 2 } +
                        fadeIn(tween(220))
                },
                exitTransition = {
                    slideOutHorizontally(tween(260, easing = FastOutSlowInEasing)) { it / 2 } +
                        fadeOut(tween(200))
                },
                popEnterTransition = {
                    slideInHorizontally(tween(280, easing = FastOutSlowInEasing)) { it / 2 } +
                        fadeIn(tween(220))
                },
                popExitTransition = {
                    slideOutHorizontally(tween(260, easing = FastOutSlowInEasing)) { it / 2 } +
                        fadeOut(tween(200))
                },
            ) { entry ->
                val bookId = entry.arguments?.getLong("bookId") ?: return@composable
                val chapterArg = entry.arguments?.getInt("chapter")?.takeIf { it >= 0 }
                val locateArg = entry.arguments?.getString("locate")
                    ?.takeIf { it.isNotBlank() }
                    ?.let { runCatching { Uri.decode(it) }.getOrDefault(it) }
                val offsetArg = entry.arguments?.getLong("offset")?.takeIf { it > 0L }
                val readerViewModel: ReaderViewModel = viewModel(
                    key = "reader_${bookId}_${chapterArg ?: "resume"}_${locateArg.orEmpty().hashCode()}_${offsetArg ?: 0L}",
                    factory = ReaderViewModel.factory(bookId, chapterArg, container, locateArg, offsetArg),
                )
                ReaderScreen(
                    container = container,
                    viewModel = readerViewModel,
                    onNavigateBack = { navController.popBackStack() },
                )
            }
        }

        // 外部「打开方式 / 分享导入」顶部轻量胶囊提示
        AnimatedVisibility(
            visible = !externalImportBanner.isNullOrBlank(),
            enter = fadeIn() + slideInVertically { -it },
            exit = fadeOut() + slideOutVertically { -it },
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = 12.dp, start = 20.dp, end = 20.dp),
        ) {
            Box(
                modifier = Modifier
                    .shadow(8.dp, CircleShape)
                    .clip(CircleShape)
                    .background(Color(0xEB1C1C1E))
                    .padding(horizontal = 18.dp, vertical = 10.dp),
            ) {
                Text(
                    text = externalImportBanner.orEmpty(),
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                )
            }
        }

        // 删书 5 秒撤销恢复悬浮胶囊（首页 / 书架通用，防手滑误删）
        AnimatedVisibility(
            visible = !libraryState.pendingUndoDeleteLabel.isNullOrBlank() && !isInReader,
            enter = fadeIn() + slideInVertically { it },
            exit = fadeOut() + slideOutVertically { it },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 74.dp, start = 20.dp, end = 20.dp),
        ) {
            Row(
                modifier = Modifier
                    .shadow(8.dp, CircleShape)
                    .clip(CircleShape)
                    .background(Color(0xEE1C1C1E))
                    .padding(start = 16.dp, end = 10.dp, top = 9.dp, bottom = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = libraryState.pendingUndoDeleteLabel.orEmpty(),
                    color = Color.White,
                    fontSize = 13.sp,
                )
                Text(
                    text = "撤销",
                    color = Color(0xFF64D2FF),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .clip(CircleShape)
                        .iosClickable(pressedScale = 0.92f, hapticOnClick = true) {
                            libraryViewModel.undoPendingDelete()
                        }
                        .padding(horizontal = 8.dp, vertical = 2.dp),
                )
            }
        }

        // 底栏随进出阅读器平滑滑出/滑回，零硬切闪烁
        AnimatedVisibility(
            visible = !isInReader,
            enter = slideInVertically(tween(240, easing = FastOutSlowInEasing)) { it } + fadeIn(tween(180)),
            exit = slideOutVertically(tween(200, easing = FastOutSlowInEasing)) { it } + fadeOut(tween(150)),
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            LuminaBottomBar(
                currentRoute = currentRoute,
                onSelectTab = { tab ->
                    if (tab == TopLevelTab.NOTES) notesInitialTab = 0
                    navigateToTab(tab)
                },
            )
        }

        // 首页 / 书架直达的全局 Wi-Fi 双向传书抽屉
        if (showGlobalWifiSheet) {
            ModalBottomSheet(
                onDismissRequest = {
                    container.wifiTransferServer.stop()
                    showGlobalWifiSheet = false
                },
                sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
                containerColor = Color.Transparent,
                dragHandle = null,
            ) {
                WifiTransferSheet(
                    container = container,
                    onDismiss = {
                        container.wifiTransferServer.stop()
                        showGlobalWifiSheet = false
                    },
                )
            }
        }
    }
    }
}

@Composable
private fun LuminaBottomBar(
    currentRoute: String,
    onSelectTab: (TopLevelTab) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LuminaThemeAccess.colors
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(colors.cardSurface)
            .navigationBarsPadding(),
    ) {
        IosHairlineDivider()
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 8.dp, bottom = 8.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TopLevelTab.entries.forEach { tab ->
                val selected = currentRoute == tab.route
                val tint = if (selected) colors.accent else colors.labelTertiary
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .iosClickable(pressedScale = 0.94f, hapticOnClick = true) {
                            onSelectTab(tab)
                        }
                        .padding(vertical = 2.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Icon(
                        imageVector = if (selected) tab.activeIcon else tab.inactiveIcon,
                        contentDescription = tab.label,
                        tint = tint,
                        modifier = Modifier.size(23.dp),
                    )
                    Text(
                        text = tab.label,
                        fontSize = 11.sp,
                        fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
                        color = tint,
                    )
                }
            }
        }
    }
}
