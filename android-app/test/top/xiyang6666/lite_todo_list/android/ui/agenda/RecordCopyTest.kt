package top.xiyang6666.lite_todo_list.android.ui.agenda

import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import top.xiyang6666.lite_todo_list.android.agenda.HomeFilters
import top.xiyang6666.lite_todo_list.android.agenda.agenda
import top.xiyang6666.lite_todo_list.android.agenda.lastTemplate
import top.xiyang6666.lite_todo_list.android.calendar.CalendarSelection
import top.xiyang6666.lite_todo_list.core.EditResult
import top.xiyang6666.lite_todo_list.core.LiteTodoListCore
import top.xiyang6666.lite_todo_list.core.RecordEdit
import top.xiyang6666.lite_todo_list.core.model.*
import top.xiyang6666.lite_todo_list.core.record.RecordValue
import kotlin.test.*
import kotlin.time.Clock
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant

class RecordCopyTest {
    private var now = Instant.parse("2026-12-14T09:00:00Z")
    private val day = LocalDate(2026, 12, 14)
    private val core = LiteTodoListCore(clock = object : Clock { override fun now() = this@RecordCopyTest.now })
    private fun agenda() = core.agenda(HomeFilters(), CalendarSelection(), now, TimeZone.UTC)

    private fun duplicate(kind: String, sourceId: String, draft: (RecordValue) -> RecordEdit): String {
        val request = assertNotNull(editorRequest("copy:$kind", sourceId))
        assertTrue(request.copying)
        assertNull(request.targetId)
        val seed = assertNotNull(agenda().recordFor(request.kind, sourceId))
        val result = core.saveEdited(request.targetId, editBaseline(request.targetId, seed), draft(seed))
        assertEquals(seed, agenda().recordFor(kind, sourceId))
        return assertIs<EditResult.Saved>(result).id.toString().also { assertNotEquals(sourceId, it) }
    }

    @Test
    fun immediateSourceSurvivesEditingAndTemplateChangesButNotANewDraft() {
        val rule = TodoPublicationRule(day..day, Recurrence.Daily, setOf(LocalTime(9, 0)))
        val template = TodoTemplate("课程", "", listOf(rule), "UTC", DeadlineRule.Elapsed(2.hours))
        val id = core.saveTodoTemplate(template)
        core.publishTodoNow(id, core.todoTemplateHistories.single().item)
        val entry = core.todoList.single()
        val key = entry.meta.id.toString()
        val original = agenda().recordFor("todo", key)
        assertEquals(RecordValue.Todo(entry.item), original)
        val draft = Todo("补课", "", now + 2.hours, TodoStatus.INCOMPLETE, now)
        assertIs<EditResult.Saved>(core.saveEdited(entry.meta.id, original, RecordEdit.Task(draft)))
        now += 1.hours
        core.saveTodoTemplate(template.copy(title = "新课程"), id)
        core.stopTodoTemplate(id)
        val copy = duplicate("todo", key) { RecordEdit.Task(draft) }
        val state = agenda()
        val todos = state.todos.associateBy { it.id }
        val edited = todos.getValue(key)
        assertEquals("补课", edited.title)
        assertEquals(TodoTemplateSource(id, "课程"), edited.immediateSource)
        assertEquals("模板立即发布", edited.sourceLabel())
        assertEquals("普通新建", todos.getValue(copy).sourceLabel())
        assertNull(todos.getValue(copy).templateDetails(state))
        val automatic = todos.values.single { '/' in it.id }
        assertEquals("模板自动发布", automatic.sourceLabel())
        val expected = TemplateDetails(id, "课程", "新课程", stopped = true)
        for (todo in listOf(edited, automatic)) {
            assertEquals(expected, todo.templateDetails(state))
            assertEquals(expected.copy(currentTitle = null, stopped = false),
                todo.templateDetails(state.copy(templates = emptyList())))
        }
    }

    @Test
    fun removingAndRestoringADayEndKeepsTheUndatedCopyIndependent() {
        val dated = Todo("报告", "", Instant.parse("2026-12-15T00:00:00Z"), TodoStatus.INCOMPLETE, deadlineAtEndOfDay = true)
        val id = core.saveTodo(dated)
        val key = id.toString()
        val noDeadline = dated.copy(deadline = null, deadlineAtEndOfDay = false)
        assertIs<EditResult.Saved>(core.saveEdited(id, agenda().recordFor("todo", key), RecordEdit.Task(noDeadline)))
        val copy = duplicate("todo", key) { RecordEdit.Task((it as RecordValue.Todo).todo) }
        assertIs<EditResult.Saved>(core.saveEdited(id, agenda().recordFor("todo", key), RecordEdit.Task(dated)))
        assertEquals(RecordValue.Todo(noDeadline), agenda().recordFor("todo", copy))
        assertEquals(copy, agenda().undatedTodos.single().id)
        assertEquals(key, agenda().todayTodos.single().id)
    }

    @Test
    fun completedTodoBecomesIndependentIncompleteTodo() {
        val todo = Todo("原待办", "说明", now + 2.hours, TodoStatus.COMPLETED, now)
        val id = core.saveTodo(todo)
        assertEquals(id, editorRequest("todo", id.toString())?.targetId)
        val copy = duplicate("todo", id.toString()) {
            RecordEdit.Task((it as RecordValue.Todo).todo.copy(title = "新待办"))
        }
        assertEquals(RecordValue.Todo(todo.copy(title = "新待办", status = TodoStatus.INCOMPLETE)),
            agenda().recordFor("todo", copy))
    }

    @Test
    fun stoppedTemplateStartsFreshHistoryAndOccurrenceCopiesAsStandaloneTodo() {
        val rule = TodoPublicationRule(day..day, Recurrence.Daily, setOf(LocalTime(10, 0)))
        val template = TodoTemplate("课程", "", listOf(rule), "UTC", DeadlineRule.Elapsed(2.hours))
        val id = core.saveTodoTemplate(template)
        core.stopTodoTemplate(id)
        val copy = duplicate("template", id.toString()) {
            RecordEdit.Template((it as RecordValue.TodoTemplateHistory).history.lastTemplate)
        }
        val history = (agenda().recordFor("template", copy) as RecordValue.TodoTemplateHistory).history
        assertEquals(1, history.revisions.size)
        assertEquals(template, history.current)
        now += 1.hours
        val occurrence = agenda().todos.single { it.id.startsWith("$copy/") }
        val standalone = duplicate("todo", occurrence.id) { RecordEdit.Task((it as RecordValue.Todo).todo) }
        assertEquals(agenda().recordFor("todo", occurrence.id), agenda().recordFor("todo", standalone))
    }

    @Test
    fun eventKeepsRulesAndExceptions() {
        val rule = EventRule.Recurring(day..day, EventDaySchedule.AllDay, Recurrence.Daily)
        val event = Event("课程", "", listOf(rule), "UTC", additions = setOf(EventPatch(LocalDate(2026, 12, 15))))
        val copy = duplicate("event", core.saveEvent(event).toString()) {
            RecordEdit.Schedule((it as RecordValue.Event).event)
        }
        assertEquals(RecordValue.Event(event), agenda().recordFor("event", copy))
    }
}
