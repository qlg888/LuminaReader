package com.luminareader.feature.reader.ui

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Assignment
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.outlined.PlayCircleOutline
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.luminareader.LuminaContainer
import com.luminareader.core.designsystem.IosHairlineDivider
import com.luminareader.core.designsystem.IosSlider
import com.luminareader.core.designsystem.LuminaThemeAccess
import com.luminareader.core.designsystem.ReaderThemes
import com.luminareader.core.designsystem.iosClickable
import com.luminareader.feature.reader.ReaderUiState
import com.luminareader.feature.reader.ReaderViewModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal enum class DockedReaderPanel(
    val label: String,
    val icon: ImageVector,
) {
    TOC("目录", Icons.AutoMirrored.Rounded.MenuBook),
    NOTES("笔记", Icons.AutoMirrored.Outlined.Assignment),
    BOOKMARKS("书签", Icons.Outlined.BookmarkBorder),
    THEME("主题", Icons.Outlined.LightMode),
    TYPOGRAPHY("设置", Icons.Rounded.TextFields),
}

@Composable
internal fun ReaderTopBar(
    isOneHandActive: Boolean,
    isTempHiddenOneHand: Boolean,
    isDarkPalette: Boolean,
    isFixedLayout: Boolean,
    onExit: () -> Unit,
    onClickOneHand: () -> Unit,
    onClickOptions: () -> Unit,
    onToggleDayNight: () -> Unit,
    onClickSearchOrGrid: () -> Unit,
    onClickPurification: () -> Unit,
    onClickSuperTypography: () -> Unit,
) {
    val uiColors = LuminaThemeAccess.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .shadow(
                elevation = 6.dp,
                ambientColor = Color.Black.copy(alpha = if (uiColors.isDark) 0.30f else 0.06f),
                spotColor = Color.Black.copy(alpha = if (uiColors.isDark) 0.40f else 0.09f),
            )
            .background(uiColors.cardSurface.copy(alpha = if (uiColors.isDark) 0.96f else 0.98f))
            .statusBarsPadding(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp)
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .iosClickable(pressedScale = 0.9f, hapticOnClick = true, onClick = onExit),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "返回",
                    tint = uiColors.labelPrimary,
                    modifier = Modifier.size(23.dp),
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(
                            if (isOneHandActive) uiColors.accent.copy(alpha = 0.10f) else Color.Transparent
                        )
                        .iosClickable(pressedScale = 0.94f, hapticOnClick = true, onClick = onClickOneHand)
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = if (isTempHiddenOneHand) "恢复单手" else "单手",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        color = uiColors.labelPrimary,
                    )
                }

                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .iosClickable(pressedScale = 0.94f, hapticOnClick = true, onClick = onClickOptions)
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Icon(Icons.Rounded.Tune, null, tint = uiColors.labelPrimary, modifier = Modifier.size(20.dp))
                    Text("选项", fontSize = 14.sp, color = uiColors.labelPrimary)
                }

                TopBarIconButton(
                    icon = if (isDarkPalette) Icons.Rounded.LightMode else Icons.Rounded.DarkMode,
                    contentDescription = if (isDarkPalette) "切换日间模式" else "切换夜间模式",
                    onClick = onToggleDayNight,
                )
                if (isFixedLayout) {
                    TopBarIconButton(Icons.Rounded.GridView, "页览", onClick = onClickSearchOrGrid)
                } else {
                    TopBarIconButton(Icons.Rounded.Search, "书内搜索", onClick = onClickSearchOrGrid)
                }
                TopBarIconButton(Icons.Rounded.AutoFixHigh, "正文净化", onClick = onClickPurification)
                TopBarIconButton(Icons.Rounded.MoreVert, "高级排版", onClick = onClickSuperTypography)
            }
        }
        IosHairlineDivider()
    }
}

@Composable
internal fun ReaderSideQuickOrbs(
    isTtsSpeaking: Boolean,
    isAutoScrolling: Boolean,
    isBookmarked: Boolean,
    onOpenTts: () -> Unit,
    onToggleAutoScroll: () -> Unit,
    onToggleBookmark: () -> Unit,
) {
    val uiColors = LuminaThemeAccess.colors
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        ReaderSideOrbButton(
            icon = Icons.Outlined.Headphones,
            contentDescription = "离线听书",
            bgColor = if (uiColors.isDark) Color(0xFF1F3027) else Color(0xFFE2EDE6),
            iconColor = if (isTtsSpeaking) uiColors.positive else uiColors.labelPrimary,
            onClick = onOpenTts,
        )
        ReaderSideOrbButton(
            icon = if (isAutoScrolling) Icons.Rounded.Pause else Icons.Outlined.PlayCircleOutline,
            contentDescription = "自动滚屏",
            bgColor = if (uiColors.isDark) Color(0xFF2B2A26) else Color(0xFFEBEAE4),
            iconColor = uiColors.labelPrimary,
            onClick = onToggleAutoScroll,
        )
        ReaderSideOrbButton(
            icon = if (isBookmarked) Icons.Rounded.Bookmark else Icons.Outlined.BookmarkBorder,
            contentDescription = "添加书签",
            bgColor = if (uiColors.isDark) Color(0xFF212936) else Color(0xFFDDE3EC),
            iconColor = uiColors.labelPrimary,
            onClick = onToggleBookmark,
        )
    }
}

@Composable
internal fun ReaderTtsMiniCapsule(
    isSpeaking: Boolean,
    onTogglePlayPause: () -> Unit,
    onOpenTtsSheet: () -> Unit,
    onSkipNext: () -> Unit,
) {
    val colors = LuminaThemeAccess.colors
    Row(
        modifier = Modifier
            .shadow(6.dp, CircleShape)
            .clip(CircleShape)
            .background(colors.cardSurface.copy(alpha = 0.96f))
            .padding(horizontal = 6.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(
            modifier = Modifier
                .size(28.dp)
                .clip(CircleShape)
                .background(colors.positive.copy(alpha = 0.14f))
                .iosClickable(pressedScale = 0.9f, hapticOnClick = true, onClick = onTogglePlayPause),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = if (isSpeaking) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                contentDescription = if (isSpeaking) "暂停朗读" else "继续朗读",
                tint = colors.positive,
                modifier = Modifier.size(16.dp),
            )
        }
        Row(
            modifier = Modifier
                .clip(CircleShape)
                .iosClickable(pressedScale = 0.94f, hapticOnClick = true, onClick = onOpenTtsSheet)
                .padding(horizontal = 6.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Icon(Icons.Rounded.Headphones, null, tint = colors.positive, modifier = Modifier.size(14.dp))
            Text(
                text = if (isSpeaking) "朗读中" else "已暂停",
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                color = colors.labelPrimary,
            )
        }
        Box(
            modifier = Modifier
                .size(28.dp)
                .clip(CircleShape)
                .background(colors.heroCardSurface)
                .iosClickable(pressedScale = 0.9f, hapticOnClick = true, onClick = onSkipNext),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.SkipNext,
                contentDescription = "下一句",
                tint = colors.labelPrimary,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

/**
 * Koodo 风格一体化底部纯白圆角控制台：
 * - 上方动态无缝展开当前选中的面板（带居中 Drag Handle）
 * - 中排 5 等分极简线框图标（目录 / 笔记 / 书签 / 主题 / 设置）
 * - 底排 `<` + Koodo 空心黑环进度滑块 + `>`（拖动时顶部弹出柔和章节名预览气泡）
 */
@Composable
internal fun ReaderUnifiedBottomDock(
    container: LuminaContainer,
    state: ReaderUiState,
    viewModel: ReaderViewModel,
    currentPageIndex: Int,
    totalPagesInChapter: Int,
    activePanel: DockedReaderPanel?,
    onSelectPanel: (DockedReaderPanel) -> Unit,
    onToggleCurrentBookmark: () -> Unit,
    onOpenSuperTypography: () -> Unit,
    onClosePanel: () -> Unit,
) {
    val colors = LuminaThemeAccess.colors
    val pageScrubMode = state.chapters.size <= 1 && totalPagesInChapter > 1
    val maxIdx = if (pageScrubMode) {
        (totalPagesInChapter - 1).coerceAtLeast(1)
    } else {
        (state.chapters.size - 1).coerceAtLeast(1)
    }
    val anchorIdx = if (pageScrubMode) currentPageIndex else state.currentChapterIndex

    var isScrubbing by remember { mutableStateOf(false) }
    var scrubValue by remember(anchorIdx, pageScrubMode) {
        mutableFloatStateOf(anchorIdx.toFloat())
    }
    val previewIdx = scrubValue.toInt().coerceIn(0, maxIdx)
    val previewTitle = if (pageScrubMode) {
        state.currentChapterTitle.ifBlank { state.book?.title.orEmpty() }
    } else {
        state.chapters.getOrNull(previewIdx)?.title.orEmpty()
    }
    val totalUnits = if (pageScrubMode) totalPagesInChapter else state.chapters.size.coerceAtLeast(1)
    val previewPct = (((previewIdx + 1).toFloat() / totalUnits.toFloat()) * 100f).toInt().coerceIn(0, 100)

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        AnimatedVisibility(
            visible = isScrubbing && previewTitle.isNotBlank(),
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 10.dp),
        ) {
            Column(
                modifier = Modifier
                    .shadow(8.dp, RoundedCornerShape(16.dp), spotColor = Color.Black.copy(alpha = 0.12f))
                    .clip(RoundedCornerShape(16.dp))
                    .background(colors.cardSurface)
                    .padding(horizontal = 18.dp, vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = previewTitle,
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                    color = colors.labelPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = if (pageScrubMode) {
                        "第 ${previewIdx + 1} / $totalUnits 页 · $previewPct%"
                    } else {
                        "第 ${previewIdx + 1} / $totalUnits 章 · $previewPct%"
                    },
                    fontSize = 12.sp,
                    color = colors.labelSecondary,
                )
            }
        }

        val dockShape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .shadow(
                    elevation = 14.dp,
                    shape = dockShape,
                    ambientColor = Color.Black.copy(alpha = 0.10f),
                    spotColor = Color.Black.copy(alpha = 0.14f),
                )
                .clip(dockShape)
                .background(colors.cardSurface)
                .navigationBarsPadding(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            AnimatedVisibility(
                visible = activePanel != null,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut(),
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Box(
                        modifier = Modifier
                            .width(42.dp)
                            .height(4.dp)
                            .clip(CircleShape)
                            .background(colors.dragHandle)
                            .iosClickable { onClosePanel() },
                    )
                    Spacer(modifier = Modifier.height(14.dp))

                    when (activePanel) {
                        DockedReaderPanel.TOC -> ReaderTocPanel(
                            chapters = state.chapters,
                            currentChapterIndex = state.currentChapterIndex,
                            onSelectChapter = { idx ->
                                viewModel.jumpToChapterWithHistory(idx, initialPage = 0)
                                onClosePanel()
                            },
                        )
                        DockedReaderPanel.NOTES -> ReaderNotesPanel(
                            book = state.book,
                            highlights = state.highlights,
                            palette = ReaderThemes.resolve(state.config),
                            onSelectHighlight = { hl ->
                                viewModel.jumpToChapterWithHistory(
                                    chapterIndex = hl.chapterIndex,
                                    initialPage = 0,
                                    locateText = hl.selectedText.take(24),
                                )
                                onClosePanel()
                            },
                            onDeleteHighlight = viewModel::deleteHighlight,
                            onToast = viewModel::showToast,
                        )
                        DockedReaderPanel.BOOKMARKS -> ReaderBookmarksPanel(
                            bookmarks = state.bookmarks,
                            onToggleCurrentBookmark = onToggleCurrentBookmark,
                            onSelectBookmark = { bm ->
                                val hasOffset = bm.charOffset > 0L
                                viewModel.jumpToChapterWithHistory(
                                    chapterIndex = bm.chapterIndex,
                                    initialPage = bm.pageIndex,
                                    locateText = if (!hasOffset) bm.excerpt.trim().take(18).takeIf { it.length >= 2 } else null,
                                    targetCharOffset = bm.charOffset.takeIf { it > 0L },
                                )
                                onClosePanel()
                            },
                            onUpdateBookmarkNote = viewModel::updateBookmarkNote,
                            onDeleteBookmark = viewModel::deleteBookmark,
                        )
                        DockedReaderPanel.THEME -> ReaderThemePanel(
                            state = state,
                            viewModel = viewModel,
                        )
                        DockedReaderPanel.TYPOGRAPHY -> ReaderTypographyPanel(
                            container = container,
                            state = state,
                            viewModel = viewModel,
                            onOpenSuperTypography = onOpenSuperTypography,
                        )
                        null -> Unit
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.SpaceAround,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                DockedReaderPanel.entries.forEach { tab ->
                    val selected = activePanel == tab
                    val tint = when {
                        activePanel == null -> colors.labelPrimary
                        selected -> colors.accent
                        else -> colors.labelTertiary
                    }
                    Column(
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .iosClickable(pressedScale = 0.92f, hapticOnClick = true) {
                                onSelectPanel(tab)
                            }
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Icon(
                            imageVector = tab.icon,
                            contentDescription = tab.label,
                            tint = tint,
                            modifier = Modifier.size(23.dp),
                        )
                        Text(
                            text = tab.label,
                            fontSize = 11.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            color = tint,
                        )
                    }
                }
            }

            if (!state.isFixedLayoutActive && activePanel == null) {
                val chapterMin = state.estimatedChapterRemainMinutes
                val bookMin = state.estimatedBookRemainMinutes
                val chapterTimeStr = if (chapterMin <= 0) "<1 分钟" else "$chapterMin 分钟"
                val bookTimeStr = when {
                    bookMin <= 0 -> "<1 分钟"
                    bookMin >= 60 -> String.format(Locale.US, "%.1f 小时", bookMin / 60f)
                    else -> "$bookMin 分钟"
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp)
                        .padding(bottom = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = state.currentChapterTitle.ifBlank { state.book?.title.orEmpty() },
                        fontSize = 11.sp,
                        color = colors.labelTertiary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = "本章约剩 $chapterTimeStr · 全书约剩 $bookTimeStr",
                        fontSize = 11.sp,
                        color = colors.labelTertiary,
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 14.dp, end = 14.dp, bottom = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                    contentDescription = if (pageScrubMode) "上一页" else "上一章",
                    tint = colors.labelPrimary,
                    modifier = Modifier
                        .size(26.dp)
                        .iosClickable(pressedScale = 0.88f, hapticOnClick = true) {
                            if (pageScrubMode) viewModel.goToPrevPage(totalPagesInChapter)
                            else viewModel.goToPrevChapter()
                        },
                )
                IosSlider(
                    value = scrubValue.coerceIn(0f, maxIdx.toFloat()),
                    onValueChange = {
                        isScrubbing = true
                        scrubValue = it
                    },
                    onValueChangeFinished = {
                        isScrubbing = false
                        val target = scrubValue.toInt().coerceIn(0, maxIdx)
                        if (pageScrubMode) viewModel.onPageSettled(target, totalPagesInChapter)
                        else viewModel.jumpToChapterWithHistory(target, initialPage = 0)
                    },
                    valueRange = 0f..maxIdx.toFloat(),
                    modifier = Modifier.weight(1f),
                    activeTrackColor = colors.accent,
                )
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                    contentDescription = if (pageScrubMode) "下一页" else "下一章",
                    tint = colors.labelPrimary,
                    modifier = Modifier
                        .size(26.dp)
                        .iosClickable(pressedScale = 0.88f, hapticOnClick = true) {
                            if (pageScrubMode) viewModel.goToNextPage(totalPagesInChapter)
                            else viewModel.goToNextChapter()
                        },
                )
            }
        }
    }
}

@Composable
internal fun TopBarIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
) {
    val colors = LuminaThemeAccess.colors
    Box(
        modifier = Modifier
            .size(38.dp)
            .clip(CircleShape)
            .iosClickable(pressedScale = 0.9f, hapticOnClick = true, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = contentDescription, tint = colors.labelPrimary, modifier = Modifier.size(21.dp))
    }
}

@Composable
internal fun ReaderSideOrbButton(
    icon: ImageVector,
    contentDescription: String,
    bgColor: Color,
    iconColor: Color,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(54.dp)
            .shadow(4.dp, CircleShape, spotColor = Color.Black.copy(alpha = 0.12f))
            .clip(CircleShape)
            .background(bgColor)
            .iosClickable(pressedScale = 0.92f, hapticOnClick = true, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = contentDescription, tint = iconColor, modifier = Modifier.size(23.dp))
    }
}

internal fun currentTimeString(): String =
    SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())

internal fun readBatteryPercent(context: Context): Int {
    val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
    val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
    val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
    return if (level >= 0 && scale > 0) ((level * 100f) / scale).toInt().coerceIn(0, 100) else 100
}
