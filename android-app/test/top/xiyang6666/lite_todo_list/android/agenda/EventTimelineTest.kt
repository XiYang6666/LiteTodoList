package top.xiyang6666.lite_todo_list.android.agenda

import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import top.xiyang6666.lite_todo_list.android.calendar.CalendarSelection
import top.xiyang6666.lite_todo_list.core.LiteTodoListCore
import top.xiyang6666.lite_todo_list.core.model.*
import top.xiyang6666.lite_todo_list.core.record.EventResolver
import top.xiyang6666.lite_todo_list.core.record.SharedTimeSlot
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
        EventDaySchedule.TimeSlots(hours.map { DayTimeSlot(LocalTime(it, 0), LocalTime(it + 1, 0)) })

    @Test
    fun linkedExtraUsesTheCurrentSharedTimeEvenWhenItMovesOntoACancelledSlot() {
        val id = Uuid.random()
        val slot = DayTimeSlot(LocalTime(10, 0), LocalTime(11, 0))
        val event = Event("课程", "", listOf(EventRule.Once(day, slots(10))), zone.id,
            exclusions = setOf(EventPatch(day, slot)),
            additions = setOf(EventPatch(day, FieldValue.Reference(id))))
        fun at(hour: Int) = event.timing(EventResolver(mapOf(id to
            SharedTimeSlot("课程", DayTimeSlot(LocalTime(hour, 0), LocalTime(hour + 1, 0))))), now, zone)
        assertEquals(EventTiming(EventStatus.ACTIVE, now + 1.hours), at(10))
        assertEquals(EventTiming(EventStatus.UPCOMING, now + 2.hours), at(12))
        assertEquals(EventStatus.ENDED, event.timing(EventResolver(), now, zone).status)
    }

    @Test
    fun cancelledSlotsAndIndependentAdditionsDriveTiming() {
        val event = Event("课程", "", listOf(EventRule.Once(day, slots(10))), zone.id,
            exclusions = setOf(EventPatch(day, DayTimeSlot(LocalTime(10, 0), LocalTime(11, 0)))))
        assertEquals(EventTiming(EventStatus.ENDED, null), event.timing(EventResolver(), now, zone))
        val next = event.copy(additions = setOf(EventPatch(LocalDate(2026, 12, 16))))
        assertEquals(EventTiming(EventStatus.UPCOMING, now + 14.hours, LocalDate(2026, 12, 16)),
            next.timing(EventResolver(), now, zone))
        val active = event.copy(additions = setOf(EventPatch(day, DayTimeSlot(LocalTime(10, 0), LocalTime(12, 0)))))
        assertEquals(EventTiming(EventStatus.ACTIVE, now + 2.hours), active.timing(EventResolver(), now, zone))
    }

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
        val longSlot = DayTimeSlot(LocalTime(10, 0), LocalTime(13, 0))
        val shortSlot = DayTimeSlot(LocalTime(11, 0), LocalTime(12, 0))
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
    fun eventListDistinguishesNoEventsFromNoMatches() {
        val core = LiteTodoListCore(clock = object : Clock { override fun now() = now })
        val work = core.createCategory("工作", 210)
        val study = core.createCategory("学习", 90)
        fun agenda() = core.agenda(HomeFilters(), CalendarSelection(), now, zone)
        assertTrue(!agenda().eventList(EventFilter.ALL, emptySet()).hasEvents)
        core.saveEvent(Event("会议", "", listOf(EventRule.Once(day, slots(8))), zone.id, work))
        val all = agenda()
        for (list in listOf(
            all.eventList(EventFilter.ALL, setOf(study)),
            all.eventList(EventFilter.OPEN, emptySet()),
            all.eventList(EventFilter.ACTIVE, setOf(study)),
        )) {
            assertTrue(list.entries.isEmpty())
            assertTrue(list.hasEvents)
        }
        assertEquals("会议", all.eventList(EventFilter.ENDED, setOf(work)).entries.single().entry.item.title)
    }

    @Test
    fun statusFiltersCombineWithCategoryAndKeepChronologicalOrder() {
        val core = LiteTodoListCore(clock = object : Clock { override fun now() = now })
        val category = core.createCategory("工作", 210)
        for (hour in listOf(15, 8, 10, 9, 12)) {
            core.saveEvent(Event("$hour", "", listOf(EventRule.Once(day, slots(hour))), zone.id, category))
        }
        core.saveEvent(Event("其他", "", listOf(EventRule.Once(day))))
        val agenda = core.agenda(HomeFilters(), CalendarSelection(), now, zone)
        fun titles(filter: EventFilter) = agenda.eventList(filter, setOf(category)).entries.map { it.entry.item.title }
        assertEquals(listOf("10", "12", "15", "9", "8"), titles(EventFilter.ALL))
        assertEquals(listOf("10", "12", "15"), titles(EventFilter.OPEN))
        assertEquals(listOf("10"), titles(EventFilter.ACTIVE))
        assertEquals(listOf("9", "8"), titles(EventFilter.ENDED))
    }
}
