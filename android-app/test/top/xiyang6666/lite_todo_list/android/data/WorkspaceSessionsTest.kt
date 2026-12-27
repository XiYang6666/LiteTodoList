package top.xiyang6666.lite_todo_list.android.data

import top.xiyang6666.lite_todo_list.core.model.Todo
import top.xiyang6666.lite_todo_list.core.model.TodoStatus
import top.xiyang6666.lite_todo_list.core.record.RecordValue
import top.xiyang6666.lite_todo_list.core.storage.JsonStateStore
import top.xiyang6666.lite_todo_list.core.storage.TextStateStorage
import top.xiyang6666.lite_todo_list.core.sync.*
import kotlin.test.*
import kotlin.time.Instant
import kotlin.uuid.Uuid
import java.io.IOException

class WorkspaceSessionsTest {
    private class Disk : TextStateStorage {
        var fail = false
        var text: String? = null
        override fun read() = text
        override fun update(transform: (String?) -> String): String {
            val next = transform(text)
            if (fail) throw IOException()
            text = next
            return next
        }
    }

    private val metadata = Disk()
    private val files = mutableMapOf<String, Disk>()
    private fun restart() = WorkspaceSessions(metadata) { key ->
        JsonStateStore(files.getOrPut(key) { Disk() }, ClientState.serializer(), ClientState())
    }
    private val a = Uuid.random()
    private val b = Uuid.random()
    private fun verified(id: Uuid, token: String = "test") =
        VerifiedConnection(Connection.parse("https://calendar.example", token), id)
    private val now = Instant.parse("2026-12-15T12:00:00Z")
    private val todo = Todo("离线", "", now, TodoStatus.INCOMPLETE)

    @Test
    fun firstBindingRotationAndReturningToOriginalWorkspaceRetainOfflineQueue() {
        val offline = restart().load()
        assertNull(offline.preview(verified(a)))
        val id = offline.core.saveTodo(todo)
        assertTrue(checkNotNull(offline.preview(verified(a))).first)
        assertNull(metadata.text)
        val first = restart().apply(verified(a))
        assertEquals(id, first.core.todoList.single().meta.id)
        var submitted: SyncOperation? = null
        assertFailsWith<IOException> {
            first.core.synchronize(a) { submitted = it.operation; throw IOException() }
        }
        first.core.saveTodo(todo.copy(title = "新草稿"), id)
        val rotated = verified(a, "renewed")
        assertNull(first.preview(rotated))
        restart().apply(rotated)
        val reopened = restart().load()
        assertEquals("renewed", reopened.connection?.token)
        assertEquals(1, reopened.preview(verified(b))?.summary?.pendingCount)
        val other = restart().apply(verified(b))
        assertTrue(other.core.todoList.isEmpty())
        other.core.saveTodo(todo.copy(title = "B"))
        val returned = restart().apply(verified(a))
        assertEquals("新草稿", returned.core.todoList.single().item.title)
        assertFailsWith<IOException> {
            returned.core.synchronize(a) { assertEquals(submitted, it.operation); throw IOException() }
        }
        assertEquals("B", restart().apply(verified(b)).core.todoList.single().item.title)
    }

    @Test
    fun failedBindingAndCorruptTargetLeaveThePreviousSessionReachable() {
        val offline = restart().load()
        offline.core.saveTodo(todo)
        metadata.fail = true
        assertFailsWith<IOException> { restart().apply(verified(a)) }
        assertNull(restart().load().connection)
        metadata.fail = false
        restart().apply(verified(a))
        metadata.fail = true
        assertFailsWith<IOException> { restart().apply(verified(b)) }
        metadata.fail = false
        files.getValue(b.toString()).text = "{"
        assertFailsWith<IllegalArgumentException> { restart().apply(verified(b)) }
        assertEquals(a, restart().load().workspaceId)
        assertEquals(todo, restart().load().core.todoList.single().item)
    }

    @Test
    fun switchingAwayAndBackRestoresTheConflictAndTheOriginalCursor() {
        val first = restart().apply(verified(a))
        val id = first.core.saveTodo(todo)
        val cloud = VersionedRecord(id, 1, now, RecordValue.Todo(todo.copy(title = "云端", deadline = null)))
        first.core.synchronize(a) { SyncResponse(a, 1, listOf(cloud), OperationResult.Conflict) }
        val conflict = first.core.conflicts.single()
        assertEquals(1, first.preview(verified(b))?.summary?.conflictCount)
        assertTrue(restart().apply(verified(b)).core.conflicts.isEmpty())
        val returned = restart().apply(verified(a, "rotated"))
        assertEquals(conflict, returned.core.conflicts.single())
        returned.core.synchronize(a) { request ->
            assertEquals(1L, request.cursor)
            assertNull(request.operation)
            SyncResponse(a, 1, emptyList())
        }
        assertEquals(conflict, returned.core.conflicts.single())
    }
}
