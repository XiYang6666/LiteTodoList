package top.xiyang6666.lite_todo_list.android.ui.editor

import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.Month
import kotlinx.serialization.json.Json
import top.xiyang6666.lite_todo_list.core.model.DateSelector
import top.xiyang6666.lite_todo_list.core.model.Frequency
import top.xiyang6666.lite_todo_list.core.model.Recurrence
import top.xiyang6666.lite_todo_list.core.model.RecurrenceCondition
import top.xiyang6666.lite_todo_list.core.model.RecurrenceConditionGroup
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AdvancedRecurrenceEditorTest {
    @Test
    fun allCoreSelectorTypesRoundTripThroughEditableFields() {
        val selectors = listOf(
            DateSelector.Always,
            DateSelector.Dates(setOf(LocalDate(2026, 12, 19), LocalDate(2026, 12, 23))),
            DateSelector.Every(2, Frequency.WEEK),
            DateSelector.Every(Int.MAX_VALUE, Frequency.DAY),
            DateSelector.DaysOfWeek(setOf(DayOfWeek.FRIDAY, DayOfWeek.MONDAY)),
            DateSelector.DaysOfMonth(setOf(31, 1)),
            DateSelector.DaysOfYear(setOf(100, 366)),
            DateSelector.MonthDaysOfYear(setOf(Month.FEBRUARY to 29, Month.DECEMBER to 25)),
            DateSelector.WeekdayOccurrencesInMonth(setOf(2, 5)),
            DateSelector.WeekdayOccurrencesInYear(setOf(1, 53)),
            DateSelector.MonthsOfYear(setOf(Month.MARCH, Month.NOVEMBER)),
        )
        assertEquals(selectors, selectors.map { SelectorFields.from(it).toSelector() })
    }

    @Test
    fun parsedConditionsMatchAsAndWithinEachGroupAndOrAcrossGroups() {
        val recurring = Recurrence(listOf(
            RecurrenceConditionGroup(listOf(
                RecurrenceCondition.Include(SelectorFields(SelectorKind.WEEKDAY,
                    weekdays = setOf(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY)).toSelector()),
                RecurrenceCondition.Exclude(SelectorFields(SelectorKind.MONTH_DAY, "2").toSelector()),
            )),
            RecurrenceConditionGroup(listOf(
                RecurrenceCondition.Include(SelectorFields(SelectorKind.MONTH_AND_DAY, "12-12").toSelector()),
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
        assertEquals(DateSelector.DaysOfMonth(setOf(1, 15)), SelectorFields(SelectorKind.MONTH_DAY, "1，15").toSelector())
    }
}
