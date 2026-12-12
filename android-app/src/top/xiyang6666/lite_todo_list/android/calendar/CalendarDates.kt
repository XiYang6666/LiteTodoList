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
