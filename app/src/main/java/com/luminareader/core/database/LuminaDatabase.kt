package com.luminareader.core.database

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.luminareader.core.database.dao.BookDao
import com.luminareader.core.database.dao.BookmarkDao
import com.luminareader.core.database.dao.ChapterIndexDao
import com.luminareader.core.database.dao.HighlightDao
import com.luminareader.core.database.dao.ReadingStatsDao
import com.luminareader.core.database.dao.ReplaceRuleDao
import com.luminareader.core.database.entity.BookEntity
import com.luminareader.core.database.entity.BookmarkEntity
import com.luminareader.core.database.entity.ChapterIndexEntity
import com.luminareader.core.database.entity.HighlightEntity
import com.luminareader.core.database.entity.ReadingStatsEntity
import com.luminareader.core.database.entity.ReplaceRuleEntity

@Database(
    entities = [
        BookEntity::class,
        ChapterIndexEntity::class,
        BookmarkEntity::class,
        HighlightEntity::class,
        ReplaceRuleEntity::class,
        ReadingStatsEntity::class,
    ],
    version = 2,
    exportSchema = true,
)
@TypeConverters(LuminaConverters::class)
abstract class LuminaDatabase : RoomDatabase() {
    abstract fun bookDao(): BookDao
    abstract fun chapterIndexDao(): ChapterIndexDao
    abstract fun bookmarkDao(): BookmarkDao
    abstract fun highlightDao(): HighlightDao
    abstract fun replaceRuleDao(): ReplaceRuleDao
    abstract fun readingStatsDao(): ReadingStatsDao

    companion object {
        private const val DATABASE_NAME = "lumina_reader.db"

        @Volatile
        private var instance: LuminaDatabase? = null

        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_books_file_hash` ON `books` (`file_hash`)")
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_books_is_pinned_last_read_at_added_at` " +
                        "ON `books` (`is_pinned`, `last_read_at`, `added_at`)"
                )
            }
        }

        fun getInstance(context: Context): LuminaDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    LuminaDatabase::class.java,
                    DATABASE_NAME,
                )
                    .addMigrations(MIGRATION_1_2)
                    .setJournalMode(JournalMode.WRITE_AHEAD_LOGGING)
                    .build()
                    .also { instance = it }
            }
        }

        /**
         * 首次初始化时写入的默认实用净化规则（可在净化管理器中随时编辑/关闭）。
         */
        fun defaultReplaceRules(): List<ReplaceRuleEntity> = listOf(
            ReplaceRuleEntity(
                name = "合并连续多余空行",
                groupName = "排版净化",
                pattern = "\\n{3,}",
                replacement = "\n\n",
                isRegex = true,
                isEnabled = true,
                sortOrder = 1,
            ),
            ReplaceRuleEntity(
                name = "清理常见站点广告尾注",
                groupName = "广告水印",
                pattern = "(?m)^.*(手机版阅读网址|请收藏本站|最新章节请访问|笔趣阁|天才一秒记住).*$",
                replacement = "",
                isRegex = true,
                isEnabled = true,
                sortOrder = 2,
            ),
            ReplaceRuleEntity(
                name = "移除零宽字符与异常控制符",
                groupName = "乱码修复",
                pattern = "[\\u200B-\\u200D\\uFEFF]",
                replacement = "",
                isRegex = true,
                isEnabled = true,
                sortOrder = 3,
            ),
        )
    }
}
