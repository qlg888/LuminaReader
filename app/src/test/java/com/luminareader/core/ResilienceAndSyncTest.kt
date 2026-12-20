package com.luminareader.core

import com.luminareader.core.backup.LibraryBackupManager
import com.luminareader.core.database.entity.BookEntity
import com.luminareader.core.database.entity.BookmarkEntity
import com.luminareader.core.database.entity.HighlightEntity
import com.luminareader.core.model.BookFormat
import com.luminareader.core.parser.BookTitleCleaner
import com.luminareader.core.parser.comic.ComicArchiveBookParser
import com.luminareader.core.parser.epub.EpubBookParser
import com.luminareader.core.parser.fixed.NaturalPathComparator
import com.luminareader.core.parser.mobi.MobiAzw3BookParser
import com.luminareader.core.parser.txt.TextCharsetDetector
import com.luminareader.core.transfer.WifiBookTransferServer
import com.luminareader.core.tts.ReaderTtsManager
import com.luminareader.feature.library.LibraryViewModel
import com.luminareader.feature.notes.NotesMarkdownExporter
import com.luminareader.feature.reader.ReaderViewModel
import com.luminareader.feature.reader.quote.QuoteCardGenerator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ResilienceAndSyncTest {

    @Test
    fun backupConflictArbitration_protectsNewerLocalProgressFromRollback() {
        // 本地比云端晚读 10 分钟：绝不能用旧云端进度回滚本地
        assertFalse(
            LibraryBackupManager.shouldOverwriteLocalProgress(
                localLastReadEpochMs = 1_700_000_600_000L,
                localProgress = 0.65f,
                backupLastReadEpochMs = 1_700_000_000_000L,
                backupProgress = 0.30f,
            )
        )
        // 云端比本地更新：应当同步覆盖（即使云端重读跳回前章）
        assertTrue(
            LibraryBackupManager.shouldOverwriteLocalProgress(
                localLastReadEpochMs = 1_700_000_000_000L,
                localProgress = 0.45f,
                backupLastReadEpochMs = 1_700_000_900_000L,
                backupProgress = 0.20f,
            )
        )
        // 本地尚未阅读：直接采用云端进度
        assertTrue(
            LibraryBackupManager.shouldOverwriteLocalProgress(
                localLastReadEpochMs = 0L,
                localProgress = 0f,
                backupLastReadEpochMs = 1_700_000_000_000L,
                backupProgress = 0.12f,
            )
        )
        // 旧版无时间戳备份：仅在备份进度更靠后时才覆盖
        assertFalse(
            LibraryBackupManager.shouldOverwriteLocalProgress(
                localLastReadEpochMs = 1_700_000_000_000L,
                localProgress = 0.80f,
                backupLastReadEpochMs = 0L,
                backupProgress = 0.40f,
            )
        )
        assertTrue(
            LibraryBackupManager.shouldOverwriteLocalProgress(
                localLastReadEpochMs = 1_700_000_000_000L,
                localProgress = 0.40f,
                backupLastReadEpochMs = 0L,
                backupProgress = 0.85f,
            )
        )
    }

    @Test
    fun ttsSplitIntoSentences_handlesPunctuationSingleCharAndUnpunctuatedLongBlocks() {
        val sample = "「好！」\n……\n“快走！”他推开门。外面风雪正紧。"
        val normal = ReaderTtsManager.splitIntoSentences(sample)
        assertEquals(listOf("「好！」", "“快走！”", "他推开门。", "外面风雪正紧。"), normal)

        // 400 字无标点长文应被安全硬切分，每段不超过 160 字，避免超出系统 TTS 单次播报上限
        val longUnpunctuated = "明月松间照清泉石上流".repeat(40)
        val chunks = ReaderTtsManager.splitIntoSentences(longUnpunctuated)
        assertEquals(3, chunks.size)
        assertTrue(chunks.all { it.length in 1..160 })
        assertEquals(longUnpunctuated, chunks.joinToString(""))
    }

    @Test
    fun epubSanitizeImageExtension_stripsQueryHashAndInvalidChars() {
        assertEquals("jpg", EpubBookParser.sanitizeImageExtension("Images/cover.JPG?v=2#top"))
        assertEquals("webp", EpubBookParser.sanitizeImageExtension("assets/p1.webp#fig"))
        assertEquals("png", EpubBookParser.sanitizeImageExtension("assets/no_extension", fallback = "png"))
        assertEquals("jpg", EpubBookParser.sanitizeImageExtension("assets/bad.ext_too_long_123", fallback = "jpg"))
    }

    @Test
    fun matchesBookmarkOnPage_usesCharOffsetAcrossFontSizeChangesAndFallsBackForLegacy() {
        val anchoredBookmark = BookmarkEntity(
            bookId = 1L,
            chapterIndex = 2,
            chapterTitle = "第三章",
            charOffset = 450L,
            pageIndex = 1,
        )
        // 调大字号后原第 1 页内容顺延到第 3 页（字符区间 400..600），依然精准命中！
        assertTrue(
            ReaderViewModel.matchesBookmarkOnPage(
                bookmark = anchoredBookmark,
                chapterIndex = 2,
                pageIndex = 3,
                pageStartCharOffset = 400L,
                pageEndCharOffset = 600L,
                isFixedLayout = false,
            )
        )
        assertFalse(
            ReaderViewModel.matchesBookmarkOnPage(
                bookmark = anchoredBookmark,
                chapterIndex = 2,
                pageIndex = 1,
                pageStartCharOffset = 150L,
                pageEndCharOffset = 300L,
                isFixedLayout = false,
            )
        )
        // 旧版 charOffset == 0 书签回退按 pageIndex 匹配
        val legacyBookmark = anchoredBookmark.copy(charOffset = 0L, pageIndex = 1)
        assertTrue(
            ReaderViewModel.matchesBookmarkOnPage(
                bookmark = legacyBookmark,
                chapterIndex = 2,
                pageIndex = 1,
                pageStartCharOffset = 150L,
                pageEndCharOffset = 300L,
                isFixedLayout = false,
            )
        )
    }

    @Test
    fun resolveTargetPageForLocate_distinguishesMultipleHitsInSameChapter() {
        val pages = listOf(
            "第一章开篇提到星海舰队启航。",
            "中间过渡段落，没有关键词。",
            "决战时刻星海舰队再次跃迁突破防线。",
        )
        val ranges = listOf(0..100, 100..200, 200..300)
        // 命中第 2 处（偏移 220）必须直达第 2 页而非第 0 页
        val secondHitPage = ReaderViewModel.resolveTargetPageForLocate(
            pagePlainTexts = pages,
            pageCharRanges = ranges,
            needle = "星海",
            preferredCharOffset = 220L,
        )
        assertEquals(2, secondHitPage)

        // 无字符偏移时默认命中第 1 处
        val firstHitPage = ReaderViewModel.resolveTargetPageForLocate(
            pagePlainTexts = pages,
            pageCharRanges = ranges,
            needle = "星海",
            preferredCharOffset = null,
        )
        assertEquals(0, firstHitPage)
    }

    @Test
    fun selectBooksForFullTextSearch_scansFullGroupAndSkipsFixedLayout() {
        val books = listOf(
            BookEntity(id = 1L, title = "三体", format = BookFormat.EPUB, filePath = "/a.epub", groupName = "科幻"),
            BookEntity(id = 2L, title = "海贼王", format = BookFormat.CBZ, filePath = "/b.cbz", groupName = "科幻"),
            BookEntity(id = 3L, title = "论语", format = BookFormat.TXT, filePath = "/c.txt", groupName = "国学"),
            BookEntity(id = 4L, title = "论文", format = BookFormat.PDF, filePath = "/d.pdf", groupName = "科幻"),
        )
        val allCandidates = LibraryViewModel.selectBooksForFullTextSearch(books, "全部")
        assertEquals(listOf(1L, 3L), allCandidates.map { it.id })

        val sciFiCandidates = LibraryViewModel.selectBooksForFullTextSearch(books, "科幻")
        assertEquals(listOf(1L), sciFiCandidates.map { it.id })
    }

    @Test
    fun buildBookmarkDedupKey_usesCharOffsetAcrossDifferentPageNumbers() {
        val phoneKey = LibraryBackupManager.buildBookmarkDedupKey(
            bookId = 7L,
            chapterIndex = 3,
            charOffset = 1280L,
            pageIndex = 5,
            excerpt = "风雪夜归人",
        )
        val tabletKey = LibraryBackupManager.buildBookmarkDedupKey(
            bookId = 7L,
            chapterIndex = 3,
            charOffset = 1280L,
            pageIndex = 2,
            excerpt = "风雪夜归人",
        )
        assertEquals(phoneKey, tabletKey)

        val legacyA = LibraryBackupManager.buildBookmarkDedupKey(7L, 3, 0L, 5, "风雪夜归人")
        val legacyB = LibraryBackupManager.buildBookmarkDedupKey(7L, 3, 0L, 2, "风雪夜归人")
        assertFalse(legacyA == legacyB)
    }

    @Test
    fun sanitizeUploadedFileName_blocksTraversalDotsAndControlChars() {
        assertEquals(
            "secret_book.epub",
            WifiBookTransferServer.sanitizeUploadedFileName("../../..hidden/..secret_book.epub", BookFormat.EPUB),
        )
        assertEquals(
            "三体_全集.txt",
            WifiBookTransferServer.sanitizeUploadedFileName("C:\\Users\\demo\\三体:全集.txt", BookFormat.TXT),
        )
        val hiddenOnly = WifiBookTransferServer.sanitizeUploadedFileName("...txt", BookFormat.TXT)
        assertTrue(hiddenOnly.endsWith(".txt") && !hiddenOnly.startsWith("."))
    }

    @Test
    fun mobiDecompressPalmDoc_handlesLiteralsSpaceCompressionAndOverlappingRle() {
        // 'a', 'b', space+'c' (0xC0|'c'), then LZ77 distance=1, length=5 -> repeats 'c' 5 times!
        // LZ77 token: 0x8000 | (distance=1 << 3) | (length-3=2) = 0x800A -> 0x80, 0x0A
        val encoded = byteArrayOf(
            'a'.code.toByte(),
            'b'.code.toByte(),
            (0xC0 or 'c'.code).toByte(),
            0x80.toByte(),
            0x0A.toByte(),
        )
        val decoded = String(MobiAzw3BookParser.decompressPalmDoc(encoded), Charsets.US_ASCII)
        assertEquals("ab cccccc", decoded)
    }

    @Test
    fun markdownExport_sortsByReadingOffsetAndDeduplicatesChapterHeaders() {
        val book = BookEntity(id = 1L, title = "三体", author = "刘慈欣", format = BookFormat.EPUB, filePath = "/a.epub")
        val h2 = HighlightEntity(
            id = 2L,
            bookId = 1L,
            chapterIndex = 0,
            chapterTitle = "第一章 科学边界",
            startOffset = 500L,
            endOffset = 520L,
            selectedText = "后出现的句子",
        )
        val h1 = HighlightEntity(
            id = 1L,
            bookId = 1L,
            chapterIndex = 0,
            chapterTitle = "第一章 科学边界",
            startOffset = 100L,
            endOffset = 120L,
            selectedText = "先出现的句子",
        )
        val md = NotesMarkdownExporter.buildMarkdown(listOf(h2, h1), mapOf(1L to book), "2026-12-20 14:00")
        assertEquals(1, Regex("### 第一章 科学边界").findAll(md).count())
        assertTrue(md.indexOf("先出现的句子") < md.indexOf("后出现的句子"))
    }

    @Test
    fun bookTitleCleaner_extractsAuthorFromDocxWordPlaceholder() {
        val (title, author) = BookTitleCleaner.clean("三体【精校】 作者：刘慈欣", "Word 文档")
        assertEquals("三体", title)
        assertEquals("刘慈欣", author)
    }

    @Test
    fun comicInSampleSize_guardsUltraTallWebtoonAgainstGpuTextureOom() {
        // 800×12000 超长条漫：虽然宽度 <= 1200，但高度超出 4096 GPU 纹理上限，必须降采样至 4x（高度 3000 <= 4096）
        val sample = ComicArchiveBookParser.calculateInSampleSize(
            srcWidth = 800,
            srcHeight = 12_000,
            reqWidth = 1200,
            maxHeightPx = 4096,
        )
        assertEquals(4, sample)

        // 普通单页 1080×1920 无需降采样，保持原画质 1x
        assertEquals(1, ComicArchiveBookParser.calculateInSampleSize(1080, 1920, 1440, 4096))
    }

    @Test
    fun quoteCardFormatBoundedText_clampsOverflowWithEllipsis() {
        assertEquals("短句保留", QuoteCardGenerator.formatBoundedText("  短句保留  ", 20))
        val longQuote = "春风得意马蹄疾".repeat(80)
        val clamped = QuoteCardGenerator.formatBoundedText(longQuote, 420)
        assertEquals(420, clamped.length)
        assertTrue(clamped.endsWith("…"))
    }

    @Test
    fun naturalPathComparator_sortsNumericRunsZeroPaddingAndHugeNumbers() {
        val raw = listOf(
            "ch1/page10.jpg",
            "ch1/page2.jpg",
            "ch1/page1.jpg",
            "ch1/page01.jpg",
            "ch1/page999999999999999999999999.jpg",
            "CH1/page3.jpg",
        )
        val sorted = raw.sortedWith(NaturalPathComparator)
        assertEquals(
            listOf(
                "ch1/page1.jpg",
                "ch1/page01.jpg",
                "ch1/page2.jpg",
                "CH1/page3.jpg",
                "ch1/page10.jpg",
                "ch1/page999999999999999999999999.jpg",
            ),
            sorted,
        )
    }

    @Test
    fun textCharsetDetector_doesNotMisclassifyShortGbkAsUtf8() {
        val gbkShort = "啊".toByteArray(java.nio.charset.Charset.forName("GB18030"))
        assertEquals("GB18030", TextCharsetDetector.detect(gbkShort).name())

        val utf8Short = "中文".toByteArray(Charsets.UTF_8)
        assertEquals("UTF-8", TextCharsetDetector.detect(utf8Short).name())
    }

    @Test
    fun epubHrefDecodingAndRelativePathResolution() {
        // 字面 `+` 号不能被 URLDecoder 误解为空格
        assertEquals("Text/C++_Guide 1.xhtml", EpubBookParser.decodeHref("Text/C++_Guide%201.xhtml"))
        // 根相对路径 `/` 从归档根目录解析，不重复拼接 baseDir
        assertEquals("OEBPS/Text/Ch1.xhtml", EpubBookParser.resolveRelativePath("OEBPS/Nav", "/OEBPS/Text/Ch1.xhtml"))
        // 常规 `../` 相对路径与大小写归一化
        assertEquals("OEBPS/Images/Part1+2.jpg", EpubBookParser.resolveRelativePath("OEBPS/Text", "../Images/Part1+2.jpg"))
        assertEquals("oebps/text/ch1.xhtml", EpubBookParser.normalizePathKey("/OEBPS\\Text/Ch1.xhtml"))
    }
}
