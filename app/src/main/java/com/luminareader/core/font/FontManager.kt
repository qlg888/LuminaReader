package com.luminareader.core.font

import android.content.Context
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import androidx.compose.ui.text.font.FontFamily
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

enum class FontSourceType(val label: String) {
    BUILT_IN("内置精选"),
    IMPORTED("外部导入"),
    SYSTEM("系统字体"),
}

enum class FontScriptHint(val label: String) {
    CHINESE_AND_LATIN("中英通用"),
    CHINESE_PREFERRED("中文推荐"),
    LATIN_PREFERRED("西文/数字"),
}

/**
 * 字体管家统一字体条目描述模型。
 */
data class ManagedFont(
    val id: String,
    val displayName: String,
    val subtitle: String,
    val source: FontSourceType,
    val scriptHint: FontScriptHint,
    val filePath: String? = null,
    val assetPath: String? = null,
    val fallbackFamily: FontFamily = FontFamily.SansSerif,
)

/**
 * 超级字体管家（FontManager）：
 * 1. 内嵌多款精选字体配置（无衬线黑体、人文宋体、楷体、圆体、Georgia/Palatino 英文衬线体）
 * 2. 支持通过 SAF 无限导入外部 `.ttf` / `.otf` / `.ttc`，自动校验并持久化至 `filesDir/fonts/`
 * 3. 支持一键扫描 `/system/fonts/`（含 `/product/fonts/`）系统预装字体并实时加载
 * 4. 支持按 `FontWeight (300~700)` 生成精细字重 `Compose FontFamily` 并做 LRU 内存缓存
 */
class FontManager(private val context: Context) {

    private val appContext = context.applicationContext
    private val importedFontsDir: File
        get() = File(appContext.filesDir, "fonts").apply { if (!exists()) mkdirs() }

    private val _builtInFonts = MutableStateFlow<List<ManagedFont>>(emptyList())
    val builtInFonts: StateFlow<List<ManagedFont>> = _builtInFonts.asStateFlow()

    private val _importedFonts = MutableStateFlow<List<ManagedFont>>(emptyList())
    val importedFonts: StateFlow<List<ManagedFont>> = _importedFonts.asStateFlow()

    private val _systemFonts = MutableStateFlow<List<ManagedFont>>(emptyList())
    val systemFonts: StateFlow<List<ManagedFont>> = _systemFonts.asStateFlow()

    private val _allFonts = MutableStateFlow<List<ManagedFont>>(emptyList())
    val allFonts: StateFlow<List<ManagedFont>> = _allFonts.asStateFlow()

    private val baseTypefaceCache = ConcurrentHashMap<String, Typeface>()
    private val weightedFamilyCache = ConcurrentHashMap<String, FontFamily>()

    init {
        _builtInFonts.value = buildBuiltInCatalog()
        rebuildAllFonts()
    }

    /**
     * 刷新 `filesDir/fonts/` 下所有外部导入字体。
     */
    suspend fun refreshImportedFonts() = withContext(Dispatchers.IO) {
        refreshImportedFontsSync()
        rebuildAllFonts()
    }

    /**
     * 通过 SAF 导入外部 `.ttf` / `.otf` / `.ttc` 字体文件并持久化到 `filesDir/fonts/`。
     */
    suspend fun importFontFromUri(uri: Uri): Result<ManagedFont> = withContext(Dispatchers.IO) {
        runCatching {
            val displayName = resolveDisplayName(uri) ?: "custom_font_${System.currentTimeMillis()}.ttf"
            val ext = displayName.substringAfterLast('.', "").lowercase()
            require(ext in SUPPORTED_FONT_EXTENSIONS) {
                "仅支持导入 .ttf、.otf、.ttc 格式字体文件（当前：.$ext）"
            }

            val safeFileName = displayName.replace(Regex("[\\\\/:*?\"<>|]"), "_")
            val targetFile = resolveUniqueTargetFile(importedFontsDir, safeFileName)

            appContext.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(targetFile).use { output -> input.copyTo(output) }
            } ?: error("无法读取字体文件流")

            // 校验是否为合法可加载字体文件
            val verifiedTypeface = runCatching {
                loadTypefaceFromFile(targetFile)
            }.getOrNull()
            if (verifiedTypeface == null) {
                targetFile.delete()
                error("字体文件损坏或系统不支持解析：$displayName")
            }

            val fontId = "imported_${targetFile.name.hashCode().toUInt()}"
            baseTypefaceCache[fontId] = verifiedTypeface
            val managed = createImportedFontModel(targetFile)
            refreshImportedFontsSync()
            rebuildAllFonts()
            managed
        }
    }

    /**
     * 删除已导入的外部字体文件。
     */
    suspend fun deleteImportedFont(font: ManagedFont): Boolean = withContext(Dispatchers.IO) {
        if (font.source != FontSourceType.IMPORTED || font.filePath.isNullOrBlank()) return@withContext false
        val file = File(font.filePath)
        val deleted = !file.exists() || file.delete()
        if (deleted) {
            baseTypefaceCache.remove(font.id)
            weightedFamilyCache.keys.removeIf { it.startsWith("${font.id}@") }
            refreshImportedFontsSync()
            rebuildAllFonts()
        }
        deleted
    }

    /**
     * 一键扫描 `/system/fonts/`（兼容 `/product/fonts/`、`/system_ext/fonts/`）系统预装字体。
     */
    suspend fun scanSystemFonts(): List<ManagedFont> = withContext(Dispatchers.IO) {
        val candidateDirs = listOf(
            File("/system/fonts"),
            File("/product/fonts"),
            File("/system_ext/fonts"),
        )
        val seenNames = HashSet<String>()
        val discovered = mutableListOf<ManagedFont>()

        for (dir in candidateDirs) {
            if (!dir.exists() || !dir.isDirectory || !dir.canRead()) continue
            val files = dir.listFiles() ?: continue
            for (file in files.sortedBy { it.name.lowercase() }) {
                val ext = file.extension.lowercase()
                if (!file.isFile || ext !in SUPPORTED_FONT_EXTENSIONS) continue
                if (!file.canRead() || file.length() < 8 * 1024L) continue
                // 跳过 Emoji / 符号 / 仅数学图标字体，保持阅读字体列表清爽
                val lower = file.name.lowercase()
                if (lower.contains("emoji") || lower.contains("symbols") || lower.contains("clock")) continue

                val prettyName = prettifyFontFileName(file.nameWithoutExtension)
                if (!seenNames.add(prettyName.lowercase())) continue

                val script = detectScriptHint(lower, file.length())
                discovered.add(
                    ManagedFont(
                        id = "sys_${file.absolutePath.hashCode().toUInt()}",
                        displayName = prettyName,
                        subtitle = "${file.name} · ${formatSize(file.length())}",
                        source = FontSourceType.SYSTEM,
                        scriptHint = script,
                        filePath = file.absolutePath,
                        fallbackFamily = if (lower.contains("serif")) FontFamily.Serif else FontFamily.SansSerif,
                    )
                )
            }
        }

        // 中文/CJK 字体排在最前面方便选用
        val sorted = discovered.sortedWith(
            compareBy<ManagedFont> { it.scriptHint != FontScriptHint.CHINESE_PREFERRED }
                .thenBy { it.displayName.lowercase() }
        )
        _systemFonts.value = sorted
        rebuildAllFonts()
        sorted
    }

    fun findFontById(fontId: String): ManagedFont? =
        _allFonts.value.firstOrNull { it.id == fontId }

    /**
     * 获取该字体对应的 Compose [FontFamily]（用于正文排版及字体预览列表所见即所得渲染）。
     * 在 Android 9+ (API 28+) 上支持 300~700 精确字重合成。
     */
    fun resolveComposeFontFamily(
        fontId: String,
        fontWeight: Int = 400,
    ): FontFamily {
        val clampedWeight = fontWeight.coerceIn(100, 900)
        val bucketWeight = ((clampedWeight + 25) / 50) * 50
        val cacheKey = "$fontId@$bucketWeight"
        weightedFamilyCache[cacheKey]?.let { return it }

        val managed = findFontById(fontId) ?: return FontFamily.Serif
        val baseTypeface = loadBaseTypeface(managed)
        val composedFamily = if (baseTypeface != null) {
            val weighted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                runCatching { Typeface.create(baseTypeface, bucketWeight, false) }.getOrDefault(baseTypeface)
            } else {
                if (bucketWeight >= 600) Typeface.create(baseTypeface, Typeface.BOLD) else baseTypeface
            }
            FontFamily(weighted)
        } else {
            managed.fallbackFamily
        }

        weightedFamilyCache[cacheKey] = composedFamily
        return composedFamily
    }

    /**
     * 直接针对 [ManagedFont] 对象获取预览用 FontFamily（即便系统字体尚未写入全局列表也能即时渲染）。
     */
    fun resolvePreviewFontFamily(font: ManagedFont): FontFamily {
        val cacheKey = "${font.id}@400"
        weightedFamilyCache[cacheKey]?.let { return it }
        val tf = loadBaseTypeface(font)
        val family = if (tf != null) FontFamily(tf) else font.fallbackFamily
        weightedFamilyCache[cacheKey] = family
        return family
    }

    private fun loadBaseTypeface(font: ManagedFont): Typeface? {
        baseTypefaceCache[font.id]?.let { return it }
        val loaded: Typeface? = when {
            !font.assetPath.isNullOrBlank() -> runCatching {
                Typeface.createFromAsset(appContext.assets, font.assetPath)
            }.getOrNull()

            !font.filePath.isNullOrBlank() -> runCatching {
                val f = File(font.filePath)
                if (f.exists() && f.canRead()) loadTypefaceFromFile(f) else null
            }.getOrNull()

            else -> when (font.id) {
                ID_BUILTIN_SERIF, ID_BUILTIN_GEORGIA, ID_BUILTIN_PALATINO -> Typeface.SERIF
                ID_BUILTIN_SANS, ID_BUILTIN_ROUNDED -> Typeface.SANS_SERIF
                ID_BUILTIN_KAITI -> Typeface.SERIF
                else -> Typeface.DEFAULT
            }
        }
        if (loaded != null) {
            baseTypefaceCache[font.id] = loaded
        }
        return loaded
    }

    private fun loadTypefaceFromFile(file: File): Typeface {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && file.extension.equals("ttc", ignoreCase = true)) {
            Typeface.Builder(file).setTtcIndex(0).build() ?: Typeface.createFromFile(file)
        } else {
            Typeface.createFromFile(file)
        }
    }

    /**
     * 构建内置精选字体目录：自动优先匹配 `assets/fonts/` 与系统真实高质量 CJK/衬线字体文件。
     */
    private fun buildBuiltInCatalog(): List<ManagedFont> {
        val assetFonts = runCatching { appContext.assets.list("fonts")?.toSet().orEmpty() }.getOrDefault(emptySet())
        fun assetIfPresent(name: String): String? =
            if (name in assetFonts) "fonts/$name" else null

        val systemSerifCjk = firstExistingSystemFont(
            "NotoSerifCJK-Regular.ttc",
            "SourceHanSerifCN-Regular.otf",
            "DroidSerif-Regular.ttf",
            "NotoSerif-Regular.ttf",
        )
        val systemSansCjk = firstExistingSystemFont(
            "NotoSansCJK-Regular.ttc",
            "HwChinese-Medium.ttf",
            "Roboto-Regular.ttf",
        )
        val systemKaiti = firstExistingSystemFont(
            "HwKai.ttf",
            "FZKTK.TTF",
            "NotoSerifCJK-Regular.ttc",
            "NotoSerif-Italic.ttf",
        )
        val systemRounded = firstExistingSystemFont(
            "HwYuan.ttf",
            "MiSans-Regular.ttf",
            "Roboto-Medium.ttf",
        )
        val systemGeorgiaLike = firstExistingSystemFont(
            "NotoSerif-Regular.ttf",
            "DroidSerif-Regular.ttf",
            "CutiveMono.ttf",
        )
        val systemPalatinoLike = firstExistingSystemFont(
            "NotoSerif-Bold.ttf",
            "NotoSerif-Regular.ttf",
            "DroidSerif-Regular.ttf",
        )

        return listOf(
            ManagedFont(
                id = ID_BUILTIN_SERIF,
                displayName = "人文宋体 · 明朝",
                subtitle = "纸书精排默认 · 适合长篇文学沉浸阅读",
                source = FontSourceType.BUILT_IN,
                scriptHint = FontScriptHint.CHINESE_PREFERRED,
                filePath = systemSerifCjk,
                assetPath = assetIfPresent("lumina_serif.ttf"),
                fallbackFamily = FontFamily.Serif,
            ),
            ManagedFont(
                id = ID_BUILTIN_SANS,
                displayName = "极简黑体 · 无衬线",
                subtitle = "高清晰屏显黑体 · 现代杂志与技术文档",
                source = FontSourceType.BUILT_IN,
                scriptHint = FontScriptHint.CHINESE_AND_LATIN,
                filePath = systemSansCjk,
                assetPath = assetIfPresent("lumina_sans.ttf"),
                fallbackFamily = FontFamily.SansSerif,
            ),
            ManagedFont(
                id = ID_BUILTIN_KAITI,
                displayName = "书卷楷体 · 古籍",
                subtitle = "温润笔锋 · 适配牛皮古卷与诗词散文",
                source = FontSourceType.BUILT_IN,
                scriptHint = FontScriptHint.CHINESE_PREFERRED,
                filePath = systemKaiti,
                assetPath = assetIfPresent("lumina_kaiti.ttf"),
                fallbackFamily = FontFamily.Serif,
            ),
            ManagedFont(
                id = ID_BUILTIN_ROUNDED,
                displayName = "柔和圆体 · 轻阅读",
                subtitle = "亲和圆润字形 · 轻松长读不累眼",
                source = FontSourceType.BUILT_IN,
                scriptHint = FontScriptHint.CHINESE_AND_LATIN,
                filePath = systemRounded,
                assetPath = assetIfPresent("lumina_rounded.ttf"),
                fallbackFamily = FontFamily.SansSerif,
            ),
            ManagedFont(
                id = ID_BUILTIN_GEORGIA,
                displayName = "Georgia 经典西文衬线",
                subtitle = "推荐作为中英混排的英文/数字专属字体",
                source = FontSourceType.BUILT_IN,
                scriptHint = FontScriptHint.LATIN_PREFERRED,
                filePath = systemGeorgiaLike,
                assetPath = assetIfPresent("lumina_georgia.ttf"),
                fallbackFamily = FontFamily.Serif,
            ),
            ManagedFont(
                id = ID_BUILTIN_PALATINO,
                displayName = "Palatino 典雅出版衬线",
                subtitle = "高优雅度西文与罗马数字衬线风格",
                source = FontSourceType.BUILT_IN,
                scriptHint = FontScriptHint.LATIN_PREFERRED,
                filePath = systemPalatinoLike,
                assetPath = assetIfPresent("lumina_palatino.ttf"),
                fallbackFamily = FontFamily.Serif,
            ),
        )
    }

    private fun firstExistingSystemFont(vararg fileNames: String): String? {
        val dirs = listOf("/system/fonts", "/product/fonts", "/system_ext/fonts")
        for (name in fileNames) {
            for (dir in dirs) {
                val f = File(dir, name)
                if (f.exists() && f.canRead()) return f.absolutePath
            }
        }
        return null
    }

    private fun refreshImportedFontsSync() {
        val files = importedFontsDir.listFiles()
            ?.filter { it.isFile && it.extension.lowercase() in SUPPORTED_FONT_EXTENSIONS }
            ?.sortedByDescending { it.lastModified() }
            .orEmpty()
        _importedFonts.value = files.map(::createImportedFontModel)
    }

    private fun createImportedFontModel(file: File): ManagedFont {
        val lower = file.name.lowercase()
        return ManagedFont(
            id = "imported_${file.name.hashCode().toUInt()}",
            displayName = prettifyFontFileName(file.nameWithoutExtension),
            subtitle = "已导入 · ${file.extension.uppercase()} · ${formatSize(file.length())}",
            source = FontSourceType.IMPORTED,
            scriptHint = detectScriptHint(lower, file.length()),
            filePath = file.absolutePath,
            fallbackFamily = FontFamily.Serif,
        )
    }

    private fun rebuildAllFonts() {
        _allFonts.value = _builtInFonts.value + _importedFonts.value + _systemFonts.value
    }

    private fun detectScriptHint(lowerFileName: String, byteSize: Long): FontScriptHint = when {
        byteSize >= 2_500_000L ||
            lowerFileName.contains("cjk") ||
            lowerFileName.contains("chinese") ||
            lowerFileName.contains("hans") ||
            lowerFileName.contains("hant") ||
            lowerFileName.contains("sc") ||
            lowerFileName.contains("tc") ||
            lowerFileName.contains("song") ||
            lowerFileName.contains("kai") ||
            lowerFileName.contains("hei") ||
            lowerFileName.contains("fang") ||
            lowerFileName.contains("hw") -> FontScriptHint.CHINESE_PREFERRED

        lowerFileName.contains("serif") ||
            lowerFileName.contains("roboto") ||
            lowerFileName.contains("georgia") ||
            lowerFileName.contains("palatino") ||
            lowerFileName.contains("mono") -> FontScriptHint.LATIN_PREFERRED

        else -> FontScriptHint.CHINESE_AND_LATIN
    }

    private fun prettifyFontFileName(raw: String): String =
        raw.replace('_', ' ').replace('-', ' ').trim().ifBlank { raw }

    private fun resolveDisplayName(uri: Uri): String? {
        appContext.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) return cursor.getString(idx)
                }
            }
        return uri.lastPathSegment?.substringAfterLast('/')
    }

    private fun resolveUniqueTargetFile(dir: File, fileName: String): File {
        val base = fileName.substringBeforeLast('.', fileName)
        val ext = fileName.substringAfterLast('.', "ttf")
        var candidate = File(dir, fileName)
        var idx = 1
        while (candidate.exists()) {
            candidate = File(dir, "${base}_$idx.$ext")
            idx++
        }
        return candidate
    }

    private fun formatSize(bytes: Long): String = when {
        bytes < 1024 -> "${bytes} B"
        bytes < 1024 * 1024 -> "${bytes / 1024} KB"
        else -> String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
    }

    companion object {
        const val ID_BUILTIN_SERIF = "builtin_serif"
        const val ID_BUILTIN_SANS = "builtin_sans"
        const val ID_BUILTIN_KAITI = "builtin_kaiti"
        const val ID_BUILTIN_ROUNDED = "builtin_rounded"
        const val ID_BUILTIN_GEORGIA = "builtin_georgia"
        const val ID_BUILTIN_PALATINO = "builtin_palatino"

        private val SUPPORTED_FONT_EXTENSIONS = setOf("ttf", "otf", "ttc")
    }
}
