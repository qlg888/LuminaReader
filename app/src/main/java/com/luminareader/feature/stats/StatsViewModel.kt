package com.luminareader.feature.stats

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.luminareader.LuminaContainer
import com.luminareader.core.database.dao.DailyReadingAggregate
import com.luminareader.core.database.entity.BookEntity
import com.luminareader.core.database.entity.HighlightEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import kotlin.math.roundToInt

data class CalendarDayCell(
    val date: LocalDate,
    val minutesRead: Int,
    val isToday: Boolean,
    /** 0 = 未读, 1 = 1..14分, 2 = 15..29分, 3 = 30..59分, 4 = 60分+ */
    val intensityLevel: Int,
)

data class BookRemainingEstimate(
    val book: BookEntity,
    val wordsPerMinute: Int,
    val remainingMinutes: Int,
)

data class ReadingStatsUiState(
    val totalReadingMinutes: Long = 0L,
    val todayReadingMinutes: Long = 0L,
    val dailyGoalMinutes: Int = 30,
    val currentStreakDays: Int = 0,
    val activeDaysLast35: Int = 0,
    val totalBooksCount: Int = 0,
    val finishedBooksCount: Int = 0,
    val totalHighlightsCount: Int = 0,
    val recentHighlights: List<HighlightEntity> = emptyList(),
    val calendarCells: List<CalendarDayCell> = emptyList(),
    val bookEstimates: List<BookRemainingEstimate> = emptyList(),
)

class StatsViewModel(
    private val container: LuminaContainer,
) : ViewModel() {

    private val dailyGoalMinutesFlow = container.preferencesRepository.dailyGoalMinutesFlow

    private val baseStatsFlow = combine(
        container.database.readingStatsDao().observeTotalReadingDurationMs(),
        container.database.readingStatsDao().observeDailyAggregates(),
        container.database.bookDao().observeAllByRecent().conflate(),
        container.database.highlightDao().observeAllHighlights(),
    ) { totalMs, dailyList, books, highlights ->
        val today = LocalDate.now()
        val dailyMap = dailyList.associateBy { it.dateIso }
        val todayMs = dailyMap[today.toString()]?.totalDurationMs ?: 0L

        // 构建近 35 天（5 周）打卡日历
        val calendarCells = (34 downTo 0).map { offset ->
            val date = today.minusDays(offset.toLong())
            val agg = dailyMap[date.toString()]
            val mins = ((agg?.totalDurationMs ?: 0L) / 60_000L).toInt()
            val level = when {
                mins <= 0 -> 0
                mins < 15 -> 1
                mins < 30 -> 2
                mins < 60 -> 3
                else -> 4
            }
            CalendarDayCell(
                date = date,
                minutesRead = mins,
                isToday = offset == 0,
                intensityLevel = level,
            )
        }

        val streak = calculateStreakDays(dailyList, today)

        // 计算全局平均阅读速度（字/分钟），无数据时默认 340 字/分
        val totalMeasuredWords = dailyList.sumOf { it.totalWordsRead }
        val totalMeasuredMs = dailyList.sumOf { it.totalDurationMs }
        val globalWpm = if (totalMeasuredMs >= 30_000L && totalMeasuredWords > 0L) {
            ((totalMeasuredWords * 60_000.0) / totalMeasuredMs.toDouble()).roundToInt().coerceIn(120, 1200)
        } else {
            340
        }

        val prioritizedBooks = books.filter { it.lastReadAtEpochMs > 0L || it.readingProgress > 0f }
            .ifEmpty { books }
            .take(10)

        val estimates = prioritizedBooks.map { book ->
            val remainingWords = (book.totalWords * (1f - book.readingProgress.coerceIn(0f, 1f))).toLong()
            val remainingMins = if (book.isFinished || remainingWords <= 0L) {
                0
            } else {
                (remainingWords.toDouble() / globalWpm.toDouble()).roundToInt().coerceAtLeast(1)
            }
            BookRemainingEstimate(
                book = book,
                wordsPerMinute = globalWpm,
                remainingMinutes = remainingMins,
            )
        }

        ReadingStatsUiState(
            totalReadingMinutes = totalMs / 60_000L,
            todayReadingMinutes = todayMs / 60_000L,
            currentStreakDays = streak,
            activeDaysLast35 = calendarCells.count { it.minutesRead > 0 },
            totalBooksCount = books.size,
            finishedBooksCount = books.count { it.isFinished || it.readingProgress >= 0.99f },
            totalHighlightsCount = highlights.size,
            recentHighlights = highlights.take(4),
            calendarCells = calendarCells,
            bookEstimates = estimates,
        )
    }.flowOn(Dispatchers.Default)

    val uiState: StateFlow<ReadingStatsUiState> = combine(baseStatsFlow, dailyGoalMinutesFlow) { base, goal ->
        base.copy(dailyGoalMinutes = goal)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = ReadingStatsUiState(),
    )

    fun cycleDailyGoalMinutes() {
        val presets = listOf(15, 30, 45, 60, 90)
        viewModelScope.launch {
            val cur = dailyGoalMinutesFlow.first()
            val next = presets.firstOrNull { it > cur } ?: presets.first()
            container.preferencesRepository.setDailyGoalMinutes(next)
        }
    }

    /**
     * 实机调试便捷打卡：为书库首本书写入一条 12 分钟阅读记录（阶段四起由沉浸阅读器自动心跳写入）。
     */
    fun recordDemoReadingMinutes(bookId: Long, minutes: Int = 12) {
        viewModelScope.launch(Dispatchers.IO) {
            container.database.readingStatsDao().recordSessionDelta(
                bookId = bookId,
                dateIso = LocalDate.now().toString(),
                deltaDurationMs = minutes * 60_000L,
                deltaWordsRead = minutes * 360L,
                deltaPagesTurned = minutes * 2,
            )
        }
    }

    private fun calculateStreakDays(dailyList: List<DailyReadingAggregate>, today: LocalDate): Int {
        val activeDates = dailyList
            .filter { it.totalDurationMs >= 60_000L }
            .mapNotNull { runCatching { LocalDate.parse(it.dateIso) }.getOrNull() }
            .toSet()
        if (activeDates.isEmpty()) return 0

        var cursor = if (today in activeDates) today else today.minusDays(1)
        if (cursor !in activeDates) return 0

        var streak = 0
        while (cursor in activeDates) {
            streak++
            cursor = cursor.minusDays(1)
        }
        return streak
    }

    companion object {
        fun factory(container: LuminaContainer): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return StatsViewModel(container) as T
                }
            }
    }
}
