import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.serialization.json.Json
import top.xiyang6666.lite_todo_list.core.EditResult
import top.xiyang6666.lite_todo_list.core.LiteTodoListCore
import top.xiyang6666.lite_todo_list.core.RecordEdit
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
        val deadline = checkNotNull(scheduled.deadline)
        assertFailsWith<IllegalArgumentException> { scheduled.copy(publishAt = deadline) }

        clock.instant = publishAt
        assertEquals(setOf(oldTodo, scheduled), core.publishedManualTodos().map { it.item }.toSet())
        assertTrue(core.scheduledManualTodos().isEmpty())
        assertTrue(scheduled.isOverdueAt(deadline))
        assertTrue(!scheduled.copy(status = TodoStatus.COMPLETED).isOverdueAt(deadline))
    }

    @Test
    fun noDeadlineAllowsScheduledPublicationButNeverBecomesOverdue() {
        val core = LiteTodoListCore(clock = clock)
        val publishAt = clock.now() + 1.hours
        val todo = Todo("Read", "", null, TodoStatus.INCOMPLETE, publishAt)
        assertFailsWith<IllegalArgumentException> { todo.copy(deadlineAtEndOfDay = true) }
        val id = core.saveTodo(todo)
        assertEquals(todo, core.scheduledManualTodos().single().item)
        assertFailsWith<IllegalArgumentException> { core.setTodoStatus(id, TodoStatus.COMPLETED) }
        clock.instant = publishAt
        assertEquals(todo, core.publishedManualTodos().single().item)
        assertTrue(!todo.isOverdueAt(publishAt + 10000.hours))
        core.setTodoStatus(id, TodoStatus.COMPLETED)
        assertEquals(todo.copy(status = TodoStatus.COMPLETED), core.todoList.single().item)
    }

    @Test
    fun schedulingRequiresTheCurrentStatusToBeIncompleteUnlessAlreadyPublished() {
        for (status in listOf(TodoStatus.COMPLETED, TodoStatus.SKIPPED)) {
            val core = LiteTodoListCore(clock = clock)
            val original = Todo("task", "", clock.now() + 2.hours, TodoStatus.INCOMPLETE)
            val id = core.saveTodo(original)
            core.setTodoStatus(id, status)
            val future = original.copy(publishAt = clock.now() + 1.hours)
            assertFailsWith<IllegalArgumentException> {
                core.saveEdited(id, RecordValue.Todo(original), RecordEdit.Task(future))
            }
            assertFailsWith<IllegalArgumentException> { core.saveTodo(future.copy(status = status), id) }
            assertEquals(original.copy(status = status), core.todoList.single().item)
            val boundary = original.copy(publishAt = clock.now())
            core.saveEdited(id, RecordValue.Todo(original), RecordEdit.Task(boundary))
            assertEquals(boundary.copy(status = status), core.todoList.single().item)
            core.setTodoStatus(id, TodoStatus.INCOMPLETE)
            assertEquals(EditResult.Saved(id), core.saveEdited(id, RecordValue.Todo(boundary), RecordEdit.Task(future)))
            assertEquals(future, core.todoList.single().item)
            core.saveEdited(null, null, RecordEdit.Task(future.copy(status = status)))
            assertTrue(core.todoList.all { it.item == future })
        }
    }

    @Test
    fun futureCompletedOrSkippedTodosCanOnlyBeRestoredToIncomplete() {
        for (status in listOf(TodoStatus.COMPLETED, TodoStatus.SKIPPED)) {
            val todo = Todo("task", "", clock.now() + 2.hours, status, publishAt = clock.now() + 1.hours)
            val record = VersionedRecord(Uuid.random(), 1, clock.now(), RecordValue.Todo(todo))
            val store = MemoryStateStore(ClientState(records = mapOf(record.id.toString() to record)))
            val core = LiteTodoListCore(store, clock)
            assertFailsWith<IllegalArgumentException> { core.setTodoStatus(record.id, TodoStatus.SKIPPED) }
            core.setTodoStatus(record.id, TodoStatus.INCOMPLETE)
            assertEquals(todo.copy(status = TodoStatus.INCOMPLETE), core.todoList.single().item)
            assertFailsWith<IllegalArgumentException> { core.setTodoStatus(record.id, TodoStatus.COMPLETED) }
        }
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
