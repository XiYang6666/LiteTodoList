package top.xiyang6666.lite_todo_list.android.ui.editor

import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalTime
import kotlinx.datetime.Month
import androidx.compose.runtime.saveable.SaverScope
import top.xiyang6666.lite_todo_list.core.model.DeadlineRule
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes

class DeadlineEditorTest {
    @Test
    fun elapsedSummaryOmitsZeroUnitsAndKeepsLongHours() {
        assertEquals("发布后 8 小时", DeadlineDraft().summary())
        assertEquals("发布后 45 分钟", DeadlineDraft(hours = "0", minutes = "45").summary())
        assertEquals("发布后 36 小时 5 分钟", DeadlineDraft(hours = "36", minutes = "05").summary())
        val longHours = Int.MAX_VALUE.toLong() + 1
        val rule = DeadlineRule.Elapsed(longHours.hours + 5.minutes)
        assertEquals(rule, DeadlineDraft.from(rule).toRule())
        assertFailsWith<IllegalArgumentException> { DeadlineDraft(hours = Long.MAX_VALUE.toString()).toRule() }
    }

    @Test
    fun everyRuleLoadsItsFieldsAndSurvivesEditorStateRestoration() {
        val rules = listOf(
            DeadlineRule.None,
            DeadlineRule.Elapsed(1.5.hours),
            DeadlineRule.Elapsed(10_000.hours + 59.minutes),
            DeadlineRule.AfterDays(2),
            DeadlineRule.AfterDays(Int.MAX_VALUE),
            DeadlineRule.WeekdayInWeek(1, DayOfWeek.FRIDAY, LocalTime(18, 30)),
            DeadlineRule.DayInMonth(2, 31),
            DeadlineRule.NthWeekdayInMonth(0, 5, DayOfWeek.MONDAY, LocalTime(8, 0)),
            DeadlineRule.DayInYearMonth(2, Month.FEBRUARY, 29),
            DeadlineRule.NthWeekdayInYearMonth(3, Month.MARCH, 2, DayOfWeek.THURSDAY, LocalTime(17, 30, 15)),
        )
        for (rule in rules) {
            val draft = DeadlineDraft.from(rule)
            val saved = with(deadlineDraftSaver) { SaverScope { true }.save(draft) }
            val restored = checkNotNull(deadlineDraftSaver.restore(checkNotNull(saved)))
            assertEquals(rule, restored.toRule())
        }
    }

    @Test
    fun onlyVisibleFieldsAreRequiredForTheSelectedRule() {
        val draft = DeadlineDraft(hours = "1", minutes = "30", offset = "-1", day = "32", time = "invalid")
        val noDeadline = draft.copy(kind = DeadlineKind.NONE, hours = "invalid")
        assertEquals(DeadlineRule.None, noDeadline.toRule())
        assertEquals("无截止时间", noDeadline.summary())
        assertEquals(DeadlineRule.Elapsed(1.5.hours), draft.toRule())
        assertFailsWith<IllegalArgumentException> { draft.copy(kind = DeadlineKind.AFTER_DAYS).toRule() }
        val calendar = draft.copy(kind = DeadlineKind.IN_WEEK, offset = "0", weekday = DayOfWeek.FRIDAY)
        assertEquals(DeadlineRule.WeekdayInWeek(0, DayOfWeek.FRIDAY), calendar.toRule())
        assertFailsWith<IllegalArgumentException> { calendar.copy(endOfDay = false).toRule() }
        assertFailsWith<IllegalArgumentException> { calendar.copy(kind = DeadlineKind.DAY_IN_MONTH).toRule() }
        val date = calendar.copy(kind = DeadlineKind.DAY_IN_YEAR_MONTH, offset = "1", month = Month.MARCH, day = "20")
        assertEquals(DeadlineRule.DayInYearMonth(1, Month.MARCH, 20), date.toRule())
    }

    @Test
    fun elapsedDeadlineAcceptsMinutesAndValidatesBothFields() {
        val draft = DeadlineDraft(hours = "0", minutes = "45")
        assertEquals(DeadlineRule.Elapsed(45.minutes), draft.toRule())
        assertEquals(DeadlineRule.Elapsed(45.minutes), draft.copy(hours = "").toRule())
        assertEquals(DeadlineRule.Elapsed(1.hours), draft.copy(hours = "1", minutes = "").toRule())
        assertFailsWith<IllegalArgumentException> { draft.copy(minutes = "0").toRule() }
        assertFailsWith<IllegalArgumentException> { draft.copy(minutes = "60").toRule() }
        assertFailsWith<IllegalArgumentException> { draft.copy(hours = "1.5").toRule() }
    }
}
