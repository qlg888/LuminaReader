package com.luminareader

import android.app.Application
import com.luminareader.core.backup.LibraryBackupManager
import com.luminareader.core.backup.WebDavSyncManager
import com.luminareader.core.database.LuminaDatabase
import com.luminareader.core.datastore.ReaderPreferencesRepository
import com.luminareader.core.font.FontManager
import com.luminareader.core.parser.BookImportManager
import com.luminareader.core.parser.BookParserRegistry
import com.luminareader.core.transfer.WifiBookTransferServer
import com.luminareader.core.tts.ReaderTtsManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * 轻量按需懒加载依赖容器（冷启动零冗余对象与磁盘 I/O 阻塞，按需线程安全初始化）。
 */
class LuminaContainer(application: Application) {
    val database: LuminaDatabase by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        LuminaDatabase.getInstance(application)
    }
    val preferencesRepository: ReaderPreferencesRepository by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        ReaderPreferencesRepository(application)
    }
    val parserRegistry: BookParserRegistry by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        BookParserRegistry()
    }
    val bookImportManager: BookImportManager by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        BookImportManager(application, database, parserRegistry)
    }
    val fontManager: FontManager by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        FontManager(application)
    }
    val ttsManager: ReaderTtsManager by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        ReaderTtsManager(application)
    }
    val wifiTransferServer: WifiBookTransferServer by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        WifiBookTransferServer(application, database, bookImportManager, backupManager)
    }
    val backupManager: LibraryBackupManager by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        LibraryBackupManager(application, database, preferencesRepository)
    }
    val webDavSyncManager: WebDavSyncManager by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        WebDavSyncManager(backupManager, preferencesRepository)
    }
}

class LuminaApp : Application() {

    lateinit var container: LuminaContainer
        private set

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        container = LuminaContainer(this)
        seedDefaultsIfNeeded()
    }

    private fun seedDefaultsIfNeeded() {
        appScope.launch {
            // 后台异步预热导入字体目录，彻底消除主线程冷启动磁盘扫描；若用户选用了系统字体则自动恢复扫描
            container.fontManager.refreshImportedFonts()
            val cfg = runCatching { container.preferencesRepository.globalConfigFlow.first() }.getOrNull()
            if (cfg != null && (cfg.chineseFontId.startsWith("sys_") || cfg.latinFontId.startsWith("sys_"))) {
                container.fontManager.scanSystemFonts()
            }
            val replaceRuleDao = container.database.replaceRuleDao()
            if (replaceRuleDao.countAll() == 0) {
                replaceRuleDao.insertAll(LuminaDatabase.defaultReplaceRules())
            }
            // 仅精准查询含下划线的历史书名，300+ 本大书库冷启动零全表扫描
            val hashPrefixRegex = Regex("^[0-9a-f]{12}_(.+)$")
            val bookDao = container.database.bookDao()
            val candidates = bookDao.findBooksWithUnderscoreTitle()
            for (book in candidates) {
                val match = hashPrefixRegex.matchEntire(book.title)
                if (match != null) {
                    bookDao.update(book.copy(title = match.groupValues[1]))
                }
            }
        }
    }
}
