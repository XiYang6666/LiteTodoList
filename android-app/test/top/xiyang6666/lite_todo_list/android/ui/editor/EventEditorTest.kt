package top.xiyang6666.lite_todo_list.android.ui.editor

import top.xiyang6666.lite_todo_list.core.model.FieldValue
import top.xiyang6666.lite_todo_list.core.sync.*
import top.xiyang6666.lite_todo_list.android.calendar.CalendarMode
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import top.xiyang6666.lite_todo_list.android.agenda.HomeFilters
import top.xiyang6666.lite_todo_list.android.agenda.HomeRange
import top.xiyang6666.lite_todo_list.android.agenda.RangeOption
import top.xiyang6666.lite_todo_list.android.agenda.agenda
import top.xiyang6666.lite_todo_list.android.agenda.eventsOn
import top.xiyang6666.lite_todo_list.android.calendar.CalendarSelection
import top.xiyang6666.lite_todo_list.android.calendar.END_OF_DAY_TIME
import top.xiyang6666.lite_todo_list.android.ui.components.dateRange
import top.xiyang6666.lite_todo_list.android.ui.components.dialTime
import top.xiyang6666.lite_todo_list.android.ui.components.timeLabel
import top.xiyang6666.lite_todo_list.core.LiteTodoListCore
import top.xiyang6666.lite_todo_list.core.model.Event
import top.xiyang6666.lite_todo_list.core.model.EventDaySchedule
import top.xiyang6666.lite_todo_list.core.model.EventRule
import top.xiyang6666.lite_todo_list.core.model.Recurrence
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

class EventEditorTest {
    @Test
    fun searchingSlotsKeepsOriginalPositionsAcrossQueriesAndDuplicateNames() {
        val choices = listOf("Morning", "Evening", "Evening").map {
            TimeChoice(null, SharedTimeSlot(it, eventTimeSlot("09:00", "10:00")))
        }
        assertEquals(listOf(1, 2), choices.matchingIndices(" EVEN "))
        assertEquals(listOf(0), choices.matchingIndices("morning"))
        assertTrue(choices.matchingIndices("noon").isEmpty())
        assertEquals(listOf(0, 1, 2), choices.matchingIndices(""))
        val evening = choices.matchingIndices("even").last()
        val morning = choices.matchingIndices("morning").single()
        val selected = intArrayOf(evening).toggleChoice(morning, multiple = true)
        assertEquals(listOf(2, 0), selected.toList())
        assertEquals(listOf(0), selected.toggleChoice(evening, multiple = true).toList())
        assertEquals(listOf(0), intArrayOf(evening).toggleChoice(morning, multiple = false).toList())
    }

    @Test
    fun sharedChoicesAndEventCopiesFollowDifferentUpdates() {
        val core = LiteTodoListCore()
        val day = LocalDate(2026, 12, 14)
        val tomorrow = LocalDate(2026, 12, 15)
        val now = Instant.parse("2026-12-14T00:00:00Z")
        fun refresh(mode: CalendarMode) = core.agenda(HomeFilters(), CalendarSelection(day, mode), now, TimeZone.UTC)
        val range = core.saveSharedTime(SharedDateRange("Term", day..day))
        val slot = core.saveSharedTime(SharedTimeSlot("Lesson", eventTimeSlot("09:00", "10:00")))
        val repeat = core.saveSharedTime(SharedRecurrence("Daily", Recurrence.Daily))
        val schedule = EventDaySchedule.TimeSlots(listOf(FieldValue.Reference(slot),
            FieldValue.Literal(eventTimeSlot("12:00", "13:00"))))
        val rule = EventRule(FieldValue.Reference(range), schedule, FieldValue.Reference(repeat))
        core.saveEvent(Event("Class", "", listOf(rule), "UTC"))
        val initial = refresh(CalendarMode.WEEK)
        assertEquals(2, initial.todayEvents.size)
        assertEquals(slot, initial.choices(TimeKind.SLOT, true).single().id)
        assertEquals(listOf(null, null), initial.choices(TimeKind.SLOT, false).map { it.id })
        val copy = initial.resolver.resolve(rule)!!.literal()
        core.saveEvent(Event("Copy", "", listOf(copy), "UTC"))
        core.saveSharedTime(SharedDateRange("Term", tomorrow..tomorrow), range)
        core.saveSharedTime(SharedTimeSlot("Lesson", eventTimeSlot("14:00", "15:00")), slot)
        core.archiveSharedTime(slot, true)
        for (mode in listOf(CalendarMode.WEEK, CalendarMode.MONTH)) {
            val updated = refresh(mode)
            assertTrue(updated.choices(TimeKind.SLOT, true).isEmpty())
            assertEquals(4, updated.choices(TimeKind.SLOT, false).size)
            assertEquals(listOf("Copy", "Copy"), updated.todayEvents.map { it.title })
            assertEquals(listOf("Class", "Class"), updated.eventsOn(tomorrow).map { it.title })
            assertEquals("14:00–15:00、12:00–13:00", rule.timeSummary(updated.resolver))
            assertEquals("09:00–10:00、12:00–13:00", copy.timeSummary(updated.resolver))
        }
    }

    @Test
    fun pickerKeepsPreciseTimeWhenItsHourAndMinuteHaveNotChanged() {
        val precise = LocalTime.parse("23:30:17.125")
        assertEquals(precise, dialTime(precise, 23, 30))
        assertEquals(LocalTime(23, 31), dialTime(precise, 23, 31))
        assertEquals("24:00", eventTimeSlot(precise.toString(), END_OF_DAY_TIME).endLabel())
        assertFailsWith<IllegalArgumentException> { eventTimeSlot(precise.toString(), "00:00") }
    }

    @Test
    fun publicationTimesCanBeAddedAndReplacedWithoutMergingDuplicates() {
        val morning = LocalTime.parse("09:00:30")
        val evening = LocalTime(18, 0)
        val noon = LocalTime(12, 0)
        val both = setOf(morning, evening)
        assertEquals(both, replacePublicationTime(setOf(morning), null, evening))
        assertEquals(both, replacePublicationTime(both, morning, morning))
        assertNull(replacePublicationTime(both, null, evening))
        assertNull(replacePublicationTime(both, morning, evening))
        assertEquals(setOf(morning, noon), replacePublicationTime(both, evening, noon))
    }

    @Test
    fun dateRangeAcceptsSameDayAndYearBoundaries() {
        val start = LocalDate(2026, 12, 31)
        val end = LocalDate(2027, 1, 1)
        assertEquals(start..start, dateRange(start.toString(), start.toString()))
        assertEquals(start..end, dateRange(start.toString(), end.toString()))
        assertNull(dateRange(end.toString(), start.toString()))
    }

    @Test
    fun eventTimeSlotsRoundTripMidnightAndPreserveSeconds() {
        val midnight = eventTimeSlot("23:30", "24:00")
        assertEquals(30.minutes, midnight.duration)
        assertEquals("24:00", midnight.endLabel())
        val seconds = eventTimeSlot("09:30:15", "10:45:30")
        assertEquals(LocalTime(9, 30, 15), seconds.start)
        assertEquals("10:45:30", seconds.endLabel())
        val schedule = EventDaySchedule.TimeSlots(slots = listOf(midnight, seconds))
        val encoded = Json.encodeToString(schedule)
        assertEquals(setOf("slots"), Json.parseToJsonElement(encoded).jsonObject.keys)
        assertEquals(schedule, Json.decodeFromString<EventDaySchedule.TimeSlots>(encoded))
        assertFailsWith<IllegalArgumentException> { eventTimeSlot("19:00", "08:00") }
        assertFailsWith<IllegalArgumentException> { eventTimeSlot("24:00", "24:00") }
    }

    @Test
    fun eventListUsesDefinitionsAndRefreshesOccurrencesAfterEditsAndDeletion() {
        val core = LiteTodoListCore()
        val now = Instant.parse("2026-12-10T12:00:00Z")
        val day = LocalDate(2026, 12, 10)
        fun agenda() = core.agenda(HomeFilters(), CalendarSelection(), now, TimeZone.UTC)
        val original = Event("会议", "", listOf(EventRule(day..day, EventDaySchedule.AllDay, Recurrence.Daily)))
        val id = core.saveEvent(original)
        assertEquals(id, agenda().eventDefinitions.single().meta.id)
        assertEquals(1, agenda().todayEvents.size)

        val times = EventDaySchedule.TimeSlots(listOf(eventTimeSlot("09:00", "10:00"), eventTimeSlot("15:00", "16:00")))
        val edited = original.copy(title = "例会", rules = listOf(original.rules.single().copy(daySchedule = times)),
            zoneId = "UTC")
        core.saveEvent(edited, id)
        val state = agenda()
        assertEquals(edited, state.eventDefinitions.single().item)
        assertEquals(listOf("例会", "例会"), state.todayEvents.map { it.title })
        assertEquals(state.todayEvents, state.eventsOn(day))
        core.delete(id)
        assertTrue(agenda().eventDefinitions.isEmpty())
        assertTrue(agenda().eventsOn(day).isEmpty())
    }

    @Test
    @Suppress("DestructuringDeclaration")
    fun todayIncludesCrossMidnightEventEvenWhenTheFilterIsTomorrow() {
        val core = LiteTodoListCore()
        val today = LocalDate(2026, 12, 10)
        val tomorrow = LocalDate(2026, 12, 11)
        val schedule = EventDaySchedule.TimeSlots(listOf(eventTimeSlot("15:30", "16:30")))
        core.saveEvent(Event("跨日会议", "", listOf(EventRule(today..today, schedule, Recurrence.Daily)), "UTC"))
        core.saveEvent(Event("明天的安排", "", listOf(EventRule(tomorrow..tomorrow, EventDaySchedule.AllDay, Recurrence.Daily))))
        val state = core.agenda(HomeFilters(events = HomeRange(RangeOption.CUSTOM, tomorrow..tomorrow)),
            CalendarSelection(), Instant.parse("2026-12-10T12:00:00Z"), TimeZone.of("Asia/Shanghai"))
        assertEquals(listOf("跨日会议"), state.todayEvents.map { it.title })
        assertEquals(listOf("明天的安排"), state.otherEvents.map { it.title })
        val nextDay = core.agenda(HomeFilters(), CalendarSelection(),
            Instant.parse("2026-12-10T16:05:00Z"), state.zone)
        val ongoing = nextDay.todayEvents.single { it.start != null }
        assertEquals(tomorrow, ongoing.date)
        for (withDate in listOf(false, true)) {
            assertEquals("2026年12月10日 · 23:30–2026年12月11日 00:30", ongoing.timeLabel(state.zone, withDate))
        }
        assertEquals("2026年12月11日 · 全天", state.otherEvents.single().timeLabel(state.zone, true))
    }
}
