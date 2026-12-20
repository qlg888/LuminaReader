package com.luminareader.core.designsystem

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LocalRippleConfiguration
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Koodo Reader × Apple Books 克制高级感语义色板：
 * - 摒弃刺眼的饱和蓝大色块，以温润纸感灰白 (#F7F7F8) + 纯白卡片 (#FFFFFF) + 暖亚麻 Hero (#EFEBE7) + 墨炭黑 (#232326) 为主轴
 * - 保留极低饱和度的莫兰迪柔色用于快捷图标与状态点缀
 */
@Immutable
data class IosSemanticColors(
    val isDark: Boolean,
    val background: Color,
    val groupedBackground: Color,
    val cardSurface: Color,
    val heroCardSurface: Color,
    val elevatedSurface: Color,
    val labelPrimary: Color,
    val labelSecondary: Color,
    val labelTertiary: Color,
    val separator: Color,
    /** 主强调色：墨炭黑（深色模式为柔白），用于主按钮、选中状态与标题锚点 */
    val accent: Color,
    val accentOnAccent: Color,
    val accentSoft: Color,
    /** 功能辅助蓝绿（仅用于开关、阅读进度条与图标小点缀，绝不铺满大按钮） */
    val tintBlue: Color,
    val positive: Color,
    val destructive: Color,
    val glassFill: Color,
    val glassFallbackFill: Color,
    val glassBorder: Color,
    val dragHandle: Color,
)

val LightIosColors = IosSemanticColors(
    isDark = false,
    background = Color(0xFFF7F7F8),
    groupedBackground = Color(0xFFF7F7F8),
    cardSurface = Color(0xFFFFFFFF),
    heroCardSurface = Color(0xFFEFEBE7),
    elevatedSurface = Color(0xFFFFFFFF),
    labelPrimary = Color(0xFF1F1F22),
    labelSecondary = Color(0xFF6E6E73),
    labelTertiary = Color(0xFF9C9CA3),
    separator = Color(0x14000000),
    accent = Color(0xFF262629),
    accentOnAccent = Color(0xFFFFFFFF),
    accentSoft = Color(0x12000000),
    tintBlue = Color(0xFF2B7DA8),
    positive = Color(0xFF1E9B78),
    destructive = Color(0xFFD64545),
    glassFill = Color(0xE8FFFFFF),
    glassFallbackFill = Color(0xF5FFFFFF),
    glassBorder = Color(0x14000000),
    dragHandle = Color(0x30000000),
)

val DarkIosColors = IosSemanticColors(
    isDark = true,
    background = Color(0xFF111214),
    groupedBackground = Color(0xFF111214),
    cardSurface = Color(0xFF1B1C1F),
    heroCardSurface = Color(0xFF242220),
    elevatedSurface = Color(0xFF222327),
    labelPrimary = Color(0xFFF2F2F4),
    labelSecondary = Color(0xFF9E9EA6),
    labelTertiary = Color(0xFF67676E),
    separator = Color(0x1FFFFFFF),
    accent = Color(0xFFF2F2F4),
    accentOnAccent = Color(0xFF141416),
    accentSoft = Color(0x1AFFFFFF),
    tintBlue = Color(0xFF5CA9D6),
    positive = Color(0xFF34C79B),
    destructive = Color(0xFFFF5C5C),
    glassFill = Color(0xD91B1C1F),
    glassFallbackFill = Color(0xF21B1C1F),
    glassBorder = Color(0x1AFFFFFF),
    dragHandle = Color(0x45FFFFFF),
)

/**
 * 统一尺寸与圆角规范（对齐 Koodo Reader 柔润大圆角与呼吸间距）。
 */
object IosTokens {
    val CardCornerRadius = 20.dp
    val SheetCornerRadius = 26.dp
    val SmallCornerRadius = 12.dp
    val HairlineWidth = 0.5.dp
    val HorizontalPadding = 20.dp
    val SectionSpacing = 18.dp
}

val LocalIosColors = staticCompositionLocalOf { LightIosColors }

private val LuminaTypography = Typography(
    displaySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 26.sp,
        lineHeight = 32.sp,
        letterSpacing = (-0.3).sp,
    ),
    headlineSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 20.sp,
        lineHeight = 26.sp,
        letterSpacing = (-0.2).sp,
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 22.sp,
    ),
    bodyLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 15.sp,
        lineHeight = 22.sp,
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp,
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 16.sp,
    ),
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LuminaTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val iosColors = if (darkTheme) DarkIosColors else LightIosColors
    val m3Scheme = if (darkTheme) {
        darkColorScheme(
            primary = iosColors.accent,
            background = iosColors.groupedBackground,
            surface = iosColors.cardSurface,
            onPrimary = iosColors.accentOnAccent,
            onBackground = iosColors.labelPrimary,
            onSurface = iosColors.labelPrimary,
            outline = iosColors.separator,
        )
    } else {
        lightColorScheme(
            primary = iosColors.accent,
            background = iosColors.groupedBackground,
            surface = iosColors.cardSurface,
            onPrimary = iosColors.accentOnAccent,
            onBackground = iosColors.labelPrimary,
            onSurface = iosColors.labelPrimary,
            outline = iosColors.separator,
        )
    }

    CompositionLocalProvider(
        LocalIosColors provides iosColors,
        LocalRippleConfiguration provides null,
    ) {
        MaterialTheme(
            colorScheme = m3Scheme,
            typography = LuminaTypography,
            content = content,
        )
    }
}

object LuminaThemeAccess {
    val colors: IosSemanticColors
        @Composable get() = LocalIosColors.current
}
