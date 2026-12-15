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
import top.xiyang6666.lite_todo_list.core.storage.MemoryStateStore
import top.xiyang6666.lite_todo_list.core.record.RecordValue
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

class TodoPublicationTest {
    private val clock = TestClock("2026-12-07T00:00:00Z")

    @Test
    fun singleTodoPublishesAtTheBoundaryAndRecordsWithoutPublishAtStillLoad() {
        val oldTodo = Json.decodeFromString<Todo>(
            """{"title":"Legacy","description":"","deadline":"2026-12-07T12:00:00Z","status":"INCOMPLETE"}""",
        )
        assertNull(oldTodo.publishAt)
        val legacyRecord = VersionedRecord(Uuid.random(), 1, clock.now(), RecordValue.Todo(oldTodo))
        val records = Json.encodeToString(mapOf(legacyRecord.id to legacyRecord))
        val oldState = Json.decodeFromString<ClientState>("""{"records":$records}""")
        val core = LiteTodoListCore(MemoryStateStore(oldState), clock)

        val publishAt = clock.now() + 1.hours
        val scheduled = oldTodo.copy(title = "Scheduled", publishAt = publishAt)
        val id = core.saveTodo(scheduled)
        assertEquals(listOf(oldTodo), core.publishedManualTodos().map { it.item })
        assertEquals(id, core.scheduledManualTodos().single().meta.id)
        assertFailsWith<IllegalArgumentException> { core.setTodoStatus(id, TodoStatus.COMPLETED) }
        assertFailsWith<IllegalArgumentException> { scheduled.copy(publishAt = scheduled.deadline) }

        clock.instant = publishAt
        assertEquals(setOf(oldTodo, scheduled), core.publishedManualTodos().map { it.item }.toSet())
        assertTrue(core.scheduledManualTodos().isEmpty())
        assertTrue(scheduled.isOverdueAt(scheduled.deadline))
        assertTrue(!scheduled.copy(status = TodoStatus.COMPLETED).isOverdueAt(scheduled.deadline))
    }

    @Test
    @Suppress("DestructuringDeclaration")
    fun publicationSkipsNonexistentLocalTimes() {
        val gap = LocalDate(2026, 3, 8)
        val clock = TestClock("2026-03-07T00:00:00Z")
        val core = LiteTodoListCore(clock = clock)
        val rule = TodoPublicationRule(gap..gap, Recurrence.Daily, setOf(LocalTime(2, 30), LocalTime(3, 30)))
        core.createTodoTemplate("Clock change", "", listOf(rule), DeadlineRule.Elapsed(2.hours), TimeZone.of("America/New_York"))
        val todo = core.scheduledTodoOccurrences(gap..gap).single().todo
        assertEquals(Instant.parse("2026-03-08T07:30:00Z"), todo.publishAt)
        assertEquals(Instant.parse("2026-03-08T09:30:00Z"), todo.deadline)
    }

    private class TestClock(initial: String) : Clock {
        var instant: Instant = Instant.parse(initial)
        override fun now(): Instant = instant
    }
}
