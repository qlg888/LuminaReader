package com.luminareader.feature.stats

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.luminareader.core.database.entity.BookEntity
import com.luminareader.core.designsystem.IosCard
import com.luminareader.core.designsystem.IosHairlineDivider
import com.luminareader.core.designsystem.IosPillButton
import com.luminareader.core.designsystem.IosTokens
import com.luminareader.core.designsystem.LuminaThemeAccess
import com.luminareader.core.designsystem.iosClickable

/**
 * Apple Books / Apple Health 风格阅读数据统计中心（StatsScreen）：
 * - 今日阅读目标圆环 + 累计总时长 + 连续阅读天数 Streak
 * - 近 35 天阅读打卡热力日历
 * - 单本书籍阅读速度（字/分钟）与剩余时间精准估算
 * - 划线批注摘录速览
 */
@Composable
fun StatsScreen(
    viewModel: StatsViewModel,
    onOpenBook: (BookEntity) -> Unit,
    bottomBarClearanceDp: Int = 92,
    embeddedInNotes: Boolean = false,
) {
    val state by viewModel.uiState.collectAsState()
    val colors = LuminaThemeAccess.colors
    val goalProgress = (state.todayReadingMinutes.toFloat() / state.dailyGoalMinutes.toFloat())
        .coerceIn(0f, 1f)
    val animatedGoalProgress by animateFloatAsState(
        targetValue = goalProgress,
        animationSpec = tween(durationMillis = 650, easing = FastOutSlowInEasing),
        label = "statsGoalArc",
    )

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.groupedBackground)
            .then(if (embeddedInNotes) Modifier else Modifier.statusBarsPadding()),
        contentPadding = PaddingValues(
            start = IosTokens.HorizontalPadding,
            end = IosTokens.HorizontalPadding,
            top = if (embeddedInNotes) 6.dp else 14.dp,
            bottom = bottomBarClearanceDp.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        if (!embeddedInNotes) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "阅读统计",
                        style = MaterialTheme.typography.displaySmall,
                        color = colors.labelPrimary,
                    )
                    Text(
                        text = "每日沉淀与阅读速度洞察",
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.labelSecondary,
                    )
                }
            }
        }

        // 1. 今日阅读圆环 + 核心三联指标
        item {
            IosCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(20.dp),
                ) {
                    // Apple Books 风格今日阅读目标圆环（轻点可切换并持久化每日目标 15/30/45/60/90 分）
                    Box(
                        modifier = Modifier
                            .size(96.dp)
                            .iosClickable(pressedScale = 0.94f, hapticOnClick = true) {
                                viewModel.cycleDailyGoalMinutes()
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        val trackColor = colors.separator.copy(alpha = 0.25f)
                        val activeBrush = Brush.sweepGradient(
                            colors = listOf(colors.positive, Color(0xFF4CD4A9), colors.positive),
                        )
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val stroke = Stroke(width = 10.dp.toPx(), cap = StrokeCap.Round)
                            drawArc(
                                color = trackColor,
                                startAngle = 0f,
                                sweepAngle = 360f,
                                useCenter = false,
                                style = stroke,
                            )
                            drawArc(
                                brush = activeBrush,
                                startAngle = -90f,
                                sweepAngle = 360f * animatedGoalProgress.coerceAtLeast(0.02f),
                                useCenter = false,
                                style = stroke,
                            )
                        }
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = "${state.todayReadingMinutes}",
                                style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                                color = colors.labelPrimary,
                            )
                            Text(
                                text = "/ ${state.dailyGoalMinutes} 分",
                                style = MaterialTheme.typography.labelMedium,
                                color = colors.labelSecondary,
                            )
                        }
                    }

                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = "今日阅读时长",
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.labelPrimary,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            MiniStat("累计总计", formatDuration(state.totalReadingMinutes), colors.accent)
                            MiniStat("连续打卡", "${state.currentStreakDays} 天", colors.positive)
                            MiniStat("已读完", "${state.finishedBooksCount} 本", Color(0xFFFF9500))
                        }
                    }
                }
            }
        }

        // 2. 近 35 天打卡热力日历
        item {
            IosCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column {
                            Text(
                                text = "近 35 天阅读打卡日历",
                                style = MaterialTheme.typography.titleMedium,
                                color = colors.labelPrimary,
                            )
                            Text(
                                text = "累计活跃 ${state.activeDaysLast35} 天 · 划线批注 ${state.totalHighlightsCount} 条",
                                style = MaterialTheme.typography.labelMedium,
                                color = colors.labelSecondary,
                            )
                        }
                        IosPillButton(
                            text = "每日目标 ${state.dailyGoalMinutes}分",
                            containerColor = colors.heroCardSurface,
                            contentColor = colors.labelPrimary,
                            onClick = { viewModel.cycleDailyGoalMinutes() },
                        )
                    }

                    val weeks = state.calendarCells.chunked(7)
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        weeks.forEach { week ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                week.forEach { cell ->
                                    val cellColor = when (cell.intensityLevel) {
                                        0 -> colors.separator.copy(alpha = if (colors.isDark) 0.22f else 0.14f)
                                        1 -> colors.positive.copy(alpha = 0.30f)
                                        2 -> colors.positive.copy(alpha = 0.55f)
                                        3 -> colors.positive.copy(alpha = 0.80f)
                                        else -> colors.positive
                                    }
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .aspectRatio(1f)
                                            .clip(RoundedCornerShape(7.dp))
                                            .background(cellColor)
                                            .then(
                                                if (cell.isToday) {
                                                    Modifier.border(1.5.dp, colors.accent, RoundedCornerShape(7.dp))
                                                } else Modifier
                                            ),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            text = "${cell.date.dayOfMonth}",
                                            fontSize = 10.sp,
                                            fontWeight = if (cell.isToday) FontWeight.Bold else FontWeight.Normal,
                                            color = if (cell.intensityLevel >= 3) Color.White else colors.labelSecondary,
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // 热力色阶图例（少 → 多）
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("少", fontSize = 10.sp, color = colors.labelTertiary)
                        Spacer(modifier = Modifier.width(6.dp))
                        listOf(0.14f, 0.30f, 0.55f, 0.80f, 1.0f).forEachIndexed { idx, alpha ->
                            val swatch = if (idx == 0) {
                                colors.separator.copy(alpha = if (colors.isDark) 0.22f else 0.14f)
                            } else {
                                colors.positive.copy(alpha = alpha)
                            }
                            Box(
                                modifier = Modifier
                                    .padding(horizontal = 2.dp)
                                    .size(10.dp)
                                    .clip(RoundedCornerShape(3.dp))
                                    .background(swatch),
                            )
                        }
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("多", fontSize = 10.sp, color = colors.labelTertiary)
                    }
                }
            }
        }

        // 3. 单本书籍阅读速度与剩余时间精准估算
        item {
            Text(
                text = "单书阅读速度与剩余时间估算",
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                color = colors.labelSecondary,
            )
        }

        if (state.bookEstimates.isEmpty()) {
            item {
                IosCard(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = "导入书籍并开始阅读后，将自动记录每本书的阅读速度（字/分钟）与精确剩余时间。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.labelSecondary,
                        modifier = Modifier.padding(18.dp),
                    )
                }
            }
        } else {
            item {
                IosCard(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                        state.bookEstimates.forEachIndexed { idx, item ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .iosClickable(hapticOnClick = true) { onOpenBook(item.book) }
                                    .padding(vertical = 12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = item.book.title,
                                        style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                                        color = colors.labelPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = "约 ${item.wordsPerMinute} 字/分钟 · 进度 ${(item.book.readingProgress * 100).toInt()}%",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = colors.labelSecondary,
                                    )
                                }
                                Spacer(modifier = Modifier.width(10.dp))
                                Text(
                                    text = if (item.remainingMinutes <= 0) "已读完" else "剩余 ${formatDuration(item.remainingMinutes.toLong())}",
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = colors.accent,
                                )
                            }
                            if (idx < state.bookEstimates.lastIndex) IosHairlineDivider()
                        }
                    }
                }
            }
        }

        // 4. 最近划线批注速览
        if (state.recentHighlights.isNotEmpty()) {
            item {
                Text(
                    text = "最近划线与批注 (${state.totalHighlightsCount})",
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = colors.labelSecondary,
                )
            }
            items(state.recentHighlights, key = { it.id }) { hl ->
                IosCard(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = "「${hl.selectedText}」",
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.labelPrimary,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (!hl.note.isNullOrBlank()) {
                            Text(
                                text = "批注：${hl.note}",
                                style = MaterialTheme.typography.labelMedium,
                                color = colors.accent,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MiniStat(label: String, value: String, color: Color) {
    val colors = LuminaThemeAccess.colors
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
            color = color,
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = colors.labelSecondary,
        )
    }
}

private fun formatDuration(minutes: Long): String {
    if (minutes < 60L) return "${minutes}分"
    val hours = minutes / 60L
    val rem = minutes % 60L
    return if (rem == 0L) "${hours}小时" else "${hours}时${rem}分"
}
