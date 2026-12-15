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
