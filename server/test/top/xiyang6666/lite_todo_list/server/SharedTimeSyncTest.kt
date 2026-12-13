package top.xiyang6666.lite_todo_list.server

import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.serialization.json.Json
import top.xiyang6666.lite_todo_list.core.LiteTodoListCore
import top.xiyang6666.lite_todo_list.core.model.*
import top.xiyang6666.lite_todo_list.core.sync.*
import kotlin.test.*
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant
import kotlin.uuid.Uuid

class SharedTimeSyncTest {
    private val store = MemoryStateStore(ServerState())
    private val server = SyncServer(store)
    private val workspaceId = server.workspace("user").workspaceId
    private val transport = SyncTransport { server.exchange("user", it) }
    private val day = LocalDate(2026, 12, 14)
    private val end = LocalDate(2026, 12, 16)
    private val dates = day..end

    @Test
    fun offlineLibrarySurvivesRestartAndDrivesBothCalendars() {
        val local = MemoryStateStore(ClientState())
        val core = LiteTodoListCore(local)
        val range = core.saveSharedTime(SharedDateRange("Term", day..day))
        val slot = core.saveSharedTime(SharedTimeSlot("Late", DayTimeSlot(LocalTime(23, 0), 1.hours)))
        val pattern = Recurrence(listOf(RecurrenceConditionGroup(listOf(
            RecurrenceCondition.Include(DateSelector.Every(2, Frequency.DAY)),
            RecurrenceCondition.Exclude(DateSelector.DaysOfMonth(setOf(15))),
        ))))
        val repeat = core.saveSharedTime(SharedRecurrence("Alternate", pattern))
        val rule = EventRule(FieldValue.Reference(range), EventDaySchedule.TimeSlots(listOf(
            FieldValue.Reference(slot), FieldValue.Literal(DayTimeSlot(LocalTime(8, 0), 1.hours)),
            FieldValue.Reference(slot),
        )), FieldValue.Reference(repeat))
        val event = Event("Class", "", listOf(rule, rule), "UTC")
        core.saveEvent(event)
        val detached = core.saveEvent(event.copy(title = "Other"))
        assertEquals(2, core.linkedEvents(slot).size)
        assertEquals(4, core.calendarSnapshot(dates).events.size)
        val restored = LiteTodoListCore(MemoryStateStore(Json.decodeFromString<ClientState>(Json.encodeToString(local.read()))))
        restored.synchronize(workspaceId, transport)
        val second = LiteTodoListCore()
        second.synchronize(workspaceId, transport)
        assertEquals(core.sharedTimes, second.sharedTimes)
        val literal = EventResolver(second.sharedTimes).resolve(rule)!!.literal()
        second.saveEvent(event.copy(rules = listOf(literal)), detached)
        second.saveSharedTime(SharedDateRange("Term", dates), range)
        second.archiveSharedTime(slot, true)
        second.synchronize(workspaceId, transport)
        restored.synchronize(workspaceId, transport)
        assertEquals(1, restored.linkedEvents(range).size)
        assertEquals(6, restored.calendarSnapshot(dates).events.size)
        val restarted = SyncServer(MemoryStateStore(Json.decodeFromString<ServerState>(Json.encodeToString(store.read()))))
        assertEquals(restored.calendarSnapshot(dates).events, restarted.calendarSnapshot("user", dates).events)
        assertFailsWith<IllegalArgumentException> { restored.delete(slot) }
        second.archiveSharedTime(slot, false)
        assertFalse(second.sharedTimes.getValue(slot).archived)
    }

    @Test
    fun missingOrWrongSlotSkipsOnlyTheAffectedRule() {
        val id = Uuid.random()
        val schedule = EventDaySchedule.TimeSlots(listOf(FieldValue.Reference(id),
            FieldValue.Literal(DayTimeSlot(LocalTime(9, 0), 1.hours))))
        val event = Event("Mixed", "", listOf(EventRule(dates, schedule, Recurrence.Daily),
            EventRule(day..day, EventDaySchedule.AllDay, Recurrence.Daily)), "UTC")
        assertEquals(1, event.occurrences(dates).size)
        assertEquals(1, event.occurrences(dates, EventResolver(mapOf(id to SharedDateRange("Wrong", dates)))).size)
        val resolver = EventResolver(mapOf(id to SharedTimeSlot("New", DayTimeSlot(LocalTime(10, 0), 1.hours))))
        assertEquals(7, event.occurrences(dates, resolver).size)
    }

    @Test
    fun conflictingEditsAndServerGuards() {
        val a = LiteTodoListCore()
        val b = LiteTodoListCore()
        val id = a.saveSharedTime(SharedDateRange("Term", dates))
        a.synchronize(workspaceId, transport)
        b.synchronize(workspaceId, transport)
        a.saveSharedTime(SharedDateRange("First", day..day), id)
        b.saveSharedTime(SharedDateRange("Second", end..end), id)
        a.synchronize(workspaceId, transport)
        b.synchronize(workspaceId, transport)
        assertEquals(id, b.conflicts.single().recordId)
        b.resolveConflict(b.conflicts.single(), ConflictResolution.ACCEPT_REMOTE)
        assertEquals(a.sharedTimes, b.sharedTimes)
        for (invalid in listOf(null, SharedRecurrence("Wrong", Recurrence.Daily))) {
            assertFailsWith<IllegalArgumentException> {
                transport.exchange(SyncRequest(workspaceId, null, SyncOperation(Uuid.random(), id, 2L, invalid)))
            }
        }
    }
}
