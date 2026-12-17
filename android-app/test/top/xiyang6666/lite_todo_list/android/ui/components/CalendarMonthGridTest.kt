package top.xiyang6666.lite_todo_list.android.ui.components

import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.darkColorScheme
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import top.xiyang6666.lite_todo_list.android.calendar.MONTH_PAGE_COUNT
import top.xiyang6666.lite_todo_list.android.calendar.monthAtPage
import top.xiyang6666.lite_todo_list.android.calendar.monthPage
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class CalendarMonthGridTest {
    @Test
    fun selectedDayTakesPriorityOverTodayInBothThemes() {
        for (colors in listOf(lightColorScheme(), darkColorScheme())) {
            assertEquals(colors.surface, colors.calendarDayColor(selected = false, today = false))
            assertEquals(colors.secondaryContainer, colors.calendarDayColor(selected = false, today = true))
            assertEquals(colors.primaryContainer, colors.calendarDayColor(selected = true, today = false))
            assertEquals(colors.primaryContainer, colors.calendarDayColor(selected = true, today = true))
        }
    }

    @Test
    fun monthPagesCrossYearsAndKeepTheEntirePickerRange() {
        assertEquals(LocalDate(1, 1, 1), monthAtPage(0))
        assertEquals(LocalDate(9999, 12, 1), monthAtPage(MONTH_PAGE_COUNT - 1))
        val january = LocalDate(2024, 1, 31).monthPage
        assertEquals(LocalDate(2023, 12, 1), monthAtPage(january - 1))
        assertEquals(LocalDate(2024, 2, 1), monthAtPage(january + 1))
        assertEquals(january + 1, LocalDate(2024, 2, 29).monthPage)
    }

    @Test
    fun allWeekStartsAlignDatesAndKeepWholeRows() {
        for (month in listOf(LocalDate(2024, 2, 29), LocalDate(2026, 12, 31), LocalDate(2027, 1, 31))) {
            for (first in DayOfWeek.entries) {
                val rows = monthRows(month, first)
                assertEquals((1..month.day).toList(), rows.flatten().filterNotNull().map { it.day })
                for (row in rows) {
                    assertEquals(7, row.size)
                    row.forEachIndexed { column, date ->
                        if (date != null) assertEquals((first.ordinal + column) % 7, date.dayOfWeek.ordinal)
                    }
                }
            }
        }
    }

    @Test
    fun pickerReservesSixWeeksWithoutAddingSelectableDates() {
        for ((month, count) in listOf(2 to 4, 3 to 5, 5 to 6)) {
            val start = LocalDate(2021, month, 1)
            val compact = monthRows(start, DayOfWeek.MONDAY)
            val picker = monthRows(start, DayOfWeek.MONDAY, sixWeeks = true)
            assertEquals(count, compact.size)
            assertEquals(6, picker.size)
            assertEquals(compact, picker.take(count))
            assertEquals(List<LocalDate?>((6 - count) * 7) { null }, picker.drop(count).flatten())
        }
    }

    @Test
    fun typedDatesRespectCalendarJumpLimits() {
        assertEquals(LocalDate(1, 1, 1), parseDateInput("0001-01-01"))
        assertEquals(LocalDate(9999, 12, 31), parseDateInput("9999-12-31"))
        assertNull(parseDateInput("0000-12-31"))
        assertNull(parseDateInput("+10000-01-01"))
        assertNull(parseDateInput("2026-02-29"))
    }
}
