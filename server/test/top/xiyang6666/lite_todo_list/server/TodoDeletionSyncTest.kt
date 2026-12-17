package top.xiyang6666.lite_todo_list.server

import top.xiyang6666.lite_todo_list.core.sync.ConflictResolutionResult
import top.xiyang6666.lite_todo_list.core.sync.ConflictResolution
import top.xiyang6666.lite_todo_list.core.LiteTodoListCore
import top.xiyang6666.lite_todo_list.core.model.Todo
import top.xiyang6666.lite_todo_list.core.model.TodoStatus
import top.xiyang6666.lite_todo_list.core.model.TodoTemplateSource
import top.xiyang6666.lite_todo_list.core.sync.ClientState
import top.xiyang6666.lite_todo_list.core.storage.JsonStateStore
import top.xiyang6666.lite_todo_list.core.storage.MemoryStateStore
import top.xiyang6666.lite_todo_list.core.sync.OperationResult
import top.xiyang6666.lite_todo_list.core.record.RecordValue
import top.xiyang6666.lite_todo_list.core.sync.SyncOperation
import top.xiyang6666.lite_todo_list.core.sync.SyncRequest
import top.xiyang6666.lite_todo_list.core.sync.SyncTransport
import top.xiyang6666.lite_todo_list.core.storage.TextStateStorage
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant
import kotlin.uuid.Uuid

class TodoDeletionSyncTest {
    private val server = SyncServer(MemoryStateStore(ServerState()))
    private val workspaceId = server.workspace("account").workspaceId
    private val transport = SyncTransport { server.exchange("account", it) }
    private val todo = Todo("Draft", "", Instant.parse("2026-12-31T08:00:00Z"), TodoStatus.INCOMPLETE)

    @Test
    @Suppress("DestructuringDeclaration")
    fun createThenDeleteUploadsNothingAndCanBeRestoredAfterRestart() {
        val disk = LocalClient()
        val client = disk.open()
        val source = TodoTemplateSource(Uuid.random(), "周报")
        val id = client.saveTodo(todo.copy(immediateSource = source))
        client.setTodoStatus(id, TodoStatus.COMPLETED)
        client.delete(id)
        client.delete(id)
        client.synchronize(workspaceId) { request ->
            assertNull(request.operation)
            transport.exchange(request)
        }
        assertEquals(0L, transport.exchange(SyncRequest(workspaceId, null)).cursor)

        val restarted = disk.open()
        assertTrue(restarted.todoList.isEmpty())
        val deleted = restarted.deletedTodos.single()
        assertEquals(id, deleted.id)
        assertEquals(TodoStatus.COMPLETED, deleted.todo.status)
        assertEquals(source, deleted.todo.immediateSource)
        restarted.restoreTodo(id)
        restarted.restoreTodo(id)
        restarted.synchronize(workspaceId, transport)

        val snapshot = transport.exchange(SyncRequest(workspaceId, null))
        assertEquals(1L, snapshot.cursor)
        assertEquals(id, snapshot.records.single().id)
        assertEquals(RecordValue.Todo(deleted.todo), snapshot.records.single().value)
        val other = LiteTodoListCore()
        other.synchronize(workspaceId, transport)
        assertEquals(source, other.todoList.single().item.immediateSource)
        assertTrue(disk.open().deletedTodos.isEmpty())
    }

    @Test
    @Suppress("DestructuringDeclaration")
    fun unsentDeleteAndRestoreOnlyUploadsChangedContent() {
        val client = LiteTodoListCore()
        val id = client.saveTodo(todo)
        client.synchronize(workspaceId, transport)
        client.delete(id)
        client.restoreTodo(id)
        client.synchronize(workspaceId) { request ->
            assertNull(request.operation)
            transport.exchange(request)
        }
        assertEquals(1L, transport.exchange(SyncRequest(workspaceId, null)).cursor)

        val edited = todo.copy(title = "Edited")
        client.saveTodo(edited, id)
        client.delete(id)
        client.restoreTodo(id)
        client.synchronize(workspaceId, transport)
        val snapshot = transport.exchange(SyncRequest(workspaceId, null))
        assertEquals(2L, snapshot.cursor)
        assertEquals(RecordValue.Todo(edited), snapshot.records.single().value)
        assertTrue(client.deletedTodos.isEmpty())
    }

    @Test
    fun restoreAfterLostDeleteReceiptReplaysDeleteAndThenRestoresTheOriginalId() {
        val disk = LocalClient()
        val first = disk.open()
        val other = LiteTodoListCore()
        val id = first.saveTodo(todo)
        first.synchronize(workspaceId, transport)
        other.synchronize(workspaceId, transport)
        first.delete(id)
        lateinit var submittedDelete: SyncOperation
        assertFailsWith<IllegalStateException> {
            first.synchronize(workspaceId) { request ->
                submittedDelete = checkNotNull(request.operation)
                assertEquals(2L, transport.exchange(request).cursor)
                error("Lost response after the server committed the deletion")
            }
        }
        other.synchronize(workspaceId, transport)
        assertTrue(other.todoList.isEmpty())
        assertTrue(other.deletedTodos.isEmpty())

        val restarted = disk.open()
        restarted.restoreTodo(id)
        val uploads = mutableListOf<SyncOperation>()
        restarted.synchronize(workspaceId) { request ->
            request.operation?.let(uploads::add)
            transport.exchange(request)
        }
        assertEquals(2, uploads.size)
        assertEquals(submittedDelete, uploads[0])
        assertEquals(2L, uploads[1].baseVersion)
        assertEquals(id, uploads[1].recordId)
        assertEquals(3L, transport.exchange(SyncRequest(workspaceId, null)).cursor)
        other.synchronize(workspaceId, transport)
        assertEquals(id, other.todoList.single().meta.id)
        assertEquals(todo, other.todoList.single().item)
    }

    @Test
    fun staleDeleteConflictsAndKeepsTheSnapshotForRestoring() {
        val first = LiteTodoListCore()
        val other = LiteTodoListCore()
        val id = first.saveTodo(todo)
        first.synchronize(workspaceId, transport)
        other.synchronize(workspaceId, transport)
        first.delete(id)
        val edited = todo.copy(title = "Edited on the other device")
        other.saveTodo(edited, id)
        other.synchronize(workspaceId, transport)
        first.synchronize(workspaceId, transport)

        assertEquals(2L, transport.exchange(SyncRequest(workspaceId, null)).cursor)
        assertEquals(todo, first.deletedTodos.single().todo)
        assertEquals(RecordValue.Todo(edited), first.conflicts.single().remote?.value)
        first.restoreTodo(id)
        assertEquals(RecordValue.Todo(todo), first.conflicts.single().local)
        first.resolveConflict(first.conflicts.single(), ConflictResolution.ACCEPT_REMOTE)
        assertEquals(edited, first.todoList.single().item)
    }

    @Test
    fun acceptingARemoteDeletionAfterARestoreConflictKeepsTheLocalSnapshot() {
        val first = LocalClient().open()
        val other = LiteTodoListCore()
        val id = first.saveTodo(todo)
        first.synchronize(workspaceId, transport)
        first.delete(id)
        first.synchronize(workspaceId, transport)
        first.restoreTodo(id)

        other.synchronize(workspaceId, transport)
        other.saveTodo(todo.copy(title = "Different version"), id)
        other.synchronize(workspaceId, transport)
        other.delete(id)
        other.synchronize(workspaceId, transport)

        first.synchronize(workspaceId, transport)
        assertEquals(RecordValue.Todo(todo), first.conflicts.single().local)
        first.resolveConflict(first.conflicts.single(), ConflictResolution.ACCEPT_REMOTE)
        assertEquals(todo, first.deletedTodos.single().todo)
        first.restoreTodo(id)
        first.synchronize(workspaceId, transport)
        assertEquals(5L, transport.exchange(SyncRequest(workspaceId, null)).cursor)
    }

    @Test
    @Suppress("DestructuringDeclaration")
    fun replayOfAnOlderReceiptDoesNotOverwriteANewerRemoteEdit() {
        val first = LocalClient().open()
        val other = LiteTodoListCore()
        val id = first.saveTodo(todo)
        first.synchronize(workspaceId, transport)
        first.saveTodo(todo.copy(title = "First upload"), id)
        assertFailsWith<IllegalStateException> {
            first.synchronize(workspaceId) { request ->
                assertEquals(2L, transport.exchange(request).cursor)
                error("Lost response after the first upload")
            }
        }
        first.saveTodo(todo.copy(title = "Local draft"), id)
        other.synchronize(workspaceId, transport)
        val remote = todo.copy(title = "Newer remote edit")
        other.saveTodo(remote, id)
        other.synchronize(workspaceId, transport)

        first.synchronize(workspaceId, transport)
        val conflict = first.conflicts.single()
        assertEquals(RecordValue.Todo(todo.copy(title = "Local draft")), conflict.local)
        assertEquals(RecordValue.Todo(remote), conflict.remote?.value)
        assertEquals(3L, transport.exchange(SyncRequest(workspaceId, null)).cursor)
    }

    @Test
    @Suppress("DestructuringDeclaration")
    fun serverAcknowledgesIdenticalWritesWithoutAddingChanges() {
        val id = Uuid.random()
        fun send(base: Long?, value: RecordValue?) =
            transport.exchange(SyncRequest(workspaceId, 0, SyncOperation(Uuid.random(), id, base, value)))

        assertEquals(1L, send(null, RecordValue.Todo(todo)).cursor)
        val repeated = send(1, RecordValue.Todo(todo))
        assertEquals(OperationResult.Applied(1), repeated.result)
        assertEquals(1L, repeated.cursor)
        assertEquals(2L, send(1, null).cursor)
        val deleted = send(2, null)
        assertEquals(OperationResult.Applied(2), deleted.result)
        assertEquals(2L, deleted.cursor)
        assertEquals(OperationResult.Applied(2), send(1, null).result)
    }

    @Test
    fun resolutionRequiresTheSnapshotThatWasShownEvenAcrossRestart() {
        val disk = LocalClient()
        val local = disk.open()
        val cloud = LiteTodoListCore()
        val id = local.saveTodo(todo)
        local.synchronize(workspaceId, transport)
        cloud.synchronize(workspaceId, transport)
        local.saveTodo(todo.copy(title = "Offline"), id)
        cloud.saveTodo(todo.copy(description = "Cloud"), id)
        cloud.synchronize(workspaceId, transport)
        val unrelated = local.saveTodo(todo.copy(title = "Independent"))
        local.synchronize(workspaceId, transport)
        val shown = local.conflicts.single()
        val reopened = disk.open()
        assertEquals(shown, reopened.conflicts.single())
        reopened.saveTodo(todo.copy(title = "New draft"), id)
        assertEquals(ConflictResolutionResult.Changed, reopened.resolveConflict(shown, ConflictResolution.ACCEPT_REMOTE))
        val refreshed = reopened.conflicts.single()
        cloud.saveTodo(todo.copy(description = "Cloud again"), id)
        cloud.synchronize(workspaceId, transport)
        assertTrue(cloud.todoList.any { it.meta.id == unrelated })
        reopened.synchronize(workspaceId, transport)
        assertEquals(ConflictResolutionResult.Changed, reopened.resolveConflict(refreshed, ConflictResolution.KEEP_LOCAL))
        val latest = reopened.conflicts.single()
        assertEquals(ConflictResolutionResult.Resolved, reopened.resolveConflict(latest, ConflictResolution.KEEP_LOCAL))
        assertEquals(ConflictResolutionResult.AlreadyResolved, reopened.resolveConflict(latest, ConflictResolution.ACCEPT_REMOTE))
        reopened.synchronize(workspaceId) { request ->
            val op = checkNotNull(request.operation)
            assertTrue(op.operationId != latest.operationId)
            assertEquals(latest.remote?.version, op.baseVersion)
            transport.exchange(request)
        }
        cloud.synchronize(workspaceId, transport)
        assertEquals("New draft", cloud.todoList.single { it.meta.id == id }.item.title)
    }

    @Test
    fun equalOfflineChangesAndLaterConvergenceNeedNoChoice() {
        val a = LiteTodoListCore()
        val b = LiteTodoListCore()
        val id = a.saveTodo(todo)
        a.synchronize(workspaceId, transport)
        b.synchronize(workspaceId, transport)
        for (client in listOf(a, b)) {
            client.setTodoStatus(id, TodoStatus.COMPLETED)
            client.synchronize(workspaceId, transport)
            assertTrue(client.conflicts.isEmpty())
        }
        assertEquals(2L, transport.exchange(SyncRequest(workspaceId, null)).cursor)
        a.saveTodo(todo.copy(title = "A"), id)
        b.saveTodo(todo.copy(title = "B"), id)
        b.synchronize(workspaceId, transport)
        a.synchronize(workspaceId, transport)
        assertEquals(1, a.conflicts.size)
        b.saveTodo(todo.copy(title = "A"), id)
        b.synchronize(workspaceId, transport)
        a.synchronize(workspaceId, transport)
        assertTrue(a.conflicts.isEmpty())
        for (client in listOf(a, b)) {
            client.delete(id)
            client.synchronize(workspaceId, transport)
            assertTrue(client.conflicts.isEmpty())
        }
        assertEquals(5L, transport.exchange(SyncRequest(workspaceId, null)).cursor)
    }

    private class LocalClient : TextStateStorage {
        private var text: String? = null
        override fun read() = text
        override fun update(transform: (String?) -> String): String = transform(text).also { text = it }
        fun open() = LiteTodoListCore(JsonStateStore(this, ClientState.serializer(), ClientState()))
    }
}
