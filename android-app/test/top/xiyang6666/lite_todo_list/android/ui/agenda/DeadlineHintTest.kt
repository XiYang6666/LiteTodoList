package top.xiyang6666.lite_todo_list.android.ui.agenda

import kotlinx.datetime.TimeZone
import top.xiyang6666.lite_todo_list.android.agenda.HomeFilters
import top.xiyang6666.lite_todo_list.android.agenda.agenda
import top.xiyang6666.lite_todo_list.android.calendar.CalendarSelection
import top.xiyang6666.lite_todo_list.core.LiteTodoListCore
import top.xiyang6666.lite_todo_list.core.model.TodoStatus
import top.xiyang6666.lite_todo_list.core.sync.CalendarTodo
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Instant

class DeadlineHintTest {
    private val now = Instant.parse("2026-12-31T15:55:00Z")
    private val agenda = LiteTodoListCore().agenda(HomeFilters(), CalendarSelection(), now, TimeZone.of("Asia/Shanghai"))
    private val midnight = CalendarTodo("1", "报告", Instant.parse("2026-12-31T16:00:00Z"), TodoStatus.INCOMPLETE)

    @Test
    fun noDeadlineHasALabelButNoCountdown() {
        val undated = midnight.copy(deadline = null)
        assertEquals("无截止时间", undated.deadlineLabel(agenda, compact = true))
        assertEquals("无截止时间", undated.deadlineLabel(agenda))
        assertNull(undated.deadlineHint(agenda))
        assertNull(undated.undatedPublicationLabel(agenda))
        assertNull(midnight.copy(publishAt = now).undatedPublicationLabel(agenda))
        assertEquals("12月31日 23:55 发布", undated.copy(publishAt = now).undatedPublicationLabel(agenda))
        assertEquals("2027年1月1日 00:00 发布",
            undated.copy(publishAt = midnight.deadline).undatedPublicationLabel(agenda))
    }

    @Test
    fun compactDeadlineKeepsYearAtRolloverAndFullDateInDetails() {
        val end = midnight.copy(deadlineAtEndOfDay = true)
        assertEquals("12月31日 当天结束", end.deadlineLabel(agenda, compact = true))
        assertEquals("2026年12月31日 当天结束", end.deadlineLabel(agenda))
        assertEquals("2027年1月1日 00:00", midnight.deadlineLabel(agenda, compact = true))
        assertEquals("12月31日 23:55", midnight.copy(deadline = now).deadlineLabel(agenda, compact = true))
        val precise = midnight.copy(deadline = Instant.parse("2026-12-31T15:59:46.546465Z"))
        assertEquals("2026年12月31日 23:59:46", precise.deadlineLabel(agenda))
    }

    @Test
    fun distinguishesEndOfDayFromMidnightAcrossNewYear() {
        assertEquals("今天截止", midnight.copy(deadlineAtEndOfDay = true).deadlineHint(agenda))
        assertEquals("明天截止", midnight.deadlineHint(agenda))
        assertEquals("还剩 2 天", midnight.copy(deadline = Instant.parse("2027-01-01T16:00:00Z")).deadlineHint(agenda))
    }

    @Test
    fun overdueStartsAtDeadlineAndCountsLocalDates() {
        assertEquals("已逾期", midnight.copy(deadline = now).deadlineHint(agenda))
        val yesterday = midnight.copy(deadline = Instant.parse("2026-12-30T16:00:00Z"), deadlineAtEndOfDay = true)
        assertEquals("已逾期 1 天", yesterday.deadlineHint(agenda))
        assertNull(yesterday.copy(status = TodoStatus.COMPLETED).deadlineHint(agenda))
        assertNull(yesterday.copy(status = TodoStatus.SKIPPED).deadlineHint(agenda))
        assertNull(midnight.copy(publishAt = Instant.parse("2026-12-31T15:59:00Z")).deadlineHint(agenda))
    }
}
