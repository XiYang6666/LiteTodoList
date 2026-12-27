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
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.datetime.Month
import kotlinx.serialization.json.Json
import top.xiyang6666.lite_todo_list.core.model.DateSelector
import top.xiyang6666.lite_todo_list.core.model.DeadlineRule
import top.xiyang6666.lite_todo_list.core.model.Event
import top.xiyang6666.lite_todo_list.core.model.EventDaySchedule
import top.xiyang6666.lite_todo_list.core.model.EventRule
import top.xiyang6666.lite_todo_list.core.model.EventPatch
import top.xiyang6666.lite_todo_list.core.model.Recurrence
import top.xiyang6666.lite_todo_list.core.model.RecurrenceCondition
import top.xiyang6666.lite_todo_list.core.model.RecurrenceConditionGroup
import top.xiyang6666.lite_todo_list.core.model.Todo
import top.xiyang6666.lite_todo_list.core.model.TodoOccurrence
import top.xiyang6666.lite_todo_list.core.model.TodoOccurrenceId
import top.xiyang6666.lite_todo_list.core.model.TodoPublicationRule
import top.xiyang6666.lite_todo_list.core.model.TodoStatus
import top.xiyang6666.lite_todo_list.core.model.TodoTemplate
import top.xiyang6666.lite_todo_list.core.model.TodoTemplateHistory
import top.xiyang6666.lite_todo_list.core.model.TodoTemplateRevision
import top.xiyang6666.lite_todo_list.core.sync.CalendarSnapshot
import top.xiyang6666.lite_todo_list.core.storage.MemoryStateStore
import top.xiyang6666.lite_todo_list.core.sync.OperationResult
import top.xiyang6666.lite_todo_list.core.record.RecordValue
import top.xiyang6666.lite_todo_list.core.sync.SyncOperation
import top.xiyang6666.lite_todo_list.core.sync.SyncRequest
import top.xiyang6666.lite_todo_list.core.sync.TemplateAppend
import top.xiyang6666.lite_todo_list.core.sync.SyncResponse
import top.xiyang6666.lite_todo_list.core.sync.WorkspaceInfo
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Instant
import kotlin.uuid.Uuid

class CalendarServerTest {
    @Test
    fun concurrentFirstProbesPersistOneIdentityEvenWithoutRecords() {
        val directory = java.nio.file.Files.createTempDirectory("workspace-identity")
        val file = directory.resolve("state.json")
        fun open() = SyncServer(top.xiyang6666.lite_todo_list.core.storage.JsonStateStore(
            AtomicFileStateStorage(file), ServerState.serializer(), ServerState()))
        val pool = java.util.concurrent.Executors.newFixedThreadPool(4)
        try {
            val server = open()
            val probes = List(8) { pool.submit<WorkspaceInfo> { server.workspace("empty") } }
            val identities = probes.map { it.get() }.distinct()
            assertEquals(identities.single(), open().workspace("empty"))
        } finally {
            pool.shutdownNow()
            java.nio.file.Files.deleteIfExists(file)
            java.nio.file.Files.deleteIfExists(directory)
        }
    }

    @Test
    fun workspaceRequiresAuthenticationAndRejectsCrossAccountOperations() = testApplication {
        val store = MemoryStateStore(ServerState())
        val server = SyncServer(store)
        application {
            calendarServer(server) { when (it) {
                "first", "renewed" -> "A"
                "other" -> "B"
                else -> null
            } }
        }
        val path = "$SYNC_PATH/workspace"
        assertEquals(HttpStatusCode.Unauthorized, client.get(path).status)
        assertTrue(store.read().accounts.isEmpty())
        suspend fun probe(token: String): WorkspaceInfo {
            val response = client.get(path) { bearerAuth(token) }
            assertEquals("no-store", response.headers[HttpHeaders.CacheControl])
            return Json.decodeFromString(response.bodyAsText())
        }
        val first = probe("first")
        assertEquals(first, probe("renewed"))
        assertEquals(first, SyncServer(store).workspace("A"))
        assertTrue(first != probe("other"))
        val before = store.read()
        val operation = SyncOperation(Uuid.random(), Uuid.random(), null, null)
        for (op in listOf(null, operation)) {
            val response = client.post(SYNC_PATH) {
                bearerAuth("other")
                contentType(ContentType.Application.Json)
                setBody(Json.encodeToString(SyncRequest(first.workspaceId, 999, op)))
            }
            assertEquals(HttpStatusCode.Conflict, response.status)
        }
        assertEquals(before, store.read())
    }

    @Test
    fun clearingDeadlineSyncsAndLeavesOnlyThePublicationInCalendarSnapshots() = testApplication {
        val server = SyncServer(MemoryStateStore(ServerState()))
        application { calendarServer(server) { "account" } }
        val workspaceId = server.workspace("account").workspaceId
        val id = Uuid.random()
        val published = Instant.parse("2026-12-31T16:00:00Z")
        val dated = Todo("Read", "", Instant.parse("2027-01-02T04:00:00Z"), TodoStatus.INCOMPLETE, published)
        suspend fun sync(todo: Todo, version: Long?): SyncResponse {
            val operation = SyncOperation(Uuid.random(), id, version, RecordValue.Todo(todo))
            val response = client.post(SYNC_PATH) {
                bearerAuth("token")
                contentType(ContentType.Application.Json)
                setBody(Json.encodeToString(SyncRequest(workspaceId, null, operation)))
            }
            assertEquals(HttpStatusCode.OK, response.status)
            return Json.decodeFromString(response.bodyAsText())
        }
        suspend fun snapshot(date: String): CalendarSnapshot {
            val response = client.get("$SNAPSHOT_PATH?from=$date&to=$date&zone=Asia/Shanghai") { bearerAuth("token") }
            assertEquals(HttpStatusCode.OK, response.status)
            return Json.decodeFromString(response.bodyAsText())
        }

        assertEquals(OperationResult.Applied(1), sync(dated, null).result)
        val undated = dated.copy(deadline = null)
        assertEquals(RecordValue.Todo(undated), sync(undated, 1).records.single().value)
        assertEquals(OperationResult.Conflict, sync(dated, 1).result)
        assertTrue(snapshot("2026-12-31").todos.isEmpty())
        val entry = snapshot("2027-01-01").todos.single()
        assertEquals(published, entry.publishAt)
        assertEquals(null, entry.deadline)
        assertTrue(snapshot("2027-01-02").todos.isEmpty())
        val immediate = undated.copy(publishAt = null)
        assertEquals(RecordValue.Todo(immediate), sync(immediate, 2).records.single().value)
        assertTrue(snapshot("2027-01-01").todos.isEmpty())
    }

    @Test
    @Suppress("DestructuringDeclaration")
    fun syncsCalendarDeadlinesAndFindsThemInADayEndSnapshot() = testApplication {
        application {
            calendarServer(SyncServer(MemoryStateStore(ServerState())), maxSnapshotDays = 1) { "account" }
        }
        val workspaceId = Json.decodeFromString<WorkspaceInfo>(
            client.get("$SYNC_PATH/workspace") { bearerAuth("token") }.bodyAsText()
        ).workspaceId
        val id = Uuid.random()
        val publication = LocalDate(2026, 12, 7)
        val publishAt = Instant.parse("2026-12-07T09:00:00Z")
        val deadline = Instant.parse("2028-03-14T00:00:00Z")
        val rule = TodoPublicationRule(publication..publication, Recurrence.Daily, setOf(LocalTime(9, 0)))
        val template = TodoTemplate("Annual report", "", listOf(rule), "UTC",
            DeadlineRule.NthWeekdayInYearMonth(2, Month.MARCH, 2, DayOfWeek.MONDAY))
        val history = TodoTemplateHistory(listOf(TodoTemplateRevision(Instant.parse("2026-12-01T00:00:00Z"), template)))

        suspend fun sync(value: RecordValue): SyncResponse {
            val operation = if (value is RecordValue.TodoTemplateHistory)
                SyncOperation(Uuid.random(), id, null, null, append = TemplateAppend(0, value.history.revisions))
            else SyncOperation(Uuid.random(), id, null, value)
            val request = SyncRequest(workspaceId, null, operation)
            val response = client.post(SYNC_PATH) {
                bearerAuth("token")
                contentType(ContentType.Application.Json)
                setBody(Json.encodeToString(request))
            }
            assertEquals(HttpStatusCode.OK, response.status)
            return Json.decodeFromString(response.bodyAsText())
        }
        suspend fun snapshot(date: String): CalendarSnapshot {
            val response = client.get("$SNAPSHOT_PATH?from=$date&to=$date&zone=UTC") { bearerAuth("token") }
            assertEquals(HttpStatusCode.OK, response.status)
            return Json.decodeFromString(response.bodyAsText())
        }

        val value = RecordValue.TodoTemplateHistory(history)
        val result = sync(value)
        assertEquals(OperationResult.Applied(1), result.result)
        assertEquals(value, result.records.single().value)
        val generated = snapshot("2028-03-13").todos.single()
        assertEquals(publishAt, generated.publishAt)
        assertEquals(deadline, generated.deadline)
        assertTrue(generated.deadlineAtEndOfDay)
        assertTrue(snapshot("2028-03-14").todos.isEmpty())

        val completed = Todo("Annual report", "", deadline, TodoStatus.COMPLETED, publishAt, deadlineAtEndOfDay = true)
        val occurrence = TodoOccurrence(TodoOccurrenceId(id, publishAt), publication, completed)
        assertEquals(OperationResult.Applied(1), sync(RecordValue.TodoOccurrence(occurrence)).result)
        assertEquals(TodoStatus.COMPLETED, snapshot("2028-03-13").todos.single().status)
        assertTrue(snapshot("2028-03-14").todos.isEmpty())
    }

    @Test
    @Suppress("DestructuringDeclaration")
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
        val workspaceId = Json.decodeFromString<WorkspaceInfo>(
            client.get("$SYNC_PATH/workspace") { bearerAuth("token-a") }.bodyAsText()
        ).workspaceId
        val todo = Todo("Publish report", "", Instant.parse("2026-12-15T10:00:00Z"), TodoStatus.INCOMPLETE)
        val operation = SyncOperation(Uuid.random(), Uuid.random(), null, RecordValue.Todo(todo))

        suspend fun sync(request: SyncRequest): SyncResponse {
            val response = client.post(SYNC_PATH) {
                bearerAuth("token-a")
                contentType(ContentType.Application.Json)
                setBody(Json.encodeToString(request))
            }
            assertEquals(HttpStatusCode.OK, response.status)
            return Json.decodeFromString(response.bodyAsText())
        }

        val original = sync(SyncRequest(workspaceId, null, operation))
        assertEquals(OperationResult.Applied(1), original.result)
        assertEquals(1L, original.cursor)
        val retry = sync(SyncRequest(workspaceId, original.cursor, operation))
        assertEquals(original.result, retry.result)
        assertEquals(original.cursor, retry.cursor)
        assertTrue(retry.records.isEmpty())
        val conflicting = operation.copy(operationId = Uuid.random(), value = RecordValue.Todo(todo.copy(title = "Other")))
        assertEquals(OperationResult.Conflict, sync(SyncRequest(workspaceId, original.cursor, conflicting)).result)

        val eventDate = LocalDate(2026, 12, 7)
        val recurrence = Recurrence(conditionGroups = listOf(
            RecurrenceConditionGroup(conditions = listOf(
                RecurrenceCondition.Include(DateSelector.DaysOfWeek(setOf(DayOfWeek.MONDAY))),
            )),
        ))
        val event = Event("Planning", "", rules = listOf(
            EventRule.Once(eventDate),
            EventRule.Recurring(eventDate..LocalDate(2026, 12, 13), EventDaySchedule.AllDay, recurrence),
        ), exclusions = setOf(EventPatch(eventDate)), additions = setOf(EventPatch(LocalDate(2026, 12, 8))))
        val eventId = Uuid.random()
        val eventValue = RecordValue.Event(event)
        val eventSync = sync(SyncRequest(workspaceId, original.cursor, SyncOperation(Uuid.random(), eventId, null, eventValue)))
        assertEquals(OperationResult.Applied(1), eventSync.result)
        assertEquals(eventValue, eventSync.records.single().value)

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
        val calendarEvent = calendar.events.single()
        assertEquals(eventId, calendarEvent.eventId)
        assertEquals(LocalDate(2026, 12, 8), calendarEvent.date)
        val otherAccount = client.get(query) { bearerAuth("token-b") }
        val otherCalendar = Json.decodeFromString<CalendarSnapshot>(otherAccount.bodyAsText())
        assertTrue(otherCalendar.todos.isEmpty())
        assertTrue(otherCalendar.events.isEmpty())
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
