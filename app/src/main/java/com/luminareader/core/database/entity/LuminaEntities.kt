package com.luminareader.core.database.entity

import androidx.compose.runtime.Immutable
import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.luminareader.core.model.BookFormat
import com.luminareader.core.model.HighlightColor
import com.luminareader.core.model.HighlightStyle

/**
 * 1. 书籍主表：保存书架展示、解析元信息、当前阅读锚点与书架分组。
 */
@Immutable
@Entity(
    tableName = "books",
    indices = [
        Index(value = ["file_path"], unique = true),
        Index(value = ["file_hash"]),
        Index(value = ["group_name"]),
        Index(value = ["last_read_at"]),
        Index(value = ["is_pinned", "last_read_at", "added_at"]),
    ]
)
data class BookEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val title: String,
    val author: String = "未知作者",
    val description: String = "",
    val format: BookFormat,
    @ColumnInfo(name = "file_path")
    val filePath: String,
    @ColumnInfo(name = "file_size_bytes")
    val fileSizeBytes: Long = 0L,
    @ColumnInfo(name = "file_hash")
    val fileHash: String = "",
    val encoding: String = "UTF-8",
    @ColumnInfo(name = "cover_path")
    val coverPath: String? = null,
    @ColumnInfo(name = "group_name")
    val groupName: String = "默认书架",
    @ColumnInfo(name = "total_chapters")
    val totalChapters: Int = 0,
    @ColumnInfo(name = "total_words")
    val totalWords: Long = 0L,
    @ColumnInfo(name = "total_pages")
    val totalPages: Int = 0,
    @ColumnInfo(name = "current_chapter_index")
    val currentChapterIndex: Int = 0,
    @ColumnInfo(name = "current_char_offset")
    val currentCharOffset: Long = 0L,
    @ColumnInfo(name = "current_page_index")
    val currentPageIndex: Int = 0,
    @ColumnInfo(name = "reading_progress")
    val readingProgress: Float = 0f,
    @ColumnInfo(name = "is_pinned")
    val isPinned: Boolean = false,
    @ColumnInfo(name = "is_finished")
    val isFinished: Boolean = false,
    @ColumnInfo(name = "has_custom_config")
    val hasCustomConfig: Boolean = false,
    @ColumnInfo(name = "added_at")
    val addedAtEpochMs: Long = System.currentTimeMillis(),
    @ColumnInfo(name = "last_read_at")
    val lastReadAtEpochMs: Long = 0L,
)

/**
 * 2. 章节目录索引表：支持 TXT 字节偏移分章、EPUB/FB2 多级目录与 PDF/CBZ 页索引。
 */
@Immutable
@Entity(
    tableName = "chapter_indices",
    foreignKeys = [
        ForeignKey(
            entity = BookEntity::class,
            parentColumns = ["id"],
            childColumns = ["book_id"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["book_id", "chapter_order"], unique = true),
        Index(value = ["book_id"]),
    ]
)
data class ChapterIndexEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    @ColumnInfo(name = "book_id")
    val bookId: Long,
    @ColumnInfo(name = "chapter_order")
    val chapterOrder: Int,
    val title: String,
    /** 目录层级：0=卷/部，1=章，2=节 */
    val level: Int = 0,
    /** TXT 流式字节起始偏移（或字符偏移） */
    @ColumnInfo(name = "start_offset")
    val startOffset: Long = 0L,
    /** TXT 流式字节结束偏移 */
    @ColumnInfo(name = "end_offset")
    val endOffset: Long = 0L,
    /** EPUB spine href / PDF 页码 / 漫画条目名 */
    val href: String? = null,
    @ColumnInfo(name = "word_count")
    val wordCount: Int = 0,
)

/**
 * 3. 书签表。
 */
@Immutable
@Entity(
    tableName = "bookmarks",
    foreignKeys = [
        ForeignKey(
            entity = BookEntity::class,
            parentColumns = ["id"],
            childColumns = ["book_id"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["book_id", "created_at"]),
    ]
)
data class BookmarkEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    @ColumnInfo(name = "book_id")
    val bookId: Long,
    @ColumnInfo(name = "chapter_index")
    val chapterIndex: Int,
    @ColumnInfo(name = "chapter_title")
    val chapterTitle: String,
    @ColumnInfo(name = "char_offset")
    val charOffset: Long,
    @ColumnInfo(name = "page_index")
    val pageIndex: Int = 0,
    val progress: Float = 0f,
    val excerpt: String = "",
    val note: String? = null,
    @ColumnInfo(name = "created_at")
    val createdAtEpochMs: Long = System.currentTimeMillis(),
)

/**
 * 4. 划线与批注笔记表：支持 4 色荧光笔、下划线、波浪线与金句卡片分享源数据。
 */
@Immutable
@Entity(
    tableName = "highlights",
    foreignKeys = [
        ForeignKey(
            entity = BookEntity::class,
            parentColumns = ["id"],
            childColumns = ["book_id"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["book_id", "chapter_index"]),
        Index(value = ["book_id", "created_at"]),
    ]
)
data class HighlightEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    @ColumnInfo(name = "book_id")
    val bookId: Long,
    @ColumnInfo(name = "chapter_index")
    val chapterIndex: Int,
    @ColumnInfo(name = "chapter_title")
    val chapterTitle: String,
    @ColumnInfo(name = "start_offset")
    val startOffset: Long,
    @ColumnInfo(name = "end_offset")
    val endOffset: Long,
    @ColumnInfo(name = "selected_text")
    val selectedText: String,
    val note: String? = null,
    val color: HighlightColor = HighlightColor.YELLOW,
    val style: HighlightStyle = HighlightStyle.MARKER,
    @ColumnInfo(name = "created_at")
    val createdAtEpochMs: Long = System.currentTimeMillis(),
    @ColumnInfo(name = "updated_at")
    val updatedAtEpochMs: Long = System.currentTimeMillis(),
)

/**
 * 5. 正则净化与文本替换规则表：支持全局生效或针对单书生效。
 */
@Immutable
@Entity(
    tableName = "replace_rules",
    indices = [
        Index(value = ["is_enabled", "sort_order"]),
        Index(value = ["scope_book_id"]),
    ]
)
data class ReplaceRuleEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val name: String,
    @ColumnInfo(name = "group_name")
    val groupName: String = "默认净化",
    val pattern: String,
    val replacement: String = "",
    @ColumnInfo(name = "is_regex")
    val isRegex: Boolean = true,
    @ColumnInfo(name = "is_enabled")
    val isEnabled: Boolean = true,
    /** null 表示全局规则；非空表示仅作用于指定 bookId */
    @ColumnInfo(name = "scope_book_id")
    val scopeBookId: Long? = null,
    @ColumnInfo(name = "apply_to_title")
    val applyToTitle: Boolean = false,
    @ColumnInfo(name = "apply_to_content")
    val applyToContent: Boolean = true,
    @ColumnInfo(name = "sort_order")
    val sortOrder: Int = 0,
    @ColumnInfo(name = "created_at")
    val createdAtEpochMs: Long = System.currentTimeMillis(),
)

/**
 * 6. 阅读数据统计表（按书 + 自然日聚合）：支撑总时长、今日分钟数、连续打卡日历、阅读速度估算。
 */
@Immutable
@Entity(
    tableName = "reading_stats",
    foreignKeys = [
        ForeignKey(
            entity = BookEntity::class,
            parentColumns = ["id"],
            childColumns = ["book_id"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["book_id", "date_iso"], unique = true),
        Index(value = ["date_iso"]),
    ]
)
data class ReadingStatsEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    @ColumnInfo(name = "book_id")
    val bookId: Long,
    /** 格式 YYYY-MM-DD（本地时区） */
    @ColumnInfo(name = "date_iso")
    val dateIso: String,
    @ColumnInfo(name = "reading_duration_ms")
    val readingDurationMs: Long = 0L,
    @ColumnInfo(name = "words_read")
    val wordsRead: Long = 0L,
    @ColumnInfo(name = "pages_turned")
    val pagesTurned: Int = 0,
    @ColumnInfo(name = "last_updated_at")
    val lastUpdatedEpochMs: Long = System.currentTimeMillis(),
)
