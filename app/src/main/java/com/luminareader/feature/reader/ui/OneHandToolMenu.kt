package com.luminareader.feature.reader.ui

import android.view.HapticFeedbackConstants
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.OpenWith
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.luminareader.core.designsystem.IosHairlineDivider
import com.luminareader.core.designsystem.LuminaThemeAccess
import com.luminareader.core.designsystem.ReaderThemePalette

data class OneHandToolMenuActions(
    val onOpenFullHud: () -> Unit,
    val onOpenToc: () -> Unit,
    val onToggleBookmark: () -> Unit,
    val onToggleDayNight: () -> Unit = {},
    val onOpenQuickSettings: () -> Unit,
    val onStartEditPosition: () -> Unit,
    val onSwitchHand: () -> Unit,
    val onTempHide: () -> Unit,
    val onExitReader: () -> Unit,
)

/**
 * 同组单手工具钮与弹层菜单：
 * - 紧贴双翻页键正下方，大拇指无需跨越屏幕即可呼出目录、书签、单手设置、定位拖拽、一键换手与退出阅读
 */
@Composable
fun OneHandToolMenuButton(
    sizeDp: Dp,
    baseOpacity: Float,
    rightHand: Boolean,
    palette: ReaderThemePalette,
    actions: OneHandToolMenuActions,
    heightDp: Dp = sizeDp,
    shape: Shape = CircleShape,
) {
    val view = LocalView.current
    val uiColors = LuminaThemeAccess.colors
    var expanded by remember { mutableStateOf(false) }

    val effectiveAlpha = if (expanded) {
        (baseOpacity * 1.4f).coerceAtMost(0.88f)
    } else {
        (baseOpacity * 0.92f).coerceIn(0.18f, 0.85f)
    }
    // 随当前阅读纸张自动融合色调（羊皮暖咖 / 护眼深松 / 黑夜静炭），告别生硬灰块
    val containerColor = if (palette.isDark) {
        Color(0xFF2C2C32).copy(alpha = effectiveAlpha)
    } else {
        palette.text.copy(alpha = (effectiveAlpha * 0.56f).coerceIn(0.10f, 0.72f))
    }

    Box(contentAlignment = Alignment.Center) {
        Box(
            modifier = Modifier
                .width(sizeDp)
                .height(heightDp)
                .shadow(2.dp, shape, spotColor = Color.Black.copy(alpha = 0.16f))
                .clip(shape)
                .background(containerColor)
                .border(0.6.dp, Color.White.copy(alpha = (effectiveAlpha * 0.38f).coerceIn(0.10f, 0.36f)), shape)
                .semantics {
                    contentDescription = "单手快捷菜单"
                    role = Role.Button
                    onClick(label = "单手快捷菜单") {
                        expanded = !expanded
                        true
                    }
                }
                .pointerInput(Unit) {
                    val hitMarginPx = 4.dp.toPx()
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val p = down.position
                        if (p.x < -hitMarginPx || p.x > size.width + hitMarginPx ||
                            p.y < -hitMarginPx || p.y > size.height + hitMarginPx
                        ) {
                            return@awaitEachGesture
                        }
                        down.consume()
                        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                        expanded = !expanded
                        while (true) {
                            val ev = awaitPointerEvent()
                            if (ev.changes.none { it.pressed }) break
                            ev.changes.forEach { it.consume() }
                        }
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.MoreHoriz,
                contentDescription = null,
                tint = Color.White.copy(alpha = (effectiveAlpha + 0.30f).coerceAtMost(0.95f)),
                modifier = Modifier.size((sizeDp * 0.50f).coerceIn(18.dp, 26.dp)),
            )
        }

        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            shape = RoundedCornerShape(18.dp),
            containerColor = uiColors.cardSurface,
            modifier = Modifier.widthIn(min = 178.dp),
        ) {
            OneHandMenuRow(Icons.Rounded.Tune, "单手按键设置") {
                expanded = false
                actions.onOpenQuickSettings()
            }
            OneHandMenuRow(Icons.Rounded.OpenWith, "拖拽调整位置") {
                expanded = false
                actions.onStartEditPosition()
            }
            OneHandMenuRow(
                icon = Icons.Rounded.SwapHoriz,
                label = if (rightHand) "切换为左手模式" else "切换为右手模式",
            ) {
                expanded = false
                actions.onSwitchHand()
            }
            Box(modifier = Modifier.padding(horizontal = 12.dp)) { IosHairlineDivider() }
            OneHandMenuRow(
                icon = if (palette.isDark) Icons.Rounded.LightMode else Icons.Rounded.DarkMode,
                label = if (palette.isDark) "切换为日间主题" else "切换为夜间黑底",
            ) {
                expanded = false
                actions.onToggleDayNight()
            }
            OneHandMenuRow(Icons.AutoMirrored.Rounded.MenuBook, "章节目录") {
                expanded = false
                actions.onOpenToc()
            }
            OneHandMenuRow(Icons.Rounded.BookmarkBorder, "添加/移除书签") {
                expanded = false
                actions.onToggleBookmark()
            }
            OneHandMenuRow(Icons.Rounded.MoreHoriz, "展开完整控制栏") {
                expanded = false
                actions.onOpenFullHud()
            }
            Box(modifier = Modifier.padding(horizontal = 12.dp)) { IosHairlineDivider() }
            OneHandMenuRow(Icons.Rounded.VisibilityOff, "本次阅读暂时隐藏") {
                expanded = false
                actions.onTempHide()
            }
            OneHandMenuRow(
                icon = Icons.AutoMirrored.Rounded.ArrowBack,
                label = "退出阅读",
                tint = uiColors.destructive,
            ) {
                expanded = false
                actions.onExitReader()
            }
        }
    }
}

@Composable
private fun OneHandMenuRow(
    icon: ImageVector,
    label: String,
    tint: Color = LuminaThemeAccess.colors.labelPrimary,
    onClick: () -> Unit,
) {
    DropdownMenuItem(
        text = {
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(18.dp))
                Text(
                    text = label,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    color = tint,
                )
            }
        },
        onClick = onClick,
    )
}
