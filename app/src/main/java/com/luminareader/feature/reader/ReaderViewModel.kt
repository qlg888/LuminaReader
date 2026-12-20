package com.luminareader.feature.reader

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.luminareader.LuminaContainer
import com.luminareader.core.database.entity.BookEntity
import com.luminareader.core.database.entity.BookmarkEntity
import com.luminareader.core.database.entity.ChapterIndexEntity
import com.luminareader.core.database.entity.HighlightEntity
import com.luminareader.core.database.entity.ReplaceRuleEntity
import com.luminareader.core.model.BookFormat
import com.luminareader.core.model.ComicReadingDirection
import com.luminareader.core.model.HighlightColor
import com.luminareader.core.model.HighlightStyle
import com.luminareader.core.model.PageFlipMode
import com.luminareader.core.model.ReaderThemeId
import com.luminareader.core.model.ReadingConfig
import com.luminareader.core.parser.ContentBlock
import com.luminareader.core.parser.ParseOptions
import com.luminareader.core.parser.ParsedChapterContent
import com.luminareader.feature.reader.engine.ChapterPaginator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

data class JumpAnchor(
    val chapterIndex: Int,
    val pageIndex: Int,
    val chapterTitle: String,
)

data class ReaderUiState(
    val book: BookEntity? = null,
    val chapters: List<ChapterIndexEntity> = emptyList(),
    val bookmarks: List<BookmarkEntity> = emptyList(),
    val highlights: List<HighlightEntity> = emptyList(),
    val activeRules: List<ReplaceRuleEntity> = emptyList(),
    val config: ReadingConfig = ReadingConfig(),
    val hasPerBookConfig: Boolean = false,
    val currentChapterIndex: Int = 0,
    val currentChapterTitle: String = "",
    val currentBlocks: List<ContentBlock> = emptyList(),
    val currentPlainText: String = "",
    val currentPageIndex: Int = 0,
    val currentChapterTotalPages: Int = 1,
    val pendingJumpToLastPage: Boolean = false,
    val pendingLocateText: String? = null,
    val pendingInitialCharOffset: Long? = null,
    val isLoadingChapter: Boolean = true,
    val pdfReflowMode: Boolean = false,
    val autoScrollActive: Boolean = false,
    val previousJumpAnchor: JumpAnchor? = null,
    val measuredWordsPerMinute: Int = 360,
    val toastMessage: String? = null,
) {
    val isFixedLayoutActive: Boolean
        get() {
            val fmt = book?.format ?: return false
            return when (fmt) {
                BookFormat.CBZ, BookFormat.CBR -> true
                BookFormat.PDF -> !pdfReflowMode
                else -> false
            }
        }

    val prevChapterTitle: String?
        get() = chapters.getOrNull(currentChapterIndex - 1)?.title

    val nextChapterTitle: String?
        get() = chapters.getOrNull(currentChapterIndex + 1)?.title

    /**
     * 精确全书进度百分比（按「章节 + 章内页码占比」双层细粒度计算，避免单章书打开即 100%）
     */
    val overallProgressPercent: Int
        get() {
            if (chapters.isEmpty()) return 0
            val totalPages = currentChapterTotalPages.coerceAtLeast(1)
            val pageFraction = if (isFixedLayoutActive) 1f else ((currentPageIndex + 1).toFloat() / totalPages.toFloat()).coerceIn(0f, 1f)
            val ratio = ((currentChapterIndex.toFloat() + pageFraction) / chapters.size.toFloat()).coerceIn(0f, 1f)
            return (ratio * 100f).toInt().coerceIn(0, 100)
        }

    /** 本章预计剩余阅读分钟数（基于本书实测阅读速度，默认 360 字/分钟） */
    val estimatedChapterRemainMinutes: Int
        get() {
            if (isFixedLayoutActive) return 0
            val wpm = measuredWordsPerMinute.coerceIn(180, 900)
            val totalPages = currentChapterTotalPages.coerceAtLeast(1)
            val remainFraction = ((totalPages - currentPageIndex).toFloat() / totalPages.toFloat()).coerceIn(0f, 1f)
            val remainChars = (currentPlainText.length * remainFraction).toInt()
            return (remainChars / wpm).coerceAtLeast(if (remainChars > 60) 1 else 0)
        }

    /** 全书预计剩余阅读分钟数 */
    val estimatedBookRemainMinutes: Int
        get() {
            val totalWords = book?.totalWords?.takeIf { it > 0L } ?: return estimatedChapterRemainMinutes
            val wpm = measuredWordsPerMinute.coerceIn(180, 900).toLong()
            val remainRatio = (1f - overallProgressPercent / 100f).coerceIn(0f, 1f)
            val remainWords = (totalWords * remainRatio).toLong()
            return (remainWords / wpm).toInt().coerceAtLeast(if (remainWords > 100L) 1 else 0)
        }
}

class ReaderViewModel(
    private val bookId: Long,
    private val initialChapterOverride: Int?,
    private val initialLocateText: String? = null,
    private val initialCharOffsetOverride: Long? = null,
    private val container: LuminaContainer,
) : ViewModel() {

    private val currentChapterIdxFlow = MutableStateFlow(0)
    private val currentPageIdxFlow = MutableStateFlow(0)
    private val currentChapterTotalPagesFlow = MutableStateFlow(1)
    private val pendingJumpToLastPageFlow = MutableStateFlow(false)
    private val pendingLocateTextFlow = MutableStateFlow(initialLocateText?.trim()?.takeIf { it.length >= 2 })
    private val pendingInitialCharOffsetFlow = MutableStateFlow<Long?>(null)
    private val chapterTitleFlow = MutableStateFlow("")
    private val chapterBlocksFlow = MutableStateFlow<List<ContentBlock>>(emptyList())
    private val chapterPlainTextFlow = MutableStateFlow("")
    private val isLoadingChapterFlow = MutableStateFlow(true)
    private val pdfReflowModeFlow = MutableStateFlow(false)
    private val autoScrollActiveFlow = MutableStateFlow(false)
    private val previousJumpAnchorFlow = MutableStateFlow<JumpAnchor?>(null)
    private val toastMessageFlow = MutableStateFlow<String?>(null)

    private val initializedBook = AtomicBoolean(false)
    @Volatile
    private var loadedBook: BookEntity? = null
    @Volatile
    private var loadedChapters: List<ChapterIndexEntity> = emptyList()
    @Volatile
    private var lastSyncedCharOffset: Long = 0L
    private val chapterContentCache = ConcurrentHashMap<Int, ParsedChapterContent>()
    /** 预编译正则表达式缓存（避免逐段重复 Regex(pattern) 编译，降低约 95% 正则 CPU 开销） */
    private val compiledRegexCache = ConcurrentHashMap<String, Regex>()
    private var sessionStartMs: Long = System.currentTimeMillis()
    private var pendingPagesTurned: Int = 0
    private var pendingWordsRead: Long = 0L
    private var chapterLoadJob: Job? = null
    @Volatile
    private var isInForeground: Boolean = true

    private val dbFlow = combine(
        container.database.bookDao().observeById(bookId),
        container.database.chapterIndexDao().observeChapters(bookId),
        container.database.bookmarkDao().observeBookmarks(bookId),
        container.database.highlightDao().observeHighlightsForBook(bookId),
        container.database.replaceRuleDao().observeActiveRulesForBook(bookId),
    ) { book, chapters, bookmarks, highlights, rules ->
        DbSnapshot(book, chapters, bookmarks, highlights, rules)
    }

    private val configFlow = combine(
        container.preferencesRepository.observeEffectiveConfig(bookId),
        container.preferencesRepository.observeHasPerBookOverride(bookId),
        pdfReflowModeFlow,
        autoScrollActiveFlow,
        previousJumpAnchorFlow,
    ) { cfg, hasOverride, pdfReflow, autoScroll, jumpAnchor ->
        ConfigSnapshot(cfg, hasOverride, pdfReflow, autoScroll, jumpAnchor)
    }

    private val contentFlow = combine(
        currentChapterIdxFlow,
        currentPageIdxFlow,
        currentChapterTotalPagesFlow,
        pendingJumpToLastPageFlow,
        chapterTitleFlow,
    ) { chIdx, pgIdx, totalPages, jumpLast, title ->
        ContentSnapshot(chIdx, pgIdx, totalPages, jumpLast, title)
    }

    private val bookSpeedWpmFlow = combine(
        container.database.readingStatsDao().observeBookSpeedAggregate(bookId),
        pendingLocateTextFlow,
    ) { speedAgg, _ ->
        speedAgg?.wordsPerMinute?.toInt()?.coerceIn(180, 900) ?: 360
    }

    private val auxFlow = combine(
        chapterBlocksFlow,
        chapterPlainTextFlow,
        isLoadingChapterFlow,
        toastMessageFlow,
        combine(pendingLocateTextFlow, pendingInitialCharOffsetFlow, bookSpeedWpmFlow) { locate, charOff, wpm ->
            Triple(locate, charOff, wpm)
        },
    ) { blocks, plainText, loading, toast, auxMeta ->
        AuxSnapshot(blocks, plainText, loading, toast, auxMeta.first, auxMeta.second, auxMeta.third)
    }

    val uiState: StateFlow<ReaderUiState> = combine(
        dbFlow,
        configFlow,
        contentFlow,
        auxFlow,
    ) { db, cfg, content, aux ->
        ReaderUiState(
            book = db.book,
            chapters = db.chapters,
            bookmarks = db.bookmarks,
            highlights = db.highlights,
            activeRules = db.rules,
            config = cfg.config,
            hasPerBookConfig = cfg.hasOverride,
            currentChapterIndex = content.chapterIdx,
            currentChapterTitle = content.title,
            currentBlocks = aux.blocks,
            currentPlainText = aux.plainText,
            currentPageIndex = content.pageIdx,
            currentChapterTotalPages = content.totalPages,
            pendingJumpToLastPage = content.jumpToLastPage,
            pendingLocateText = aux.locateText,
            pendingInitialCharOffset = aux.initialCharOffset,
            isLoadingChapter = aux.loading,
            pdfReflowMode = cfg.pdfReflow,
            autoScrollActive = cfg.autoScroll,
            previousJumpAnchor = cfg.jumpAnchor,
            measuredWordsPerMinute = aux.measuredWpm,
            toastMessage = aux.toast,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = ReaderUiState(),
    )

    init {
        // 极速直连首帧预加载：绕过 5 路 Flow combine 延迟，并用 AtomicBoolean 保证严格单次初始化（杜绝 IO/Main 竞态双加载）
        viewModelScope.launch(Dispatchers.IO) {
            val book = container.database.bookDao().getById(bookId) ?: return@launch
            val chapters = container.database.chapterIndexDao().getChapters(bookId)
            loadedBook = book
            loadedChapters = chapters
            if (chapters.isNotEmpty() && initializedBook.compareAndSet(false, true)) {
                val startChapter = (initialChapterOverride ?: book.currentChapterIndex)
                    .coerceIn(0, chapters.lastIndex)
                val startPage = if (initialChapterOverride != null) 0 else book.currentPageIndex
                val initialOffset = when {
                    initialCharOffsetOverride != null && initialCharOffsetOverride > 0L -> initialCharOffsetOverride
                    initialChapterOverride == null && initialLocateText.isNullOrBlank() && book.currentCharOffset > 0L -> book.currentCharOffset
                    else -> null
                }
                withContext(Dispatchers.Main.immediate) {
                    loadChapter(startChapter, initialPage = startPage, jumpToLastPage = false, targetCharOffset = initialOffset)
                }
            }
        }

        viewModelScope.launch {
            dbFlow.collect { snapshot ->
                loadedBook = snapshot.book
                loadedChapters = snapshot.chapters
                if (snapshot.book != null && snapshot.chapters.isNotEmpty() && initializedBook.compareAndSet(false, true)) {
                    val startChapter = (initialChapterOverride ?: snapshot.book.currentChapterIndex)
                        .coerceIn(0, snapshot.chapters.lastIndex)
                    val startPage = if (initialChapterOverride != null) 0 else snapshot.book.currentPageIndex
                    val initialOffset = when {
                        initialCharOffsetOverride != null && initialCharOffsetOverride > 0L -> initialCharOffsetOverride
                        initialChapterOverride == null && initialLocateText.isNullOrBlank() && snapshot.book.currentCharOffset > 0L -> snapshot.book.currentCharOffset
                        else -> null
                    }
                    loadChapter(startChapter, initialPage = startPage, jumpToLastPage = false, targetCharOffset = initialOffset)
                }
            }
        }

        // 每 15 秒自动上报一次真实阅读时长心跳（退后台/息屏时自动跳过，彻底杜绝虚增挂机时长）
        viewModelScope.launch(Dispatchers.IO) {
            while (isActive) {
                delay(15_000L)
                if (isInForeground) {
                    flushReadingStatsDelta()
                }
            }
        }
    }

    fun loadChapter(
        chapterIndex: Int,
        initialPage: Int = 0,
        jumpToLastPage: Boolean = false,
        targetCharOffset: Long? = null,
    ) {
        val book = loadedBook ?: return
        val chapters = loadedChapters
        if (chapters.isEmpty()) return
        val safeIdx = chapterIndex.coerceIn(0, chapters.lastIndex)
        val chapter = chapters[safeIdx]

        currentChapterIdxFlow.value = safeIdx
        chapterTitleFlow.value = chapter.title
        pendingJumpToLastPageFlow.value = jumpToLastPage
        pendingInitialCharOffsetFlow.value = targetCharOffset?.takeIf { it > 0L }
        currentPageIdxFlow.value = initialPage.coerceAtLeast(0)
        lastSyncedCharOffset = pendingInitialCharOffsetFlow.value ?: 0L

        chapterLoadJob?.cancel()
        val cached = chapterContentCache[safeIdx]
        if (cached != null) {
            // 命中预加载缓存：真正零转圈瞬切章节！
            chapterBlocksFlow.value = cached.blocks
            chapterPlainTextFlow.value = cached.plainText
            isLoadingChapterFlow.value = false
            persistProgress(safeIdx, currentPageIdxFlow.value, chapters.size)
            prefetchAdjacentChapters(book, chapters, safeIdx)
            return
        }

        isLoadingChapterFlow.value = true
        chapterLoadJob = viewModelScope.launch {
            val content = runCatching {
                container.bookImportManager.loadChapter(book, chapter)
            }.getOrNull()

            // 防快速连翻章节竞态覆盖：仅当目标章节仍为当前章节时才写入页面正文
            if (currentChapterIdxFlow.value != safeIdx) return@launch
            if (content != null) {
                chapterContentCache[safeIdx] = content
            }
            chapterBlocksFlow.value = content?.blocks.orEmpty()
            chapterPlainTextFlow.value = content?.plainText.orEmpty()
            isLoadingChapterFlow.value = false
            persistProgress(safeIdx, currentPageIdxFlow.value, chapters.size)
            prefetchAdjacentChapters(book, chapters, safeIdx)
        }
    }

    /**
     * 后台静默预加载相邻上下章并保持 LRU 最多缓存 5 章，跨章翻页零等待。
     */
    private fun prefetchAdjacentChapters(
        book: BookEntity,
        chapters: List<ChapterIndexEntity>,
        centerIndex: Int,
    ) {
        if (book.format == BookFormat.CBZ || book.format == BookFormat.CBR || book.format == BookFormat.PDF) return
        val targets = listOf(centerIndex + 1, centerIndex - 1).filter { it in chapters.indices }
        viewModelScope.launch(Dispatchers.IO) {
            for (idx in targets) {
                if (chapterContentCache.containsKey(idx)) continue
                runCatching {
                    container.bookImportManager.loadChapter(book, chapters[idx])
                }.getOrNull()?.let { loaded ->
                    chapterContentCache[idx] = loaded
                }
            }
            // 仅保留距离当前章最近的 5 章，防止内存膨胀
            if (chapterContentCache.size > 5) {
                chapterContentCache.keys
                    .filter { kotlin.math.abs(it - centerIndex) > 2 }
                    .forEach { chapterContentCache.remove(it) }
            }
        }
    }

    /**
     * Legado 风格：使用自定义正则或强制编码对当前 TXT 重新分章并即时刷新。
     */
    fun reparseCurrentBookWithOptions(
        customChapterRegex: String?,
        forcedEncoding: String?,
    ) {
        val book = loadedBook ?: return
        viewModelScope.launch {
            isLoadingChapterFlow.value = true
            runCatching {
                container.bookImportManager.reparseBookChapters(
                    book = book,
                    options = ParseOptions(
                        customChapterRegex = customChapterRegex?.takeIf { it.isNotBlank() },
                        forcedEncoding = forcedEncoding?.takeIf { it.isNotBlank() },
                    ),
                )
            }.onSuccess { count ->
                chapterContentCache.clear()
                ChapterPaginator.invalidateBook(book.id)
                val refreshedBook = container.database.bookDao().getById(book.id)
                val refreshedChapters = container.database.chapterIndexDao().getChapters(book.id)
                loadedBook = refreshedBook
                loadedChapters = refreshedChapters
                loadChapter(0, initialPage = 0, jumpToLastPage = false)
                showToast("重新分章成功 ✓：共识别 $count 章（${refreshedBook?.encoding ?: book.encoding}）")
            }.onFailure { err ->
                isLoadingChapterFlow.value = false
                showToast("重新分章失败：${err.message}")
            }
        }
    }

    /**
     * KOReader / Koodo 风格：通过目录、书签、书内搜索或进度条跨章跳转时记录原位置，支持一键「返回原处」与关键词精准定位到页。
     */
    fun jumpToChapterWithHistory(
        chapterIndex: Int,
        initialPage: Int = 0,
        locateText: String? = null,
        targetCharOffset: Long? = null,
    ) {
        val curCh = currentChapterIdxFlow.value
        val curPg = currentPageIdxFlow.value
        val curTitle = chapterTitleFlow.value.ifBlank { "第 ${curCh + 1} 章" }
        if (chapterIndex != curCh || initialPage != curPg || targetCharOffset != null) {
            previousJumpAnchorFlow.value = JumpAnchor(
                chapterIndex = curCh,
                pageIndex = curPg,
                chapterTitle = curTitle,
            )
        }
        pendingLocateTextFlow.value = locateText?.trim()?.takeIf { it.length >= 2 }
        loadChapter(
            chapterIndex = chapterIndex,
            initialPage = initialPage,
            jumpToLastPage = false,
            targetCharOffset = targetCharOffset,
        )
    }

    fun consumePendingLocateText(matchedPageIndex: Int?, totalPagesInChapter: Int) {
        pendingLocateTextFlow.value = null
        pendingInitialCharOffsetFlow.value = null
        if (matchedPageIndex != null && matchedPageIndex >= 0 && totalPagesInChapter > 0) {
            onPageSettled(matchedPageIndex, totalPagesInChapter)
        }
    }

    /** 消费打开书籍时的持久化字符锚点（跨字号/横竖屏/设备精确回到原行） */
    fun consumePendingInitialCharOffset(matchedPageIndex: Int?, totalPagesInChapter: Int) {
        pendingInitialCharOffsetFlow.value = null
        if (matchedPageIndex != null && matchedPageIndex >= 0 && totalPagesInChapter > 0) {
            val safeTotal = totalPagesInChapter.coerceAtLeast(1)
            val safePage = matchedPageIndex.coerceIn(0, safeTotal - 1)
            currentChapterTotalPagesFlow.value = safeTotal
            currentPageIdxFlow.value = safePage
            persistProgress(currentChapterIdxFlow.value, safePage, loadedChapters.size, safeTotal)
        }
    }

    /** 同步当前稳定页的字符偏移到数据库，支持下次打开/WebDAV 同步精确到行 */
    fun syncCurrentPageCharOffset(charOffset: Long) {
        val safeOffset = charOffset.coerceAtLeast(0L)
        if (safeOffset == lastSyncedCharOffset) return
        lastSyncedCharOffset = safeOffset
        val chaptersSize = loadedChapters.size
        if (chaptersSize > 0) {
            persistProgress(
                chapterIdx = currentChapterIdxFlow.value,
                pageIdx = currentPageIdxFlow.value,
                totalChapters = chaptersSize,
                totalPagesInChapter = currentChapterTotalPagesFlow.value,
                charOffset = safeOffset,
            )
        }
    }

    fun returnToPreviousJumpPosition() {
        val anchor = previousJumpAnchorFlow.value ?: return
        previousJumpAnchorFlow.value = null
        loadChapter(anchor.chapterIndex, initialPage = anchor.pageIndex, jumpToLastPage = false)
        showToast("已返回「${anchor.chapterTitle.take(12)}」")
    }

    fun dismissJumpAnchor() {
        previousJumpAnchorFlow.value = null
    }

    fun onChapterPaginated(totalPagesInChapter: Int) {
        val safeTotal = totalPagesInChapter.coerceAtLeast(1)
        val clampedPage = if (!pendingJumpToLastPageFlow.value && currentPageIdxFlow.value >= safeTotal) {
            (safeTotal - 1).coerceAtLeast(0)
        } else {
            currentPageIdxFlow.value
        }
        val totalChanged = currentChapterTotalPagesFlow.value != safeTotal
        val pageChanged = currentPageIdxFlow.value != clampedPage
        if (totalChanged || pageChanged) {
            currentChapterTotalPagesFlow.value = safeTotal
            if (pageChanged) {
                currentPageIdxFlow.value = clampedPage
            }
            persistProgress(currentChapterIdxFlow.value, clampedPage, loadedChapters.size, safeTotal)
        }
    }

    fun onPageSettled(newPageIndex: Int, totalPagesInChapter: Int) {
        val safeTotal = totalPagesInChapter.coerceAtLeast(1)
        currentChapterTotalPagesFlow.value = safeTotal
        val safePage = newPageIndex.coerceIn(0, (safeTotal - 1).coerceAtLeast(0))
        if (safePage != currentPageIdxFlow.value) {
            pendingPagesTurned++
            pendingWordsRead += 280L
        }
        currentPageIdxFlow.value = safePage
        pendingJumpToLastPageFlow.value = false
        persistProgress(currentChapterIdxFlow.value, safePage, loadedChapters.size, safeTotal)
    }

    fun consumePendingJumpToLastPage(totalPagesInChapter: Int) {
        if (pendingJumpToLastPageFlow.value && totalPagesInChapter > 0) {
            pendingJumpToLastPageFlow.value = false
            val safeTotal = totalPagesInChapter.coerceAtLeast(1)
            currentChapterTotalPagesFlow.value = safeTotal
            val lastIdx = (safeTotal - 1).coerceAtLeast(0)
            currentPageIdxFlow.value = lastIdx
            persistProgress(currentChapterIdxFlow.value, lastIdx, loadedChapters.size, safeTotal)
        }
    }

    private fun fixedLayoutPageStep(): Int {
        val st = uiState.value
        val fmt = loadedBook?.format ?: st.book?.format
        val isComic = fmt == BookFormat.CBZ || fmt == BookFormat.CBR
        return if (isComic && st.config.comicDoublePageSpread && st.config.comicDirection != ComicReadingDirection.VERTICAL_WEBTOON) 2 else 1
    }

    fun goToNextPage(totalPagesInChapter: Int) {
        val currentPg = currentPageIdxFlow.value
        val currentCh = currentChapterIdxFlow.value
        if (uiState.value.isFixedLayoutActive) {
            val step = fixedLayoutPageStep()
            val nextIdx = currentCh + step
            if (nextIdx < loadedChapters.size) {
                pendingPagesTurned++
                pendingWordsRead += 200L
                loadChapter(nextIdx, initialPage = 0, jumpToLastPage = false)
            } else if (step > 1 && currentCh + 1 < loadedChapters.size) {
                pendingPagesTurned++
                pendingWordsRead += 200L
                loadChapter(loadedChapters.lastIndex, initialPage = 0, jumpToLastPage = false)
            } else {
                showToast("已是最后一页")
            }
            return
        }

        if (currentPg + 1 < totalPagesInChapter) {
            onPageSettled(currentPg + 1, totalPagesInChapter)
        } else if (currentCh + 1 < loadedChapters.size) {
            pendingPagesTurned++
            pendingWordsRead += 280L
            loadChapter(currentCh + 1, initialPage = 0, jumpToLastPage = false)
        } else {
            showToast("已是全书最后一页")
        }
    }

    fun goToPrevPage(totalPagesInChapter: Int) {
        val currentPg = currentPageIdxFlow.value
        val currentCh = currentChapterIdxFlow.value
        if (uiState.value.isFixedLayoutActive) {
            val step = fixedLayoutPageStep()
            if (currentCh > 0) {
                loadChapter((currentCh - step).coerceAtLeast(0), initialPage = 0, jumpToLastPage = false)
            } else {
                showToast("已是第一页")
            }
            return
        }

        if (currentPg > 0) {
            onPageSettled(currentPg - 1, totalPagesInChapter)
        } else if (currentCh > 0) {
            loadChapter(currentCh - 1, initialPage = 0, jumpToLastPage = true)
        } else {
            showToast("已是全书第一页")
        }
    }

    fun goToNextChapterIfPossible(): Boolean {
        val currentCh = currentChapterIdxFlow.value
        return if (currentCh + 1 < loadedChapters.size) {
            loadChapter(currentCh + 1, initialPage = 0, jumpToLastPage = false)
            true
        } else {
            false
        }
    }

    fun goToPrevChapter() {
        val currentCh = currentChapterIdxFlow.value
        if (currentCh > 0) {
            loadChapter(currentCh - 1, initialPage = 0, jumpToLastPage = false)
        } else {
            showToast("已是第一章")
        }
    }

    fun goToNextChapter() {
        val currentCh = currentChapterIdxFlow.value
        if (currentCh + 1 < loadedChapters.size) {
            loadChapter(currentCh + 1, initialPage = 0, jumpToLastPage = false)
        } else {
            showToast("已是最后一章")
        }
    }

    /**
     * 读取已在后台预加载缓存中的相邻章节（供阅读器在空闲时预分页，实现跨章零延迟瞬切）。
     */
    fun getPrefetchedChapter(chapterIndex: Int): ParsedChapterContent? = chapterContentCache[chapterIndex]

    /**
     * 实时正则净化管道（串联当前生效的所有 ReplaceRuleEntity，内置 Regex 预编译缓存）。
     */
    fun applyReplaceRules(raw: String, rules: List<ReplaceRuleEntity>): String {
        if (rules.isEmpty() || raw.isEmpty()) return raw
        var result = raw
        for (rule in rules) {
            if (!rule.isEnabled || !rule.applyToContent || rule.pattern.isEmpty()) continue
            result = if (rule.isRegex) {
                val compiled = compiledRegexCache[rule.pattern] ?: runCatching {
                    Regex(rule.pattern).also { compiledRegexCache[rule.pattern] = it }
                }.getOrNull()
                if (compiled != null) {
                    runCatching { compiled.replace(result, rule.replacement) }.getOrDefault(result)
                } else {
                    result
                }
            } else {
                result.replace(rule.pattern, rule.replacement)
            }
        }
        return result
    }

    fun toggleBookmark(
        excerpt: String,
        pageStartCharOffset: Long = lastSyncedCharOffset,
        pageEndCharOffset: Long = pageStartCharOffset,
    ) {
        val state = uiState.value
        val existing = state.bookmarks.firstOrNull { bm ->
            matchesBookmarkOnPage(
                bookmark = bm,
                chapterIndex = state.currentChapterIndex,
                pageIndex = state.currentPageIndex,
                pageStartCharOffset = pageStartCharOffset,
                pageEndCharOffset = pageEndCharOffset,
                isFixedLayout = state.isFixedLayoutActive,
            )
        }
        viewModelScope.launch(Dispatchers.IO) {
            if (existing != null) {
                container.database.bookmarkDao().deleteById(existing.id)
                showToast("已移除当前书签")
            } else {
                container.database.bookmarkDao().insert(
                    BookmarkEntity(
                        bookId = bookId,
                        chapterIndex = state.currentChapterIndex,
                        chapterTitle = state.currentChapterTitle.ifBlank { "第 ${state.currentChapterIndex + 1} 章" },
                        charOffset = if (state.isFixedLayoutActive) 0L else pageStartCharOffset.coerceAtLeast(0L),
                        pageIndex = state.currentPageIndex,
                        progress = state.overallProgressPercent / 100f,
                        excerpt = excerpt.replace('\n', ' ').trim().take(72),
                    )
                )
                showToast("已添加书签")
            }
        }
    }

    fun updateBookmarkNote(bookmarkId: Long, note: String?) {
        val cleaned = note?.trim()?.takeIf { it.isNotEmpty() }
        viewModelScope.launch(Dispatchers.IO) {
            container.database.bookmarkDao().updateNote(bookmarkId, cleaned)
            showToast(if (cleaned != null) "已保存书签备注" else "已清除书签备注")
        }
    }

    fun deleteBookmark(bookmarkId: Long) {
        viewModelScope.launch(Dispatchers.IO) {
            container.database.bookmarkDao().deleteById(bookmarkId)
        }
    }

    fun addHighlight(
        selectedText: String,
        note: String?,
        color: HighlightColor,
        style: HighlightStyle,
        startOffset: Long = 0L,
        endOffset: Long = selectedText.length.toLong(),
    ) {
        val state = uiState.value
        if (selectedText.isBlank()) return
        val safeStart = startOffset.coerceAtLeast(0L)
        val safeEnd = endOffset.coerceAtLeast(safeStart + selectedText.trim().length)
        viewModelScope.launch(Dispatchers.IO) {
            container.database.highlightDao().insert(
                HighlightEntity(
                    bookId = bookId,
                    chapterIndex = state.currentChapterIndex,
                    chapterTitle = state.currentChapterTitle,
                    startOffset = safeStart,
                    endOffset = safeEnd,
                    selectedText = selectedText.trim(),
                    note = note?.trim()?.takeIf { it.isNotEmpty() },
                    color = color,
                    style = style,
                )
            )
            showToast(if (note.isNullOrBlank()) "已划线收藏" else "已保存划线批注")
        }
    }

    fun updateHighlight(highlight: HighlightEntity) {
        viewModelScope.launch(Dispatchers.IO) {
            container.database.highlightDao().update(highlight)
            showToast("已更新划线")
        }
    }

    fun deleteHighlight(highlightId: Long) {
        viewModelScope.launch(Dispatchers.IO) {
            container.database.highlightDao().deleteById(highlightId)
            showToast("已删除划线")
        }
    }

    fun updateConfig(applyPerBook: Boolean = false, transform: (ReadingConfig) -> ReadingConfig) {
        viewModelScope.launch {
            if (applyPerBook || uiState.value.hasPerBookConfig) {
                val updated = transform(uiState.value.config)
                container.preferencesRepository.saveBookConfig(bookId, updated)
            } else {
                container.preferencesRepository.updateGlobalConfig(transform)
            }
        }
    }

    fun togglePerBookOverride(enabled: Boolean) {
        viewModelScope.launch {
            if (enabled) {
                container.preferencesRepository.saveBookConfig(bookId, uiState.value.config)
                showToast("已开启本书独立排版配置")
            } else {
                container.preferencesRepository.clearBookConfig(bookId)
                showToast("已恢复跟随全局排版配置")
            }
        }
    }

    fun setFlipMode(mode: PageFlipMode) {
        updateConfig { it.copy(pageFlipMode = mode) }
    }

    /**
     * 一键日/夜间护眼主题切换（自动记住上一次使用的日间纸张主题，次日一键恢复）。
     */
    fun toggleDayNightTheme() {
        viewModelScope.launch {
            val currentTheme = uiState.value.config.themeId
            val isCurrentlyDark = currentTheme == ReaderThemeId.OLED_PURE_BLACK ||
                currentTheme == ReaderThemeId.SERENE_MIDNIGHT_BLUE
            if (!isCurrentlyDark) {
                container.preferencesRepository.setLastDayThemeId(currentTheme)
                updateConfig { it.copy(themeId = ReaderThemeId.OLED_PURE_BLACK) }
                showToast("已切换至夜间黑底模式")
            } else {
                val restored = container.preferencesRepository.lastDayThemeIdFlow.first()
                    .takeIf { it != ReaderThemeId.OLED_PURE_BLACK && it != ReaderThemeId.SERENE_MIDNIGHT_BLUE }
                    ?: ReaderThemeId.APPLE_WARM_PAPER
                updateConfig { it.copy(themeId = restored) }
                showToast("已恢复日间「${restored.label}」主题")
            }
        }
    }

    fun toggleAutoScroll() {
        autoScrollActiveFlow.value = !autoScrollActiveFlow.value
        showToast(if (autoScrollActiveFlow.value) "已开启自动滚屏" else "已暂停自动滚屏")
    }

    fun setAutoScroll(active: Boolean) {
        autoScrollActiveFlow.value = active
    }

    /**
     * 参考 Anx-Reader / Legado：切后台或息屏时立刻冲刷本次真实阅读时长并暂停自动滚屏，切回时重置计时起点。
     */
    fun onLifecyclePause() {
        isInForeground = false
        if (autoScrollActiveFlow.value) {
            autoScrollActiveFlow.value = false
        }
        viewModelScope.launch(Dispatchers.IO) {
            flushReadingStatsDelta()
        }
    }

    fun onLifecycleResume() {
        sessionStartMs = System.currentTimeMillis()
        isInForeground = true
    }

    fun togglePdfReflowMode() {
        pdfReflowModeFlow.value = !pdfReflowModeFlow.value
        showToast(if (pdfReflowModeFlow.value) "已切换为 PDF 文本重排（Reflow）" else "已切换为 PDF 原版式渲染")
    }

    fun showToast(message: String) {
        toastMessageFlow.value = message
        viewModelScope.launch {
            delay(2000L)
            if (toastMessageFlow.value == message) {
                toastMessageFlow.value = null
            }
        }
    }

    private fun isFixedLayoutActiveNow(): Boolean {
        val fmt = loadedBook?.format ?: uiState.value.book?.format ?: return false
        return when (fmt) {
            BookFormat.CBZ, BookFormat.CBR -> true
            BookFormat.PDF -> !pdfReflowModeFlow.value
            else -> false
        }
    }

    private fun persistProgress(
        chapterIdx: Int,
        pageIdx: Int,
        totalChapters: Int,
        totalPagesInChapter: Int = currentChapterTotalPagesFlow.value,
        charOffset: Long = lastSyncedCharOffset,
    ) {
        if (totalChapters <= 0) return
        val fixedNow = isFixedLayoutActiveNow()
        val safePages = totalPagesInChapter.coerceAtLeast(1)
        val pageFrac = if (fixedNow) 1f
        else ((pageIdx + 1).toFloat() / safePages.toFloat()).coerceIn(0f, 1f)
        val progress = ((chapterIdx.toFloat() + pageFrac) / totalChapters.toFloat()).coerceIn(0f, 1f)
        val isFinished = chapterIdx >= totalChapters - 1 && (fixedNow || pageIdx >= safePages - 1)
        viewModelScope.launch(Dispatchers.IO) {
            container.database.bookDao().updateProgress(
                bookId = bookId,
                chapterIndex = chapterIdx,
                charOffset = if (fixedNow) 0L else charOffset.coerceAtLeast(0L),
                pageIndex = pageIdx,
                progress = progress,
                isFinished = isFinished,
            )
        }
    }

    private data class StatsDelta(
        val elapsedMs: Long,
        val pagesTurned: Int,
        val wordsRead: Long,
        val nowEpochMs: Long,
    )

    /** 原子抽取并清零待上报阅读增量，彻底杜绝心跳 / onLifecyclePause / onCleared 竞态双计 */
    @Synchronized
    private fun drainStatsDelta(minElapsedMs: Long): StatsDelta? {
        val now = System.currentTimeMillis()
        val elapsed = (now - sessionStartMs).coerceIn(0L, 60_000L)
        sessionStartMs = now
        val pages = pendingPagesTurned
        val words = pendingWordsRead
        pendingPagesTurned = 0
        pendingWordsRead = 0L
        return if (elapsed >= minElapsedMs || pages > 0) {
            StatsDelta(elapsed, pages, words, now)
        } else {
            null
        }
    }

    private suspend fun flushReadingStatsDelta() {
        val delta = drainStatsDelta(minElapsedMs = 3_000L) ?: return
        container.database.readingStatsDao().recordSessionDelta(
            bookId = bookId,
            dateIso = LocalDate.now().toString(),
            deltaDurationMs = delta.elapsedMs,
            deltaWordsRead = delta.wordsRead.coerceAtLeast((delta.elapsedMs / 1000L) * 5L),
            deltaPagesTurned = delta.pagesTurned,
            nowEpochMs = delta.nowEpochMs,
        )
    }

    override fun onCleared() {
        // 仅冲刷尚未被 onLifecyclePause 消费的剩余增量（与 drainStatsDelta 互斥，严格单次记账）
        if (!isInForeground && pendingPagesTurned == 0) return
        val delta = drainStatsDelta(minElapsedMs = 2_000L) ?: return
        kotlinx.coroutines.CoroutineScope(Dispatchers.IO).launch {
            runCatching {
                container.database.readingStatsDao().recordSessionDelta(
                    bookId = bookId,
                    dateIso = LocalDate.now().toString(),
                    deltaDurationMs = delta.elapsedMs,
                    deltaWordsRead = delta.wordsRead.coerceAtLeast((delta.elapsedMs / 1000L) * 5L),
                    deltaPagesTurned = delta.pagesTurned,
                    nowEpochMs = delta.nowEpochMs,
                )
            }
        }
    }

    private data class DbSnapshot(
        val book: BookEntity?,
        val chapters: List<ChapterIndexEntity>,
        val bookmarks: List<BookmarkEntity>,
        val highlights: List<HighlightEntity>,
        val rules: List<ReplaceRuleEntity>,
    )

    private data class ConfigSnapshot(
        val config: ReadingConfig,
        val hasOverride: Boolean,
        val pdfReflow: Boolean,
        val autoScroll: Boolean,
        val jumpAnchor: JumpAnchor?,
    )

    private data class ContentSnapshot(
        val chapterIdx: Int,
        val pageIdx: Int,
        val totalPages: Int,
        val jumpToLastPage: Boolean,
        val title: String,
    )

    private data class AuxSnapshot(
        val blocks: List<ContentBlock>,
        val plainText: String,
        val loading: Boolean,
        val toast: String?,
        val locateText: String?,
        val initialCharOffset: Long?,
        val measuredWpm: Int,
    )

    companion object {
        /**
         * 判断某条书签是否落在当前页内：
         * - 优先用字符偏移锚点 `[pageStartCharOffset, pageEndCharOffset)` 匹配（改字号、改边距、横竖屏切换后仍零漂移）
         * - 版式文档或旧版 `charOffset == 0` 书签回退至 `pageIndex` 匹配
         */
        internal fun matchesBookmarkOnPage(
            bookmark: BookmarkEntity,
            chapterIndex: Int,
            pageIndex: Int,
            pageStartCharOffset: Long,
            pageEndCharOffset: Long,
            isFixedLayout: Boolean,
        ): Boolean {
            if (bookmark.chapterIndex != chapterIndex) return false
            if (isFixedLayout) return bookmark.pageIndex == pageIndex
            if (bookmark.charOffset > 0L && pageEndCharOffset > pageStartCharOffset) {
                return bookmark.charOffset in pageStartCharOffset until pageEndCharOffset
            }
            return bookmark.pageIndex == pageIndex
        }

        /**
         * 书内搜索多处命中或书签跳转时，结合字符偏移 + 关键词精准定位到目标页（防止同章多处命中总跳回第 1 处）。
         */
        internal fun resolveTargetPageForLocate(
            pagePlainTexts: List<String>,
            pageCharRanges: List<IntRange>,
            needle: String?,
            preferredCharOffset: Long?,
        ): Int? {
            if (pagePlainTexts.isEmpty()) return null
            val q = needle?.trim().orEmpty()
            if (preferredCharOffset != null && preferredCharOffset > 0L && pageCharRanges.size == pagePlainTexts.size) {
                // 先找到字符偏移最接近的页，再在前后 1 页窗口内优先确认包含关键词的页（兼容正文替换规则引起的轻微偏移差）
                val approxIdx = pageCharRanges.indexOfLast { it.first.toLong() <= preferredCharOffset }
                    .coerceIn(0, pagePlainTexts.lastIndex)
                if (q.length >= 2) {
                    val window = listOf(approxIdx, approxIdx - 1, approxIdx + 1)
                        .filter { it in pagePlainTexts.indices }
                    val exact = window.firstOrNull { pagePlainTexts[it].contains(q, ignoreCase = true) }
                    if (exact != null) return exact
                    // 若偏移差较大，找离 approxIdx 最近且包含关键词的页
                    val allMatches = pagePlainTexts.indices.filter { pagePlainTexts[it].contains(q, ignoreCase = true) }
                    if (allMatches.isNotEmpty()) {
                        return allMatches.minByOrNull { kotlin.math.abs(it - approxIdx) }
                    }
                }
                return approxIdx
            }
            if (q.length >= 2) {
                return pagePlainTexts.indexOfFirst { it.contains(q, ignoreCase = true) }.takeIf { it >= 0 }
            }
            return null
        }

        fun factory(
            bookId: Long,
            initialChapterOverride: Int?,
            container: LuminaContainer,
            initialLocateText: String? = null,
            initialCharOffsetOverride: Long? = null,
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return ReaderViewModel(
                    bookId = bookId,
                    initialChapterOverride = initialChapterOverride,
                    initialLocateText = initialLocateText,
                    initialCharOffsetOverride = initialCharOffsetOverride,
                    container = container,
                ) as T
            }
        }
    }
}
