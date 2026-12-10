package top.xiyang6666.lite_todo_list.android

import kotlinx.datetime.TimeZone
import top.xiyang6666.lite_todo_list.core.LiteTodoListCore
import top.xiyang6666.lite_todo_list.core.model.Todo
import top.xiyang6666.lite_todo_list.core.model.TodoStatus
import top.xiyang6666.lite_todo_list.core.sync.ClientState
import top.xiyang6666.lite_todo_list.core.sync.JsonStateStore
import top.xiyang6666.lite_todo_list.core.sync.OperationResult
import top.xiyang6666.lite_todo_list.core.sync.RecordValue
import top.xiyang6666.lite_todo_list.core.sync.SyncResponse
import top.xiyang6666.lite_todo_list.core.sync.TextStateStorage
import top.xiyang6666.lite_todo_list.core.sync.VersionedRecord
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Instant

class AgendaTest {
    @Test
    fun offlineCompletionSurvivesRestartAndIsVisibleOnAnotherClient() {
        val now = Instant.parse("2026-12-09T12:00:00Z")
        val clock = object : Clock { override fun now() = now }
        val zone = TimeZone.of("Asia/Shanghai")
        val disk = object : TextStateStorage {
            private var text: String? = null
            override fun read() = text
            override fun update(transform: (String?) -> String): String = transform(text).also { text = it }
        }
        fun open() = LiteTodoListCore(JsonStateStore(disk, ClientState.serializer(), ClientState()), clock)
        val first = open()
        val id = first.saveTodo(Todo("离线新建", "", Instant.parse("2026-12-09T15:00:00Z"), TodoStatus.PENDING))
        first.setDone(first.agenda(null, now, zone).todos.single(), done = true)

        val restarted = open()
        assertEquals(TodoStatus.RESOLVED, restarted.agenda(null, now, zone).todos.single().status)
        val changes = mutableListOf<VersionedRecord>()
        restarted.synchronize { request ->
            val operation = checkNotNull(request.operation)
            val version = changes.size.toLong() + 1
            assertEquals(id, operation.recordId)
            assertEquals(changes.lastOrNull()?.version, operation.baseVersion)
            changes += VersionedRecord(operation.recordId, version, now, operation.value)
            val records = request.cursor?.let { changes.drop(it.toInt()) } ?: listOf(changes.last())
            SyncResponse(version, records, OperationResult.Applied(version))
        }

        val other = LiteTodoListCore(clock = clock)
        other.synchronize { SyncResponse(changes.size.toLong(), listOf(changes.last())) }
        assertEquals(TodoStatus.RESOLVED, other.agenda(null, now, zone).todos.single().status)
        assertTrue((changes.last().value as RecordValue.Task).todo.isPublishedAt(now))
    }

    @Test
    fun addressesKeepSyncPathAndPermitPlainHttpOnlyForLocalDevelopment() {
        assertEquals("https://calendar.example/sync/v1",
            Connection.parse("https://calendar.example", "token").endpoint.toString())
        assertEquals("http://10.0.2.2:8080/sync/v1",
            Connection.parse("http://10.0.2.2:8080/sync/v1", "token").endpoint.toString())
        assertFailsWith<IllegalArgumentException> { Connection.parse("http://calendar.example", "token") }
        assertFailsWith<IllegalArgumentException> { Connection.parse("https://calendar.example", "bad token") }
    }

    @Test
    fun emulatorHostRequiresLocalNetworkAccessAndLoopbackDoesNot() {
        assertTrue(Connection.parse("http://10.0.2.2:8080", "token").usesLocalNetwork)
        assertTrue(Connection.parse("https://192.168.1.12", "token").usesLocalNetwork)
        assertTrue(!Connection.parse("http://127.0.0.1:8080", "token").usesLocalNetwork)
        assertTrue(!Connection.parse("https://calendar.example", "token").usesLocalNetwork)
    }
}
