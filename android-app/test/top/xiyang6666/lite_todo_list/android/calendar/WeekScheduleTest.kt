package top.xiyang6666.lite_todo_list.android.calendar

import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import top.xiyang6666.lite_todo_list.android.agenda.HomeFilters
import top.xiyang6666.lite_todo_list.android.agenda.HomeRange
import top.xiyang6666.lite_todo_list.android.agenda.RangeOption
import top.xiyang6666.lite_todo_list.android.agenda.agenda
import top.xiyang6666.lite_todo_list.android.ui.calendar.nowIndicators
import top.xiyang6666.lite_todo_list.android.ui.calendar.AxisIndicators
import top.xiyang6666.lite_todo_list.core.LiteTodoListCore
import top.xiyang6666.lite_todo_list.core.model.Event
import top.xiyang6666.lite_todo_list.core.model.EventDaySchedule
import top.xiyang6666.lite_todo_list.core.model.EventRule
import top.xiyang6666.lite_todo_list.core.model.Recurrence
import top.xiyang6666.lite_todo_list.core.model.Todo
import top.xiyang6666.lite_todo_list.core.model.TodoStatus
import top.xiyang6666.lite_todo_list.core.sync.CalendarEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Instant
import kotlin.uuid.Uuid

class WeekScheduleTest {
    @Test
    fun configuredFirstDayDefinesBothTheCalendarAndHomeWeekAtYearBoundary() {
        val day = LocalDate(2026, 12, 31)
        val mondayWeek = LocalDate(2026, 12, 28)..LocalDate(2027, 1, 3)
        val sundayWeek = LocalDate(2026, 12, 27)..LocalDate(2027, 1, 2)
        val home = HomeRange(RangeOption.THIS_WEEK)
        assertEquals(mondayWeek, CalendarSelection().window(day))
        assertEquals(sundayWeek, CalendarSelection().window(day, DayOfWeek.SUNDAY))
        assertEquals(sundayWeek, home.window(day, DayOfWeek.SUNDAY))
        assertEquals(home, HomeRange.decode(home.encode()))
        assertEquals(day..LocalDate(2027, 1, 6), HomeRange(RangeOption.NEXT_7_DAYS).window(day, DayOfWeek.SUNDAY))
        assertEquals(LocalDate(2026, 12, 1)..day, HomeRange(RangeOption.THIS_MONTH).window(day, DayOfWeek.SUNDAY))
    }

    @Test
    @Suppress("DestructuringDeclaration")
    fun homeRangesChangeWithWeekStartAndStillKeepTodaySeparate() {
        val core = LiteTodoListCore()
        val now = Instant.parse("2026-12-13T12:00:00Z")
        for (day in listOf(2, 12, 13, 14)) {
            val date = LocalDate(2026, 12, day)
            core.saveEvent(Event("事件 $day", "", listOf(EventRule(date..date, EventDaySchedule.AllDay, Recurrence.Daily))))
        }
        core.saveTodo(Todo("周一待办", "", Instant.parse("2026-12-14T10:00:00Z"), TodoStatus.INCOMPLETE))
        fun state(option: RangeOption, first: DayOfWeek) = core.agenda(
            HomeFilters(HomeRange(option), HomeRange(option)), CalendarSelection(), now, TimeZone.UTC,
            CalendarSettings(firstDay = first),
        )
        val monday = state(RangeOption.THIS_WEEK, DayOfWeek.MONDAY)
        val sunday = state(RangeOption.THIS_WEEK, DayOfWeek.SUNDAY)
        val month = state(RangeOption.THIS_MONTH, DayOfWeek.SUNDAY)
        assertEquals(listOf("事件 12"), monday.otherEvents.map { it.title })
        assertEquals(listOf("事件 14"), sunday.otherEvents.map { it.title })
        assertEquals(listOf("事件 2", "事件 12", "事件 14"), month.otherEvents.map { it.title })
        assertEquals(listOf("事件 13"), sunday.todayEvents.map { it.title })
        assertTrue(monday.upcomingTodos.isEmpty())
        assertEquals(listOf("周一待办"), sunday.upcomingTodos.map { it.title })
    }

    @Test
    fun automaticRangeRoundsHoursAndSplitsMidnightWithoutIncludingAllDayEvents() {
        val day = LocalDate(2026, 12, 11)
        val dates = weekWindow(day, DayOfWeek.MONDAY)
        val allDay = CalendarEvent(Uuid.random(), "全天", day)
        val defaults = weekSchedule(dates, listOf(allDay), TimeZone.UTC, CalendarSettings())
        assertEquals(DayTimeRange.Default, defaults.axis)
        val morning = event("上午", day, "2026-12-11T09:25:00Z", "2026-12-11T11:20:00Z")
        assertEquals(range("09:00", "12:00"), weekSchedule(dates, listOf(morning, allDay), TimeZone.UTC, CalendarSettings()).axis)
        val overnight = event("跨午夜", day, "2026-12-11T23:30:00Z", "2026-12-12T01:15:00Z")
        val week = weekSchedule(dates, listOf(overnight, allDay), TimeZone.UTC, CalendarSettings())
        assertEquals(range("00:00", "24:00"), week.axis)
        assertEquals(listOf(allDay), week.days[4].allDay)
        assertEquals(range("23:30", "24:00"), week.days[4].timed.single().time)
        assertEquals(range("00:00", "01:15"), week.days[5].timed.single().time)
        assertFalse(week.hasHiddenTime)
    }

    @Test
    fun manualRangeClipsEventsAndOnlyAllocatesExtraLanesForOverlaps() {
        val day = LocalDate(2026, 12, 11)
        val axis = range("10:00", "15:00")
        val events = listOf(
            event("早间", day, "2026-12-11T09:00:00Z", "2026-12-11T11:00:00Z"),
            event("重叠", day, "2026-12-11T10:30:00Z", "2026-12-11T12:00:00Z"),
            event("下午", day, "2026-12-11T14:00:00Z", "2026-12-11T16:00:00Z"),
            event("外部", day, "2026-12-11T16:00:00Z", "2026-12-11T18:00:00Z"),
        )
        val week = weekSchedule(day..day, events, TimeZone.UTC, CalendarSettings(automaticTimeRange = false, manualTimeRange = axis))
        val blocks = week.days.single().timelineBlocks(week.axis)
        assertEquals(axis, week.axis)
        assertTrue(week.hasHiddenTime)
        assertEquals(listOf(range("10:00", "11:00"), range("10:30", "12:00"), range("14:00", "15:00")),
            blocks.map { it.visibleTime })
        assertEquals(listOf(0, 1, 0), blocks.map { it.lane })
        assertEquals(listOf(2, 2, 1), blocks.map { it.laneCount })
    }

    @Test
    fun dateAndTimeIndicatorsAreIndependent() {
        val axis = range("08:00", "20:00")
        fun arrows(index: Int, y: Int, time: String = "10:24") =
            axis.nowIndicators(parseDayTime(time), index, 100, 100, 200, y, 100, 200)
        for ((index, date) in listOf("←", "", "", "→").withIndex()) {
            assertEquals(AxisIndicators(date, "↑"), arrows(index, 99))
            assertEquals(AxisIndicators(date), arrows(index, 100))
            assertEquals(AxisIndicators(date), arrows(index, 299))
            assertEquals(AxisIndicators(date, "↓"), arrows(index, 300))
        }
        assertEquals(AxisIndicators(), arrows(-1, 150))
        assertEquals("↑", arrows(1, 150, "06:40").time)
        assertEquals("↓", arrows(1, 150, "21:30").time)
    }

    @Test
    fun weekYearsAndPeriodNavigation() {
        val monday = DayOfWeek.MONDAY
        assertEquals(53, weekStarts(2026, monday).size)
        assertEquals(52, weekStarts(2027, monday).size)
        assertEquals(LocalDate(2025, 12, 29), weekStarts(2026, monday).first())
        assertEquals(LocalDate(2026, 1, 4), weekStarts(2026, DayOfWeek.SUNDAY).first())
        assertEquals(2026, weekWindow(LocalDate(2027, 1, 1), monday).start.weekYear)
        assertEquals(LocalDate(2024, 2, 29), LocalDate(2025, 1, 31).inCalendarMonth(2024, 2))
        for (mode in CalendarMode.entries) for (first in DayOfWeek.entries) {
            val day = LocalDate(2026, 12, 31)
            for (delta in listOf(-12, -1, 1, 12)) {
                assertEquals(day.periodIndex(mode, first) + delta,
                    day.shiftPeriod(mode, delta).periodIndex(mode, first))
            }
        }
    }

    @Test
    @Suppress("DestructuringDeclaration")
    fun repeatedLocalHourDoesNotReverseAnEventBlock() {
        val day = LocalDate(2026, 11, 1)
        val event = event("调表", day, "2026-11-01T05:30:00Z", "2026-11-01T06:45:00Z")
        val week = weekSchedule(day..day, listOf(event), TimeZone.of("America/New_York"), CalendarSettings())
        assertEquals(listOf(range("01:30", "02:00"), range("01:00", "01:45")), week.days.single().timed.map { it.time })
        assertEquals(listOf(2, 2), week.days.single().timelineBlocks(week.axis).map { it.laneCount })
    }

    private fun event(title: String, day: LocalDate, start: String, end: String) =
        CalendarEvent(Uuid.random(), title, day, Instant.parse(start), Instant.parse(end))

    private fun range(from: String, through: String) = DayTimeRange(parseDayTime(from), parseDayTime(through))
}
