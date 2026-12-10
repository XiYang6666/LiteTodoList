package top.xiyang6666.lite_todo_list.android

import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateRange
import kotlinx.datetime.TimeZone
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlinx.datetime.toLocalDateTime
import top.xiyang6666.lite_todo_list.core.LiteTodoListCore
import top.xiyang6666.lite_todo_list.core.model.Event
import top.xiyang6666.lite_todo_list.core.model.Todo
import top.xiyang6666.lite_todo_list.core.model.TodoOccurrenceId
import top.xiyang6666.lite_todo_list.core.model.TodoStatus
import top.xiyang6666.lite_todo_list.core.model.TodoTemplate
import top.xiyang6666.lite_todo_list.core.model.TodoTemplateHistory
import top.xiyang6666.lite_todo_list.core.sync.CalendarEvent
import top.xiyang6666.lite_todo_list.core.sync.CalendarTodo
import top.xiyang6666.lite_todo_list.core.sync.DeletedTodo
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal enum class CalendarMode(val label: String) { WEEK("周"), MONTH("月"), YEAR("年") }

internal enum class RangeOption(val label: String) {
    TODAY("今天"), WEEK("未来 7 天"), MONTH("未来 30 天"), ALL("不限时"), CUSTOM("自定义")
}

internal data class HomeRange(val option: RangeOption, val dates: LocalDateRange? = null) {
    fun window(today: LocalDate): LocalDateRange? = when (option) {
        RangeOption.TODAY -> today..today
        RangeOption.WEEK -> today..today.plus(6, DateTimeUnit.DAY)
        RangeOption.MONTH -> today..today.plus(29, DateTimeUnit.DAY)
        RangeOption.ALL -> null
        RangeOption.CUSTOM -> checkNotNull(dates)
    }

    fun label(): String = dates?.let { "${it.start} 至 ${it.endInclusive}" } ?: option.label

    fun encode(): String = dates?.let { "${option.name},${it.start},${it.endInclusive}" } ?: option.name

    companion object {
        fun decode(text: String?): HomeRange? = runCatching {
            val fields = checkNotNull(text).split(',')
            val option = RangeOption.valueOf(fields.first())
            val dates = if (option == RangeOption.CUSTOM) {
                (LocalDate.parse(fields[1])..LocalDate.parse(fields[2])).also { require(!it.isEmpty()) }
            } else null
            HomeRange(option, dates)
        }.getOrNull()
    }
}

internal data class HomeFilters(
    val events: HomeRange = HomeRange(RangeOption.TODAY),
    val todos: HomeRange = HomeRange(RangeOption.WEEK),
)

internal data class CalendarSelection(val day: LocalDate? = null, val mode: CalendarMode = CalendarMode.WEEK) {
    fun window(today: LocalDate): LocalDateRange? {
        val selected = day ?: today
        return when (mode) {
            CalendarMode.WEEK -> selected.minus(selected.dayOfWeek.ordinal, DateTimeUnit.DAY).let {
                it..it.plus(6, DateTimeUnit.DAY)
            }
            CalendarMode.MONTH -> monthWindow(selected)
            CalendarMode.YEAR -> null
        }
    }
}

internal fun monthWindow(day: LocalDate): LocalDateRange {
    val first = LocalDate(day.year, day.month, 1)
    return first..first.plus(1, DateTimeUnit.MONTH).minus(1, DateTimeUnit.DAY)
}

internal data class Agenda(
    val today: LocalDate,
    val zone: TimeZone,
    val now: Instant,
    val events: List<CalendarEvent>,
    val eventDefinitions: List<LiteTodoListCore.Item<Event>>,
    val homeTodos: List<CalendarTodo>,
    val todos: List<CalendarTodo>,
    val templates: List<LiteTodoListCore.Item<TodoTemplateHistory>>,
    val deletedTodos: List<DeletedTodo>,
    val calendarEvents: List<CalendarEvent>,
)

internal fun LiteTodoListCore.agenda(
    filters: HomeFilters, calendar: CalendarSelection, now: Instant, deviceZone: TimeZone,
): Agenda {
    val zone = configuredTimeZone ?: deviceZone
    val today = now.toLocalDateTime(zone).date
    val eventDates = checkNotNull(filters.events.window(today))
    val todoDates = filters.todos.window(today)
    val calendarDates = calendar.window(today)
    val events = calendarSnapshot(eventDates, zone).events
    val todos = (todoList.map { (todo, meta) -> todo.asCalendarTodo(meta.id.toString()) } +
        publishedTodoOccurrences(now).map { it.todo.asCalendarTodo("${it.id.templateId}/${it.id.publishAt}") })
        .sortedWith(compareBy({ it.deadline }, { it.id }))
    val homeTodos = todos.filter {
        it.status == TodoStatus.PENDING && it.isPublishedAt(now) &&
            (todoDates == null || it.deadline.toLocalDateTime(zone).date in todoDates)
    }
    return Agenda(
        today, zone, now, events, eventList, homeTodos, todos, todoTemplateHistories, deletedTodos,
        if (calendarDates == eventDates) events else calendarDates?.let { calendarSnapshot(it, zone).events }.orEmpty(),
    )
}

internal fun Todo.asCalendarTodo(id: String): CalendarTodo =
    CalendarTodo(id, title, deadline, status, publishAt, description)

internal fun CalendarTodo.isPublishedAt(now: Instant): Boolean = publishAt?.let { it <= now } ?: true

internal val TodoTemplateHistory.lastTemplate: TodoTemplate
    get() = checkNotNull(revisions.last { it.template != null }.template)

internal fun LiteTodoListCore.setDone(todo: CalendarTodo, done: Boolean) =
    setStatus(todo, if (done) TodoStatus.RESOLVED else TodoStatus.PENDING)

internal fun LiteTodoListCore.setStatus(todo: CalendarTodo, status: TodoStatus) {
    val id = Uuid.parse(todo.id.substringBefore('/'))
    if ('/' in todo.id) setTodoOccurrenceStatus(TodoOccurrenceId(id, checkNotNull(todo.publishAt)), status)
    else setTodoStatus(id, status)
}
