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
    private val slot = DayTimeSlot(LocalTime(0, 30), LocalTime(1, 30))
    private val timed = EventPatch(first, slot)
    private val zone = TimeZone.of("Asia/Shanghai")

    @Test
    fun exactTimeAcrossOverlappingRulesAndQueryBoundaries() {
        val longer = slot.copy(end = LocalTime(2, 30))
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
        val changed = slot.copy(end = LocalTime(2, 30))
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
        val moved = EventResolver(mapOf(id to SharedTimeSlot("shared", slot.copy(end = LocalTime(2, 30)))))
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
    fun localEndTimesFollowClockChangesForOriginalSharedAndExtraSlots() {
        val gap = LocalDate(2026, 3, 8)
        val overlap = LocalDate(2026, 11, 1)
        val full = DayTimeSlot(LocalTime(0, 0), null)
        val early = DayTimeSlot(LocalTime(1, 30), LocalTime(3, 30))
        val id = Uuid.random()
        val resolver = EventResolver(mapOf(id to SharedTimeSlot("early", early)))
        val times = EventDaySchedule.TimeSlots(listOf(FieldValue.Literal(full), FieldValue.Reference(id)))
        for (date in listOf(gap, overlap)) {
            val event = Event("DST", "", listOf(EventRule.Once(date, times)), "America/New_York")
            val original = event.occurrences(date..date, resolver).filterIsInstance<EventOccurrence.Timed>()
            assertEquals(2, original.size)
            assertEquals(if (date == gap) 23.hours else 25.hours, original.first().endExclusive - original.first().start)
            val end = if (date == gap) "2026-03-08T07:30:00Z" else "2026-11-01T08:30:00Z"
            assertEquals(Instant.parse(end), original.last().endExclusive)
            val extra = event.copy(rules = listOf(EventRule.Once(date)), exclusions = setOf(EventPatch(date)),
                additions = setOf(EventPatch(date, full), EventPatch(date, early)))
            assertEquals(original, extra.occurrences(date..date))
        }
    }

    @Test
    fun nonexistentEndIsSkippedAndAmbiguousEndUsesTheEarlierInstant() {
        fun on(date: LocalDate, end: LocalTime): List<EventOccurrence> {
            val schedule = EventDaySchedule.TimeSlots(listOf(DayTimeSlot(LocalTime(0, 0), end)))
            val event = Event("DST", "", listOf(EventRule.Once(date, schedule)), "America/New_York")
            return event.occurrences(date..date)
        }
        assertTrue(on(LocalDate(2026, 3, 8), LocalTime(2, 30)).isEmpty())
        val overlap = on(LocalDate(2026, 11, 1), LocalTime(1, 30)).single() as EventOccurrence.Timed
        assertEquals(Instant.parse("2026-11-01T05:30:00Z"), overlap.endExclusive)
    }

    @Test
    fun skippedLocalAdditionIsInactive() {
        val date = LocalDate(2026, 3, 8)
        val gap = EventPatch(date, DayTimeSlot(LocalTime(2, 30), LocalTime(3, 30)))
        val event = Event("test", "", listOf(EventRule.Once(date)), "America/New_York",
            exclusions = setOf(EventPatch(date)), additions = setOf(gap))
        assertTrue(event.occurrences(date..date).isEmpty())
        assertEquals(setOf(gap), EventResolver().resolve(event).inactivePatches())
    }
}
