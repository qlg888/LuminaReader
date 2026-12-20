package com.luminareader.feature.home

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.TrendingUp
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.InsertChartOutlined
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.luminareader.core.database.entity.BookEntity
import com.luminareader.core.datastore.ShelfLayoutMode
import com.luminareader.core.datastore.ShelfSortMode
import com.luminareader.core.designsystem.IosBottomSheetContainer
import com.luminareader.core.designsystem.IosCard
import com.luminareader.core.designsystem.IosHairlineDivider
import com.luminareader.core.designsystem.IosPillButton
import com.luminareader.core.designsystem.IosTokens
import com.luminareader.core.designsystem.LuminaThemeAccess
import com.luminareader.core.designsystem.iosClickable
import com.luminareader.feature.library.LibraryViewModel
import com.luminareader.feature.library.MagazineListBookItem
import com.luminareader.feature.library.RealisticBookCover
import com.luminareader.feature.library.ShelfGridBookItem
import com.luminareader.feature.library.isBookFinished
import com.luminareader.feature.library.shareOriginalBookFile
import java.util.Locale

private enum class HomeQuickFilter {
    ALL,
    FAVORITES,
    RECENT_ADDED,
    RECENT_READ,
}

/**
 * 参考 Koodo Reader 打造的极简高质感「首页」：
 * - 单行清爽顶栏：左侧「首页」+ 右侧纯白柔影圆形按钮（更多 / 搜索）+ 纯白胶囊「+ 添加」
 * - 暖亚麻色 Hero「继续阅读」大卡片（左侧立体书封 + 右侧书名/作者/精确百分比/细进度条）
 * - 四枚柔和莫兰迪圆形快捷球（我的喜爱 / 最近添加 / 最近阅读 / 阅读统计）
 * - 纯白大圆角书架卡片（内嵌 3 列书架与底部居中「一共 N 本书」落款）
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    viewModel: LibraryViewModel,
    onOpenBook: (BookEntity, Int?) -> Unit,
    onOpenStats: () -> Unit,
    onOpenWifiTransfer: () -> Unit = {},
) {
    val state by viewModel.uiState.collectAsState()
    val context = LocalContext.current
    val colors = LuminaThemeAccess.colors

    var searchExpanded by remember { mutableStateOf(false) }
    var activeQuickFilter by remember { mutableStateOf(HomeQuickFilter.ALL) }
    var showAddSheet by remember { mutableStateOf(false) }
    var showMoreSheet by remember { mutableStateOf(false) }
    var bookMenuTarget by remember { mutableStateOf<BookEntity?>(null) }
    var deleteConfirmBook by remember { mutableStateOf<BookEntity?>(null) }

    val multiImportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris: List<Uri> ->
        if (uris.isNotEmpty()) viewModel.importMultipleUris(uris)
    }

    val folderImportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree(),
    ) { treeUri: Uri? ->
        if (treeUri != null) viewModel.importFromFolderTree(treeUri)
    }

    val heroBook = remember(state.allBooks) {
        state.allBooks.maxByOrNull { it.lastReadAtEpochMs } ?: state.allBooks.firstOrNull()
    }

    val displayedBooks = remember(state.homeBooks, activeQuickFilter) {
        when (activeQuickFilter) {
            HomeQuickFilter.ALL -> state.homeBooks
            HomeQuickFilter.FAVORITES -> state.homeBooks.filter { it.isPinned }
            HomeQuickFilter.RECENT_ADDED -> state.homeBooks.sortedByDescending { it.addedAtEpochMs }
            HomeQuickFilter.RECENT_READ -> state.homeBooks.sortedByDescending { it.lastReadAtEpochMs }
        }
    }
    val displayedRows = remember(displayedBooks, state.layoutMode) {
        if (state.layoutMode == ShelfLayoutMode.GRID_3_COL) displayedBooks.chunked(3) else emptyList()
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.groupedBackground)
            .statusBarsPadding(),
        contentPadding = PaddingValues(
            start = IosTokens.HorizontalPadding,
            end = IosTokens.HorizontalPadding,
            top = 12.dp,
            bottom = 96.dp,
        ),
    ) {
        // 1. Koodo 风格单行顶栏：左标题 + 右纯白柔影圆钮与「+ 添加」胶囊
        item(key = "home_header", contentType = "header") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 20.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "首页",
                    style = MaterialTheme.typography.displaySmall,
                    color = colors.labelPrimary,
                )

                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SoftCircleButton(
                        icon = Icons.Rounded.MoreVert,
                        contentDescription = "更多选项",
                        onClick = { showMoreSheet = true },
                    )
                    SoftCircleButton(
                        icon = Icons.Rounded.Search,
                        contentDescription = "搜索",
                        onClick = {
                            searchExpanded = !searchExpanded
                            if (!searchExpanded) viewModel.updateSearchQuery("")
                        },
                    )
                    // 纯白柔影「+ 添加」胶囊按钮（克制墨炭黑文字，无刺眼蓝）
                    Row(
                        modifier = Modifier
                            .height(42.dp)
                            .shadow(
                                elevation = if (colors.isDark) 0.dp else 3.dp,
                                shape = CircleShape,
                                ambientColor = Color.Black.copy(alpha = 0.06f),
                                spotColor = Color.Black.copy(alpha = 0.08f),
                            )
                            .clip(CircleShape)
                            .background(colors.cardSurface)
                            .iosClickable(pressedScale = 0.95f, hapticOnClick = true) {
                                showAddSheet = true
                            }
                            .padding(horizontal = 15.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = null,
                            tint = colors.labelPrimary,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = "添加",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                            color = colors.labelPrimary,
                        )
                    }
                }
            }
        }

        // 可展开的清爽搜索栏（含正文全文搜索命中）
        if (searchExpanded) {
            item(key = "home_search", contentType = "search") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 16.dp)
                        .height(44.dp)
                        .shadow(if (colors.isDark) 0.dp else 2.dp, RoundedCornerShape(14.dp), spotColor = Color.Black.copy(alpha = 0.05f))
                        .clip(RoundedCornerShape(14.dp))
                        .background(colors.cardSurface)
                        .padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(Icons.Rounded.Search, null, tint = colors.labelTertiary, modifier = Modifier.size(18.dp))
                    Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                        if (state.searchQuery.isEmpty()) {
                            Text("搜索书名、作者或正文关键词", fontSize = 14.sp, color = colors.labelTertiary)
                        }
                        BasicTextField(
                            value = state.searchQuery,
                            onValueChange = viewModel::updateSearchQuery,
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodyMedium.copy(color = colors.labelPrimary),
                            cursorBrush = SolidColor(colors.accent),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    if (state.searchQuery.isNotEmpty()) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "清除",
                            tint = colors.labelTertiary,
                            modifier = Modifier
                                .size(18.dp)
                                .iosClickable { viewModel.updateSearchQuery("") },
                        )
                    }
                }
            }
        }

        // 导入提示微条
        if (!state.importBannerMessage.isNullOrBlank()) {
            item(key = "home_banner", contentType = "banner") {
                IosCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 16.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = state.importBannerMessage.orEmpty(),
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.labelPrimary,
                            modifier = Modifier.weight(1f),
                        )
                        if (!state.isImporting) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "关闭",
                                tint = colors.labelTertiary,
                                modifier = Modifier
                                    .size(18.dp)
                                    .iosClickable { viewModel.clearBanner() },
                            )
                        }
                    }
                }
            }
        }

        // 2. 暖亚麻色 Hero「最近在读」卡片（Koodo Reader 标志性视觉锚点）
        item(key = "hero_card", contentType = "hero") {
            Box(modifier = Modifier.padding(bottom = 20.dp)) {
                if (heroBook != null) {
                    ContinueReadingHeroCard(
                        book = heroBook,
                        onClick = { onOpenBook(heroBook, null) },
                    )
                } else {
                    EmptyWelcomeHeroCard(
                        onImportClick = { multiImportLauncher.launch(arrayOf("*/*")) },
                        onSeedSamplesClick = viewModel::seedSampleBooks,
                    )
                }
            }
        }

        // 3. 四枚柔和莫兰迪圆形快捷入口（我的喜爱 / 最近添加 / 最近阅读 / 阅读统计）
        item(key = "pastel_orbs", contentType = "orbs") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp)
                    .padding(bottom = 20.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                PastelOrbItem(
                    label = "我的喜爱",
                    icon = Icons.Outlined.FavoriteBorder,
                    bgColor = if (colors.isDark) Color(0xFF342228) else Color(0xFFF3E4E7),
                    iconColor = if (colors.isDark) Color(0xFFE58C9E) else Color(0xFFC85D74),
                    isActive = activeQuickFilter == HomeQuickFilter.FAVORITES,
                    onClick = {
                        activeQuickFilter = if (activeQuickFilter == HomeQuickFilter.FAVORITES) {
                            HomeQuickFilter.ALL
                        } else HomeQuickFilter.FAVORITES
                    },
                )
                PastelOrbItem(
                    label = "最近添加",
                    icon = Icons.Outlined.Explore,
                    bgColor = if (colors.isDark) Color(0xFF1E2D36) else Color(0xFFDFECF3),
                    iconColor = if (colors.isDark) Color(0xFF6DB8DF) else Color(0xFF2B7DA8),
                    isActive = activeQuickFilter == HomeQuickFilter.RECENT_ADDED,
                    onClick = {
                        activeQuickFilter = if (activeQuickFilter == HomeQuickFilter.RECENT_ADDED) {
                            HomeQuickFilter.ALL
                        } else HomeQuickFilter.RECENT_ADDED
                    },
                )
                PastelOrbItem(
                    label = "最近阅读",
                    icon = Icons.AutoMirrored.Rounded.TrendingUp,
                    bgColor = if (colors.isDark) Color(0xFF1C302B) else Color(0xFFD7EFEA),
                    iconColor = if (colors.isDark) Color(0xFF56C9A8) else Color(0xFF199374),
                    isActive = activeQuickFilter == HomeQuickFilter.RECENT_READ,
                    onClick = {
                        activeQuickFilter = if (activeQuickFilter == HomeQuickFilter.RECENT_READ) {
                            HomeQuickFilter.ALL
                        } else HomeQuickFilter.RECENT_READ
                    },
                )
                PastelOrbItem(
                    label = "阅读统计",
                    icon = Icons.Outlined.InsertChartOutlined,
                    bgColor = if (colors.isDark) Color(0xFF342C1D) else Color(0xFFFAF0D7),
                    iconColor = if (colors.isDark) Color(0xFFEBC066) else Color(0xFFD89A36),
                    isActive = false,
                    onClick = onOpenStats,
                )
            }
        }

        // 4. 全文搜索命中卡片（仅在搜索 >= 2 字时展示）
        if (state.searchQuery.trim().length >= 2 && state.fullTextHits.isNotEmpty()) {
            item(key = "home_fulltext_hits", contentType = "hits") {
                IosCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 16.dp),
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = "正文匹配 (${state.fullTextHits.size})",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = colors.labelSecondary,
                        )
                        state.fullTextHits.take(6).forEachIndexed { idx, hit ->
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .iosClickable(hapticOnClick = true) { onOpenBook(hit.book, hit.chapterOrder) }
                                    .padding(vertical = 4.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Text(
                                    text = "${hit.book.title} · ${hit.chapterTitle}",
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                                    color = colors.tintBlue,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = hit.snippet,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colors.labelPrimary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (idx < state.fullTextHits.take(6).lastIndex) IosHairlineDivider()
                        }
                    }
                }
            }
        }

        // 5. 真虚拟化纯白大圆角藏书卡片（300~10,000 本书仅组合屏幕可见 ~4 行，视觉 100% 一体无缝）
        if (displayedBooks.isNotEmpty()) {
            item(key = "shelf_card_top_cap", contentType = "card_cap") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(18.dp)
                        .clip(RoundedCornerShape(topStart = IosTokens.CardCornerRadius, topEnd = IosTokens.CardCornerRadius))
                        .background(colors.cardSurface),
                )
            }

            if (state.layoutMode == ShelfLayoutMode.GRID_3_COL) {
                itemsIndexed(
                    items = displayedRows,
                    key = { _, row -> row.first().id },
                    contentType = { _, _ -> "home_grid_row" },
                ) { rowIdx, rowBooks ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(colors.cardSurface)
                            .padding(horizontal = 16.dp)
                            .padding(bottom = if (rowIdx < displayedRows.lastIndex) 18.dp else 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        rowBooks.forEach { book ->
                            ShelfGridBookItem(
                                book = book,
                                onOpenBook = { onOpenBook(book, null) },
                                onOpenMenu = { bookMenuTarget = book },
                                modifier = Modifier.weight(1f),
                            )
                        }
                        repeat(3 - rowBooks.size) {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }
            } else {
                itemsIndexed(
                    items = displayedBooks,
                    key = { _, book -> book.id },
                    contentType = { _, _ -> "home_list_item" },
                ) { idx, book ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(colors.cardSurface)
                            .padding(horizontal = 16.dp),
                    ) {
                        MagazineListBookItem(
                            book = book,
                            onOpenBook = { onOpenBook(book, null) },
                            onOpenMenu = { bookMenuTarget = book },
                        )
                        if (idx < displayedBooks.lastIndex) {
                            Spacer(modifier = Modifier.height(10.dp))
                            IosHairlineDivider()
                            Spacer(modifier = Modifier.height(10.dp))
                        }
                    }
                }
            }

            // Koodo 标志性极简居中统计落款（下圆角无缝封底）
            item(key = "shelf_card_bottom_footer", contentType = "card_footer") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(bottomStart = IosTokens.CardCornerRadius, bottomEnd = IosTokens.CardCornerRadius))
                        .background(colors.cardSurface)
                        .padding(top = 10.dp, bottom = 18.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    val filterHint = when (activeQuickFilter) {
                        HomeQuickFilter.FAVORITES -> "喜爱列表 · "
                        HomeQuickFilter.RECENT_ADDED -> "最近添加 · "
                        HomeQuickFilter.RECENT_READ -> "最近阅读 · "
                        HomeQuickFilter.ALL -> ""
                    }
                    Text(
                        text = "${filterHint}一共 ${displayedBooks.size} 本书",
                        fontSize = 13.sp,
                        color = colors.labelTertiary,
                    )
                }
            }
        } else if (activeQuickFilter == HomeQuickFilter.FAVORITES) {
            item(key = "empty_favorites") {
                IosCard(modifier = Modifier.fillMaxWidth()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 36.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "暂无喜爱书籍，点击书籍右下角 ··· 可加入喜爱",
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.labelTertiary,
                        )
                    }
                }
            }
        }
    }

    // 「+ 添加」底部半屏抽屉
    if (showAddSheet) {
        ModalBottomSheet(
            onDismissRequest = { showAddSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = Color.Transparent,
            dragHandle = null,
        ) {
            IosBottomSheetContainer(title = "添加本地书籍") {
                HomeSheetAction(
                    icon = Icons.Rounded.FolderOpen,
                    title = "本地文件导入",
                    onClick = {
                        showAddSheet = false
                        multiImportLauncher.launch(arrayOf("*/*"))
                    },
                )
                IosHairlineDivider()
                HomeSheetAction(
                    icon = Icons.Rounded.FolderOpen,
                    title = "整文件夹扫描导入",
                    onClick = {
                        showAddSheet = false
                        folderImportLauncher.launch(null)
                    },
                )
                IosHairlineDivider()
                HomeSheetAction(
                    icon = Icons.Rounded.Wifi,
                    title = "Wi-Fi 双向传书",
                    onClick = {
                        showAddSheet = false
                        onOpenWifiTransfer()
                    },
                )
                IosHairlineDivider()
                HomeSheetAction(
                    icon = Icons.Rounded.AutoStories,
                    title = "导入演示书库",
                    onClick = {
                        showAddSheet = false
                        viewModel.seedSampleBooks()
                    },
                )
            }
        }
    }

    // 「⋮ 更多」视图与排序抽屉
    if (showMoreSheet) {
        ModalBottomSheet(
            onDismissRequest = { showMoreSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = Color.Transparent,
            dragHandle = null,
        ) {
            IosBottomSheetContainer(title = "显示与排序") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .iosClickable(hapticOnClick = true) {
                            viewModel.toggleLayoutMode()
                            showMoreSheet = false
                        }
                        .padding(vertical = 14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("书架布局切换", style = MaterialTheme.typography.bodyLarge, color = colors.labelPrimary)
                    Text(
                        text = if (state.layoutMode == ShelfLayoutMode.GRID_3_COL) "当前：三列网格" else "当前：杂志列表",
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.labelSecondary,
                    )
                }
                IosHairlineDivider()
                listOf(
                    ShelfSortMode.RECENT_READ to "按最近阅读排序",
                    ShelfSortMode.PROGRESS to "按阅读进度排序",
                    ShelfSortMode.ADDED_TIME to "按添加时间排序",
                ).forEachIndexed { idx, (mode, label) ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .iosClickable(hapticOnClick = true) {
                                viewModel.setSortMode(mode)
                                showMoreSheet = false
                            }
                            .padding(vertical = 13.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(label, style = MaterialTheme.typography.bodyLarge, color = colors.labelPrimary)
                        if (state.sortMode == mode) {
                            Text("✓", color = colors.accent, fontWeight = FontWeight.Bold)
                        }
                    }
                    if (idx < 2) IosHairlineDivider()
                }
            }
        }
    }

    // 单书操作抽屉
    bookMenuTarget?.let { target ->
        ModalBottomSheet(
            onDismissRequest = { bookMenuTarget = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = Color.Transparent,
            dragHandle = null,
        ) {
            IosBottomSheetContainer(title = target.title) {
                HomeSheetAction(
                    icon = Icons.Rounded.PushPin,
                    title = if (target.isPinned) "移出「我的喜爱」" else "加入「我的喜爱」",
                    onClick = {
                        viewModel.togglePin(target)
                        bookMenuTarget = null
                    },
                )
                IosHairlineDivider()
                val alreadyFinished = target.isBookFinished()
                HomeSheetAction(
                    icon = if (alreadyFinished) Icons.Rounded.Replay else Icons.Rounded.DoneAll,
                    title = if (alreadyFinished) "重置为未读" else "标记为已读完",
                    onClick = {
                        viewModel.markBooksReadStatus(listOf(target), markFinished = !alreadyFinished)
                        bookMenuTarget = null
                    },
                )
                IosHairlineDivider()
                HomeSheetAction(
                    icon = Icons.Rounded.Share,
                    title = "分享原书文件",
                    onClick = {
                        shareOriginalBookFile(context, target)
                        bookMenuTarget = null
                    },
                )
                IosHairlineDivider()
                HomeSheetAction(
                    icon = Icons.Rounded.DeleteOutline,
                    title = "从书架移除",
                    tint = colors.destructive,
                    onClick = {
                        deleteConfirmBook = target
                        bookMenuTarget = null
                    },
                )
            }
        }
    }

    // 防误删二次确认弹窗
    deleteConfirmBook?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteConfirmBook = null },
            title = { Text("确认从书架移除？") },
            text = { Text("将移除《${target.title}》及其目录索引、书签与划线批注，此操作不可撤销。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.deleteBook(target)
                        deleteConfirmBook = null
                    },
                ) {
                    Text("确认移除", color = colors.destructive)
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteConfirmBook = null }) {
                    Text("取消")
                }
            },
        )
    }
}

@Composable
private fun ContinueReadingHeroCard(
    book: BookEntity,
    onClick: () -> Unit,
) {
    val colors = LuminaThemeAccess.colors
    val pctText = String.format(Locale.US, "%.2f%%", (book.readingProgress * 100f).coerceIn(0f, 100f))
    val cardBrush = remember(colors.heroCardSurface, colors.cardSurface, colors.isDark) {
        if (colors.isDark) {
            Brush.linearGradient(listOf(colors.heroCardSurface, Color(0xFF222226)))
        } else {
            Brush.linearGradient(listOf(Color(0xFFF5F0E8), Color(0xFFEBE4D8)))
        }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .shadow(
                elevation = if (colors.isDark) 0.dp else 4.dp,
                shape = RoundedCornerShape(IosTokens.CardCornerRadius),
                ambientColor = Color.Black.copy(alpha = 0.05f),
                spotColor = Color.Black.copy(alpha = 0.07f),
            )
            .clip(RoundedCornerShape(IosTokens.CardCornerRadius))
            .background(cardBrush)
            .border(
                width = 0.6.dp,
                color = if (colors.isDark) Color.White.copy(alpha = 0.08f) else Color.White.copy(alpha = 0.85f),
                shape = RoundedCornerShape(IosTokens.CardCornerRadius),
            )
            .iosClickable(pressedScale = 0.98f, hapticOnClick = true, onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(20.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RealisticBookCover(
            book = book,
            modifier = Modifier.width(96.dp),
            elevation = 6.dp,
            showFormatBadge = false,
        )

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = book.title,
                style = MaterialTheme.typography.headlineSmall.copy(
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Medium,
                ),
                color = colors.labelPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = book.author,
                style = MaterialTheme.typography.bodyMedium,
                color = colors.labelSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "阅读进度: $pctText",
                style = MaterialTheme.typography.bodyMedium,
                color = colors.labelSecondary,
            )
            Spacer(modifier = Modifier.height(2.dp))
            // 极细柔和进度条 + 轻盈继续阅读胶囊
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(3.5.dp)
                    .clip(CircleShape)
                    .background(if (colors.isDark) Color.White.copy(alpha = 0.14f) else Color.White.copy(alpha = 0.78f)),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .fillMaxWidth(book.readingProgress.coerceIn(0.02f, 1f))
                        .clip(CircleShape)
                        .background(colors.accent.copy(alpha = 0.76f)),
                )
            }
            Spacer(modifier = Modifier.height(2.dp))
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(if (colors.isDark) Color.White.copy(alpha = 0.10f) else Color.White.copy(alpha = 0.72f))
                    .padding(horizontal = 10.dp, vertical = 4.dp),
            ) {
                Text(
                    text = if (book.readingProgress > 0.001f) "继续阅读 →" else "开始阅读 →",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    color = colors.labelPrimary,
                )
            }
        }
    }
}

@Composable
private fun EmptyWelcomeHeroCard(
    onImportClick: () -> Unit,
    onSeedSamplesClick: () -> Unit,
) {
    val colors = LuminaThemeAccess.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(IosTokens.CardCornerRadius))
            .background(colors.heroCardSurface)
            .padding(horizontal = 22.dp, vertical = 26.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = "安静开始你的阅读",
            style = MaterialTheme.typography.headlineSmall.copy(fontSize = 19.sp),
            color = colors.labelPrimary,
        )
        Text(
            text = "支持 TXT、EPUB、MOBI、PDF、CBZ、DOCX 等本地文档，导入后自动整理书架与目录。",
            style = MaterialTheme.typography.bodyMedium,
            color = colors.labelSecondary,
        )
        Spacer(modifier = Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            IosPillButton(
                text = "导入本地书籍",
                modifier = Modifier.weight(1f),
                onClick = onImportClick,
            )
            IosPillButton(
                text = "体验示例书库",
                modifier = Modifier.weight(1f),
                containerColor = colors.cardSurface,
                contentColor = colors.labelPrimary,
                onClick = onSeedSamplesClick,
            )
        }
    }
}

@Composable
private fun PastelOrbItem(
    label: String,
    icon: ImageVector,
    bgColor: Color,
    iconColor: Color,
    isActive: Boolean,
    onClick: () -> Unit,
) {
    val colors = LuminaThemeAccess.colors
    Column(
        modifier = Modifier.iosClickable(pressedScale = 0.93f, hapticOnClick = true, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            modifier = Modifier
                .size(58.dp)
                .clip(CircleShape)
                .background(bgColor)
                .then(
                    if (isActive) Modifier.border(1.5.dp, iconColor, CircleShape)
                    else Modifier
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = iconColor,
                modifier = Modifier.size(25.dp),
            )
        }
        Text(
            text = label,
            fontSize = 13.sp,
            fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Normal,
            color = if (isActive) colors.labelPrimary else colors.labelSecondary,
        )
    }
}

@Composable
internal fun SoftCircleButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
) {
    val colors = LuminaThemeAccess.colors
    Box(
        modifier = Modifier
            .size(42.dp)
            .shadow(
                elevation = if (colors.isDark) 0.dp else 3.dp,
                shape = CircleShape,
                ambientColor = Color.Black.copy(alpha = 0.06f),
                spotColor = Color.Black.copy(alpha = 0.08f),
            )
            .clip(CircleShape)
            .background(colors.cardSurface)
            .iosClickable(pressedScale = 0.93f, hapticOnClick = true, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = colors.labelPrimary,
            modifier = Modifier.size(20.dp),
        )
    }
}

@Composable
private fun HomeSheetAction(
    icon: ImageVector,
    title: String,
    subtitle: String = "",
    onClick: () -> Unit,
    tint: Color = LuminaThemeAccess.colors.labelPrimary,
) {
    val colors = LuminaThemeAccess.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .iosClickable(hapticOnClick = true, onClick = onClick)
            .padding(vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(tint.copy(alpha = 0.09f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(19.dp))
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium), color = tint)
            if (subtitle.isNotEmpty()) {
                Text(subtitle, style = MaterialTheme.typography.labelMedium, color = colors.labelSecondary)
            }
        }
    }
}
