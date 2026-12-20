package com.luminareader.feature.library

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.FormatListBulleted
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Image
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
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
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
import com.luminareader.core.designsystem.iosCombinedClickable

/**
 * iOS 极简美学书架主页（LibraryScreen）：
 * - iOS Large Title 随滚动平滑折叠为居中毛玻璃顶栏
 * - 3 列拟真书脊书架 ↔ 杂志风列表一键切换
 * - 自定义分组书架、按最近阅读/进度/导入时间排序
 * - SAF 多文件批量导入 + 全局书名/正文全文搜索
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    viewModel: LibraryViewModel,
    onOpenBook: (BookEntity, Int?, String?) -> Unit,
    onOpenWifiTransfer: () -> Unit = {},
    bottomBarClearanceDp: Int = 92,
) {
    val state by viewModel.uiState.collectAsState()
    val context = LocalContext.current
    val colors = LuminaThemeAccess.colors
    val listState = rememberLazyListState()

    // 滚动折叠状态限定在独立子组件读取，避免滚动动画帧引起整个 300 本书 LazyColumn 重组！
    val isHeaderCollapsed by remember {
        derivedStateOf {
            listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 72
        }
    }

    var showImportSheet by remember { mutableStateOf(false) }
    var showSortSheet by remember { mutableStateOf(false) }
    var showCreateGroupDialog by remember { mutableStateOf(false) }
    var newGroupInput by remember { mutableStateOf("") }
    var manageGroupTarget by remember { mutableStateOf<String?>(null) }
    var renameGroupInput by remember { mutableStateOf("") }
    var menuTargetBook by remember { mutableStateOf<BookEntity?>(null) }
    var moveGroupTargetBook by remember { mutableStateOf<BookEntity?>(null) }
    var editDetailTargetBook by remember { mutableStateOf<BookEntity?>(null) }
    var coverPickerTargetBook by remember { mutableStateOf<BookEntity?>(null) }
    var deleteConfirmBook by remember { mutableStateOf<BookEntity?>(null) }
    var showBatchDeleteConfirm by remember { mutableStateOf(false) }
    var isBatchMode by remember { mutableStateOf(false) }
    var selectedBookIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var showBatchMoveGroupSheet by remember { mutableStateOf(false) }

    val multiImportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris: List<Uri> ->
        if (uris.isNotEmpty()) {
            viewModel.importMultipleUris(uris)
        }
    }

    val folderImportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree(),
    ) { treeUri: Uri? ->
        if (treeUri != null) {
            viewModel.importFromFolderTree(treeUri)
        }
    }

    val coverPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? ->
        val book = coverPickerTargetBook
        coverPickerTargetBook = null
        if (uri != null && book != null) {
            viewModel.updateBookCoverFromUri(book, uri)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.groupedBackground),
    ) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                top = 56.dp, // 为固定顶部毛玻璃操作栏预留净空
                bottom = bottomBarClearanceDp.dp,
            ),
        ) {
            // 1. iOS Large Title 展开区
            item(key = "large_title", contentType = "large_title") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(horizontal = IosTokens.HorizontalPadding)
                        .padding(top = 6.dp, bottom = 12.dp),
                ) {
                    Text(
                        text = "书架",
                        style = MaterialTheme.typography.displaySmall,
                        color = colors.labelPrimary,
                    )
                    Text(
                        text = if (state.totalBookCount == 0) {
                            "支持 14 种本地文档与漫画格式"
                        } else {
                            "共 ${state.totalBookCount} 本藏书 · 当前分组 ${state.selectedGroup}"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.labelSecondary,
                    )
                }
            }

            // 2. iOS 极简搜索框（书名 + 作者 + 正文全文检索）
            item(key = "search_bar") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = IosTokens.HorizontalPadding, vertical = 4.dp),
                ) {
                    IosSearchField(
                        query = state.searchQuery,
                        onQueryChange = viewModel::updateSearchQuery,
                        placeholder = "搜索书名、作者或书籍正文关键词",
                    )
                }
            }

            // 3. 自定义分组书架横向胶囊条
            item(key = "group_chips") {
                LazyRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 12.dp, bottom = if (state.totalBookCount > 0) 8.dp else 14.dp),
                    contentPadding = PaddingValues(horizontal = IosTokens.HorizontalPadding),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(state.allGroups, key = { it }) { group ->
                        val selected = group == state.selectedGroup
                        val isCustomGroup = group != "全部" && group != "默认书架"
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(
                                    if (selected) colors.accent else colors.cardSurface
                                )
                                .border(
                                    width = IosTokens.HairlineWidth,
                                    color = if (selected) Color.Transparent else colors.separator,
                                    shape = CircleShape,
                                )
                                .iosCombinedClickable(
                                    pressedScale = 0.95f,
                                    hapticOnClick = true,
                                    onLongClick = if (isCustomGroup) {
                                        {
                                            manageGroupTarget = group
                                            renameGroupInput = group
                                        }
                                    } else null,
                                ) {
                                    viewModel.selectGroup(group)
                                }
                                .padding(horizontal = 15.dp, vertical = 7.dp),
                        ) {
                            Text(
                                text = group,
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
                                    fontSize = 13.sp,
                                ),
                                color = if (selected) colors.accentOnAccent else colors.labelPrimary,
                            )
                        }
                    }

                    item(key = "add_group_chip") {
                        Row(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(colors.cardSurface)
                                .border(IosTokens.HairlineWidth, colors.separator, CircleShape)
                                .iosClickable(pressedScale = 0.95f) {
                                    newGroupInput = ""
                                    showCreateGroupDialog = true
                                }
                                .padding(horizontal = 13.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CreateNewFolder,
                                contentDescription = "新建分组",
                                tint = colors.labelSecondary,
                                modifier = Modifier.size(14.dp),
                            )
                            Text(
                                text = "新建分组",
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    fontWeight = FontWeight.Normal,
                                    fontSize = 13.sp,
                                ),
                                color = colors.labelSecondary,
                            )
                        }
                    }
                }
            }

            // 3B. 阅读状态快速筛选条（全部 / 在读 / 未读 / 已读完，带实时计数）
            if (state.totalBookCount > 0) {
                item(key = "status_filter_row") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = IosTokens.HorizontalPadding)
                            .padding(bottom = 14.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(colors.heroCardSurface)
                            .padding(3.dp),
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        val tabs = listOf(
                            ShelfStatusFilter.ALL to state.groupBookCount,
                            ShelfStatusFilter.READING to state.readingCount,
                            ShelfStatusFilter.UNREAD to state.unreadCount,
                            ShelfStatusFilter.FINISHED to state.finishedCount,
                        )
                        tabs.forEach { (filter, count) ->
                            val selected = state.selectedStatusFilter == filter
                            val titleText = if (filter == ShelfStatusFilter.ALL) {
                                "${filter.label} $count"
                            } else if (count > 0) {
                                "${filter.label} $count"
                            } else {
                                filter.label
                            }
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(9.dp))
                                    .background(if (selected) colors.cardSurface else Color.Transparent)
                                    .iosClickable(pressedScale = 0.96f, hapticOnClick = true) {
                                        viewModel.selectStatusFilter(filter)
                                    }
                                    .padding(vertical = 6.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = titleText,
                                    fontSize = 12.sp,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (selected) colors.labelPrimary else colors.labelSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }

            // 4. 导入状态提示条
            if (!state.importBannerMessage.isNullOrBlank()) {
                item(key = "import_banner") {
                    IosCard(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = IosTokens.HorizontalPadding)
                            .padding(bottom = 14.dp),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = state.importBannerMessage.orEmpty(),
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.accent,
                                modifier = Modifier.weight(1f),
                            )
                            if (!state.isImporting) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "关闭提示",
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

            // 5. 空书架优雅引导态 vs 书架网格/杂志风列表
            if (state.books.isEmpty()) {
                item(key = "empty_shelf") {
                    EmptyShelfCard(
                        isFiltered = state.searchQuery.isNotBlank() ||
                            state.selectedGroup != "全部" ||
                            state.selectedStatusFilter != ShelfStatusFilter.ALL,
                        onImportClick = { multiImportLauncher.launch(arrayOf("*/*")) },
                        onSeedSamplesClick = viewModel::seedSampleBooks,
                    )
                }
            } else if (state.layoutMode == ShelfLayoutMode.GRID_3_COL) {
                items(
                    items = state.chunkedRows,
                    key = { row -> row.first().id },
                    contentType = { "shelf_grid_row" },
                ) { rowBooks ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = IosTokens.HorizontalPadding)
                            .padding(bottom = 22.dp),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        rowBooks.forEach { book ->
                            val isSelected = book.id in selectedBookIds
                            Box(modifier = Modifier.weight(1f)) {
                                ShelfGridBookItem(
                                    book = book,
                                    onOpenBook = {
                                        if (isBatchMode) {
                                            selectedBookIds = if (isSelected) selectedBookIds - book.id else selectedBookIds + book.id
                                        } else {
                                            onOpenBook(book, null, null)
                                        }
                                    },
                                    onOpenMenu = {
                                        if (isBatchMode) {
                                            selectedBookIds = if (isSelected) selectedBookIds - book.id else selectedBookIds + book.id
                                        } else {
                                            menuTargetBook = book
                                        }
                                    },
                                )
                                if (isBatchMode) {
                                    Icon(
                                        imageVector = Icons.Rounded.CheckCircle,
                                        contentDescription = null,
                                        tint = if (isSelected) colors.positive else Color.White.copy(alpha = 0.72f),
                                        modifier = Modifier
                                            .align(Alignment.TopEnd)
                                            .padding(6.dp)
                                            .size(22.dp)
                                            .clip(CircleShape)
                                            .background(if (isSelected) Color.White else Color.Black.copy(alpha = 0.28f)),
                                    )
                                }
                            }
                        }
                        repeat(3 - rowBooks.size) {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }
            } else {
                items(
                    items = state.books,
                    key = { it.id },
                    contentType = { "shelf_list_item" },
                ) { book ->
                    val isSelected = book.id in selectedBookIds
                    Box {
                        MagazineListBookItem(
                            book = book,
                            onOpenBook = {
                                if (isBatchMode) {
                                    selectedBookIds = if (isSelected) selectedBookIds - book.id else selectedBookIds + book.id
                                } else {
                                    onOpenBook(book, null, null)
                                }
                            },
                            onOpenMenu = {
                                if (isBatchMode) {
                                    selectedBookIds = if (isSelected) selectedBookIds - book.id else selectedBookIds + book.id
                                } else {
                                    menuTargetBook = book
                                }
                            },
                            modifier = Modifier
                                .padding(horizontal = IosTokens.HorizontalPadding)
                                .padding(bottom = 12.dp),
                        )
                        if (isBatchMode) {
                            Icon(
                                imageVector = Icons.Rounded.CheckCircle,
                                contentDescription = null,
                                tint = if (isSelected) colors.positive else colors.labelTertiary,
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(end = IosTokens.HorizontalPadding + 10.dp, top = 10.dp)
                                    .size(22.dp),
                            )
                        }
                    }
                }
            }

            // 6. 全文搜索命中结果区块（当输入 >= 2 字符时展示）
            if (state.searchQuery.trim().length >= 2) {
                item(key = "fulltext_header") {
                    Text(
                        text = if (state.isSearchingFullText) {
                            "正在全文检索书籍正文..."
                        } else {
                            "正文全文匹配 (${state.fullTextHits.size})"
                        },
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = colors.labelSecondary,
                        modifier = Modifier.padding(
                            horizontal = IosTokens.HorizontalPadding,
                            vertical = 10.dp,
                        ),
                    )
                }
                items(
                    items = state.fullTextHits,
                    key = { "${it.book.id}_${it.chapterOrder}_${it.snippet.hashCode()}" },
                ) { hit ->
                    IosCard(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = IosTokens.HorizontalPadding)
                            .padding(bottom = 10.dp)
                            .iosClickable(hapticOnClick = true) {
                                onOpenBook(hit.book, hit.chapterOrder, state.searchQuery.trim())
                            },
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = hit.book.title,
                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = colors.accent,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                Text(
                                    text = hit.chapterTitle,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = colors.labelTertiary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Text(
                                text = hit.snippet,
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.labelPrimary,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }

        // 顶部固定毛玻璃导航栏（独立子组件承载折叠透明度动画，彻底隔离 LazyColumn 滚屏重组）
        LibraryCollapsingTopBar(
            isHeaderCollapsed = isHeaderCollapsed,
            hasBooks = state.books.isNotEmpty(),
            isBatchMode = isBatchMode,
            layoutMode = state.layoutMode,
            onToggleBatchMode = {
                isBatchMode = !isBatchMode
                selectedBookIds = emptySet()
            },
            onToggleLayoutMode = viewModel::toggleLayoutMode,
            onOpenSortSheet = { showSortSheet = true },
            onOpenImportSheet = { showImportSheet = true },
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter),
        )

        // 批量多选模式底部悬浮操作条
        AnimatedVisibility(
            visible = isBatchMode,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(horizontal = 20.dp, vertical = 92.dp),
        ) {
            IosCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "已选 ${selectedBookIds.size} 本",
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = colors.labelPrimary,
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "全选",
                            fontSize = 12.sp,
                            color = colors.labelSecondary,
                            modifier = Modifier
                                .clip(CircleShape)
                                .iosClickable {
                                    selectedBookIds = if (selectedBookIds.size == state.books.size) {
                                        emptySet()
                                    } else {
                                        state.books.map { it.id }.toSet()
                                    }
                                }
                                .padding(horizontal = 6.dp, vertical = 6.dp),
                        )
                        IosPillButton(
                            text = "标已读",
                            enabled = selectedBookIds.isNotEmpty(),
                            containerColor = colors.heroCardSurface,
                            contentColor = colors.positive,
                            onClick = {
                                val targets = state.books.filter { it.id in selectedBookIds }
                                viewModel.markBooksReadStatus(targets, markFinished = true)
                                selectedBookIds = emptySet()
                                isBatchMode = false
                            },
                        )
                        IosPillButton(
                            text = "分组",
                            enabled = selectedBookIds.isNotEmpty(),
                            containerColor = colors.heroCardSurface,
                            contentColor = colors.labelPrimary,
                            onClick = { showBatchMoveGroupSheet = true },
                        )
                        IosPillButton(
                            text = "删除",
                            enabled = selectedBookIds.isNotEmpty(),
                            containerColor = colors.destructive,
                            contentColor = Color.White,
                            onClick = { showBatchDeleteConfirm = true },
                        )
                    }
                }
            }
        }
    }

    // 底部抽屉 1：导入菜单
    if (showImportSheet) {
        ModalBottomSheet(
            onDismissRequest = { showImportSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = Color.Transparent,
            dragHandle = null,
        ) {
            IosBottomSheetContainer(title = "添加书籍到书架") {
                SheetActionRow(
                    icon = Icons.Rounded.FolderOpen,
                    title = "本地文件导入",
                    onClick = {
                        showImportSheet = false
                        multiImportLauncher.launch(arrayOf("*/*"))
                    },
                )
                IosHairlineDivider()
                SheetActionRow(
                    icon = Icons.Rounded.CreateNewFolder,
                    title = "整文件夹扫描导入",
                    onClick = {
                        showImportSheet = false
                        folderImportLauncher.launch(null)
                    },
                )
                IosHairlineDivider()
                SheetActionRow(
                    icon = Icons.Rounded.Wifi,
                    title = "Wi-Fi 双向传书",
                    onClick = {
                        showImportSheet = false
                        onOpenWifiTransfer()
                    },
                )
                IosHairlineDivider()
                SheetActionRow(
                    icon = Icons.Rounded.AutoStories,
                    title = "导入演示书库",
                    onClick = {
                        showImportSheet = false
                        viewModel.seedSampleBooks()
                    },
                )
            }
        }
    }

    // 底部抽屉 2：排序选择
    if (showSortSheet) {
        ModalBottomSheet(
            onDismissRequest = { showSortSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = Color.Transparent,
            dragHandle = null,
        ) {
            IosBottomSheetContainer(title = "书架排序方式") {
                val options = listOf(
                    ShelfSortMode.RECENT_READ to "按最近阅读时间",
                    ShelfSortMode.PROGRESS to "按阅读进度优先",
                    ShelfSortMode.ADDED_TIME to "按导入时间最新",
                )
                options.forEachIndexed { idx, (mode, label) ->
                    val selected = state.sortMode == mode
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .iosClickable(hapticOnClick = true) {
                                viewModel.setSortMode(mode)
                                showSortSheet = false
                            }
                            .padding(vertical = 14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.bodyLarge,
                            color = if (selected) colors.accent else colors.labelPrimary,
                        )
                        if (selected) {
                            Text("✓", color = colors.accent, fontWeight = FontWeight.Bold)
                        }
                    }
                    if (idx < options.lastIndex) IosHairlineDivider()
                }
            }
        }
    }

    // 底部抽屉 3：单书操作菜单（置顶 / 分组 / 删除）
    menuTargetBook?.let { target ->
        ModalBottomSheet(
            onDismissRequest = { menuTargetBook = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = Color.Transparent,
            dragHandle = null,
        ) {
            IosBottomSheetContainer(title = target.title) {
                SheetActionRow(
                    icon = Icons.Rounded.Edit,
                    title = "编辑书籍信息",
                    onClick = {
                        editDetailTargetBook = target
                        menuTargetBook = null
                    },
                )
                IosHairlineDivider()
                SheetActionRow(
                    icon = Icons.Rounded.Image,
                    title = "更换封面图",
                    onClick = {
                        coverPickerTargetBook = target
                        menuTargetBook = null
                        coverPickerLauncher.launch(arrayOf("image/*"))
                    },
                )
                IosHairlineDivider()
                SheetActionRow(
                    icon = Icons.Rounded.PushPin,
                    title = if (target.isPinned) "取消置顶" else "置顶书籍",
                    onClick = {
                        viewModel.togglePin(target)
                        menuTargetBook = null
                    },
                )
                IosHairlineDivider()
                val alreadyFinished = target.isBookFinished()
                SheetActionRow(
                    icon = if (alreadyFinished) Icons.Rounded.Replay else Icons.Rounded.DoneAll,
                    title = if (alreadyFinished) "重置为未读" else "标记为已读完",
                    onClick = {
                        viewModel.markBooksReadStatus(listOf(target), markFinished = !alreadyFinished)
                        menuTargetBook = null
                    },
                )
                IosHairlineDivider()
                SheetActionRow(
                    icon = Icons.Rounded.CreateNewFolder,
                    title = "移动到分组（${target.groupName}）",
                    onClick = {
                        moveGroupTargetBook = target
                        menuTargetBook = null
                    },
                )
                IosHairlineDivider()
                SheetActionRow(
                    icon = Icons.Rounded.Share,
                    title = "分享原书文件",
                    onClick = {
                        shareOriginalBookFile(context, target)
                        menuTargetBook = null
                    },
                )
                IosHairlineDivider()
                SheetActionRow(
                    icon = Icons.Rounded.DeleteOutline,
                    title = "从书架移除",
                    tint = colors.destructive,
                    onClick = {
                        deleteConfirmBook = target
                        menuTargetBook = null
                    },
                )
            }
        }
    }

    // 单本移除防误删二次确认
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

    // 批量删除防误删二次确认
    if (showBatchDeleteConfirm) {
        val count = selectedBookIds.size
        AlertDialog(
            onDismissRequest = { showBatchDeleteConfirm = false },
            title = { Text("确认批量移除 $count 本书籍？") },
            text = { Text("将同步清理所选书籍的目录索引、书签与划线批注，此操作不可撤销。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        val targets = state.books.filter { it.id in selectedBookIds }
                        viewModel.deleteBooks(targets)
                        selectedBookIds = emptySet()
                        isBatchMode = false
                        showBatchDeleteConfirm = false
                    },
                ) {
                    Text("确认移除", color = colors.destructive)
                }
            },
            dismissButton = {
                TextButton(onClick = { showBatchDeleteConfirm = false }) {
                    Text("取消")
                }
            },
        )
    }

    // 底部抽屉 4：移动书籍分组
    moveGroupTargetBook?.let { target ->
        ModalBottomSheet(
            onDismissRequest = { moveGroupTargetBook = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = Color.Transparent,
            dragHandle = null,
        ) {
            IosBottomSheetContainer(title = "移动《${target.title}》到分组") {
                val assignable = state.allGroups.filter { it != "全部" }
                assignable.forEachIndexed { idx, group ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .iosClickable(hapticOnClick = true) {
                                viewModel.moveBookToGroup(target, group)
                                moveGroupTargetBook = null
                            }
                            .padding(vertical = 13.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = group,
                            style = MaterialTheme.typography.bodyLarge,
                            color = if (target.groupName == group) colors.accent else colors.labelPrimary,
                        )
                        if (target.groupName == group) {
                            Text("当前", style = MaterialTheme.typography.labelMedium, color = colors.accent)
                        }
                    }
                    if (idx < assignable.lastIndex) IosHairlineDivider()
                }
            }
        }
    }

    // 底部抽屉 4A：书籍详情与元数据编辑器（Book's Story / Legado 风格）
    editDetailTargetBook?.let { target ->
        var titleDraft by remember(target.id) { mutableStateOf(target.title) }
        var authorDraft by remember(target.id) { mutableStateOf(target.author) }
        var groupDraft by remember(target.id) { mutableStateOf(target.groupName) }
        var descDraft by remember(target.id) { mutableStateOf(target.description) }
        val fileSizeStr = remember(target.fileSizeBytes) {
            when {
                target.fileSizeBytes >= 1024L * 1024L -> String.format(java.util.Locale.US, "%.2f MB", target.fileSizeBytes / (1024f * 1024f))
                target.fileSizeBytes >= 1024L -> "${target.fileSizeBytes / 1024L} KB"
                else -> "${target.fileSizeBytes} B"
            }
        }
        val wordsStr = remember(target.totalWords) {
            if (target.totalWords >= 10_000L) String.format(java.util.Locale.US, "%.1f 万字", target.totalWords / 10_000f)
            else "${target.totalWords} 字"
        }

        ModalBottomSheet(
            onDismissRequest = { editDetailTargetBook = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = Color.Transparent,
            dragHandle = null,
        ) {
            IosBottomSheetContainer(
                title = "书籍详情与编辑",
                trailingAction = {
                    Text(
                        text = "保存",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.accent,
                        modifier = Modifier.iosClickable(hapticOnClick = true) {
                            viewModel.updateBookMetadata(
                                book = target,
                                newTitle = titleDraft,
                                newAuthor = authorDraft,
                                newDescription = descDraft,
                                newGroup = groupDraft,
                            )
                            editDetailTargetBook = null
                        },
                    )
                },
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(colors.heroCardSurface)
                            .padding(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RealisticBookCover(
                            book = target,
                            modifier = Modifier.width(56.dp),
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = "${target.format.displayName} · ${target.encoding} · $fileSizeStr",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                color = colors.labelPrimary,
                            )
                            Text(
                                text = "约 $wordsStr · 进度 ${(target.readingProgress * 100).toInt().coerceIn(0, 100)}%",
                                fontSize = 12.sp,
                                color = colors.labelSecondary,
                            )
                            Text(
                                text = "点击更换封面",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                color = colors.accent,
                                modifier = Modifier.iosClickable(hapticOnClick = true) {
                                    coverPickerTargetBook = target
                                    editDetailTargetBook = null
                                    coverPickerLauncher.launch(arrayOf("image/*"))
                                },
                            )
                        }
                    }

                    OutlinedTextField(
                        value = titleDraft,
                        onValueChange = { titleDraft = it },
                        label = { Text("书名") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = authorDraft,
                            onValueChange = { authorDraft = it },
                            label = { Text("作者") },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedTextField(
                            value = groupDraft,
                            onValueChange = { groupDraft = it },
                            label = { Text("书架分组") },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    OutlinedTextField(
                        value = descDraft,
                        onValueChange = { descDraft = it },
                        label = { Text("内容简介") },
                        maxLines = 3,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }

    // 底部抽屉 4B：批量移动分组
    if (showBatchMoveGroupSheet) {
        ModalBottomSheet(
            onDismissRequest = { showBatchMoveGroupSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = Color.Transparent,
            dragHandle = null,
        ) {
            IosBottomSheetContainer(title = "批量移动 ${selectedBookIds.size} 本书到分组") {
                val assignable = state.allGroups.filter { it != "全部" }
                assignable.forEachIndexed { idx, group ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .iosClickable(hapticOnClick = true) {
                                val targets = state.books.filter { it.id in selectedBookIds }
                                viewModel.moveBooksToGroup(targets, group)
                                selectedBookIds = emptySet()
                                isBatchMode = false
                                showBatchMoveGroupSheet = false
                            }
                            .padding(vertical = 13.dp),
                    ) {
                        Text(group, style = MaterialTheme.typography.bodyLarge, color = colors.labelPrimary)
                    }
                    if (idx < assignable.lastIndex) IosHairlineDivider()
                }
            }
        }
    }

    // 管理自定义分组对话框（长按自定义分组胶囊呼出：重命名 / 删除分组）
    manageGroupTarget?.let { targetGroup ->
        AlertDialog(
            onDismissRequest = { manageGroupTarget = null },
            containerColor = colors.elevatedSurface,
            shape = RoundedCornerShape(IosTokens.CardCornerRadius),
            title = { Text("管理分组「$targetGroup」", color = colors.labelPrimary) },
            text = {
                OutlinedTextField(
                    value = renameGroupInput,
                    onValueChange = { renameGroupInput = it.take(24) },
                    label = { Text("分组名称") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.renameGroup(targetGroup, renameGroupInput)
                        manageGroupTarget = null
                    },
                ) {
                    Text("重命名", color = colors.accent, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(
                        onClick = {
                            viewModel.deleteGroup(targetGroup)
                            manageGroupTarget = null
                        },
                    ) {
                        Text("删除分组", color = colors.destructive)
                    }
                    TextButton(onClick = { manageGroupTarget = null }) {
                        Text("取消", color = colors.labelSecondary)
                    }
                }
            },
        )
    }

    // 新建分组对话框
    if (showCreateGroupDialog) {
        AlertDialog(
            onDismissRequest = { showCreateGroupDialog = false },
            containerColor = colors.elevatedSurface,
            shape = RoundedCornerShape(IosTokens.CardCornerRadius),
            title = { Text("新建书架分组", color = colors.labelPrimary) },
            text = {
                OutlinedTextField(
                    value = newGroupInput,
                    onValueChange = { newGroupInput = it },
                    placeholder = { Text("例如：科幻小说、专业技术、漫画") },
                    singleLine = true,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.createGroup(newGroupInput)
                        showCreateGroupDialog = false
                    }
                ) {
                    Text("创建", color = colors.accent, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showCreateGroupDialog = false }) {
                    Text("取消", color = colors.labelSecondary)
                }
            },
        )
    }
}

@Composable
private fun IosSearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    placeholder: String,
) {
    val colors = LuminaThemeAccess.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(40.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(colors.separator.copy(alpha = if (colors.isDark) 0.22f else 0.11f))
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            imageVector = Icons.Rounded.Search,
            contentDescription = null,
            tint = colors.labelTertiary,
            modifier = Modifier.size(18.dp),
        )
        Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (query.isEmpty()) {
                Text(
                    text = placeholder,
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.labelTertiary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            BasicTextField(
                value = query,
                onValueChange = onQueryChange,
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyMedium.copy(color = colors.labelPrimary),
                cursorBrush = SolidColor(colors.accent),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (query.isNotEmpty()) {
            Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = "清空搜索",
                tint = colors.labelTertiary,
                modifier = Modifier
                    .size(17.dp)
                    .iosClickable { onQueryChange("") },
            )
        }
    }
}

@Composable
private fun LibraryCollapsingTopBar(
    isHeaderCollapsed: Boolean,
    hasBooks: Boolean,
    isBatchMode: Boolean,
    layoutMode: ShelfLayoutMode,
    onToggleBatchMode: () -> Unit,
    onToggleLayoutMode: () -> Unit,
    onOpenSortSheet: () -> Unit,
    onOpenImportSheet: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LuminaThemeAccess.colors
    val collapsedAlpha by animateFloatAsState(
        targetValue = if (isHeaderCollapsed) 1f else 0f,
        label = "largeTitleCollapse",
    )

    Box(modifier = modifier) {
        if (collapsedAlpha > 0.02f) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .graphicsLayer { alpha = collapsedAlpha }
                    .background(colors.groupedBackground.copy(alpha = 0.96f)),
            )
        }
        Column(modifier = Modifier.fillMaxWidth().statusBarsPadding()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .padding(horizontal = 16.dp),
            ) {
                Text(
                    text = "书架",
                    style = MaterialTheme.typography.titleLarge.copy(
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    color = colors.labelPrimary,
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .padding(start = 4.dp)
                        .graphicsLayer { alpha = collapsedAlpha },
                )
                Row(
                    modifier = Modifier.align(Alignment.CenterEnd),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (hasBooks) {
                        HeaderIconButton(
                            icon = Icons.Rounded.Checklist,
                            contentDescription = "批量管理",
                            tint = if (isBatchMode) colors.positive else colors.labelPrimary,
                            onClick = onToggleBatchMode,
                        )
                    }
                    HeaderIconButton(
                        icon = if (layoutMode == ShelfLayoutMode.GRID_3_COL) {
                            Icons.AutoMirrored.Rounded.FormatListBulleted
                        } else {
                            Icons.Rounded.GridView
                        },
                        contentDescription = "切换视图",
                        onClick = onToggleLayoutMode,
                    )
                    HeaderIconButton(
                        icon = Icons.AutoMirrored.Rounded.Sort,
                        contentDescription = "排序方式",
                        onClick = onOpenSortSheet,
                    )
                    HeaderIconButton(
                        icon = Icons.Rounded.Add,
                        contentDescription = "导入书籍",
                        tint = colors.accent,
                        onClick = onOpenImportSheet,
                    )
                }
            }
            AnimatedVisibility(
                visible = isHeaderCollapsed,
                enter = fadeIn(),
                exit = fadeOut(),
            ) {
                IosHairlineDivider()
            }
        }
    }
}

@Composable
private fun HeaderIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    tint: Color = LuminaThemeAccess.colors.labelPrimary,
) {
    Box(
        modifier = Modifier
            .size(34.dp)
            .clip(CircleShape)
            .iosClickable(pressedScale = 0.92f, hapticOnClick = true, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.size(22.dp),
        )
    }
}

@Composable
private fun EmptyShelfCard(
    isFiltered: Boolean,
    onImportClick: () -> Unit,
    onSeedSamplesClick: () -> Unit,
) {
    val colors = LuminaThemeAccess.colors
    IosCard(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = IosTokens.HorizontalPadding, vertical = 12.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.AutoStories,
                contentDescription = null,
                tint = colors.accent,
                modifier = Modifier.size(44.dp),
            )
            Text(
                text = if (isFiltered) "当前筛选下暂无书籍" else "书架还是空的",
                style = MaterialTheme.typography.titleMedium,
                color = colors.labelPrimary,
            )
            Text(
                text = if (isFiltered) {
                    "可以切换分组或清空搜索词，也可以直接导入新书到此分组。"
                } else {
                    "支持批量导入 TXT / EPUB / MOBI / AZW3 / PDF / CBZ / CBR / DOCX / Markdown 等 14 种格式。"
                },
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
                if (!isFiltered) {
                    IosPillButton(
                        text = "体验示例书库",
                        modifier = Modifier.weight(1f),
                        containerColor = colors.heroCardSurface,
                        contentColor = colors.labelPrimary,
                        onClick = onSeedSamplesClick,
                    )
                }
            }
        }
    }
}

@Composable
private fun SheetActionRow(
    icon: ImageVector,
    title: String,
    subtitle: String = "",
    onClick: () -> Unit,
    tint: Color = LuminaThemeAccess.colors.accent,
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
                .background(tint.copy(alpha = 0.12f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(19.dp))
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                color = if (tint == colors.destructive) tint else colors.labelPrimary,
            )
            if (subtitle.isNotEmpty()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.labelSecondary,
                )
            }
        }
    }
}
