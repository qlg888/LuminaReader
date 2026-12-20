package com.luminareader.core.model

import androidx.compose.runtime.Immutable

/**
 * 全格式电子书 / 文档 / 漫画支持枚举。
 */
enum class BookFormat(
    val extensions: List<String>,
    val category: FormatCategory,
    val displayName: String,
) {
    TXT(listOf("txt"), FormatCategory.REFLOWABLE_TEXT, "TXT"),
    EPUB(listOf("epub"), FormatCategory.REFLOWABLE_EBOOK, "EPUB"),
    MOBI(listOf("mobi", "prc"), FormatCategory.REFLOWABLE_EBOOK, "MOBI"),
    AZW3(listOf("azw3", "azw", "kf8"), FormatCategory.REFLOWABLE_EBOOK, "AZW3"),
    FB2(listOf("fb2"), FormatCategory.REFLOWABLE_EBOOK, "FB2"),
    PDF(listOf("pdf"), FormatCategory.FIXED_LAYOUT, "PDF"),
    DJVU(listOf("djvu", "djv"), FormatCategory.FIXED_LAYOUT, "DJVU"),
    XPS(listOf("xps", "oxps"), FormatCategory.FIXED_LAYOUT, "XPS"),
    CBZ(listOf("cbz", "zip"), FormatCategory.COMIC, "CBZ"),
    CBR(listOf("cbr", "rar"), FormatCategory.COMIC, "CBR"),
    DOCX(listOf("docx"), FormatCategory.OFFICE_WEB, "DOCX"),
    RTF(listOf("rtf"), FormatCategory.OFFICE_WEB, "RTF"),
    HTML(listOf("html", "htm", "xhtml"), FormatCategory.OFFICE_WEB, "HTML"),
    MD(listOf("md", "markdown"), FormatCategory.OFFICE_WEB, "Markdown");

    companion object {
        fun fromExtension(ext: String): BookFormat? {
            val normalized = ext.trim().lowercase().removePrefix(".")
            return entries.firstOrNull { normalized in it.extensions }
        }

        fun fromFileName(fileName: String): BookFormat? {
            val ext = fileName.substringAfterLast('.', missingDelimiterValue = "")
            return fromExtension(ext)
        }
    }
}

enum class FormatCategory {
    REFLOWABLE_TEXT,
    REFLOWABLE_EBOOK,
    FIXED_LAYOUT,
    COMIC,
    OFFICE_WEB,
}

enum class HighlightColor(val hexArgb: Long, val label: String) {
    YELLOW(0x66FFD60A, "暖阳黄"),
    GREEN(0x6634C759, "青柠绿"),
    BLUE(0x66007AFF, "晴空蓝"),
    PINK(0x66FF2D55, "樱花粉"),
}

enum class HighlightStyle(val label: String) {
    MARKER("荧光笔"),
    UNDERLINE("直线"),
    WAVY_LINE("波浪线"),
}

enum class PageFlipMode(val label: String) {
    CURL_SIMULATION("仿真卷页"),
    SLIDE_COVER("覆盖平移"),
    VERTICAL_SCROLL("上下滚动"),
    INSTANT("无动画"),
}

enum class ChineseConversionMode(val label: String) {
    NONE("原样"),
    TO_SIMPLIFIED("转简体"),
    TO_TRADITIONAL("转繁体"),
}

enum class ComicReadingDirection(val label: String) {
    LEFT_TO_RIGHT("左 → 右"),
    RIGHT_TO_LEFT("右 → 左 (日漫)"),
    VERTICAL_WEBTOON("上下条漫"),
}

enum class ReaderThemeId(val label: String) {
    PURE_WHITE("白天"),
    APPLE_WARM_PAPER("羊皮"),
    KRAFT_PARCHMENT("古卷"),
    EYE_CARE_GREEN("护眼"),
    MORNING_MIST("晨雾"),
    WISTERIA_MIST("紫萝"),
    SAKURA_PAPER("樱花"),
    SERENE_MIDNIGHT_BLUE("深蓝夜"),
    OLED_PURE_BLACK("黑夜"),
    CUSTOM("自定义"),
}

enum class PaperTextureStyle(val label: String) {
    NONE("素面"),
    RICE_PAPER("宣纸纤维"),
    SOFT_DOT_GRID("手账微点"),
}

enum class TapZoneCommand(val label: String, val shortLabel: String) {
    PREV_PAGE("上一页", "上页"),
    NEXT_PAGE("下一页", "下页"),
    TOGGLE_MENU("唤出菜单", "菜单"),
    NONE("无操作", "无"),
}

enum class ScreenOrientationMode(val label: String) {
    SYSTEM("跟随系统"),
    PORTRAIT("锁定竖屏"),
    LANDSCAPE("锁定横屏"),
}

/**
 * 完整排版与阅读体验配置（同时支持全局配置与单书独立覆盖）。
 */
@Immutable
data class ReadingConfig(
    val themeId: ReaderThemeId = ReaderThemeId.APPLE_WARM_PAPER,
    val followSystemDarkMode: Boolean = false,
    val customBackgroundArgb: Long = 0xFFF8F1E3,
    val customTextArgb: Long = 0xFF332B24,
    val customBackgroundImagePath: String? = null,
    val paperTexture: PaperTextureStyle = PaperTextureStyle.NONE,
    val warmFilterStrength: Float = 0f,
    val focusRulerEnabled: Boolean = false,
    val fontSizeSp: Float = 18.5f,
    val lineHeightMultiplier: Float = 1.65f,
    val paragraphSpacingDp: Float = 12f,
    val letterSpacingEm: Float = 0.02f,
    val marginTopDp: Float = 44f,
    val marginBottomDp: Float = 36f,
    val marginStartDp: Float = 22f,
    val marginEndDp: Float = 22f,
    val firstLineIndentEnabled: Boolean = true,
    val twoColumnMode: Boolean = false,
    val chineseFontId: String = "builtin_serif",
    val latinFontId: String = "builtin_georgia",
    val fontWeight: Int = 400,
    val textStrokeWidthPx: Float = 0f,
    val panguSpacingEnabled: Boolean = true,
    val chineseConversionMode: ChineseConversionMode = ChineseConversionMode.NONE,
    val pageFlipMode: PageFlipMode = PageFlipMode.CURL_SIMULATION,
    /** 九宫格（3×3 行优先，索引 0..8）自定义触摸热区映射 */
    val tapZoneCommands: List<TapZoneCommand> = DEFAULT_TAP_ZONES,
    val volumeKeyTurnPage: Boolean = true,
    val showMinimalFooter: Boolean = true,
    val keepScreenOn: Boolean = false,
    val screenOrientation: ScreenOrientationMode = ScreenOrientationMode.SYSTEM,
    val leftEdgeBrightnessGesture: Boolean = true,
    val autoBrightness: Boolean = true,
    val manualBrightness: Float = 0.72f,
    val autoScrollSpeedPxPerSec: Float = 60f,
    val ttsSpeechRate: Float = 1.0f,
    val ttsPitch: Float = 1.0f,
    val ttsVoiceName: String = "",
    val pdfNightInvert: Boolean = false,
    val pdfAutoCropMargin: Boolean = true,
    val comicDirection: ComicReadingDirection = ComicReadingDirection.RIGHT_TO_LEFT,
    val comicDoublePageSpread: Boolean = false,
) {
    companion object {
        val DEFAULT_TAP_ZONES: List<TapZoneCommand> = listOf(
            TapZoneCommand.PREV_PAGE, TapZoneCommand.PREV_PAGE, TapZoneCommand.NEXT_PAGE,
            TapZoneCommand.PREV_PAGE, TapZoneCommand.TOGGLE_MENU, TapZoneCommand.NEXT_PAGE,
            TapZoneCommand.PREV_PAGE, TapZoneCommand.NEXT_PAGE, TapZoneCommand.NEXT_PAGE,
        )
        val RIGHT_HAND_ONE_THUMB_ZONES: List<TapZoneCommand> = listOf(
            TapZoneCommand.PREV_PAGE, TapZoneCommand.NEXT_PAGE, TapZoneCommand.NEXT_PAGE,
            TapZoneCommand.PREV_PAGE, TapZoneCommand.TOGGLE_MENU, TapZoneCommand.NEXT_PAGE,
            TapZoneCommand.NEXT_PAGE, TapZoneCommand.NEXT_PAGE, TapZoneCommand.NEXT_PAGE,
        )
        val ALL_NEXT_CENTER_MENU_ZONES: List<TapZoneCommand> = listOf(
            TapZoneCommand.NEXT_PAGE, TapZoneCommand.NEXT_PAGE, TapZoneCommand.NEXT_PAGE,
            TapZoneCommand.NEXT_PAGE, TapZoneCommand.TOGGLE_MENU, TapZoneCommand.NEXT_PAGE,
            TapZoneCommand.NEXT_PAGE, TapZoneCommand.NEXT_PAGE, TapZoneCommand.NEXT_PAGE,
        )
    }
}

/**
 * 可保存、可一键切换的「Aa 排版预设方案」。
 */
@Immutable
data class TypographyPreset(
    val id: String,
    val name: String,
    val config: ReadingConfig,
)
