package top.xiyang6666.lite_todo_list.android.ui.editor

import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.datetime.Month
import top.xiyang6666.lite_todo_list.android.ui.components.shortLabel
import top.xiyang6666.lite_todo_list.core.model.DateSelector
import top.xiyang6666.lite_todo_list.core.model.EventDaySchedule
import top.xiyang6666.lite_todo_list.core.model.EventRule
import top.xiyang6666.lite_todo_list.core.model.FieldValue
import top.xiyang6666.lite_todo_list.core.model.Recurrence
import top.xiyang6666.lite_todo_list.core.model.RecurrenceCondition
import top.xiyang6666.lite_todo_list.core.model.RecurrenceConditionGroup
import top.xiyang6666.lite_todo_list.core.model.TodoPublicationRule
import top.xiyang6666.lite_todo_list.core.model.TodoStatus
import top.xiyang6666.lite_todo_list.core.record.EventResolver
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Instant

class EditorLabelsTest {
    @Test
    fun boundaryLabelsKeepTheYearForDatesOutsideTheCurrentYear() {
        val today = LocalDate(2026, 12, 15)
        assertEquals("12/15", today.boundaryLabel(today))
        assertEquals("2027/1/2", LocalDate(2027, 1, 2).boundaryLabel(today))
    }

    @Test
    fun monthDayEditorAndSummaryShareLabelsWithoutChangingDraftEncoding() {
        val selector = DateSelector.MonthDaysOfYear(setOf(Month.FEBRUARY to 29))
        val fields = SelectorFields.from(selector)
        assertEquals("02-29", fields.values)
        assertEquals("2 月 29 日", SelectorFields.monthDayLabel(fields.values))
        assertEquals(SelectorFields.monthDayLabel(2, 29), SelectorFields.monthDayLabel(fields.values))
        assertEquals(selector, fields.toSelector())
    }

    @Test
    fun deadlinePeriodsAreRelativeToPublication() {
        fun summary(kind: DeadlineKind, amount: Int) =
            DeadlineDraft(kind, offset = amount.toString(), weekday = DayOfWeek.FRIDAY).summary()

        assertEquals("发布当天 · 当天结束", summary(DeadlineKind.AFTER_DAYS, 0))
        assertEquals("发布 1 天后 · 当天结束", summary(DeadlineKind.AFTER_DAYS, 1))
        assertEquals("发布当周 · 周五 · 当天结束", summary(DeadlineKind.IN_WEEK, 0))
        assertEquals("发布 2 周后 · 周五 · 当天结束", summary(DeadlineKind.IN_WEEK, 2))
        assertEquals("发布当月 · 1 日 · 当天结束", summary(DeadlineKind.DAY_IN_MONTH, 0))
        assertEquals("发布 1 个月后 · 第 1 个周五 · 当天结束", summary(DeadlineKind.WEEKDAY_IN_MONTH, 1))
        assertEquals("发布当年 · 1 月 1 日 · 当天结束", summary(DeadlineKind.DAY_IN_YEAR_MONTH, 0))
        assertEquals("发布 1 年后 · 1 月第 1 个周五 · 当天结束", summary(DeadlineKind.WEEKDAY_IN_YEAR_MONTH, 1))
    }

    @Test
    fun eventAndPublicationRulesShareDateAndWeekdayLabels() {
        val day = LocalDate(2026, 12, 31)
        val dates = day..LocalDate(2027, 1, 1)
        val days = DateSelector.DaysOfWeek(setOf(DayOfWeek.SUNDAY, DayOfWeek.MONDAY))
        val weekly = Recurrence(listOf(RecurrenceConditionGroup(listOf(RecurrenceCondition.Include(days)))))
        val event = EventRule.Recurring(FieldValue.Literal(dates), EventDaySchedule.AllDay, FieldValue.Literal(weekly))
        val publication = TodoPublicationRule(dates, weekly, setOf(LocalTime(9, 30)))
        assertEquals("2026年12月31日", (day..day).shortLabel())
        assertEquals("2026年12月31日 至 2027年1月1日", event.dateSummary(EventResolver()))
        assertEquals(publication.dates.shortLabel(), event.dateSummary(EventResolver()))
        assertEquals("周一、周日", publication.repeat.summaryLabel(false))
        assertEquals("每天", Recurrence.Daily.summaryLabel(true))
        val advanced = Recurrence(listOf(RecurrenceConditionGroup(listOf(
            RecurrenceCondition.Include(DateSelector.DaysOfMonth(setOf(1, 15))),
        ))))
        assertEquals("高级重复 · 1 个条件组", advanced.summaryLabel(false))
        assertNull(advanced.summaryLabel(true))
        assertEquals(listOf("日期范围", "重复规则", "时段"), TimeKind.entries.map { it.label })
    }

    @Test
    fun timeLabelsKeepNonZeroSecondsAndFractions() {
        for (time in listOf("09:30", "09:30:45", "09:30:00.125")) {
            assertEquals(time, LocalTime.parse(time).shortLabel())
            assertEquals("09:30", LocalTime.parse(time).shortLabel(minutePrecision = true))
        }
    }

    @Test
    fun validationSelectsTheMessageForTheAffectedField() {
        val deadline = Instant.parse("2026-12-13T00:00:00Z")
        val now = Instant.parse("2026-12-12T12:00:00Z")
        val future = Instant.parse("2026-12-12T23:59:59Z")
        val open = TodoStatus.INCOMPLETE
        assertEquals(TodoInputError.DEADLINE, validateTodoTimes(null, true, null, open, now))
        assertEquals(TodoInputError.PUBLICATION, validateTodoTimes(deadline, true, null, open, now))
        assertEquals(TodoInputError.ORDER, validateTodoTimes(deadline, true, deadline, open, now))
        assertNull(validateTodoTimes(deadline, false, null, open, now))
        assertNull(validateTodoTimes(deadline, true, future, open, now))
        for (status in listOf(TodoStatus.COMPLETED, TodoStatus.SKIPPED)) {
            assertEquals(TodoInputError.STATUS, validateTodoTimes(deadline, true, future, status, now))
            assertNull(validateTodoTimes(deadline, true, now, status, now))
            assertNull(validateTodoTimes(deadline, false, null, status, now))
        }
    }
}
