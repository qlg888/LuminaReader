package com.luminareader.core.backup

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import com.luminareader.core.database.LuminaDatabase
import com.luminareader.core.database.entity.BookmarkEntity
import com.luminareader.core.database.entity.HighlightEntity
import com.luminareader.core.database.entity.ReadingStatsEntity
import com.luminareader.core.database.entity.ReplaceRuleEntity
import com.luminareader.core.datastore.ReaderPreferencesRepository
import com.luminareader.core.model.HighlightColor
import com.luminareader.core.model.HighlightStyle
import com.luminareader.widget.ContinueReadingWidgetProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class BackupRestoreSummary(
    val restoredProgressCount: Int,
    val restoredBookmarksCount: Int,
    val restoredHighlightsCount: Int,
    val restoredRulesCount: Int,
    val restoredStatsDaysCount: Int,
    val restoredPreferences: Boolean = false,
)

/**
 * 全库阅读数据本地备份与严格幂等还原引擎（Schema v2）：
 * - 备份内容：书籍进度/分组/置顶/已读/最近阅读时间（按 fileHash + title 双重映射）、
 *   全部书签、全部划线批注、净化正则规则、阅读打卡统计、以及全局排版/预设/单手模式配置
 * - 恢复策略：严格幂等合并（书签/划线按内容指纹去重，阅读时长按 max 合并防反复导入翻倍），
 *   按 `fileHash` 优先（回退书名）匹配本地已有书籍，绝不清空用户已有数据
 * - 支持「保存到本地目录（SAF）」与「系统分享」双通道导出
 */
class LibraryBackupManager(
    private val context: Context,
    private val database: LuminaDatabase,
    private val preferencesRepository: ReaderPreferencesRepository? = null,
) {

    fun suggestedBackupFileName(): String {
        val tag = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
        return "LuminaReader_Backup_$tag.json"
    }

    suspend fun buildBackupJsonString(): String = withContext(Dispatchers.IO) {
        val books = database.bookDao().getAllSnapshot()
        val bookMap = books.associateBy { it.id }
        val bookmarks = database.bookmarkDao().getAllSnapshot()
        val highlights = database.highlightDao().getAllSnapshot()
        val rules = database.replaceRuleDao().getAllSnapshot()
        val stats = database.readingStatsDao().getAllSnapshot()
        val prefsSnapshot = preferencesRepository?.exportPreferencesSnapshot()

        val root = JSONObject().apply {
            put("schemaVersion", 2)
            put("app", "LuminaReader")
            put("exportedAtEpochMs", System.currentTimeMillis())

            if (prefsSnapshot != null) {
                put("preferences", prefsSnapshot)
            }

            put(
                "books",
                JSONArray().apply {
                    books.forEach { b ->
                        put(
                            JSONObject().apply {
                                put("title", b.title)
                                put("fileHash", b.fileHash)
                                put("groupName", b.groupName)
                                put("isPinned", b.isPinned)
                                put("isFinished", b.isFinished)
                                put("currentChapterIndex", b.currentChapterIndex)
                                put("currentCharOffset", b.currentCharOffset)
                                put("currentPageIndex", b.currentPageIndex)
                                put("readingProgress", b.readingProgress.toDouble())
                                put("lastReadAtEpochMs", b.lastReadAtEpochMs)
                            }
                        )
                    }
                }
            )

            put(
                "bookmarks",
                JSONArray().apply {
                    bookmarks.forEach { bm ->
                        val owner = bookMap[bm.bookId]
                        put(
                            JSONObject().apply {
                                put("bookHash", owner?.fileHash.orEmpty())
                                put("bookTitle", owner?.title.orEmpty())
                                put("chapterIndex", bm.chapterIndex)
                                put("chapterTitle", bm.chapterTitle)
                                put("charOffset", bm.charOffset)
                                put("pageIndex", bm.pageIndex)
                                put("progress", bm.progress.toDouble())
                                put("excerpt", bm.excerpt)
                                put("note", bm.note ?: "")
                                put("createdAt", bm.createdAtEpochMs)
                            }
                        )
                    }
                }
            )

            put(
                "highlights",
                JSONArray().apply {
                    highlights.forEach { hl ->
                        val owner = bookMap[hl.bookId]
                        put(
                            JSONObject().apply {
                                put("bookHash", owner?.fileHash.orEmpty())
                                put("bookTitle", owner?.title.orEmpty())
                                put("chapterIndex", hl.chapterIndex)
                                put("chapterTitle", hl.chapterTitle)
                                put("startOffset", hl.startOffset)
                                put("endOffset", hl.endOffset)
                                put("selectedText", hl.selectedText)
                                put("note", hl.note ?: "")
                                put("color", hl.color.name)
                                put("style", hl.style.name)
                                put("createdAt", hl.createdAtEpochMs)
                            }
                        )
                    }
                }
            )

            put(
                "replaceRules",
                JSONArray().apply {
                    rules.forEach { r ->
                        put(
                            JSONObject().apply {
                                put("name", r.name)
                                put("groupName", r.groupName)
                                put("pattern", r.pattern)
                                put("replacement", r.replacement)
                                put("isRegex", r.isRegex)
                                put("isEnabled", r.isEnabled)
                                put("sortOrder", r.sortOrder)
                            }
                        )
                    }
                }
            )

            put(
                "readingStats",
                JSONArray().apply {
                    stats.forEach { st ->
                        val owner = bookMap[st.bookId]
                        put(
                            JSONObject().apply {
                                put("bookHash", owner?.fileHash.orEmpty())
                                put("bookTitle", owner?.title.orEmpty())
                                put("dateIso", st.dateIso)
                                put("readingDurationMs", st.readingDurationMs)
                                put("wordsRead", st.wordsRead)
                                put("pagesTurned", st.pagesTurned)
                            }
                        )
                    }
                }
            )
        }
        root.toString(2)
    }

    /**
     * 直接通过系统文件选择器（SAF CreateDocument）保存到用户指定的本地路径（如 Download/）。
     */
    suspend fun exportBackupToUri(uri: Uri): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val payload = buildBackupJsonString()
            val bytes = payload.toByteArray(Charsets.UTF_8)
            context.contentResolver.openOutputStream(uri)?.use { out ->
                out.write(bytes)
                out.flush()
            } ?: error("无法写入所选保存路径")
            bytes.size
        }
    }

    suspend fun exportBackupAndShare(): File = withContext(Dispatchers.IO) {
        val payload = buildBackupJsonString()
        val outDir = File(context.filesDir, "exports").apply { mkdirs() }
        val file = File(outDir, suggestedBackupFileName())
        file.writeText(payload, Charsets.UTF_8)

        withContext(Dispatchers.Main) {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "application/json"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, "Lumina 墨韵阅读数据备份")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(
                Intent.createChooser(intent, "保存或分享备份文件")
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
        file
    }

    suspend fun restoreFromUri(uri: Uri): Result<BackupRestoreSummary> = withContext(Dispatchers.IO) {
        val text = runCatching {
            context.contentResolver.openInputStream(uri)
                ?.bufferedReader(Charsets.UTF_8)
                ?.use { it.readText() }
                ?: error("无法读取所选备份文件")
        }.getOrElse { return@withContext Result.failure(it) }
        restoreFromJsonString(text)
    }

    suspend fun restoreFromJsonString(jsonText: String): Result<BackupRestoreSummary> = withContext(Dispatchers.IO) {
        runCatching {
            val root = JSONObject(jsonText)
            require(root.optString("app") == "LuminaReader") { "不是有效的 Lumina 墨韵备份文件" }

            // 0. 恢复全局排版、预设与单手模式配置（Schema v2+）
            val restoredPrefs = root.optJSONObject("preferences")?.let { prefsObj ->
                preferencesRepository?.importPreferencesSnapshot(prefsObj) ?: false
            } ?: false

            val localBooks = database.bookDao().getAllSnapshot()
            val byHash = localBooks.filter { it.fileHash.isNotBlank() }.associateBy { it.fileHash }
            val byTitle = localBooks.associateBy { it.title }
            fun resolveLocalBookId(hash: String, title: String): Long? =
                (if (hash.isNotBlank()) byHash[hash]?.id else null) ?: byTitle[title]?.id

            // 1. 恢复进度、分组、置顶与原「最近阅读」时间戳（Last-Write-Wins 冲突仲裁：本地更晚阅读时不回退进度）
            var progressCount = 0
            val booksArr = root.optJSONArray("books") ?: JSONArray()
            for (i in 0 until booksArr.length()) {
                val obj = booksArr.getJSONObject(i)
                val targetId = resolveLocalBookId(obj.optString("fileHash"), obj.optString("title")) ?: continue
                val existingBook = localBooks.firstOrNull { it.id == targetId }
                val backupLastRead = obj.optLong("lastReadAtEpochMs", 0L)
                val backupProgress = obj.optDouble("readingProgress", 0.0).toFloat().coerceIn(0f, 1f)
                val shouldApplyProgress = shouldOverwriteLocalProgress(
                    localLastReadEpochMs = existingBook?.lastReadAtEpochMs ?: 0L,
                    localProgress = existingBook?.readingProgress ?: 0f,
                    backupLastReadEpochMs = backupLastRead,
                    backupProgress = backupProgress,
                )
                if (shouldApplyProgress) {
                    val effectiveLastRead = when {
                        backupLastRead > 0L -> maxOf(backupLastRead, existingBook?.lastReadAtEpochMs ?: 0L)
                        existingBook != null && existingBook.lastReadAtEpochMs > 0L -> existingBook.lastReadAtEpochMs
                        else -> System.currentTimeMillis()
                    }
                    database.bookDao().updateProgress(
                        bookId = targetId,
                        chapterIndex = obj.optInt("currentChapterIndex", 0),
                        charOffset = obj.optLong("currentCharOffset", 0L),
                        pageIndex = obj.optInt("currentPageIndex", 0),
                        progress = backupProgress,
                        isFinished = obj.optBoolean("isFinished", false),
                        readAtEpochMs = effectiveLastRead,
                    )
                    progressCount++
                }
                val backupGroup = obj.optString("groupName", "默认书架").ifBlank { "默认书架" }
                if (existingBook == null || existingBook.groupName == "默认书架" || shouldApplyProgress) {
                    database.bookDao().updateGroup(targetId, backupGroup)
                }
                if (obj.optBoolean("isPinned", false) || shouldApplyProgress) {
                    database.bookDao().updatePinned(targetId, obj.optBoolean("isPinned", false))
                }
            }

            // 2. 幂等恢复书签（优先用 charOffset 指纹跨设备防重复；若已有书签无备注而备份有备注则无损补全）
            var bmCount = 0
            val existingBookmarks = database.bookmarkDao().getAllSnapshot()
                .associateByTo(HashMap()) { bm ->
                    buildBookmarkDedupKey(bm.bookId, bm.chapterIndex, bm.charOffset, bm.pageIndex, bm.excerpt)
                }
            val bmArr = root.optJSONArray("bookmarks") ?: JSONArray()
            for (i in 0 until bmArr.length()) {
                val obj = bmArr.getJSONObject(i)
                val targetId = resolveLocalBookId(obj.optString("bookHash"), obj.optString("bookTitle")) ?: continue
                val chapterIndex = obj.optInt("chapterIndex", 0)
                val charOffset = obj.optLong("charOffset", 0L).coerceAtLeast(0L)
                val pageIndex = obj.optInt("pageIndex", 0)
                val excerpt = obj.optString("excerpt", "")
                val backupNote = obj.optString("note").trim().takeIf { it.isNotEmpty() }
                val key = buildBookmarkDedupKey(targetId, chapterIndex, charOffset, pageIndex, excerpt)
                val existing = existingBookmarks[key]
                if (existing != null) {
                    if (existing.note.isNullOrBlank() && !backupNote.isNullOrBlank()) {
                        database.bookmarkDao().updateNote(existing.id, backupNote)
                        existingBookmarks[key] = existing.copy(note = backupNote)
                        bmCount++
                    }
                    continue
                }
                val entity = BookmarkEntity(
                    bookId = targetId,
                    chapterIndex = chapterIndex,
                    chapterTitle = obj.optString("chapterTitle", ""),
                    charOffset = charOffset,
                    pageIndex = pageIndex,
                    progress = obj.optDouble("progress", 0.0).toFloat(),
                    excerpt = excerpt,
                    note = backupNote,
                    createdAtEpochMs = obj.optLong("createdAt", System.currentTimeMillis()),
                )
                database.bookmarkDao().insert(entity)
                existingBookmarks[key] = entity
                bmCount++
            }

            // 3. 幂等恢复划线与批注（按 bookId + chapterIndex + selectedText 去重，有新批注时无损补全）
            var hlCount = 0
            val existingHighlights = database.highlightDao().getAllSnapshot()
                .associateByTo(HashMap()) { "${it.bookId}|${it.chapterIndex}|${it.selectedText}" }
            val hlArr = root.optJSONArray("highlights") ?: JSONArray()
            for (i in 0 until hlArr.length()) {
                val obj = hlArr.getJSONObject(i)
                val targetId = resolveLocalBookId(obj.optString("bookHash"), obj.optString("bookTitle")) ?: continue
                val text = obj.optString("selectedText")
                if (text.isBlank()) continue
                val chapterIndex = obj.optInt("chapterIndex", 0)
                val backupNote = obj.optString("note").takeIf { it.isNotBlank() }
                val key = "$targetId|$chapterIndex|$text"
                val existing = existingHighlights[key]
                if (existing != null) {
                    if (existing.note.isNullOrBlank() && !backupNote.isNullOrBlank()) {
                        database.highlightDao().update(existing.copy(note = backupNote))
                        hlCount++
                    }
                    continue
                }
                val entity = HighlightEntity(
                    bookId = targetId,
                    chapterIndex = chapterIndex,
                    chapterTitle = obj.optString("chapterTitle", ""),
                    startOffset = obj.optLong("startOffset", 0L),
                    endOffset = obj.optLong("endOffset", text.length.toLong()),
                    selectedText = text,
                    note = backupNote,
                    color = runCatching { HighlightColor.valueOf(obj.optString("color")) }
                        .getOrDefault(HighlightColor.YELLOW),
                    style = runCatching { HighlightStyle.valueOf(obj.optString("style")) }
                        .getOrDefault(HighlightStyle.MARKER),
                    createdAtEpochMs = obj.optLong("createdAt", System.currentTimeMillis()),
                )
                database.highlightDao().insert(entity)
                existingHighlights[key] = entity
                hlCount++
            }

            // 4. 合并恢复净化规则（按 name + pattern 去重）
            var ruleCount = 0
            val existingRuleKeys = database.replaceRuleDao().getAllSnapshot()
                .mapTo(HashSet()) { "${it.name}::${it.pattern}" }
            val rulesArr = root.optJSONArray("replaceRules") ?: JSONArray()
            for (i in 0 until rulesArr.length()) {
                val obj = rulesArr.getJSONObject(i)
                val name = obj.optString("name")
                val pattern = obj.optString("pattern")
                if (name.isBlank() || pattern.isBlank() || !existingRuleKeys.add("$name::$pattern")) continue
                database.replaceRuleDao().insert(
                    ReplaceRuleEntity(
                        name = name,
                        groupName = obj.optString("groupName", "默认净化"),
                        pattern = pattern,
                        replacement = obj.optString("replacement", ""),
                        isRegex = obj.optBoolean("isRegex", true),
                        isEnabled = obj.optBoolean("isEnabled", true),
                        sortOrder = obj.optInt("sortOrder", 10),
                    )
                )
                ruleCount++
            }

            // 5. 幂等恢复阅读统计（同一本书同一天按 max 合并，绝不因反复恢复导致阅读分钟数翻倍）
            var statsCount = 0
            val statsDao = database.readingStatsDao()
            val statsArr = root.optJSONArray("readingStats") ?: JSONArray()
            for (i in 0 until statsArr.length()) {
                val obj = statsArr.getJSONObject(i)
                val targetId = resolveLocalBookId(obj.optString("bookHash"), obj.optString("bookTitle")) ?: continue
                val dateIso = obj.optString("dateIso")
                if (dateIso.isBlank()) continue
                val backupDuration = obj.optLong("readingDurationMs", 0L).coerceAtLeast(0L)
                val backupWords = obj.optLong("wordsRead", 0L).coerceAtLeast(0L)
                val backupPages = obj.optInt("pagesTurned", 0).coerceAtLeast(0)
                val existing = statsDao.getByBookAndDate(targetId, dateIso)
                if (existing == null) {
                    statsDao.upsert(
                        ReadingStatsEntity(
                            bookId = targetId,
                            dateIso = dateIso,
                            readingDurationMs = backupDuration,
                            wordsRead = backupWords,
                            pagesTurned = backupPages,
                            lastUpdatedEpochMs = System.currentTimeMillis(),
                        )
                    )
                    statsCount++
                } else {
                    val mergedDuration = maxOf(existing.readingDurationMs, backupDuration)
                    val mergedWords = maxOf(existing.wordsRead, backupWords)
                    val mergedPages = maxOf(existing.pagesTurned, backupPages)
                    if (mergedDuration != existing.readingDurationMs ||
                        mergedWords != existing.wordsRead ||
                        mergedPages != existing.pagesTurned
                    ) {
                        statsDao.upsert(
                            existing.copy(
                                readingDurationMs = mergedDuration,
                                wordsRead = mergedWords,
                                pagesTurned = mergedPages,
                                lastUpdatedEpochMs = System.currentTimeMillis(),
                            )
                        )
                        statsCount++
                    }
                }
            }

            if (progressCount > 0 || statsCount > 0) {
                ContinueReadingWidgetProvider.requestUpdate(context)
            }

            BackupRestoreSummary(
                restoredProgressCount = progressCount,
                restoredBookmarksCount = bmCount,
                restoredHighlightsCount = hlCount,
                restoredRulesCount = ruleCount,
                restoredStatsDaysCount = statsCount,
                restoredPreferences = restoredPrefs,
            )
        }
    }

    companion object {
        /**
         * 跨设备幂等书签指纹：有真实 charOffset 时忽略因屏幕/字号差异而变的 pageIndex，彻底避免多端 WebDAV 同步产生重复书签。
         */
        internal fun buildBookmarkDedupKey(
            bookId: Long,
            chapterIndex: Int,
            charOffset: Long,
            pageIndex: Int,
            excerpt: String,
        ): String {
            val anchor = if (charOffset > 0L) "c$charOffset" else "p$pageIndex"
            return "$bookId|$chapterIndex|$anchor|${excerpt.trim().take(48)}"
        }

        /**
         * Last-Write-Wins 跨设备/备份阅读进度冲突仲裁：
         * - 双方都有最近阅读时间戳时，仅当备份时间 >= 本地时间（或同时间且备份进度更靠后）才覆盖本地
         * - 本地尚未阅读（时间戳为 0 且进度为 0）时，直接采用备份进度
         * - 备份缺少时间戳（旧版 Schema v1 备份）时，仅当本地未读或备份进度更靠后才覆盖，防止误回滚
         */
        internal fun shouldOverwriteLocalProgress(
            localLastReadEpochMs: Long,
            localProgress: Float,
            backupLastReadEpochMs: Long,
            backupProgress: Float,
        ): Boolean {
            if (localLastReadEpochMs <= 0L && localProgress <= 0f) {
                return backupLastReadEpochMs > 0L || backupProgress > 0f
            }
            if (backupLastReadEpochMs > 0L && localLastReadEpochMs > 0L) {
                return when {
                    backupLastReadEpochMs > localLastReadEpochMs -> true
                    backupLastReadEpochMs < localLastReadEpochMs -> false
                    else -> backupProgress > localProgress + 0.0001f
                }
            }
            if (backupLastReadEpochMs > 0L && localLastReadEpochMs <= 0L) return true
            return backupProgress > localProgress + 0.0001f
        }
    }
}
