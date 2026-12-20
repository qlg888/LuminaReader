package com.luminareader.feature.notes

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.luminareader.LuminaContainer
import com.luminareader.core.database.entity.BookEntity
import com.luminareader.core.database.entity.BookmarkEntity
import com.luminareader.core.database.entity.HighlightEntity
import com.luminareader.core.designsystem.IosCard
import com.luminareader.core.designsystem.IosHairlineDivider
import com.luminareader.core.designsystem.IosSegmentedControl
import com.luminareader.core.designsystem.IosTokens
import com.luminareader.core.designsystem.LuminaThemeAccess
import com.luminareader.core.designsystem.ReaderThemes
import com.luminareader.core.designsystem.iosClickable
import com.luminareader.core.model.HighlightColor
import com.luminareader.core.model.HighlightStyle
import com.luminareader.core.model.ReadingConfig
import com.luminareader.feature.reader.quote.QuoteCardPreviewDialog
import com.luminareader.feature.stats.StatsScreen
import com.luminareader.feature.stats.StatsViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Koodo 风格「笔记」页：
 * - 整合全部书籍的「划线与批注」和「阅读统计与打卡日历」
 * - 支持关键词实时搜索、4 色荧光笔筛选、原地编辑批注/改色与一键导出 Markdown
 */
@Composable
fun NotesScreen(
    container: LuminaContainer,
    statsViewModel: StatsViewModel,
    initialTab: Int = 0,
    onOpenBook: (BookEntity, Int?, String?) -> Unit,
    onOpenBookmark: (BookEntity, Int, Long, String?) -> Unit = { b, ch, _, loc -> onOpenBook(b, ch, loc) },
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val colors = LuminaThemeAccess.colors
    var activeTab by remember(initialTab) { mutableIntStateOf(initialTab.coerceIn(0, 2)) }

    val highlights by container.database.highlightDao().observeAllHighlights()
        .collectAsState(initial = emptyList())
    val allBookmarks by container.database.bookmarkDao().observeAllBookmarks()
        .collectAsState(initial = emptyList())
    val books by container.database.bookDao().observeAllByRecent()
        .collectAsState(initial = emptyList())
    val globalConfig by container.preferencesRepository.globalConfigFlow
        .collectAsState(initial = ReadingConfig())
    val bookById = remember(books) { books.associateBy { it.id } }

    var searchQuery by remember { mutableStateOf("") }
    var bookmarkSearchQuery by remember { mutableStateOf("") }
    var filterColor by remember { mutableStateOf<HighlightColor?>(null) }
    var filterBookId by remember { mutableStateOf<Long?>(null) }
    var editingHighlight by remember { mutableStateOf<HighlightEntity?>(null) }
    var editingBookmark by remember { mutableStateOf<BookmarkEntity?>(null) }
    var quotePreviewTarget by remember { mutableStateOf<Pair<HighlightEntity, BookEntity?>?>(null) }
    var actionNotice by remember { mutableStateOf<String?>(null) }

    // 统计拥有笔记的书籍列表，用于「按书籍筛选」胶囊条
    val notedBooks = remember(highlights, bookById) {
        highlights.groupBy { it.bookId }
            .mapNotNull { (bid, list) ->
                val title = bookById[bid]?.title ?: return@mapNotNull null
                Triple(bid, title, list.size)
            }
            .sortedByDescending { it.third }
    }

    val bookScopedHighlights = remember(highlights, filterBookId) {
        if (filterBookId == null) highlights else highlights.filter { it.bookId == filterBookId }
    }

    val filteredHighlights = remember(bookScopedHighlights, bookById, searchQuery, filterColor) {
        val q = searchQuery.trim()
        bookScopedHighlights.filter { hl ->
            val colorOk = filterColor == null || hl.color == filterColor
            val queryOk = q.isEmpty() ||
                hl.selectedText.contains(q, ignoreCase = true) ||
                hl.note.orEmpty().contains(q, ignoreCase = true) ||
                hl.chapterTitle.contains(q, ignoreCase = true) ||
                bookById[hl.bookId]?.title.orEmpty().contains(q, ignoreCase = true)
            colorOk && queryOk
        }
    }

    val filteredBookmarks = remember(allBookmarks, bookById, bookmarkSearchQuery) {
        val q = bookmarkSearchQuery.trim()
        if (q.isEmpty()) allBookmarks else allBookmarks.filter { bm ->
            bm.chapterTitle.contains(q, ignoreCase = true) ||
                bm.excerpt.contains(q, ignoreCase = true) ||
                bm.note.orEmpty().contains(q, ignoreCase = true) ||
                bookById[bm.bookId]?.title.orEmpty().contains(q, ignoreCase = true)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.groupedBackground)
            .statusBarsPadding(),
    ) {
        // 单行极简头部（有笔记时支持一键导出 Markdown）
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = IosTokens.HorizontalPadding, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "笔记",
                    style = MaterialTheme.typography.displaySmall,
                    color = colors.labelPrimary,
                )
                if (activeTab == 0 && filteredHighlights.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(colors.cardSurface)
                            .iosClickable(pressedScale = 0.94f, hapticOnClick = true) {
                                scope.launch {
                                    NotesMarkdownExporter.exportAndShare(context, filteredHighlights, bookById)
                                }
                            }
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(Icons.Rounded.IosShare, null, tint = colors.labelPrimary, modifier = Modifier.size(14.dp))
                        Text("导出MD", fontSize = 11.sp, color = colors.labelPrimary)
                    }
                }
            }
            Box(modifier = Modifier.fillMaxWidth(0.56f)) {
                IosSegmentedControl(
                    items = listOf("划线", "书签", "统计"),
                    selectedIndex = activeTab,
                    onSelected = { activeTab = it },
                )
            }
        }

        if (activeTab == 2) {
            StatsScreen(
                viewModel = statsViewModel,
                onOpenBook = { book -> onOpenBook(book, null, null) },
                bottomBarClearanceDp = 96,
                embeddedInNotes = true,
            )
        } else if (activeTab == 1) {
            // 全局书签中心：跨书检索、备注编辑与零漂移直达
            if (allBookmarks.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = IosTokens.HorizontalPadding)
                        .padding(bottom = 10.dp)
                        .height(40.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(colors.cardSurface)
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(Icons.Rounded.Search, null, tint = colors.labelTertiary, modifier = Modifier.size(17.dp))
                    Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                        if (bookmarkSearchQuery.isEmpty()) {
                            Text("搜索书名、章节、备注或摘录", fontSize = 13.sp, color = colors.labelTertiary)
                        }
                        BasicTextField(
                            value = bookmarkSearchQuery,
                            onValueChange = { bookmarkSearchQuery = it },
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodyMedium.copy(color = colors.labelPrimary),
                            cursorBrush = SolidColor(colors.accent),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    if (bookmarkSearchQuery.isNotEmpty()) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "清除",
                            tint = colors.labelTertiary,
                            modifier = Modifier.size(16.dp).iosClickable { bookmarkSearchQuery = "" },
                        )
                    }
                }
            }

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = IosTokens.HorizontalPadding,
                    end = IosTokens.HorizontalPadding,
                    top = 4.dp,
                    bottom = 96.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (filteredBookmarks.isEmpty()) {
                    item {
                        IosCard(modifier = Modifier.fillMaxWidth()) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 24.dp, vertical = 48.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.BookmarkBorder,
                                    contentDescription = null,
                                    tint = colors.labelTertiary,
                                    modifier = Modifier.size(36.dp),
                                )
                                Text(
                                    text = if (allBookmarks.isEmpty()) "暂无书签" else "无匹配书签",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = colors.labelPrimary,
                                )
                            }
                        }
                    }
                } else {
                    items(filteredBookmarks, key = { it.id }) { bm ->
                        val book = bookById[bm.bookId]
                        IosCard(
                            modifier = Modifier
                                .fillMaxWidth()
                                .iosClickable(pressedScale = 0.98f, hapticOnClick = true) {
                                    if (book != null) {
                                        val fallbackLocate = if (bm.charOffset <= 0L) {
                                            bm.excerpt.trim().take(18).takeIf { it.length >= 2 }
                                        } else null
                                        onOpenBookmark(book, bm.chapterIndex, bm.charOffset, fallbackLocate)
                                    }
                                },
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(7.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = "${book?.title ?: "已移除书籍"} · ${(bm.progress * 100).toInt()}%",
                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                                        color = colors.labelSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Edit,
                                            contentDescription = "编辑备注",
                                            tint = if (bm.note.isNullOrBlank()) colors.labelTertiary else colors.accent,
                                            modifier = Modifier
                                                .size(16.dp)
                                                .iosClickable(hapticOnClick = true) { editingBookmark = bm },
                                        )
                                        Icon(
                                            imageVector = Icons.Rounded.DeleteOutline,
                                            contentDescription = "删除书签",
                                            tint = colors.labelTertiary,
                                            modifier = Modifier
                                                .size(18.dp)
                                                .iosClickable {
                                                    scope.launch(Dispatchers.IO) {
                                                        container.database.bookmarkDao().deleteById(bm.id)
                                                    }
                                                },
                                        )
                                    }
                                }
                                Text(
                                    text = bm.chapterTitle.ifBlank { "第 ${bm.chapterIndex + 1} 章" },
                                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                                    color = colors.labelPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (!bm.note.isNullOrBlank()) {
                                    Text(
                                        text = bm.note,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = colors.accent,
                                        maxLines = 3,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                if (bm.excerpt.isNotBlank()) {
                                    Text(
                                        text = bm.excerpt,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = colors.labelSecondary,
                                        maxLines = 3,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        } else {
            // 有笔记时展示清爽搜索条 + 4 色荧光笔筛选胶囊
            if (highlights.isNotEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = IosTokens.HorizontalPadding)
                        .padding(bottom = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(40.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(colors.cardSurface)
                            .padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(Icons.Rounded.Search, null, tint = colors.labelTertiary, modifier = Modifier.size(17.dp))
                        Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                            if (searchQuery.isEmpty()) {
                                Text("搜索摘录、批注或书名", fontSize = 13.sp, color = colors.labelTertiary)
                            }
                            BasicTextField(
                                value = searchQuery,
                                onValueChange = { searchQuery = it },
                                singleLine = true,
                                textStyle = MaterialTheme.typography.bodyMedium.copy(color = colors.labelPrimary),
                                cursorBrush = SolidColor(colors.accent),
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        if (searchQuery.isNotEmpty()) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "清除",
                                tint = colors.labelTertiary,
                                modifier = Modifier.size(16.dp).iosClickable { searchQuery = "" },
                            )
                        }
                    }

                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        item(key = "all_colors") {
                            val selected = filterColor == null
                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(if (selected) colors.accent else colors.cardSurface)
                                    .iosClickable(pressedScale = 0.94f, hapticOnClick = true) { filterColor = null }
                                    .padding(horizontal = 12.dp, vertical = 5.dp),
                            ) {
                                Text(
                                    text = "全部 (${bookScopedHighlights.size})",
                                    fontSize = 12.sp,
                                    color = if (selected) colors.accentOnAccent else colors.labelSecondary,
                                )
                            }
                        }
                        items(HighlightColor.entries, key = { it.name }) { hc ->
                            val selected = filterColor == hc
                            val count = bookScopedHighlights.count { it.color == hc }
                            Row(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(if (selected) colors.accent else colors.cardSurface)
                                    .iosClickable(pressedScale = 0.94f, hapticOnClick = true) {
                                        filterColor = if (selected) null else hc
                                    }
                                    .padding(horizontal = 11.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(9.dp)
                                        .clip(CircleShape)
                                        .background(Color(hc.hexArgb).copy(alpha = 1f)),
                                )
                                Text(
                                    text = "${hc.label} $count",
                                    fontSize = 12.sp,
                                    color = if (selected) colors.accentOnAccent else colors.labelSecondary,
                                )
                            }
                        }
                    }

                    // 跨多本书有笔记时展示「按书籍筛选」胶囊条
                    if (notedBooks.size >= 2) {
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            item(key = "all_books_filter") {
                                val selected = filterBookId == null
                                Box(
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .background(if (selected) colors.heroCardSurface else colors.cardSurface)
                                        .border(
                                            IosTokens.HairlineWidth,
                                            if (selected) colors.accent else colors.separator,
                                            CircleShape,
                                        )
                                        .iosClickable(pressedScale = 0.94f, hapticOnClick = true) { filterBookId = null }
                                        .padding(horizontal = 11.dp, vertical = 5.dp),
                                ) {
                                    Text(
                                        text = "全部书籍",
                                        fontSize = 11.sp,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                        color = if (selected) colors.labelPrimary else colors.labelSecondary,
                                    )
                                }
                            }
                            items(notedBooks, key = { it.first }) { (bid, title, cnt) ->
                                val selected = filterBookId == bid
                                Box(
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .background(if (selected) colors.heroCardSurface else colors.cardSurface)
                                        .border(
                                            IosTokens.HairlineWidth,
                                            if (selected) colors.accent else colors.separator,
                                            CircleShape,
                                        )
                                        .iosClickable(pressedScale = 0.94f, hapticOnClick = true) {
                                            filterBookId = if (selected) null else bid
                                        }
                                        .padding(horizontal = 11.dp, vertical = 5.dp),
                                ) {
                                    Text(
                                        text = "${title.take(10)} ($cnt)",
                                        fontSize = 11.sp,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                        color = if (selected) colors.labelPrimary else colors.labelSecondary,
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                    }

                    if (!actionNotice.isNullOrBlank()) {
                        Text(
                            text = actionNotice.orEmpty(),
                            fontSize = 12.sp,
                            color = colors.positive,
                        )
                    }
                }
            }

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = IosTokens.HorizontalPadding,
                    end = IosTokens.HorizontalPadding,
                    top = 4.dp,
                    bottom = 96.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                if (filteredHighlights.isEmpty()) {
                    item {
                        IosCard(modifier = Modifier.fillMaxWidth()) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 24.dp, vertical = 48.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.BookmarkBorder,
                                    contentDescription = null,
                                    tint = colors.labelTertiary,
                                    modifier = Modifier.size(38.dp),
                                )
                                Text(
                                    text = if (highlights.isEmpty()) "暂无划线与批注" else "无匹配结果",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = colors.labelPrimary,
                                )
                            }
                        }
                    }
                } else {
                    items(filteredHighlights, key = { it.id }) { hl ->
                        val book = bookById[hl.bookId]
                        IosCard(
                            modifier = Modifier
                                .fillMaxWidth()
                                .iosClickable(pressedScale = 0.98f, hapticOnClick = true) {
                                    if (book != null) onOpenBook(book, hl.chapterIndex, hl.selectedText.take(24))
                                },
                        ) {
                            Column(
                                modifier = Modifier.padding(18.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.weight(1f),
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(9.dp)
                                                .clip(CircleShape)
                                                .background(Color(hl.color.hexArgb).copy(alpha = 1f)),
                                        )
                                        Text(
                                            text = book?.title ?: "已移除书籍",
                                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                                            color = colors.labelSecondary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.ContentCopy,
                                            contentDescription = "复制摘录",
                                            tint = colors.labelTertiary,
                                            modifier = Modifier
                                                .size(16.dp)
                                                .iosClickable(hapticOnClick = true) {
                                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                                    val textToCopy = buildString {
                                                        append(hl.selectedText)
                                                        if (!hl.note.isNullOrBlank()) append("\n—— 批注：${hl.note}")
                                                        if (book != null) append("\n《${book.title}》")
                                                    }
                                                    cm?.setPrimaryClip(ClipData.newPlainText("Lumina Quote", textToCopy))
                                                    scope.launch {
                                                        actionNotice = "已复制摘录到剪贴板 ✓"
                                                        delay(1_800L)
                                                        actionNotice = null
                                                    }
                                                },
                                        )
                                        Icon(
                                            imageVector = Icons.Rounded.PhotoLibrary,
                                            contentDescription = "生成金句长图",
                                            tint = colors.labelTertiary,
                                            modifier = Modifier
                                                .size(17.dp)
                                                .iosClickable(hapticOnClick = true) {
                                                    quotePreviewTarget = hl to book
                                                },
                                        )
                                        Icon(
                                            imageVector = Icons.Rounded.Edit,
                                            contentDescription = "编辑批注",
                                            tint = colors.labelTertiary,
                                            modifier = Modifier
                                                .size(17.dp)
                                                .iosClickable(hapticOnClick = true) { editingHighlight = hl },
                                        )
                                        Icon(
                                            imageVector = Icons.Rounded.DeleteOutline,
                                            contentDescription = "删除",
                                            tint = colors.labelTertiary,
                                            modifier = Modifier
                                                .size(18.dp)
                                                .iosClickable {
                                                    scope.launch(Dispatchers.IO) {
                                                        container.database.highlightDao().deleteById(hl.id)
                                                    }
                                                },
                                        )
                                    }
                                }

                                Text(
                                    text = hl.selectedText,
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = colors.labelPrimary,
                                    maxLines = 5,
                                    overflow = TextOverflow.Ellipsis,
                                )

                                if (!hl.note.isNullOrBlank()) {
                                    IosHairlineDivider()
                                    Text(
                                        text = hl.note,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = colors.labelSecondary,
                                    )
                                }

                                Text(
                                    text = "${hl.chapterTitle} · ${hl.style.label}",
                                    fontSize = 11.sp,
                                    color = colors.labelTertiary,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    // 原地编辑批注、修改荧光色与划线样式弹窗
    editingHighlight?.let { target ->
        var noteDraft by remember(target.id) { mutableStateOf(target.note.orEmpty()) }
        var colorDraft by remember(target.id) { mutableStateOf(target.color) }
        var styleDraft by remember(target.id) { mutableStateOf(target.style) }

        AlertDialog(
            onDismissRequest = { editingHighlight = null },
            title = { Text("编辑划线与批注") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = target.selectedText,
                        fontSize = 13.sp,
                        color = colors.labelSecondary,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        HighlightColor.entries.forEach { hc ->
                            val selected = colorDraft == hc
                            Box(
                                modifier = Modifier
                                    .size(26.dp)
                                    .clip(CircleShape)
                                    .background(Color(hc.hexArgb).copy(alpha = 1f))
                                    .border(
                                        width = if (selected) 2.5.dp else 0.5.dp,
                                        color = if (selected) colors.labelPrimary else Color.Transparent,
                                        shape = CircleShape,
                                    )
                                    .iosClickable(pressedScale = 0.9f) { colorDraft = hc },
                            )
                        }
                    }
                    IosSegmentedControl(
                        items = HighlightStyle.entries.map { it.label },
                        selectedIndex = HighlightStyle.entries.indexOf(styleDraft),
                        onSelected = { idx -> styleDraft = HighlightStyle.entries[idx] },
                    )
                    OutlinedTextField(
                        value = noteDraft,
                        onValueChange = { noteDraft = it },
                        label = { Text("个人想法 / 批注") },
                        maxLines = 4,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        scope.launch(Dispatchers.IO) {
                            container.database.highlightDao().update(
                                target.copy(
                                    note = noteDraft.trim().takeIf { it.isNotEmpty() },
                                    color = colorDraft,
                                    style = styleDraft,
                                )
                            )
                        }
                        editingHighlight = null
                    },
                ) {
                    Text("保存")
                }
            },
            dismissButton = {
                TextButton(onClick = { editingHighlight = null }) {
                    Text("取消")
                }
            },
        )
    }

    // 全局书签备注编辑弹窗
    editingBookmark?.let { target ->
        var bmNoteDraft by remember(target.id) { mutableStateOf(target.note.orEmpty()) }
        AlertDialog(
            onDismissRequest = { editingBookmark = null },
            containerColor = colors.elevatedSurface,
            shape = RoundedCornerShape(IosTokens.CardCornerRadius),
            title = { Text("书签备注", color = colors.labelPrimary) },
            text = {
                OutlinedTextField(
                    value = bmNoteDraft,
                    onValueChange = { bmNoteDraft = it.take(120) },
                    placeholder = { Text("添加备注...") },
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        scope.launch(Dispatchers.IO) {
                            container.database.bookmarkDao().updateNote(
                                target.id,
                                bmNoteDraft.trim().takeIf { it.isNotEmpty() },
                            )
                        }
                        editingBookmark = null
                    },
                ) {
                    Text("保存", color = colors.accent, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { editingBookmark = null }) {
                    Text("取消", color = colors.labelSecondary)
                }
            },
        )
    }

    quotePreviewTarget?.let { (hl, book) ->
        QuoteCardPreviewDialog(
            quoteText = hl.selectedText,
            noteText = hl.note,
            bookTitle = book?.title ?: "Lumina 墨韵",
            author = book?.author.orEmpty(),
            chapterTitle = hl.chapterTitle,
            palette = ReaderThemes.resolve(globalConfig),
            onResultToast = { msg ->
                scope.launch {
                    actionNotice = msg
                    delay(2_000L)
                    if (actionNotice == msg) actionNotice = null
                }
            },
            onDismiss = { quotePreviewTarget = null },
        )
    }
}
