package top.xiyang6666.lite_todo_list.android.agenda

import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import top.xiyang6666.lite_todo_list.android.calendar.CalendarSelection
import top.xiyang6666.lite_todo_list.core.LiteTodoListCore
import top.xiyang6666.lite_todo_list.core.model.*
import top.xiyang6666.lite_todo_list.core.sync.EventResolver
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant
import kotlin.uuid.Uuid

class EventTimelineTest {
    private val day = LocalDate(2026, 12, 15)
    private val now = Instant.parse("2026-12-15T02:00:00Z")
    private val zone = TimeZone.of("Asia/Shanghai")
    private fun slots(vararg hours: Int) =
        EventDaySchedule.TimeSlots(hours.map { DayTimeSlot(LocalTime(it, 0), 1.hours) })

    @Test
    fun repeatedSlotsAndMultipleRulesUseActualStartAndExclusiveEnd() {
        val repeat = EventRule.Recurring(day..LocalDate(2026, 12, 16), slots(10, 14), Recurrence.Daily)
        val event = Event("课程", "", listOf(repeat, EventRule.Once(day, slots(12))), zone.id)
        fun at(hours: Int) = event.timing(EventResolver(), now + hours.hours, TimeZone.UTC)
        assertEquals(EventTiming(EventStatus.ACTIVE, now + 1.hours), at(0))
        assertEquals(EventTiming(EventStatus.UPCOMING, now + 2.hours), at(1))
        assertEquals(now + 4.hours, at(3).nextChange)
        assertEquals(now + 24.hours, at(5).nextChange)
        assertEquals(EventTiming(EventStatus.ENDED, now + 29.hours), at(29))
        assertEquals(at(29), at(80))
    }

    @Test
    fun overlappingSlotRefreshesAtItsStartEvenWhileAnotherSlotIsActive() {
        val longSlot = DayTimeSlot(LocalTime(10, 0), 3.hours)
        val shortSlot = DayTimeSlot(LocalTime(11, 0), 1.hours)
        fun once(vararg slots: DayTimeSlot) = EventRule.Once(day, EventDaySchedule.TimeSlots(slots.toList()))
        for (rules in listOf(listOf(once(longSlot, shortSlot)), listOf(once(longSlot), once(shortSlot)))) {
            val event = Event("会议", "", rules, zone.id)
            fun at(hours: Int) = event.timing(EventResolver(), now + hours.hours, zone)
            assertEquals(now + 3.hours, at(0).time)
            assertEquals(now + 1.hours, at(0).nextChange)
            assertEquals(now + 2.hours, at(1).time)
            assertEquals(now + 3.hours, at(2).nextChange)
            assertEquals(EventStatus.ENDED, at(3).status)
        }
    }

    @Test
    fun allDayUsesDisplayMidnightEvenOnShortDays() {
        val date = LocalDate(2026, 3, 8)
        val event = Event("全天", "", listOf(EventRule.Once(date)), zone.id)
        val start = Instant.parse("2026-03-08T05:00:00Z")
        fun at(hours: Int) = event.timing(EventResolver(), start + hours.hours, TimeZone.of("America/New_York"))
        assertEquals(start, at(-1).nextChange)
        assertEquals(EventTiming(EventStatus.ACTIVE, start + 23.hours, date), at(0))
        assertEquals(EventStatus.ENDED, at(23).status)
    }

    @Test
    fun missingSharedRuleDoesNotSilentlyMoveEventToHistory() {
        val broken = EventRule.Recurring(FieldValue.Reference(Uuid.random()), EventDaySchedule.AllDay,
            FieldValue.Literal(Recurrence.Daily))
        val event = Event("课程", "", listOf(EventRule.Once(day, slots(8)), broken), zone.id)
        val timing = event.timing(EventResolver(), now, zone)
        assertEquals(EventStatus.INVALID, timing.status)
        assertTrue(EventFilter.OPEN.matches(timing.status))
    }

    @Test
    fun statusFiltersCombineWithCategoryAndKeepChronologicalOrder() {
        val core = LiteTodoListCore(clock = object : Clock { override fun now() = now })
        val category = core.createCategory("工作", 210)
        for (hour in listOf(15, 8, 10, 9, 12)) {
            core.saveEvent(Event("$hour", "", listOf(EventRule.Once(day, slots(hour))), zone.id, category))
        }
        core.saveEvent(Event("其他", "", listOf(EventRule.Once(day))))
        val agenda = core.agenda(HomeFilters(), CalendarSelection(), now, zone).filteredByCategory(setOf(category))
        fun titles(filter: EventFilter) = agenda.scheduledEvents.filter { filter.matches(it.timing.status) }
            .map { it.entry.item.title }
        assertEquals(listOf("10", "12", "15", "9", "8"), titles(EventFilter.ALL))
        assertEquals(listOf("10", "12", "15"), titles(EventFilter.OPEN))
        assertEquals(listOf("10"), titles(EventFilter.ACTIVE))
        assertEquals(listOf("9", "8"), titles(EventFilter.ENDED))
    }
}
