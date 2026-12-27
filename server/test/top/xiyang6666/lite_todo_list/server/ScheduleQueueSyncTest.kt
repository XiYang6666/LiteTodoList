package top.xiyang6666.lite_todo_list.server

import top.xiyang6666.lite_todo_list.core.sync.ConflictResolution
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import top.xiyang6666.lite_todo_list.core.LiteTodoListCore
import top.xiyang6666.lite_todo_list.core.model.DeadlineRule
import top.xiyang6666.lite_todo_list.core.model.Event
import top.xiyang6666.lite_todo_list.core.model.EventDaySchedule
import top.xiyang6666.lite_todo_list.core.model.EventRule
import top.xiyang6666.lite_todo_list.core.model.Recurrence
import top.xiyang6666.lite_todo_list.core.model.TodoPublicationRule
import top.xiyang6666.lite_todo_list.core.model.TodoTemplate
import top.xiyang6666.lite_todo_list.core.storage.MemoryStateStore
import top.xiyang6666.lite_todo_list.core.record.RecordValue
import top.xiyang6666.lite_todo_list.core.sync.SyncOperation
import top.xiyang6666.lite_todo_list.core.sync.SyncRequest
import top.xiyang6666.lite_todo_list.core.sync.SyncTransport
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant

class ScheduleQueueSyncTest {
    private val server = SyncServer(MemoryStateStore(ServerState()))
    private val workspaceId = server.workspace("account").workspaceId
    private val transport = SyncTransport { server.exchange("account", it) }
    private val dates = LocalDate(2026, 12, 1)..LocalDate(2026, 12, 31)
    private val event = Event("Training", "", listOf(EventRule.Recurring(dates, EventDaySchedule.AllDay, Recurrence.Daily)))
    private val publication = TodoPublicationRule(dates, Recurrence.Daily, setOf(LocalTime(9, 0)))
    private val template = TodoTemplate("Report", "", listOf(publication), "UTC", DeadlineRule.Elapsed(8.hours))

    @Test
    fun eventSendsOnlyTheFinalDefinitionAndCancelsEditsThatReturnToTheServerValue() {
        val client = LiteTodoListCore()
        val cancelled = client.saveEvent(event)
        client.saveEvent(event.copy(title = "Temporary"), cancelled)
        client.delete(cancelled)
        assertTrue(uploadsFrom(client).isEmpty())

        val id = client.saveEvent(event)
        client.saveEvent(event.copy(title = "First edit"), id)
        val latest = event.copy(title = "Final event")
        client.saveEvent(latest, id)
        assertEquals(RecordValue.Event(latest), uploadsFrom(client).single().value)

        client.saveEvent(event, id)
        client.saveEvent(latest, id)
        assertTrue(uploadsFrom(client).isEmpty())
        client.delete(id)
        assertNull(uploadsFrom(client).single().value)
        assertEquals(2L, transport.exchange(SyncRequest(workspaceId, null)).cursor)
    }

    @Test
    fun eventRetriesTheExactInFlightEditBeforeUploadingTheLatestValue() {
        val client = LiteTodoListCore()
        val id = client.saveEvent(event)
        lateinit var submitted: SyncOperation
        assertFailsWith<IllegalStateException> {
            client.synchronize(workspaceId) { request ->
                submitted = checkNotNull(request.operation)
                transport.exchange(request)
                error("Lost event upload receipt")
            }
        }
        client.saveEvent(event.copy(title = "First edit"), id)
        val latest = event.copy(title = "Final event")
        client.saveEvent(latest, id)

        val uploads = uploadsFrom(client)
        assertEquals(2, uploads.size)
        assertEquals(submitted, uploads.first())
        assertEquals(1L, uploads.last().baseVersion)
        assertEquals(RecordValue.Event(latest), uploads.last().value)
    }

    @Test
    fun laterRemoteRevisionAfterLostReplyConflictsWithoutBlockingOtherRecords() {
        val clock = TestClock(1)
        val client = LiteTodoListCore(clock = clock)
        val other = LiteTodoListCore(clock = clock)
        val id = client.saveTodoTemplate(template)
        assertFailsWith<IllegalStateException> {
            client.synchronize(workspaceId) { transport.exchange(it); error("lost reply") }
        }
        other.synchronize(workspaceId, transport)
        clock.moveTo(2)
        other.saveTodoTemplate(template.copy(title = "Remote"), id)
        other.synchronize(workspaceId, transport)
        clock.moveTo(3)
        client.saveTodoTemplate(template.copy(title = "Local"), id)
        client.saveEvent(event)
        client.synchronize(workspaceId, transport)
        assertEquals(id, client.conflicts.single().recordId)
        other.synchronize(workspaceId, transport)
        assertEquals("Remote", other.todoTemplates.single().item.title)
        assertEquals(event, other.eventList.single().item)
    }

    @Test
    fun templateUploadsIntermediateRevisionsAndStopTogether() {
        val clock = TestClock(1)
        val client = LiteTodoListCore(clock = clock)
        val id = client.saveTodoTemplate(template)
        clock.moveTo(2)
        val later = template.copy(rules = listOf(publication.copy(times = setOf(LocalTime(10, 0)))))
        client.saveTodoTemplate(later, id)
        clock.moveTo(3)
        client.saveTodoTemplate(template, id)
        clock.moveTo(4)
        client.stopTodoTemplate(id)

        val upload = uploadsFrom(client).single()
        val history = (upload.value as RecordValue.TodoTemplateHistory).history
        assertEquals(listOf(template, later, template, null), history.revisions.map { it.template })
        val other = LiteTodoListCore(clock = clock)
        other.synchronize(workspaceId, transport)
        assertTrue(other.todoTemplates.isEmpty())
        assertEquals(listOf(
            Instant.parse("2026-12-01T09:00:00Z"),
            Instant.parse("2026-12-02T10:00:00Z"),
            Instant.parse("2026-12-03T09:00:00Z"),
        ), other.publishedTodoOccurrences(dates).map { it.id.publishAt })
    }

    @Test
    @Suppress("DestructuringDeclaration")
    fun returningToTheConfirmedTemplateConfigurationStillUploadsIntermediateRevisions() {
        val clock = TestClock(1)
        val client = LiteTodoListCore(clock = clock)
        val id = client.saveTodoTemplate(template)
        client.synchronize(workspaceId, transport)

        clock.moveTo(2)
        val later = template.copy(rules = listOf(publication.copy(times = setOf(LocalTime(10, 0)))))
        client.saveTodoTemplate(later, id)
        clock.moveTo(3)
        client.saveTodoTemplate(template, id)

        val upload = uploadsFrom(client).single()
        assertEquals(1L, upload.baseVersion)
        val history = (upload.value as RecordValue.TodoTemplateHistory).history
        assertEquals(listOf(template, later, template), history.revisions.map { it.template })
        assertEquals(2L, transport.exchange(SyncRequest(workspaceId, null)).cursor)
    }

    @Test
    @Suppress("DestructuringDeclaration")
    fun keepingLocalAfterTemplateConflictAppendsEveryLocalRevision() {
        val clock = TestClock(1)
        val first = LiteTodoListCore(clock = clock)
        val other = LiteTodoListCore(clock = clock)
        val id = first.saveTodoTemplate(template)
        first.synchronize(workspaceId, transport)
        other.synchronize(workspaceId, transport)

        clock.moveTo(2)
        first.saveTodoTemplate(template.copy(title = "First local revision"), id)
        clock.moveTo(3)
        other.saveTodoTemplate(template.copy(title = "Remote revision"), id)
        other.synchronize(workspaceId, transport)
        clock.moveTo(4)
        first.saveTodoTemplate(template.copy(title = "Second local revision"), id)
        first.synchronize(workspaceId, transport)

        val conflict = first.conflicts.single()
        val remote = (conflict.remote?.value as RecordValue.TodoTemplateHistory).history
        val local = (conflict.local as RecordValue.TodoTemplateHistory).history
        assertEquals(listOf("Report", "First local revision", "Second local revision"),
            local.revisions.map { it.template?.title })

        clock.moveTo(5)
        first.resolveConflict(first.conflicts.single(), ConflictResolution.KEEP_LOCAL)
        val upload = uploadsFrom(first).single()
        val history = (upload.value as RecordValue.TodoTemplateHistory).history
        assertEquals(remote.revisions, history.revisions.take(2))
        assertEquals(listOf("First local revision", "Second local revision"),
            history.revisions.drop(2).map { it.template?.title })
        assertTrue(history.revisions[2].effectiveAt > clock.now())
        assertTrue(first.conflicts.isEmpty())
    }

    private fun uploadsFrom(client: LiteTodoListCore): List<SyncOperation> {
        val uploads = mutableListOf<SyncOperation>()
        client.synchronize(workspaceId) { request ->
            request.operation?.let(uploads::add)
            transport.exchange(request)
        }
        return uploads
    }

    private class TestClock(day: Int) : Clock {
        private var instant = atMidnight(day)
        override fun now() = instant

        fun moveTo(day: Int) {
            instant = atMidnight(day)
        }

        private fun atMidnight(day: Int) = LocalDate(2026, 12, day).atStartOfDayIn(TimeZone.UTC)
    }
}
