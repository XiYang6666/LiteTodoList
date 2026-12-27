package top.xiyang6666.lite_todo_list.server

import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.serialization.json.Json
import top.xiyang6666.lite_todo_list.core.LiteTodoListCore
import top.xiyang6666.lite_todo_list.core.model.*
import top.xiyang6666.lite_todo_list.core.record.EventResolver
import top.xiyang6666.lite_todo_list.core.record.SharedDateRange
import top.xiyang6666.lite_todo_list.core.record.SharedRecurrence
import top.xiyang6666.lite_todo_list.core.record.SharedTimeSlot
import top.xiyang6666.lite_todo_list.core.record.references
import top.xiyang6666.lite_todo_list.core.storage.JsonStateStore
import top.xiyang6666.lite_todo_list.core.storage.MemoryStateStore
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
    fun retryRebasesAnOfflineEditOntoTheServerRefreshedTemplate() {
        var now = Instant.parse("2026-12-14T07:00:00Z")
        val clock = object : Clock { override fun now() = now }
        val server = SyncServer(MemoryStateStore(ServerState()), clock)
        val workspace = server.workspace("user").workspaceId
        val tx = SyncTransport { server.exchange("user", it) }
        val store = MemoryStateStore(ClientState())
        val a = LiteTodoListCore(store, clock)
        val b = LiteTodoListCore(clock = clock)
        val range = a.saveSharedTime(SharedDateRange("Dates", dates))
        a.synchronize(workspace, tx)
        b.synchronize(workspace, tx)
        b.saveSharedTime(SharedDateRange("Dates", day..day), range)
        b.synchronize(workspace, tx)
        val rule = TodoPublicationRule(FieldValue.Reference(range), FieldValue.Literal(Recurrence.Daily), setOf(LocalTime(8, 0)))
        val template = TodoTemplate("Read", "", listOf(rule), "UTC", DeadlineRule.Elapsed(1.hours))
        val id = a.saveTodoTemplate(template)
        assertFailsWith<IllegalStateException> {
            a.synchronize(workspace) { tx.exchange(it); error("lost reply") }
        }
        now += 1.hours
        a.saveTodoTemplate(template.copy(title = "Edited"), id)
        a.saveTodo(Todo("Independent", "", now + 1.hours, TodoStatus.INCOMPLETE))
        val restarted = LiteTodoListCore(MemoryStateStore(Json.decodeFromString<ClientState>(Json.encodeToString(store.read()))), clock)
        restarted.synchronize(workspace, tx)
        b.synchronize(workspace, tx)
        assertEquals(0, restarted.syncSummary.pendingCount)
        assertTrue(restarted.conflicts.isEmpty())
        assertEquals(restarted.todoTemplateHistories, b.todoTemplateHistories)
        val history = b.todoTemplateHistories.single().item
        assertEquals(listOf("Read", "Read", "Edited"), history.revisions.map { it.template?.title })
        assertEquals(day..day, history.current!!.rules.single().dates)
        assertEquals("Independent", b.todoList.single().item.title)
    }

    @Test
    fun keepingConcurrentTemplateEditKeepsTheLatestSharedRange() {
        var instant = Instant.parse("2026-12-14T07:00:00Z")
        val clock = object : Clock { override fun now() = instant }
        val first = LiteTodoListCore(clock = clock)
        val second = LiteTodoListCore(clock = clock)
        val range = first.saveSharedTime(SharedDateRange("Dates", dates))
        val rule = TodoPublicationRule(FieldValue.Reference(range), FieldValue.Literal(Recurrence.Daily), setOf(LocalTime(8, 0)))
        val template = TodoTemplate("Read", "", listOf(rule), "UTC", DeadlineRule.Elapsed(1.hours))
        val id = first.saveTodoTemplate(template)
        first.synchronize(workspaceId, transport)
        second.synchronize(workspaceId, transport)
        instant += 1.hours
        first.saveSharedTime(SharedDateRange("Dates", end..end), range)
        first.synchronize(workspaceId, transport)
        second.saveTodoTemplate(template.copy(title = "Read more"), id)
        second.synchronize(workspaceId, transport)
        second.resolveConflict(second.conflicts.single(), ConflictResolution.KEEP_LOCAL)
        second.synchronize(workspaceId, transport)
        first.synchronize(workspaceId, transport)
        assertEquals(first.todoTemplateHistories, second.todoTemplateHistories)
        assertEquals("Read more", first.todoTemplates.single().item.title)
        assertEquals(end..end, first.todoTemplates.single().item.rules.single().dates)
        assertEquals(2, first.calendarSnapshot(dates).todos.size)
    }

    @Test
    fun linkedTemplateFreezesPublishedTasksAndReplaysOfflineChangesExactlyOnce() {
        var instant = Instant.parse("2026-12-14T07:00:00Z")
        val clock = object : Clock { override fun now() = instant }
        val state = MemoryStateStore(ClientState())
        val client = LiteTodoListCore(state, clock)
        val range = client.saveSharedTime(SharedDateRange("Term", dates))
        val repeat = client.saveSharedTime(SharedRecurrence("Days", Recurrence.Daily))
        val adjustment = Adjustment.Repeat(Recurrence(listOf(RecurrenceConditionGroup(listOf(
            RecurrenceCondition.Include(DateSelector.Base),
            RecurrenceCondition.Exclude(DateSelector.Dates(setOf(LocalDate(2026, 12, 15)))),
        )))))
        val rule = TodoPublicationRule(FieldValue.Reference(range, Adjustment.DateRange(startLimit = day)),
            FieldValue.Reference(repeat, adjustment), setOf(LocalTime(8, 0)))
        val template = TodoTemplate("Read", "", listOf(rule), "UTC", DeadlineRule.Elapsed(1.hours))
        val id = client.saveTodoTemplate(template)
        instant = Instant.parse("2026-12-14T08:00:00Z")
        client.saveSharedTime(SharedDateRange("Term", end..end), range)
        client.setTodoStatus(TodoOccurrenceId(id, instant), TodoStatus.COMPLETED)
        val alternate = Recurrence(listOf(RecurrenceConditionGroup(listOf(
            RecurrenceCondition.Include(DateSelector.Every(2, Frequency.DAY)),
        ))))
        instant += 1.hours
        client.saveSharedTime(SharedRecurrence("Days", alternate), repeat)
        client.saveSharedTime(SharedRecurrence("Renamed", alternate), repeat)
        client.archiveSharedTime(range, true)
        val expected = client.todoTemplateHistories.single().item
        assertEquals(3, expected.revisions.size)
        assertEquals(dates, expected.revisions.first().template!!.rules.single().dates)
        assertEquals(end..end, expected.current!!.rules.single().dates)
        assertEquals(adjustment.applyTo(alternate), expected.current!!.rules.single().repeat)
        assertEquals(2, client.calendarSnapshot(dates).todos.size)
        assertFailsWith<IllegalStateException> {
            client.synchronize(workspaceId, SyncTransport { request ->
                val result = transport.exchange(request)
                if (request.operation?.sharedEditAt != null) error("Lost response")
                result
            })
        }
        val restored = LiteTodoListCore(MemoryStateStore(Json.decodeFromString<ClientState>(Json.encodeToString(state.read()))), clock)
        restored.synchronize(workspaceId, transport)
        val other = LiteTodoListCore(clock = clock)
        other.synchronize(workspaceId, transport)
        assertEquals(expected, other.todoTemplateHistories.single().item)
        assertEquals(expected, restored.todoTemplateHistories.single().item)
        assertTrue(restored.conflicts.isEmpty())
        assertEquals(TodoStatus.COMPLETED, other.publishedTodoOccurrences(dates).single().todo.status)
        assertEquals(client.calendarSnapshot(dates).todos, server.calendarSnapshot("user", dates).todos)
    }

    @Test
    fun templateEditedAfterSharedChangeUsesConfirmedPrefixAndStopsFollowingAfterDetach() {
        var instant = Instant.parse("2026-12-14T07:00:00Z")
        val client = LiteTodoListCore(clock = object : Clock { override fun now() = instant })
        val range = client.saveSharedTime(SharedDateRange("Term", dates))
        val rule = TodoPublicationRule(FieldValue.Reference(range), FieldValue.Literal(Recurrence.Daily), setOf(LocalTime(8, 0)))
        val template = TodoTemplate("Read", "", listOf(rule), "UTC", DeadlineRule.Elapsed(1.hours))
        val id = client.saveTodoTemplate(template)
        client.synchronize(workspaceId, transport)
        instant += 1.hours
        client.saveSharedTime(SharedDateRange("Term", day..day), range)
        client.saveTodoTemplate(template.copy(title = "Edited"), id)
        val expected = client.todoTemplateHistories.single().item
        client.synchronize(workspaceId, transport)
        assertTrue(client.conflicts.isEmpty())
        assertEquals(expected, client.todoTemplateHistories.single().item)
        assertEquals(3, expected.revisions.size)
        val copy = TodoPublicationRule(day..day, Recurrence.Daily, rule.times)
        client.saveTodoTemplate(template.copy(rules = listOf(copy)), id)
        client.synchronize(workspaceId, transport)
        client.saveSharedTime(SharedDateRange("Term", dates), range)
        client.synchronize(workspaceId, transport)
        assertEquals(4, client.todoTemplateHistories.single().item.revisions.size)
        assertEquals(copy, client.todoTemplates.single().item.rules.single())
        assertFailsWith<IllegalArgumentException> {
            client.saveTodoTemplate(template.copy(rules = listOf(rule.copy(recurrence = FieldValue.Reference(range)))))
        }
    }

    @Test
    fun offlineLibrarySurvivesRestartAndDrivesBothCalendars() {
        val local = MemoryStateStore(ClientState())
        val core = LiteTodoListCore(local)
        val range = core.saveSharedTime(SharedDateRange("Term", day..day))
        val slot = core.saveSharedTime(SharedTimeSlot("Late", DayTimeSlot(LocalTime(23, 0), null)))
        val pattern = Recurrence(listOf(RecurrenceConditionGroup(listOf(
            RecurrenceCondition.Include(DateSelector.Every(2, Frequency.DAY)),
            RecurrenceCondition.Exclude(DateSelector.DaysOfMonth(setOf(15))),
        ))))
        val repeat = core.saveSharedTime(SharedRecurrence("Alternate", pattern))
        val rule = EventRule.Recurring(FieldValue.Reference(range), EventDaySchedule.TimeSlots(listOf(
            FieldValue.Reference(slot), FieldValue.Literal(DayTimeSlot(LocalTime(8, 0), LocalTime(9, 0))),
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
    fun linkedExtraFollowsSharedSlotAcrossDevicesWhileCopyStaysFixed() {
        val a = LiteTodoListCore()
        val b = LiteTodoListCore()
        val slot = DayTimeSlot(LocalTime(8, 0), LocalTime(9, 0))
        val id = a.saveSharedTime(SharedTimeSlot("Class", slot))
        val event = Event("Class", "", listOf(EventRule.Once(day)), "UTC",
            additions = setOf(EventPatch(day, slot), EventPatch(end, FieldValue.Reference(id))))
        a.saveEvent(event)
        a.synchronize(workspaceId, transport)
        b.synchronize(workspaceId, transport)
        assertEquals(event, b.linkedEvents(id).single().item)
        b.saveSharedTime(SharedTimeSlot("Class", DayTimeSlot(LocalTime(10, 0), LocalTime(11, 0))), id)
        b.synchronize(workspaceId, transport)
        a.synchronize(workspaceId, transport)
        val events = a.calendarSnapshot(dates).events
        assertEquals(events, server.calendarSnapshot("user", dates).events)
        assertEquals(listOf(Instant.parse("2026-12-14T08:00:00Z"), Instant.parse("2026-12-16T10:00:00Z")),
            events.mapNotNull { it.start })
    }

    @Test
    fun mixedRulesSurviveRetryRestartAndTypeConflict() {
        val a = LiteTodoListCore()
        val b = LiteTodoListCore()
        val time = DayTimeSlot(LocalTime(8, 0), LocalTime(9, 0))
        val slot = a.saveSharedTime(SharedTimeSlot("Morning", time))
        val once = EventRule.Once(day, EventDaySchedule.TimeSlots(listOf(FieldValue.Reference(slot))))
        val recurring = EventRule.Recurring(end..end, EventDaySchedule.AllDay, Recurrence.Daily)
        val mixed = Event("Class", "", listOf(once, recurring), "UTC")
        val id = a.saveEvent(mixed)
        assertTrue(mixed.references(slot))
        assertEquals(1, mixed.occurrences(dates).size)
        assertEquals(1, mixed.occurrences(dates, EventResolver(mapOf(slot to SharedDateRange("Wrong", dates)))).size)
        assertFailsWith<IllegalStateException> {
            a.synchronize(workspaceId, SyncTransport { request ->
                transport.exchange(request)
                error("Lost reply")
            })
        }
        a.synchronize(workspaceId, transport)
        b.synchronize(workspaceId, transport)
        assertEquals(mixed, b.eventList.single().item)
        assertEquals(listOf(EventRule.Once(day, EventDaySchedule.TimeSlots(listOf(time))), recurring),
            EventResolver(b.sharedTimes).resolve(mixed).rules.map { it.literal() })
        b.saveSharedTime(SharedTimeSlot("Morning", DayTimeSlot(LocalTime(10, 0), LocalTime(11, 0))), slot)
        b.synchronize(workspaceId, transport)
        a.synchronize(workspaceId, transport)
        val file = java.nio.file.Files.createTempFile("mixed-rules", ".json")
        try {
            val storage = AtomicFileStateStorage(file)
            storage.update { Json.encodeToString(store.read()) }
            val restarted = SyncServer(JsonStateStore(AtomicFileStateStorage(file), ServerState.serializer(), ServerState()))
            assertEquals(a.calendarSnapshot(dates).events, restarted.calendarSnapshot("user", dates).events)
        } finally {
            java.nio.file.Files.deleteIfExists(file)
        }
        val changed = mixed.copy(rules = listOf(recurring))
        a.saveEvent(changed, id)
        b.saveEvent(mixed.copy(title = "Offline"), id)
        a.synchronize(workspaceId, transport)
        b.synchronize(workspaceId, transport)
        b.resolveConflict(b.conflicts.single(), ConflictResolution.ACCEPT_REMOTE)
        assertEquals(changed, b.eventList.single().item)
    }

    @Test
    fun missingOrWrongSlotSkipsOnlyTheAffectedRule() {
        val id = Uuid.random()
        val schedule = EventDaySchedule.TimeSlots(listOf(FieldValue.Reference(id),
            FieldValue.Literal(DayTimeSlot(LocalTime(9, 0), LocalTime(10, 0)))))
        val event = Event("Mixed", "", listOf(EventRule.Recurring(dates, schedule, Recurrence.Daily),
            EventRule.Once(day, EventDaySchedule.AllDay)), "UTC")
        assertEquals(1, event.occurrences(dates).size)
        assertEquals(1, event.occurrences(dates, EventResolver(mapOf(id to SharedDateRange("Wrong", dates)))).size)
        val resolver = EventResolver(mapOf(id to SharedTimeSlot("New", DayTimeSlot(LocalTime(10, 0), LocalTime(11, 0)))))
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
