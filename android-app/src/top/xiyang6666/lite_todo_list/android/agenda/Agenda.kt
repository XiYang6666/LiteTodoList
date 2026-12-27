package top.xiyang6666.lite_todo_list.android.agenda

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.datetime.minus
import top.xiyang6666.lite_todo_list.android.calendar.CalendarMode
import top.xiyang6666.lite_todo_list.core.sync.projectCalendarEvents
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.DayOfWeek
import top.xiyang6666.lite_todo_list.core.record.EventResolver
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateRange
import kotlinx.datetime.TimeZone
import kotlinx.datetime.plus
import kotlinx.datetime.toLocalDateTime
import top.xiyang6666.lite_todo_list.android.calendar.CalendarSelection
import top.xiyang6666.lite_todo_list.android.calendar.CalendarSettings
import top.xiyang6666.lite_todo_list.android.calendar.monthWindow
import top.xiyang6666.lite_todo_list.android.calendar.weekWindow
import top.xiyang6666.lite_todo_list.core.LiteTodoListCore
import top.xiyang6666.lite_todo_list.core.model.Category
import top.xiyang6666.lite_todo_list.core.model.Event
import top.xiyang6666.lite_todo_list.core.model.Todo
import top.xiyang6666.lite_todo_list.core.model.TodoOccurrenceId
import top.xiyang6666.lite_todo_list.core.model.TodoStatus
import top.xiyang6666.lite_todo_list.core.model.TodoTemplate
import top.xiyang6666.lite_todo_list.core.model.TodoTemplateHistory
import top.xiyang6666.lite_todo_list.core.sync.CalendarEvent
import top.xiyang6666.lite_todo_list.core.sync.CalendarTodo
import top.xiyang6666.lite_todo_list.core.sync.DeletedTodo
import kotlinx.datetime.atStartOfDayIn
import kotlin.time.Duration.Companion.nanoseconds
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal enum class RangeOption(val label: String) {
    TODAY("今天"), THIS_WEEK("本周"), THIS_MONTH("本月"),
    NEXT_7_DAYS("未来 7 天"), NEXT_30_DAYS("未来 30 天"), ALL("不限日期"), CUSTOM("自定义")
}

internal data class HomeRange(val option: RangeOption, val dates: LocalDateRange? = null) {
    fun window(today: LocalDate, firstDay: DayOfWeek = DayOfWeek.MONDAY): LocalDateRange? = when (option) {
        RangeOption.TODAY -> today..today
        RangeOption.THIS_WEEK -> weekWindow(today, firstDay)
        RangeOption.THIS_MONTH -> monthWindow(today)
        RangeOption.NEXT_7_DAYS -> today..today.plus(6, DateTimeUnit.DAY)
        RangeOption.NEXT_30_DAYS -> today..today.plus(29, DateTimeUnit.DAY)
        RangeOption.ALL -> null
        RangeOption.CUSTOM -> checkNotNull(dates)
    }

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
    val todos: HomeRange = HomeRange(RangeOption.NEXT_7_DAYS),
)

internal data class Agenda(
    val today: LocalDate,
    val zone: TimeZone,
    val now: Instant,
    val todayEvents: List<CalendarEvent>,
    val otherEvents: List<CalendarEvent>,
    val eventDefinitions: List<LiteTodoListCore.Item<Event>>,
    val scheduledEvents: List<ScheduledEvent>,
    val todayTodos: List<CalendarTodo>,
    val upcomingTodos: List<CalendarTodo>,
    val todos: List<CalendarTodo>,
    val templates: List<LiteTodoListCore.Item<TodoTemplateHistory>>,
    val deletedTodos: List<DeletedTodo>,
    val calendarDates: LocalDateRange?,
    val calendarEvents: List<CalendarEvent>,
    val resolver: EventResolver = EventResolver(),
    val categoryEntries: List<Pair<Uuid, Category>> = emptyList(),
) {
    val categories = categoryEntries.toMap()
    val overdueTodos = todos.filter { it.isOverdueAt(now) }
    val undatedTodos = todos.filter {
        it.deadline == null && it.status == TodoStatus.INCOMPLETE && it.isPublishedAt(now)
    }

    fun filteredByCategory(ids: Set<Uuid?>): Agenda {
        if (ids.isEmpty()) return this
        fun matches(id: Uuid?) = id?.takeIf { it in categories } in ids
        return copy(
            todos = todos.filter { matches(it.categoryId) },
            eventDefinitions = eventDefinitions.filter { matches(it.item.categoryId) },
            scheduledEvents = scheduledEvents.filter { matches(it.entry.item.categoryId) },
            templates = templates.filter { matches(it.item.lastTemplate.categoryId) },
        )
    }
}

@Suppress("DestructuringDeclaration")
internal fun LiteTodoListCore.agenda(
    filters: HomeFilters, calendar: CalendarSelection, now: Instant, deviceZone: TimeZone,
    settings: CalendarSettings = CalendarSettings(),
): Agenda {
    val zone = configuredTimeZone ?: deviceZone
    val today = now.toLocalDateTime(zone).date
    val eventDates = checkNotNull(filters.events.window(today, settings.firstDay))
    val todoDates = filters.todos.window(today, settings.firstDay)
    val calendarDates = calendar.window(today, settings.firstDay)
    val todayRange = today..today
    val resolver = EventResolver(sharedTimes)
    val definitions = eventList
    val events = definitions.map { it.meta.id to it.item }
    val todayEvents = projectCalendarEvents(events, todayRange, zone, resolver)
        .sortedWith(compareBy({ it.start }, { it.eventId }))
    val filteredEvents = if (eventDates == todayRange) todayEvents else projectCalendarEvents(events, eventDates, zone, resolver)
    val todayKeys = todayEvents.mapTo(hashSetOf()) { it.occurrenceKey() }
    val todos = (todoList.map { (item, meta) -> item.asCalendarTodo(meta.id.toString()) } +
            publishedTodoOccurrences(now).map {
                it.todo.asCalendarTodo("${it.id.templateId}/${it.id.publishAt}")
            })
        .sortedWith(CalendarTodo.byDeadline)
    val remaining = todos.filter {
        it.status == TodoStatus.INCOMPLETE && it.isPublishedAt(now) && !it.isOverdueAt(now)
    }
    return Agenda(
        today = today,
        zone = zone,
        now = now,
        todayEvents = todayEvents,
        otherEvents = filteredEvents.filterNot { it.occurrenceKey() in todayKeys },
        eventDefinitions = definitions,
        scheduledEvents = definitions.schedule(resolver, now, zone),
        resolver = resolver,
        categoryEntries = categoryList.map { it.meta.id to it.item },
        todayTodos = remaining.filter { it.deadlineDate(zone) == today },
        upcomingTodos = remaining.filter {
            val date = it.deadlineDate(zone) ?: return@filter false
            date > today && (todoDates == null || date in todoDates)
        },
        todos = todos,
        templates = todoTemplateHistories,
        deletedTodos = deletedTodos,
        calendarDates = calendarDates,
        calendarEvents = when (calendarDates) {
            null -> emptyList()
            todayRange -> todayEvents
            eventDates -> filteredEvents
            else -> projectCalendarEvents(events, calendarDates, zone, resolver)
        },
    )
}

/** Owned by the main thread. A full refresh replaces this cache and its source snapshot. */
internal class CalendarPeriods(agenda: Agenda) {
    private val resolver = agenda.resolver
    private val events = agenda.eventDefinitions.map { it.meta.id to it.item }
    private val zone = agenda.zone
    private val periods = androidx.compose.runtime.mutableStateMapOf<LocalDateRange, List<CalendarEvent>>()

    fun cached(dates: LocalDateRange) = periods[dates]

    init {
        agenda.calendarDates?.let { periods[it] = agenda.calendarEvents }
    }

    suspend fun load(dates: LocalDateRange): List<CalendarEvent> = periods.getOrPut(dates) {
        withContext(Dispatchers.Default) { projectCalendarEvents(events, dates, zone, resolver) }
    }

    suspend fun warmNeighbors(dates: LocalDateRange, mode: CalendarMode) {
        val next = dates.endInclusive.plus(1, DateTimeUnit.DAY)
        val previous = dates.start.minus(1, DateTimeUnit.DAY)
        val neighbors = if (mode == CalendarMode.MONTH) {
            listOf(monthWindow(previous), monthWindow(next))
        } else {
            listOf(weekWindow(previous, dates.start.dayOfWeek), weekWindow(next, dates.start.dayOfWeek))
        }
        periods.keys.retainAll(neighbors + listOf(dates))
        for (neighbor in neighbors) load(neighbor)
    }
}

private fun CalendarEvent.occurrenceKey() = Triple(eventId, start ?: date, endExclusive)

internal fun CalendarTodo.endsDisplayDay(zone: TimeZone): Boolean {
    if (!deadlineAtEndOfDay) return false
    val date = deadlineDate(zone) ?: return false
    return date.plus(1, DateTimeUnit.DAY).atStartOfDayIn(zone) == deadline
}

internal fun CalendarTodo.deadlineDate(zone: TimeZone): LocalDate? = deadline?.let {
    (if (deadlineAtEndOfDay) it - 1.nanoseconds else it).toLocalDateTime(zone).date
}

internal fun CalendarTodo.isOverdueAt(now: Instant): Boolean =
    status == TodoStatus.INCOMPLETE && isPublishedAt(now) && deadline?.let { it <= now } == true

internal fun Todo.asCalendarTodo(id: String): CalendarTodo =
    CalendarTodo(id, title, deadline, status, publishAt, description, deadlineAtEndOfDay, categoryId, immediateSource)

internal fun CalendarTodo.isPublishedAt(now: Instant): Boolean = publishAt?.let { it <= now } ?: true

internal val TodoTemplateHistory.lastTemplate: TodoTemplate
    get() = checkNotNull(revisions.last { it.template != null }.template)

/** Use the full agenda so category filters and completion status never hide publications. */
internal fun Agenda.publicationCounts(id: Uuid, history: TodoTemplateHistory): List<Int> {
    val revisions = history.revisions
    val counts = MutableList(revisions.size) { 0 }
    val prefix = "$id/"
    for (todo in todos) {
        if (!todo.id.startsWith(prefix)) continue
        val at = todo.publishAt ?: continue
        if (at > now) continue
        val match = revisions.binarySearchBy(at) { it.effectiveAt }
        val index = if (match >= 0) match else -match - 2
        if (index >= 0 && revisions[index].template != null) counts[index]++
    }
    return counts
}

internal val CalendarTodo.isTemplateOccurrence: Boolean get() = '/' in id

internal fun CalendarTodo.showRestoreAction(now: Instant): Boolean =
    if (isPublishedAt(now)) status == TodoStatus.SKIPPED
    else !isTemplateOccurrence && status != TodoStatus.INCOMPLETE

internal fun LiteTodoListCore.setTodoStatus(todo: CalendarTodo, status: TodoStatus) {
    val id = Uuid.parse(todo.id.substringBefore('/'))
    if (todo.isTemplateOccurrence) setTodoStatus(TodoOccurrenceId(id, checkNotNull(todo.publishAt)), status)
    else setTodoStatus(id, status)
}

@Suppress("DestructuringDeclaration")
internal fun Agenda.eventsOn(day: LocalDate): List<CalendarEvent> {
    val start = day.atStartOfDayIn(zone)
    val end = day.plus(1, DateTimeUnit.DAY).atStartOfDayIn(zone)
    return calendarEvents.filter { event ->
        val starts = event.start
        val ends = event.endExclusive
        if (starts == null || ends == null) event.date == day
        else starts < end && ends > start
    }
}

internal enum class TemplateFilter(val label: String) {
    ALL("全部"), ACTIVE("已启用"), INACTIVE("已停用");

    fun matches(active: Boolean) = this == ALL || active == (this == ACTIVE)
}
