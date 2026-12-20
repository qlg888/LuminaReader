package com.luminareader.core.designsystem

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import com.luminareader.core.model.ReaderThemeId
import com.luminareader.core.model.ReadingConfig

@Immutable
data class ReaderThemePalette(
    val id: ReaderThemeId,
    val name: String,
    val background: Color,
    val text: Color,
    val secondaryText: Color,
    val accent: Color,
    val surfaceOverlay: Color,
    val divider: Color,
    val pillBorder: Color,
    val isDark: Boolean,
)

/**
 * 精选纸感阅读主题库（兼容原 6 套经典主题 + Koodo 标志性 8 套胶囊色系）。
 */
object ReaderThemes {
    val PureWhite = ReaderThemePalette(
        id = ReaderThemeId.PURE_WHITE,
        name = "白天",
        background = Color(0xFFFFFFFF),
        text = Color(0xFF1D1D1F),
        secondaryText = Color(0xFF7A7A80),
        accent = Color(0xFF262629),
        surfaceOverlay = Color(0xF7FFFFFF),
        divider = Color(0x14000000),
        pillBorder = Color(0xFF262629),
        isDark = false,
    )

    val AppleWarmPaper = ReaderThemePalette(
        id = ReaderThemeId.APPLE_WARM_PAPER,
        name = "羊皮",
        background = Color(0xFFF6EFE2),
        text = Color(0xFF332B24),
        secondaryText = Color(0xFF7E7062),
        accent = Color(0xFF7A593C),
        surfaceOverlay = Color(0xF7FAF5EC),
        divider = Color(0x1C332B24),
        pillBorder = Color(0xFF8C6B49),
        isDark = false,
    )

    val KraftParchment = ReaderThemePalette(
        id = ReaderThemeId.KRAFT_PARCHMENT,
        name = "古卷",
        background = Color(0xFFEDE2CE),
        text = Color(0xFF3B2E22),
        secondaryText = Color(0xFF7C6A58),
        accent = Color(0xFF6B4C32),
        surfaceOverlay = Color(0xF7F4ECE0),
        divider = Color(0x203B2E22),
        pillBorder = Color(0xFF6E533B),
        isDark = false,
    )

    val EyeCareGreen = ReaderThemePalette(
        id = ReaderThemeId.EYE_CARE_GREEN,
        name = "护眼",
        background = Color(0xFFCCE8CF),
        text = Color(0xFF223326),
        secondaryText = Color(0xFF536F58),
        accent = Color(0xFF2A6B3E),
        surfaceOverlay = Color(0xF7DCF0DE),
        divider = Color(0x1E223326),
        pillBorder = Color(0xFF386B46),
        isDark = false,
    )

    val MorningMist = ReaderThemePalette(
        id = ReaderThemeId.MORNING_MIST,
        name = "晨雾",
        background = Color(0xFFEDF3F8),
        text = Color(0xFF22303C),
        secondaryText = Color(0xFF677887),
        accent = Color(0xFF2F5373),
        surfaceOverlay = Color(0xF7F5F9FC),
        divider = Color(0x1A22303C),
        pillBorder = Color(0xFF34526E),
        isDark = false,
    )

    val WisteriaMist = ReaderThemePalette(
        id = ReaderThemeId.WISTERIA_MIST,
        name = "紫萝",
        background = Color(0xFFF0EBF7),
        text = Color(0xFF2D2538),
        secondaryText = Color(0xFF746A82),
        accent = Color(0xFF5A4575),
        surfaceOverlay = Color(0xF7F7F4FB),
        divider = Color(0x1A2D2538),
        pillBorder = Color(0xFF5F4A78),
        isDark = false,
    )

    val SakuraPaper = ReaderThemePalette(
        id = ReaderThemeId.SAKURA_PAPER,
        name = "樱花",
        background = Color(0xFFFAF0F3),
        text = Color(0xFF38242B),
        secondaryText = Color(0xFF846872),
        accent = Color(0xFF8C4A5E),
        surfaceOverlay = Color(0xF7FDF7F9),
        divider = Color(0x1A38242B),
        pillBorder = Color(0xFF7D4858),
        isDark = false,
    )

    val SereneMidnightBlue = ReaderThemePalette(
        id = ReaderThemeId.SERENE_MIDNIGHT_BLUE,
        name = "深蓝夜",
        background = Color(0xFF151C26),
        text = Color(0xFFA8B5C4),
        secondaryText = Color(0xFF6E7D90),
        accent = Color(0xFF7FB8E6),
        surfaceOverlay = Color(0xF51B2330),
        divider = Color(0x24FFFFFF),
        pillBorder = Color(0xFF3A4E66),
        isDark = true,
    )

    val OledPureBlack = ReaderThemePalette(
        id = ReaderThemeId.OLED_PURE_BLACK,
        name = "黑夜",
        background = Color(0xFF121315),
        text = Color(0xFFB0B3B8),
        secondaryText = Color(0xFF6E7177),
        accent = Color(0xFFE5E5EA),
        surfaceOverlay = Color(0xF51A1B1E),
        divider = Color(0x22FFFFFF),
        pillBorder = Color(0xFF2E3036),
        isDark = true,
    )

    /** 8 套 Koodo 风格 2×4 圆胶囊主题（含羊皮/护眼/白天/黑夜/古卷/晨雾/紫萝/樱花） */
    val QuickEightThemes: List<ReaderThemePalette> = listOf(
        AppleWarmPaper,
        EyeCareGreen,
        PureWhite,
        OledPureBlack,
        KraftParchment,
        MorningMist,
        WisteriaMist,
        SakuraPaper,
    )

    val BuiltInThemes: List<ReaderThemePalette> = listOf(
        PureWhite,
        AppleWarmPaper,
        KraftParchment,
        EyeCareGreen,
        SereneMidnightBlue,
        OledPureBlack,
    )

    fun resolve(config: ReadingConfig): ReaderThemePalette {
        return when (config.themeId) {
            ReaderThemeId.PURE_WHITE -> PureWhite
            ReaderThemeId.APPLE_WARM_PAPER -> AppleWarmPaper
            ReaderThemeId.KRAFT_PARCHMENT -> KraftParchment
            ReaderThemeId.EYE_CARE_GREEN -> EyeCareGreen
            ReaderThemeId.MORNING_MIST -> MorningMist
            ReaderThemeId.WISTERIA_MIST -> WisteriaMist
            ReaderThemeId.SAKURA_PAPER -> SakuraPaper
            ReaderThemeId.SERENE_MIDNIGHT_BLUE -> SereneMidnightBlue
            ReaderThemeId.OLED_PURE_BLACK -> OledPureBlack
            ReaderThemeId.CUSTOM -> {
                val bg = Color(config.customBackgroundArgb)
                val fg = Color(config.customTextArgb)
                val dark = bg.luminance() < 0.35f
                ReaderThemePalette(
                    id = ReaderThemeId.CUSTOM,
                    name = "自定义",
                    background = bg,
                    text = fg,
                    secondaryText = fg.copy(alpha = 0.62f),
                    accent = if (dark) Color(0xFFE5E5EA) else Color(0xFF262629),
                    surfaceOverlay = if (dark) Color(0xF51B1C1F) else Color(0xF7FFFFFF),
                    divider = fg.copy(alpha = 0.16f),
                    pillBorder = fg.copy(alpha = 0.45f),
                    isDark = dark,
                )
            }
        }
    }
}
