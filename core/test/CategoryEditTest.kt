import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import top.xiyang6666.lite_todo_list.core.*
import top.xiyang6666.lite_todo_list.core.model.*
import top.xiyang6666.lite_todo_list.core.record.RecordValue
import kotlin.test.*
import kotlin.time.Clock
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant

class CategoryEditTest {
    private val now = Instant.parse("2026-12-07T08:00:00Z")
    private val day = LocalDate(2026, 12, 7)
    private val core = LiteTodoListCore(clock = object : Clock { override fun now() = now })
    private val category = core.createCategory("工作", 20)
    private val template = TodoTemplate("日报", "", listOf(
        TodoPublicationRule(day..day, Recurrence.Daily, setOf(LocalTime(9, 0)))
    ), "UTC", DeadlineRule.Elapsed(2.hours), category)

    @Test
    fun staleCategoryIsClearedWhenEditingButNewlySelectedMissingCategoryIsRejected() {
        val todo = Todo("待办", "", now + 2.hours, TodoStatus.INCOMPLETE, categoryId = category)
        val event = Event("事件", "", listOf(EventRule.Once(day, EventDaySchedule.AllDay)), categoryId = category)
        val taskId = core.saveTodo(todo)
        val eventId = core.saveEvent(event)
        core.deleteCategory(category)
        val taskEdit = RecordEdit.Task(todo.copy(title = "已编辑"))
        val eventEdit = RecordEdit.Schedule(event.copy(description = "已编辑"))
        assertIs<EditResult.Saved>(core.saveEdited(taskId, RecordValue.Todo(todo), taskEdit))
        assertIs<EditResult.Saved>(core.saveEdited(eventId, RecordValue.Event(event), eventEdit))
        val saved = core.todoList.single().item
        assertEquals(taskEdit.todo.copy(categoryId = null), saved)
        assertEquals(eventEdit.event.copy(categoryId = null), core.eventList.single().item)
        assertFailsWith<IllegalArgumentException> { core.saveEdited(taskId, RecordValue.Todo(saved), taskEdit) }
        assertFailsWith<IllegalArgumentException> { core.saveEdited(null, null, eventEdit) }
        assertFailsWith<IllegalArgumentException> { core.saveEdited(null, null, RecordEdit.Template(template)) }
    }

    @Test
    fun publishingAndResumingUseNoCategoryWithoutRewritingHistory() {
        val id = core.saveTodoTemplate(template)
        fun history() = core.todoTemplateHistories.single().item
        val active = history()
        core.deleteCategory(category)
        assertIs<DeadlineResolution.Resolved>(core.publishTodoNow(id, active))
        val published = core.todoList.single().item
        assertEquals(TodoTemplateSource(id, template.title), published.immediateSource)
        assertNull(published.categoryId)
        assertEquals(active, history())
        core.stopTodoTemplate(id)
        val stopped = history()
        val expected = RecordValue.TodoTemplateHistory(stopped)
        assertIs<EditResult.Saved>(core.saveEdited(id, expected, RecordEdit.Template(template)))
        assertEquals(stopped.revisions, history().revisions.dropLast(1))
        assertEquals(template.copy(categoryId = null), history().current)
    }
}
