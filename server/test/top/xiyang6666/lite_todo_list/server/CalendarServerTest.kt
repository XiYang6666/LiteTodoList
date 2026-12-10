package top.xiyang6666.lite_todo_list.server

import io.ktor.client.request.bearerAuth
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.server.testing.testApplication
import kotlinx.serialization.json.Json
import top.xiyang6666.lite_todo_list.core.model.Todo
import top.xiyang6666.lite_todo_list.core.model.TodoStatus
import top.xiyang6666.lite_todo_list.core.sync.CalendarSnapshot
import top.xiyang6666.lite_todo_list.core.sync.MemoryStateStore
import top.xiyang6666.lite_todo_list.core.sync.OperationResult
import top.xiyang6666.lite_todo_list.core.sync.RecordValue
import top.xiyang6666.lite_todo_list.core.sync.SyncOperation
import top.xiyang6666.lite_todo_list.core.sync.SyncRequest
import top.xiyang6666.lite_todo_list.core.sync.SyncResponse
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Instant
import kotlin.uuid.Uuid

class CalendarServerTest {
    @Test
    fun syncAndCalendarUseTheSameAuthenticatedAccount() = testApplication {
        application {
            calendarServer(SyncServer(MemoryStateStore(ServerState())), maxSnapshotDays = 31) { token ->
                when (token) {
                    "token-a" -> "account-a"
                    "token-b" -> "account-b"
                    else -> null
                }
            }
        }
        val todo = Todo("Publish report", "", Instant.parse("2026-12-15T10:00:00Z"), TodoStatus.PENDING)
        val operation = SyncOperation(Uuid.random(), Uuid.random(), null, RecordValue.Task(todo))

        suspend fun sync(request: SyncRequest): SyncResponse {
            val response = client.post(SYNC_PATH) {
                bearerAuth("token-a")
                contentType(ContentType.Application.Json)
                setBody(Json.encodeToString(request))
            }
            assertEquals(HttpStatusCode.OK, response.status)
            return Json.decodeFromString(response.bodyAsText())
        }

        val original = sync(SyncRequest(null, operation))
        assertEquals(OperationResult.Applied(1), original.result)
        assertEquals(1L, original.cursor)
        val retry = sync(SyncRequest(original.cursor, operation))
        assertEquals(original.result, retry.result)
        assertEquals(original.cursor, retry.cursor)
        assertTrue(retry.records.isEmpty())
        val conflicting = operation.copy(operationId = Uuid.random())
        assertEquals(OperationResult.Conflict, sync(SyncRequest(original.cursor, conflicting)).result)

        val query = "$SNAPSHOT_PATH?from=2026-12-01&to=2026-12-31"
        val unauthorized = client.get(query)
        assertEquals(HttpStatusCode.Unauthorized, unauthorized.status)
        assertTrue(unauthorized.headers[HttpHeaders.WWWAuthenticate]?.startsWith("Bearer") == true)
        val snapshot = client.get(query) {
            bearerAuth("token-a")
            parameter("zone", "Asia/Shanghai")
        }
        assertEquals(HttpStatusCode.OK, snapshot.status)
        assertEquals("no-store", snapshot.headers[HttpHeaders.CacheControl])
        val calendar = Json.decodeFromString<CalendarSnapshot>(snapshot.bodyAsText())
        assertEquals("Asia/Shanghai", calendar.zone)
        assertEquals(todo.title, calendar.todos.single().title)
        val otherAccount = client.get(query) { bearerAuth("token-b") }
        assertTrue(Json.decodeFromString<CalendarSnapshot>(otherAccount.bodyAsText()).todos.isEmpty())
    }

    @Test
    fun invalidRequestsAreRejected() = testApplication {
        application {
            calendarServer(SyncServer(MemoryStateStore(ServerState())), maxSnapshotDays = 31) { "account" }
        }
        val tooLong = client.get("$SNAPSHOT_PATH?from=2026-12-01&to=2027-01-01") { bearerAuth("token") }
        assertEquals(HttpStatusCode.BadRequest, tooLong.status)
        assertTrue(tooLong.bodyAsText().contains("\"maxSnapshotDays\":31"))
        val repeated = client.get("$SNAPSHOT_PATH?from=2026-12-01&to=2026-12-31&to=2026-12-20") {
            bearerAuth("token")
        }
        assertEquals(HttpStatusCode.BadRequest, repeated.status)
        val invalidJson = client.post(SYNC_PATH) {
            bearerAuth("token")
            contentType(ContentType.Application.Json)
            setBody("{")
        }
        assertEquals(HttpStatusCode.BadRequest, invalidJson.status)
        val oversized = client.post(SYNC_PATH) {
            bearerAuth("token")
            contentType(ContentType.Application.Json)
            setBody(" ".repeat(1024 * 1024 + 1))
        }
        assertEquals(HttpStatusCode.PayloadTooLarge, oversized.status)
    }
}
