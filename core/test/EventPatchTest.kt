import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.serialization.json.Json
import top.xiyang6666.lite_todo_list.core.EditResult
import top.xiyang6666.lite_todo_list.core.LiteTodoListCore
import top.xiyang6666.lite_todo_list.core.RecordEdit
import top.xiyang6666.lite_todo_list.core.model.*
import top.xiyang6666.lite_todo_list.core.record.EventResolver
import top.xiyang6666.lite_todo_list.core.record.RecordValue
import top.xiyang6666.lite_todo_list.core.record.SharedTimeSlot
import top.xiyang6666.lite_todo_list.core.record.references
import kotlin.test.*
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant
import kotlin.uuid.Uuid

class EventPatchTest {
    private val first = LocalDate(2026, 12, 15)
    private val last = LocalDate(2026, 12, 16)
    private val extra = LocalDate(2026, 12, 17)
    private val slot = DayTimeSlot(LocalTime(0, 30), 1.hours)
    private val timed = EventPatch(first, slot)
    private val zone = TimeZone.of("Asia/Shanghai")

    @Test
    fun exactTimeAcrossOverlappingRulesAndQueryBoundaries() {
        val longer = slot.copy(duration = 2.hours)
        val schedule = EventDaySchedule.TimeSlots(listOf(slot, longer))
        val event = Event("test", "", listOf(EventRule.Once(first), EventRule.Once(first, schedule),
            EventRule.Recurring(first..last, schedule, Recurrence.Daily)), zone.id,
            exclusions = setOf(timed), additions = setOf(EventPatch(extra, slot)))
        assertEquals(event, Json.decodeFromString<Event>(Json.encodeToString(event)))
        val start = Instant.parse("2026-12-14T16:30:00Z")
        assertEquals(listOf(EventOccurrence.AllDay(first), EventOccurrence.Timed(first, start, start + 2.hours)),
            event.occurrences(first..first))
        assertEquals(2, event.occurrences(last..last).size)
        assertEquals(listOf(EventOccurrence.Timed(extra, start + 48.hours, start + 49.hours)),
            event.occurrences(extra..extra))
        assertFailsWith<IllegalArgumentException> { event.copy(additions = setOf(timed)) }
        assertFailsWith<IllegalArgumentException> { Event("test", "", listOf(EventRule.Once(first)), additions = setOf(timed)) }
    }

    @Test
    fun sharedEditDeactivatesAndRestoresBothKindsWithoutMutatingData() {
        val id = Uuid.random()
        val schedule = EventDaySchedule.TimeSlots(listOf(FieldValue.Reference<DayTimeSlot>(id)))
        val changed = slot.copy(duration = 2.hours)
        val added = EventPatch(first, changed)
        val event = Event("test", "", listOf(EventRule.Once(first, schedule)), zone.id,
            exclusions = setOf(timed), additions = setOf(added))
        fun resolve(time: DayTimeSlot) = EventResolver(mapOf(id to SharedTimeSlot("time", time))).resolve(event)
        assertEquals(setOf(timed, added), resolve(changed).inactivePatches())
        assertEquals(1, resolve(changed).occurrences(first..first).size)
        assertTrue(resolve(slot).inactivePatches().isEmpty())
        assertEquals(1, resolve(slot).occurrences(first..first).size)
        assertEquals(setOf(timed), resolve(slot).originalTimes(first))
    }

    @Test
    fun linkedAdditionRetainsIdentityThroughMissingAndOverlappingSlots() {
        val id = Uuid.random()
        val linked = EventPatch(first, FieldValue.Reference(id))
        val rule = EventRule.Once(first, EventDaySchedule.TimeSlots(listOf(slot)))
        val event = Event("test", "", listOf(rule), zone.id, additions = setOf(linked))
        assertEquals(event, Json.decodeFromString<Event>(Json.encodeToString(event)))
        assertTrue(event.references(id))
        assertFailsWith<IllegalArgumentException> { event.copy(additions = emptySet(), exclusions = setOf(linked)) }
        val missing = EventResolver().resolve(event)
        assertEquals(setOf(linked), missing.inactivePatches())
        assertEquals(1, missing.occurrences(first..first).size)
        val resolver = EventResolver(mapOf(id to SharedTimeSlot("shared", slot)))
        assertEquals(setOf(linked), resolver.resolve(event).inactivePatches())
        val restored = resolver.resolve(event.copy(exclusions = setOf(timed)))
        assertTrue(restored.inactivePatches().isEmpty())
        assertEquals(1, restored.occurrences(first..first).size)
        val moved = EventResolver(mapOf(id to SharedTimeSlot("shared", slot.copy(duration = 2.hours))))
        assertEquals(2, event.occurrences(first..first, moved).size)
    }

    @Test
    fun editingPreservesAnUnavailableLinkButCannotIntroduceOne() {
        val core = LiteTodoListCore()
        val linked = EventPatch(last, FieldValue.Reference(Uuid.random()))
        val event = Event("test", "", listOf(EventRule.Once(first)), zone.id, additions = setOf(linked))
        assertFailsWith<IllegalArgumentException> { core.saveEdited(null, null, RecordEdit.Schedule(event)) }
        val id = core.saveEvent(event)
        val renamed = event.copy(title = "renamed")
        assertEquals(EditResult.Saved(id), core.saveEdited(id, RecordValue.Event(event), RecordEdit.Schedule(renamed)))
        assertEquals(renamed, core.eventList.single().item)
        val moved = renamed.copy(additions = setOf(linked.copy(date = extra)))
        assertFailsWith<IllegalArgumentException> {
            core.saveEdited(id, RecordValue.Event(renamed), RecordEdit.Schedule(moved))
        }
    }

    @Test
    fun skippedLocalAdditionIsInactive() {
        val date = LocalDate(2026, 3, 8)
        val gap = EventPatch(date, DayTimeSlot(LocalTime(2, 30), 1.hours))
        val event = Event("test", "", listOf(EventRule.Once(date)), "America/New_York",
            exclusions = setOf(EventPatch(date)), additions = setOf(gap))
        assertTrue(event.occurrences(date..date).isEmpty())
        assertEquals(setOf(gap), EventResolver().resolve(event).inactivePatches())
    }
}
