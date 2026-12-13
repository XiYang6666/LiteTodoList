import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.serialization.json.Json
import top.xiyang6666.lite_todo_list.core.LiteTodoListCore
import top.xiyang6666.lite_todo_list.core.model.DeadlineRule
import top.xiyang6666.lite_todo_list.core.model.Recurrence
import top.xiyang6666.lite_todo_list.core.model.Todo
import top.xiyang6666.lite_todo_list.core.model.TodoPublicationRule
import top.xiyang6666.lite_todo_list.core.model.TodoStatus
import top.xiyang6666.lite_todo_list.core.sync.ClientState
import top.xiyang6666.lite_todo_list.core.sync.JsonStateStore
import top.xiyang6666.lite_todo_list.core.sync.MemoryStateStore
import top.xiyang6666.lite_todo_list.core.sync.OperationResult
import top.xiyang6666.lite_todo_list.core.sync.PendingEdit
import top.xiyang6666.lite_todo_list.core.sync.RecordValue
import top.xiyang6666.lite_todo_list.core.sync.SyncOperation
import top.xiyang6666.lite_todo_list.core.sync.SyncResponse
import top.xiyang6666.lite_todo_list.core.sync.TextStateStorage
import top.xiyang6666.lite_todo_list.core.sync.VersionedRecord
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant
import kotlin.uuid.Uuid

class TodoSyncCoalescingTest {
    private val workspaceId = kotlin.uuid.Uuid.random()
    private val now = Instant.parse("2026-12-10T10:00:00Z")
    private val todo = Todo("Todo", "", now + 8.hours, TodoStatus.INCOMPLETE)

    @Test
    fun mergesUnsentCreationAndRepeatedTogglesAndDropsRevertedEdits() {
        val store = MemoryStateStore(ClientState())
        val core = LiteTodoListCore(store)
        val id = core.saveTodo(todo)
        repeat(4) {
            core.setTodoStatus(id, TodoStatus.COMPLETED)
            core.setTodoStatus(id, TodoStatus.INCOMPLETE)
        }
        assertTrue(store.read().pending.isEmpty())
        val creation = store.read().recordDrafts.getValue(id.toString()).operation
        assertEquals(RecordValue.Todo(todo), creation.value)
        assertNull(creation.baseVersion)
        core.synchronize(workspaceId) { request ->
            assertEquals(creation, request.operation)
            SyncResponse(workspaceId, 1, listOf(VersionedRecord(id, 1, now, creation.value)), OperationResult.Applied(1))
        }

        core.setTodoStatus(id, TodoStatus.COMPLETED)
        core.setTodoStatus(id, TodoStatus.INCOMPLETE)
        core.synchronize(workspaceId) { request ->
            assertNull(request.operation)
            SyncResponse(workspaceId, 1, emptyList())
        }
        assertEquals(1L, store.read().cursor)
        assertTrue(store.read().pending.isEmpty())
        assertTrue(store.read().recordDrafts.isEmpty())
    }

    @Test
    fun retriesOriginalPayloadAfterRestartBeforeSendingTheLatestEdit() {
        val disk = TextDisk()
        fun open() = JsonStateStore(disk, ClientState.serializer(), ClientState())
        val first = LiteTodoListCore(open())
        val id = first.saveTodo(todo)
        lateinit var submitted: SyncOperation
        assertFailsWith<IllegalStateException> {
            first.synchronize(workspaceId) { request ->
                submitted = checkNotNull(request.operation)
                error("Response lost after upload")
            }
        }

        val store = open()
        val restarted = LiteTodoListCore(store)
        restarted.setTodoStatus(id, TodoStatus.COMPLETED)
        restarted.setTodoStatus(id, TodoStatus.INCOMPLETE)
        assertEquals(listOf(submitted), store.read().pending.map { it.operation })
        assertEquals(submitted.value, store.read().recordDrafts.getValue(id.toString()).operation.value)
        restarted.setTodoStatus(id, TodoStatus.COMPLETED)
        var requests = 0
        restarted.synchronize(workspaceId) { request ->
            val operation = checkNotNull(request.operation)
            val version = (++requests).toLong()
            if (version == 1L) {
                assertEquals(submitted, operation)
            } else {
                assertEquals(1L, operation.baseVersion)
                assertEquals(RecordValue.Todo(todo.copy(status = TodoStatus.COMPLETED)), operation.value)
            }
            SyncResponse(workspaceId, version, listOf(VersionedRecord(id, version, now, operation.value)), OperationResult.Applied(version))
        }
        assertEquals(2, requests)
        assertTrue(store.read().pending.isEmpty())
        assertTrue(store.read().recordDrafts.isEmpty())
    }

    @Test
    @Suppress("DestructuringDeclaration")
    fun revertingToConfirmedValueWhileAnUploadIsInFlightGetsSentAfterReceipt() {
        val store = MemoryStateStore(ClientState())
        val core = LiteTodoListCore(store)
        val id = core.saveTodo(todo)
        core.synchronize(workspaceId) { request ->
            val operation = checkNotNull(request.operation)
            SyncResponse(workspaceId, 1, listOf(VersionedRecord(id, 1, now, operation.value)), OperationResult.Applied(1))
        }

        core.setTodoStatus(id, TodoStatus.COMPLETED)
        core.synchronize(workspaceId) { request ->
            val operation = checkNotNull(request.operation)
            assertEquals(RecordValue.Todo(todo.copy(status = TodoStatus.COMPLETED)), operation.value)
            core.setTodoStatus(id, TodoStatus.INCOMPLETE)
            assertEquals(1L, store.read().records.getValue(id.toString()).version)
            assertEquals(RecordValue.Todo(todo), store.read().recordDrafts.getValue(id.toString()).operation.value)
            SyncResponse(workspaceId, 2, listOf(VersionedRecord(id, 2, now, operation.value)), OperationResult.Applied(2))
        }
        core.synchronize(workspaceId) { request ->
            val operation = checkNotNull(request.operation)
            assertEquals(2L, operation.baseVersion)
            assertEquals(RecordValue.Todo(todo), operation.value)
            SyncResponse(workspaceId, 3, listOf(VersionedRecord(id, 3, now, operation.value)), OperationResult.Applied(3))
        }
        assertTrue(store.read().recordDrafts.isEmpty())
    }

    @Test
    fun matchingDraftIsClearedAfterReceivingTheInFlightReceipt() {
        val disk = TextDisk()
        val store = JsonStateStore(disk, ClientState.serializer(), ClientState())
        val core = LiteTodoListCore(store)
        val id = core.saveTodo(todo)
        lateinit var submitted: SyncOperation
        assertFailsWith<IllegalStateException> {
            core.synchronize(workspaceId) { request ->
                submitted = checkNotNull(request.operation)
                error("Response lost after upload")
            }
        }
        core.setTodoStatus(id, TodoStatus.COMPLETED)
        core.setTodoStatus(id, TodoStatus.INCOMPLETE)
        assertEquals(1, store.read().recordDrafts.size)
        core.synchronize(workspaceId) { request ->
            assertEquals(submitted, request.operation)
            SyncResponse(workspaceId, 1, listOf(VersionedRecord(id, 1, now, submitted.value)), OperationResult.Applied(1))
        }
        assertTrue(store.read().pending.isEmpty())
        assertTrue(store.read().recordDrafts.isEmpty())
    }

    @Test
    fun mergesStatusesIndependentlyForEachRepeatedInstance() {
        val clock = object : Clock {
            var time = now
            override fun now() = time
        }
        val store = MemoryStateStore(ClientState())
        val core = LiteTodoListCore(store, clock)
        val date = LocalDate(2026, 12, 10)
        val rule = TodoPublicationRule(date..date, Recurrence.Daily, setOf(LocalTime(11, 0), LocalTime(12, 0)))
        core.createTodoTemplate("Repeated", "", listOf(rule), DeadlineRule.Elapsed(8.hours), TimeZone.UTC)
        clock.time = now + 3.hours
        val (morning, noon) = core.publishedTodoOccurrences(date..date)
        core.setTodoStatus(morning.id, TodoStatus.COMPLETED)
        core.setTodoStatus(noon.id, TodoStatus.COMPLETED)
        core.setTodoStatus(morning.id, TodoStatus.INCOMPLETE)

        val occurrences = store.read().pending.mapNotNull { it.operation.value as? RecordValue.TodoOccurrence }
        assertEquals(listOf(noon.id), occurrences.map { it.occurrence.id })
        assertEquals(TodoStatus.COMPLETED, occurrences.single().occurrence.todo.status)
    }

    @Test
    fun treatsEditsWithoutTheNewFieldAsPotentiallySubmitted() {
        val id = Uuid.random()
        val operation = SyncOperation(Uuid.random(), id, null, RecordValue.Todo(todo))
        val legacy = Json.encodeToString(ClientState(pending = listOf(PendingEdit(operation, now))))
        assertTrue("\"submitted\"" !in legacy)
        val store = JsonStateStore(TextDisk(legacy), ClientState.serializer(), ClientState())
        LiteTodoListCore(store).setTodoStatus(id, TodoStatus.COMPLETED)
        assertEquals(operation, store.read().pending.single().operation)
        assertEquals(RecordValue.Todo(todo.copy(status = TodoStatus.COMPLETED)),
            store.read().recordDrafts.getValue(id.toString()).operation.value)
    }

    @Test
    fun migratesUnsentLegacyDeletionAndKeepsItsBaseVersion() {
        val id = Uuid.random()
        val deletion = SyncOperation(Uuid.random(), id, 1, null)
        val legacy = ClientState(
            cursor = 1,
            records = mapOf(id.toString() to VersionedRecord(id, 1, now, RecordValue.Todo(todo))),
            pending = listOf(PendingEdit(deletion, now, submitted = false, todoDeletion = true)),
        )
        val disk = TextDisk(Json.encodeToString(legacy))
        val store = JsonStateStore(disk, ClientState.serializer(), ClientState())
        LiteTodoListCore(store).synchronize(workspaceId) { request ->
            assertEquals(deletion, request.operation)
            SyncResponse(workspaceId, 2, listOf(VersionedRecord(id, 2, now, null)), OperationResult.Applied(2))
        }
        assertTrue(store.read().pending.isEmpty())
        assertTrue(store.read().recordDrafts.isEmpty())
    }

    private class TextDisk(private var text: String? = null) : TextStateStorage {
        override fun read() = text
        override fun update(transform: (String?) -> String): String = transform(text).also { text = it }
    }
}
