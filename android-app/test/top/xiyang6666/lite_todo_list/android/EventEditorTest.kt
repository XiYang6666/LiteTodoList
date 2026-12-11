package top.xiyang6666.lite_todo_list.android

import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import top.xiyang6666.lite_todo_list.core.LiteTodoListCore
import top.xiyang6666.lite_todo_list.core.model.Event
import top.xiyang6666.lite_todo_list.core.model.EventDaySchedule
import top.xiyang6666.lite_todo_list.core.model.EventRule
import top.xiyang6666.lite_todo_list.core.model.Recurrence
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

class EventEditorTest {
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
        assertEquals(1, agenda().events.size)

        val times = EventDaySchedule.TimeSlots(listOf(eventTimeSlot("09:00", "10:00"), eventTimeSlot("15:00", "16:00")))
        val edited = original.copy(title = "例会", rules = listOf(original.rules.single().copy(daySchedule = times)),
            zoneId = "UTC")
        core.saveEvent(edited, id)
        val state = agenda()
        assertEquals(edited, state.eventDefinitions.single().item)
        assertEquals(listOf("例会", "例会"), state.events.map { it.title })
        assertEquals(state.events, state.eventsOn(day))
        core.delete(id)
        assertTrue(agenda().eventDefinitions.isEmpty())
        assertTrue(agenda().eventsOn(day).isEmpty())
    }
}
