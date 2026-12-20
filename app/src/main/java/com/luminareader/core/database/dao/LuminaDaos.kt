package com.luminareader.core.database.dao

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import com.luminareader.core.database.entity.BookEntity
import com.luminareader.core.database.entity.BookmarkEntity
import com.luminareader.core.database.entity.ChapterIndexEntity
import com.luminareader.core.database.entity.HighlightEntity
import com.luminareader.core.database.entity.ReadingStatsEntity
import com.luminareader.core.database.entity.ReplaceRuleEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface BookDao {
    @Query("SELECT * FROM books ORDER BY is_pinned DESC, last_read_at DESC, added_at DESC")
    fun observeAllByRecent(): Flow<List<BookEntity>>

    @Query("SELECT * FROM books ORDER BY is_pinned DESC, reading_progress DESC, added_at DESC")
    fun observeAllByProgress(): Flow<List<BookEntity>>

    @Query("SELECT * FROM books WHERE group_name = :groupName ORDER BY is_pinned DESC, last_read_at DESC")
    fun observeByGroup(groupName: String): Flow<List<BookEntity>>

    @Query("SELECT DISTINCT group_name FROM books ORDER BY group_name ASC")
    fun observeGroupNames(): Flow<List<String>>

    @Query("SELECT * FROM books WHERE title LIKE '%' || :query || '%' OR author LIKE '%' || :query || '%' ORDER BY last_read_at DESC")
    fun searchBooks(query: String): Flow<List<BookEntity>>

    @Query("SELECT * FROM books WHERE id = :bookId LIMIT 1")
    suspend fun getById(bookId: Long): BookEntity?

    @Query("SELECT * FROM books WHERE id = :bookId LIMIT 1")
    fun observeById(bookId: Long): Flow<BookEntity?>

    @Query("SELECT * FROM books WHERE file_path = :filePath LIMIT 1")
    suspend fun getByFilePath(filePath: String): BookEntity?

    @Query("SELECT * FROM books WHERE file_hash = :fileHash AND file_hash != '' LIMIT 1")
    suspend fun getByFileHash(fileHash: String): BookEntity?

    @Query("SELECT * FROM books")
    suspend fun getAllSnapshot(): List<BookEntity>

    @Query("SELECT * FROM books WHERE title LIKE '%\\_%' ESCAPE '\\'")
    suspend fun findBooksWithUnderscoreTitle(): List<BookEntity>

    @Query("SELECT COUNT(*) FROM books")
    suspend fun countAll(): Int

    @Query("SELECT COUNT(*) FROM books")
    fun observeBookCount(): Flow<Int>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(book: BookEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(books: List<BookEntity>): List<Long>

    @Update
    suspend fun update(book: BookEntity)

    @Query(
        """
        UPDATE books SET
            current_chapter_index = :chapterIndex,
            current_char_offset = :charOffset,
            current_page_index = :pageIndex,
            reading_progress = :progress,
            is_finished = :isFinished,
            last_read_at = :readAtEpochMs
        WHERE id = :bookId
        """
    )
    suspend fun updateProgress(
        bookId: Long,
        chapterIndex: Int,
        charOffset: Long,
        pageIndex: Int,
        progress: Float,
        isFinished: Boolean,
        readAtEpochMs: Long = System.currentTimeMillis(),
    )

    @Query("UPDATE books SET group_name = :groupName WHERE id = :bookId")
    suspend fun updateGroup(bookId: Long, groupName: String)

    @Query("UPDATE books SET group_name = :newGroup WHERE group_name = :oldGroup")
    suspend fun renameGroup(oldGroup: String, newGroup: String)

    @Query("UPDATE books SET is_pinned = :pinned WHERE id = :bookId")
    suspend fun updatePinned(bookId: Long, pinned: Boolean)

    @Delete
    suspend fun delete(book: BookEntity)

    @Query("DELETE FROM books WHERE id = :bookId")
    suspend fun deleteById(bookId: Long)
}

@Dao
interface ChapterIndexDao {
    @Query("SELECT * FROM chapter_indices WHERE book_id = :bookId ORDER BY chapter_order ASC")
    fun observeChapters(bookId: Long): Flow<List<ChapterIndexEntity>>

    @Query("SELECT * FROM chapter_indices WHERE book_id = :bookId ORDER BY chapter_order ASC")
    suspend fun getChapters(bookId: Long): List<ChapterIndexEntity>

    @Query("SELECT * FROM chapter_indices WHERE book_id = :bookId AND chapter_order = :order LIMIT 1")
    suspend fun getChapter(bookId: Long, order: Int): ChapterIndexEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(chapters: List<ChapterIndexEntity>)

    @Query("DELETE FROM chapter_indices WHERE book_id = :bookId")
    suspend fun deleteByBookId(bookId: Long)

    @Transaction
    suspend fun replaceChapters(bookId: Long, chapters: List<ChapterIndexEntity>) {
        deleteByBookId(bookId)
        insertAll(chapters)
    }
}

@Dao
interface BookmarkDao {
    @Query("SELECT * FROM bookmarks WHERE book_id = :bookId ORDER BY created_at DESC")
    fun observeBookmarks(bookId: Long): Flow<List<BookmarkEntity>>

    @Query("SELECT * FROM bookmarks ORDER BY created_at DESC")
    fun observeAllBookmarks(): Flow<List<BookmarkEntity>>

    @Query("SELECT * FROM bookmarks")
    suspend fun getAllSnapshot(): List<BookmarkEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(bookmark: BookmarkEntity): Long

    @Query("DELETE FROM bookmarks WHERE id = :bookmarkId")
    suspend fun deleteById(bookmarkId: Long)

    @Query("UPDATE bookmarks SET note = :note WHERE id = :bookmarkId")
    suspend fun updateNote(bookmarkId: Long, note: String?)
}

@Dao
interface HighlightDao {
    @Query("SELECT * FROM highlights WHERE book_id = :bookId ORDER BY chapter_index ASC, start_offset ASC")
    fun observeHighlightsForBook(bookId: Long): Flow<List<HighlightEntity>>

    @Query("SELECT * FROM highlights WHERE book_id = :bookId AND chapter_index = :chapterIndex ORDER BY start_offset ASC")
    fun observeHighlightsForChapter(bookId: Long, chapterIndex: Int): Flow<List<HighlightEntity>>

    @Query("SELECT * FROM highlights ORDER BY created_at DESC")
    fun observeAllHighlights(): Flow<List<HighlightEntity>>

    @Query("SELECT * FROM highlights")
    suspend fun getAllSnapshot(): List<HighlightEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(highlight: HighlightEntity): Long

    @Update
    suspend fun update(highlight: HighlightEntity)

    @Query("DELETE FROM highlights WHERE id = :highlightId")
    suspend fun deleteById(highlightId: Long)
}

@Dao
interface ReplaceRuleDao {
    @Query("SELECT * FROM replace_rules ORDER BY sort_order ASC, created_at ASC")
    fun observeAllRules(): Flow<List<ReplaceRuleEntity>>

    @Query(
        """
        SELECT * FROM replace_rules
        WHERE is_enabled = 1 AND (scope_book_id IS NULL OR scope_book_id = :bookId)
        ORDER BY sort_order ASC, created_at ASC
        """
    )
    fun observeActiveRulesForBook(bookId: Long): Flow<List<ReplaceRuleEntity>>

    @Query(
        """
        SELECT * FROM replace_rules
        WHERE is_enabled = 1 AND (scope_book_id IS NULL OR scope_book_id = :bookId)
        ORDER BY sort_order ASC, created_at ASC
        """
    )
    suspend fun getActiveRulesForBook(bookId: Long): List<ReplaceRuleEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(rule: ReplaceRuleEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(rules: List<ReplaceRuleEntity>)

    @Update
    suspend fun update(rule: ReplaceRuleEntity)

    @Query("UPDATE replace_rules SET is_enabled = :enabled WHERE id = :ruleId")
    suspend fun setEnabled(ruleId: Long, enabled: Boolean)

    @Query("DELETE FROM replace_rules WHERE id = :ruleId")
    suspend fun deleteById(ruleId: Long)

    @Query("SELECT COUNT(*) FROM replace_rules")
    suspend fun countAll(): Int

    @Query("SELECT * FROM replace_rules")
    suspend fun getAllSnapshot(): List<ReplaceRuleEntity>
}

data class DailyReadingAggregate(
    val dateIso: String,
    val totalDurationMs: Long,
    val totalWordsRead: Long,
    val totalPagesTurned: Int,
)

data class BookReadingSpeedAggregate(
    val bookId: Long,
    val totalDurationMs: Long,
    val totalWordsRead: Long,
) {
    /** 阅读速度（字/分钟），最少累积 10 秒阅读后给出稳定估算 */
    val wordsPerMinute: Float
        get() = if (totalDurationMs < 10_000L) 320f else (totalWordsRead * 60_000f) / totalDurationMs.toFloat()
}

@Dao
interface ReadingStatsDao {
    @Query("SELECT * FROM reading_stats")
    suspend fun getAllSnapshot(): List<ReadingStatsEntity>

    @Query("SELECT * FROM reading_stats WHERE book_id = :bookId AND date_iso = :dateIso LIMIT 1")
    suspend fun getByBookAndDate(bookId: Long, dateIso: String): ReadingStatsEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(stats: ReadingStatsEntity): Long

    @Transaction
    suspend fun recordSessionDelta(
        bookId: Long,
        dateIso: String,
        deltaDurationMs: Long,
        deltaWordsRead: Long,
        deltaPagesTurned: Int,
        nowEpochMs: Long = System.currentTimeMillis(),
    ) {
        val existing = getByBookAndDate(bookId, dateIso)
        if (existing == null) {
            upsert(
                ReadingStatsEntity(
                    bookId = bookId,
                    dateIso = dateIso,
                    readingDurationMs = deltaDurationMs.coerceAtLeast(0L),
                    wordsRead = deltaWordsRead.coerceAtLeast(0L),
                    pagesTurned = deltaPagesTurned.coerceAtLeast(0),
                    lastUpdatedEpochMs = nowEpochMs,
                )
            )
        } else {
            upsert(
                existing.copy(
                    readingDurationMs = existing.readingDurationMs + deltaDurationMs.coerceAtLeast(0L),
                    wordsRead = existing.wordsRead + deltaWordsRead.coerceAtLeast(0L),
                    pagesTurned = existing.pagesTurned + deltaPagesTurned.coerceAtLeast(0),
                    lastUpdatedEpochMs = nowEpochMs,
                )
            )
        }
    }

    @Query("SELECT COALESCE(SUM(reading_duration_ms), 0) FROM reading_stats")
    fun observeTotalReadingDurationMs(): Flow<Long>

    @Query("SELECT COALESCE(SUM(reading_duration_ms), 0) FROM reading_stats WHERE date_iso = :dateIso")
    fun observeDurationMsForDate(dateIso: String): Flow<Long>

    @Query("SELECT COALESCE(SUM(reading_duration_ms), 0) FROM reading_stats WHERE date_iso = :dateIso")
    suspend fun getDurationMsForDate(dateIso: String): Long

    @Query(
        """
        SELECT date_iso AS dateIso,
               SUM(reading_duration_ms) AS totalDurationMs,
               SUM(words_read) AS totalWordsRead,
               SUM(pages_turned) AS totalPagesTurned
        FROM reading_stats
        GROUP BY date_iso
        ORDER BY date_iso DESC
        """
    )
    fun observeDailyAggregates(): Flow<List<DailyReadingAggregate>>

    @Query(
        """
        SELECT book_id AS bookId,
               COALESCE(SUM(reading_duration_ms), 0) AS totalDurationMs,
               COALESCE(SUM(words_read), 0) AS totalWordsRead
        FROM reading_stats
        WHERE book_id = :bookId
        GROUP BY book_id
        """
    )
    fun observeBookSpeedAggregate(bookId: Long): Flow<BookReadingSpeedAggregate?>
}
