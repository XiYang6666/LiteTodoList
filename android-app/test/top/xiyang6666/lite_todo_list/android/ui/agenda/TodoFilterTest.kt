package top.xiyang6666.lite_todo_list.android.ui.agenda

import kotlinx.datetime.TimeZone
import top.xiyang6666.lite_todo_list.android.agenda.HomeFilters
import top.xiyang6666.lite_todo_list.android.agenda.agenda
import top.xiyang6666.lite_todo_list.android.agenda.setTodoStatus
import top.xiyang6666.lite_todo_list.android.calendar.CalendarSelection
import top.xiyang6666.lite_todo_list.core.LiteTodoListCore
import top.xiyang6666.lite_todo_list.core.model.Todo
import top.xiyang6666.lite_todo_list.core.model.TodoStatus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Instant

class TodoFilterTest {
    @Test
    fun cancelledTodoKeepsItsCategoryAndReturnsToOverdueWhenRestored() {
        val now = Instant.parse("2026-12-17T12:00:00Z")
        val core = LiteTodoListCore(clock = object : Clock { override fun now() = now })
        val work = core.createCategory("工作", 210)
        val todo = Todo("报告", "", now, TodoStatus.INCOMPLETE, categoryId = work)
        core.saveTodo(todo)
        core.saveTodo(todo.copy(title = "其他", status = TodoStatus.SKIPPED, categoryId = null))
        fun agenda() = core.agenda(HomeFilters(), CalendarSelection(), now, TimeZone.UTC)

        val original = agenda().overdueTodos.single()
        core.setTodoStatus(original, TodoStatus.SKIPPED)
        val state = agenda()
        assertTrue(state.overdueTodos.isEmpty())
        assertTrue(state.deletedTodos.isEmpty())
        assertEquals(2, TodoFilter.ALL.applyTo(state.todos).size)
        val filtered = state.filteredByCategory(setOf(work)).todos
        assertTrue(TodoFilter.INCOMPLETE.applyTo(filtered).isEmpty())
        assertTrue(TodoFilter.COMPLETED.applyTo(filtered).isEmpty())
        val cancelled = TodoFilter.CANCELLED.applyTo(filtered).single()
        assertEquals(original.copy(status = TodoStatus.SKIPPED), cancelled)
        assertEquals("已取消", cancelled.status.label())

        core.setTodoStatus(cancelled, TodoStatus.INCOMPLETE)
        assertEquals(original, agenda().overdueTodos.single())
        core.setTodoStatus(original, TodoStatus.COMPLETED)
        assertTrue(agenda().overdueTodos.isEmpty())
        assertEquals(original.id, TodoFilter.COMPLETED.applyTo(agenda().todos).single().id)
    }
}
