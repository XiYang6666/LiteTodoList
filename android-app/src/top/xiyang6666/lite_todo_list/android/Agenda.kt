package top.xiyang6666.lite_todo_list.android

import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.minus
import kotlinx.datetime.toLocalDateTime
import top.xiyang6666.lite_todo_list.core.LiteTodoListCore
import top.xiyang6666.lite_todo_list.core.model.TodoOccurrenceId
import top.xiyang6666.lite_todo_list.core.model.TodoStatus
import top.xiyang6666.lite_todo_list.core.sync.CalendarEvent
import top.xiyang6666.lite_todo_list.core.sync.CalendarTodo
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal data class Agenda(
    val day: LocalDate,
    val today: LocalDate,
    val zone: TimeZone,
    val events: List<CalendarEvent>,
    val todos: List<CalendarTodo>,
    val overdue: List<CalendarTodo>,
    val now: Instant,
)

internal fun LiteTodoListCore.agenda(selected: LocalDate?, now: Instant, deviceZone: TimeZone): Agenda {
    val zone = configuredTimeZone ?: deviceZone
    val today = now.toLocalDateTime(zone).date
    val day = selected ?: today
    val snapshot = calendarSnapshot(day..day, zone)
    val todaysTodos = snapshot.todos.filter { it.visibleAt(now) }
    val overdue = if (day == today) {
        val morning = today.atStartOfDayIn(zone)
        val oneOff = publishedTodos().map { (todo, meta) ->
            CalendarTodo(meta.id.toString(), todo.title, todo.deadline, todo.status, todo.publishAt, todo.description)
        }
        val previous = today.minus(1, DateTimeUnit.DAY)
        val recentRecurring = calendarSnapshot(today.minus(30, DateTimeUnit.DAY)..previous, zone)
            .todos.filter { '/' in it.id }
        (oneOff + recentRecurring + todaysTodos).filter {
            it.visibleAt(now) && it.status == TodoStatus.PENDING && it.deadline < morning
        }.distinctBy { it.id }.sortedBy { it.deadline }
    } else emptyList()
    val overdueIds = overdue.mapTo(mutableSetOf()) { it.id }
    return Agenda(day, today, zone, snapshot.events, todaysTodos.filterNot { it.id in overdueIds }, overdue, now)
}

internal fun LiteTodoListCore.setDone(todo: CalendarTodo, done: Boolean) {
    val status = if (done) TodoStatus.RESOLVED else TodoStatus.PENDING
    val id = Uuid.parse(todo.id.substringBefore('/'))
    if ('/' in todo.id) {
        setTodoOccurrenceStatus(TodoOccurrenceId(id, checkNotNull(todo.publishAt)), status)
    } else {
        setTodoStatus(id, status)
    }
}

private fun CalendarTodo.visibleAt(now: Instant): Boolean =
    status != TodoStatus.SKIPPED && (publishAt?.let { it <= now } ?: true)
