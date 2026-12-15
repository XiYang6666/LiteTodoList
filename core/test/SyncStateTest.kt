import top.xiyang6666.lite_todo_list.core.LiteTodoListCore
import top.xiyang6666.lite_todo_list.core.model.Todo
import top.xiyang6666.lite_todo_list.core.model.TodoStatus
import top.xiyang6666.lite_todo_list.core.record.*
import top.xiyang6666.lite_todo_list.core.storage.MemoryStateStore
import top.xiyang6666.lite_todo_list.core.sync.*
import kotlin.test.*
import kotlin.time.Clock
import kotlin.time.Instant
import kotlin.uuid.Uuid

class SyncStateTest {
    private val now = Instant.parse("2026-12-10T10:00:00Z")
    private val workspace = Uuid.random()
    private val id = Uuid.random()
    private val todo = Todo("local", "", now, TodoStatus.INCOMPLETE)
    private val remote = VersionedRecord(id, 2, now, RecordValue.Todo(todo.copy(title = "remote")))
    private val store = MemoryStateStore(ClientState())
    private val core = LiteTodoListCore(store, object : Clock {
        override fun now() = this@SyncStateTest.now
    })

    @Test
    fun conflictBlocksOnlyItsOwnKeyAndStaleResolutionPreservesNewDraft() {
        core.saveTodo(todo, id)
        val other = core.saveTodo(todo)
        val uploads = mutableListOf<Uuid>()
        core.synchronize(workspace) { request ->
            val op = checkNotNull(request.operation)
            uploads += op.recordId
            if (op.recordId == id) SyncResponse(workspace, 2, listOf(remote), OperationResult.Conflict)
            else SyncResponse(workspace, 3, listOf(VersionedRecord(other, 3, now, op.value)), OperationResult.Applied(3))
        }
        assertEquals(listOf(id, other), uploads)
        val stale = core.conflicts.single()
        val latest = todo.copy(title = "latest")
        core.saveTodo(latest, id)
        assertEquals(ConflictResolutionResult.Changed, core.resolveConflict(stale, ConflictResolution.ACCEPT_REMOTE))
        assertEquals(latest, core.todoList.single { it.meta.id == id }.item)
        val conflict = core.conflicts.single()
        assertEquals(ConflictResolutionResult.Resolved, core.resolveConflict(conflict, ConflictResolution.KEEP_LOCAL))
        val draft = store.read().recordDrafts.getValue(id.toString()).operation
        assertEquals(2L, draft.baseVersion)
        assertEquals(RecordValue.Todo(latest), draft.value)
        assertEquals(ConflictResolutionResult.AlreadyResolved, core.resolveConflict(conflict, ConflictResolution.KEEP_LOCAL))
    }

    @Test
    fun localDeletionMasksPendingAndRemoteUntilRemoteIsAccepted() {
        core.saveTodo(todo, id)
        core.synchronize(workspace) {
            core.delete(id)
            assertTrue(core.todoList.isEmpty())
            SyncResponse(workspace, 2, listOf(remote), OperationResult.Conflict)
        }
        assertTrue(core.todoList.isEmpty())
        assertEquals(todo, core.deletedTodos.single().todo)
        val conflict = core.conflicts.single()
        assertNull(conflict.local)
        assertEquals(ConflictResolutionResult.Resolved, core.resolveConflict(conflict, ConflictResolution.ACCEPT_REMOTE))
        assertEquals("remote", core.todoList.single().item.title)
        assertTrue(store.read().deletedTodos.isEmpty())
    }

    @Test
    fun firstSnapshotReplacesRecordsAndIncrementalPullRetainsUnchangedKeys() {
        val other = VersionedRecord(Uuid.random(), 1, now, RecordValue.Todo(todo))
        store.update { it.copy(records = mapOf(other.key to other)) }
        core.synchronize(workspace) {
            assertNull(it.cursor)
            SyncResponse(workspace, 2, listOf(remote))
        }
        assertEquals(mapOf(remote.key to remote), store.read().records)
        core.synchronize(workspace) {
            assertEquals(2L, it.cursor)
            SyncResponse(workspace, 3, listOf(other))
        }
        assertEquals(mapOf(remote.key to remote, other.key to other), store.read().records)
    }

    @Test
    fun responseAdvancesOnlyTheFirstUnsubmittedSuccessor() {
        val original = SyncOperation(Uuid.random(), id, 1, remote.value)
        val successor = original.copy(operationId = Uuid.random(), value = RecordValue.Todo(todo))
        val deletion = successor.copy(operationId = Uuid.random(), value = null)
        val state = ClientState(
            workspaceId = workspace,
            cursor = 1,
            pending = listOf(PendingEdit(original, now, submitted = true), PendingEdit(successor, now, submitted = false)),
            recordDrafts = mapOf(remote.key to PendingEdit(deletion, now, submitted = false)),
        )
        val result = state.applyResponse(original, SyncResponse(workspace, 2, listOf(remote), OperationResult.Applied(2)))
        assertEquals(successor.copy(baseVersion = 2), result.pending.single().operation)
        assertEquals(deletion, result.recordDrafts.getValue(remote.key).operation)
        assertNull(result.visibleValue(remote.key))
        assertTrue(result.visibleItems().isEmpty())
    }

    @Test
    fun uploadPreparationPersistsPayloadAndRejectsRegressingCursor() {
        core.saveTodo(todo, id)
        val state = store.read().copy(workspaceId = workspace, cursor = 5)
        val prepared = state.prepareUpload()
        assertTrue(prepared.pending.single().submitted)
        assertEquals(state.recordDrafts.getValue(remote.key).operation, prepared.pending.single().operation)
        assertEquals(prepared, prepared.prepareUpload())
        assertFailsWith<IllegalArgumentException> {
            prepared.applyResponse(prepared.pending.single().operation, SyncResponse(workspace, 4, emptyList()))
        }
    }
}
