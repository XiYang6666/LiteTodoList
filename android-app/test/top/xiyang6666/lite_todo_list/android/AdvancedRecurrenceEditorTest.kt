package top.xiyang6666.lite_todo_list.android

import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.Month
import kotlinx.serialization.json.Json
import top.xiyang6666.lite_todo_list.core.model.CalendarSelector
import top.xiyang6666.lite_todo_list.core.model.Frequency
import top.xiyang6666.lite_todo_list.core.model.Recurrence
import top.xiyang6666.lite_todo_list.core.model.RecurrenceCondition
import top.xiyang6666.lite_todo_list.core.model.RecurrenceRule
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AdvancedRecurrenceEditorTest {
    @Test
    fun allCoreSelectorTypesRoundTripThroughEditableFields() {
        val selectors = listOf(
            CalendarSelector.Always,
            CalendarSelector.Every(2, Frequency.WEEK),
            CalendarSelector.DaysOfWeek(setOf(DayOfWeek.FRIDAY, DayOfWeek.MONDAY)),
            CalendarSelector.DaysOfMonth(setOf(31, 1)),
            CalendarSelector.DaysOfYear(setOf(100, 366)),
            CalendarSelector.MonthDaysOfYear(setOf(Month.FEBRUARY to 29, Month.DECEMBER to 25)),
            CalendarSelector.WeekdayOccurrencesInMonth(setOf(2, 5)),
            CalendarSelector.WeekdayOccurrencesInYear(setOf(1, 53)),
            CalendarSelector.MonthsOfYear(setOf(Month.MARCH, Month.NOVEMBER)),
        )
        assertEquals(selectors, selectors.map { SelectorFields.from(it).toSelector() })
    }

    @Test
    fun parsedConditionsMatchAsAndWithinEachGroupAndOrAcrossGroups() {
        val recurring = Recurrence(listOf(
            RecurrenceCondition(listOf(
                RecurrenceRule.Include(SelectorFields(SelectorKind.WEEKDAY,
                    weekdays = setOf(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY)).toSelector()),
                RecurrenceRule.Exclude(SelectorFields(SelectorKind.MONTH_DAY, "2").toSelector()),
            )),
            RecurrenceCondition(listOf(
                RecurrenceRule.Include(SelectorFields(SelectorKind.MONTH_AND_DAY, "12-12").toSelector()),
            )),
        ))
        val reopened = Json.decodeFromString<Recurrence>(Json.encodeToString(recurring))
        assertEquals(recurring, reopened)
        val start = LocalDate(2026, 12, 1)
        assertFalse(reopened.matches(LocalDate(2026, 12, 2), start))
        assertTrue(reopened.matches(LocalDate(2026, 12, 7), start))
        assertFalse(reopened.matches(LocalDate(2026, 12, 10), start))
        assertTrue(reopened.matches(LocalDate(2026, 12, 12), start))
    }

    @Test
    fun rejectsEmptyInvalidAndOutOfRangeConditions() {
        assertFailsWith<IllegalArgumentException> { SelectorFields(SelectorKind.WEEKDAY).toSelector() }
        assertFailsWith<IllegalArgumentException> { SelectorFields(SelectorKind.EVERY, "0").toSelector() }
        assertFailsWith<IllegalArgumentException> { SelectorFields(SelectorKind.MONTH_AND_DAY, "02-30").toSelector() }
        assertFailsWith<IllegalArgumentException> { SelectorFields(SelectorKind.YEAR_DAY, "367").toSelector() }
        assertEquals(CalendarSelector.DaysOfMonth(setOf(1, 15)), SelectorFields(SelectorKind.MONTH_DAY, "1，15").toSelector())
    }
}
