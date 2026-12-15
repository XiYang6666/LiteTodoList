package top.xiyang6666.lite_todo_list.android.calendar

import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateRange
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import java.time.YearMonth

internal enum class CalendarMode(val label: String) { WEEK("周"), MONTH("月"), YEAR("年") }

internal data class CalendarSelection(val day: LocalDate? = null, val mode: CalendarMode = CalendarMode.WEEK) {
    fun window(today: LocalDate, firstDay: DayOfWeek = DayOfWeek.MONDAY): LocalDateRange? {
        val selected = day ?: today
        return when (mode) {
            CalendarMode.WEEK -> weekWindow(selected, firstDay)
            CalendarMode.MONTH -> monthWindow(selected)
            CalendarMode.YEAR -> null
        }
    }
}

internal fun weekWindow(day: LocalDate, firstDay: DayOfWeek): LocalDateRange {
    val offset = (day.dayOfWeek.ordinal - firstDay.ordinal + 7) % 7
    val start = day.minus(offset, DateTimeUnit.DAY)
    return start..start.plus(6, DateTimeUnit.DAY)
}

internal fun monthWindow(day: LocalDate): LocalDateRange {
    val first = LocalDate(day.year, day.month, 1)
    return first..first.plus(1, DateTimeUnit.MONTH).minus(1, DateTimeUnit.DAY)
}

internal const val END_OF_DAY_TIME = "24:00"

internal fun LocalDate.inCalendarYear(year: Int): LocalDate {
    val monthNumber = month.ordinal + 1
    return LocalDate(year, monthNumber, day.coerceAtMost(YearMonth.of(year, monthNumber).lengthOfMonth()))
}

internal fun LocalDate.inCalendarMonth(year: Int, month: Int) =
    LocalDate(year, month, day.coerceAtMost(YearMonth.of(year, month).lengthOfMonth()))

// The fourth day determines the week-year, even with a custom start of week.
internal fun weekStarts(year: Int, firstDay: DayOfWeek): List<LocalDate> {
    val first = weekWindow(LocalDate(year, 1, 4), firstDay).start
    val end = weekWindow(LocalDate(year + 1, 1, 4), firstDay).start
    return List((end.toEpochDays() - first.toEpochDays()).toInt() / 7) {
        first.plus(it * 7, DateTimeUnit.DAY)
    }
}

internal val LocalDate.weekYear: Int get() = plus(3, DateTimeUnit.DAY).year

internal const val MONTH_PAGE_COUNT = 9999 * 12
internal val LocalDate.monthPage: Int get() = (year - 1) * 12 + month.ordinal
internal fun monthAtPage(page: Int) = LocalDate(page / 12 + 1, page % 12 + 1, 1)

internal fun LocalDate.periodIndex(mode: CalendarMode, firstDay: DayOfWeek): Int = when (mode) {
    CalendarMode.WEEK -> ((weekWindow(this, firstDay).start.toEpochDays() -
        weekWindow(LocalDate(1, 1, 1), firstDay).start.toEpochDays()) / 7).toInt()
    CalendarMode.MONTH -> monthPage
    CalendarMode.YEAR -> year - 1
}

internal fun LocalDate.shiftPeriod(mode: CalendarMode, delta: Int): LocalDate = when (mode) {
    CalendarMode.WEEK -> plus(delta * 7, DateTimeUnit.DAY)
    CalendarMode.MONTH -> plus(delta, DateTimeUnit.MONTH)
    CalendarMode.YEAR -> plus(delta, DateTimeUnit.YEAR)
}
