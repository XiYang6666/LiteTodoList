package top.xiyang6666.lite_todo_list.core.sync

import kotlin.time.Duration
import kotlin.time.Duration.Companion.nanoseconds
import kotlin.time.Instant
import kotlin.uuid.Uuid
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateRange
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.Serializable
import top.xiyang6666.lite_todo_list.core.model.DeadlineRule
import top.xiyang6666.lite_todo_list.core.model.Event
import top.xiyang6666.lite_todo_list.core.model.EventOccurrence
import top.xiyang6666.lite_todo_list.core.model.Todo
import top.xiyang6666.lite_todo_list.core.model.TodoStatus
import top.xiyang6666.lite_todo_list.core.model.TodoTemplateSource
import top.xiyang6666.lite_todo_list.core.model.TodoTemplateHistory
import top.xiyang6666.lite_todo_list.core.model.occurrences
import top.xiyang6666.lite_todo_list.core.model.orderedCategoryIds
import top.xiyang6666.lite_todo_list.core.model.publicationDatesFor
import top.xiyang6666.lite_todo_list.core.record.EventResolver
import top.xiyang6666.lite_todo_list.core.record.RecordValue
import top.xiyang6666.lite_todo_list.core.record.SharedTime
import top.xiyang6666.lite_todo_list.core.record.recordKey

@Serializable
data class CalendarSnapshot(
    val from: LocalDate,
    val to: LocalDate,
    val zone: String,
    val generatedAt: Instant,
    val events: List<CalendarEvent>,
    val todos: List<CalendarTodo>,
    val categories: List<CalendarCategory> = emptyList(),
)

@Serializable
data class CalendarCategory(val id: Uuid, val name: String, val hue: Int)

@Serializable
data class CalendarEvent(
    val eventId: Uuid,
    val title: String,
    val date: LocalDate,
    val start: Instant? = null,
    val endExclusive: Instant? = null,
    val description: String = "",
    val categoryId: Uuid? = null,
)

@Serializable
data class CalendarTodo(
    val id: String,
    val title: String,
    val deadline: Instant?,
    val status: TodoStatus,
    val publishAt: Instant? = null,
    val description: String = "",
    val deadlineAtEndOfDay: Boolean = false,
    val categoryId: Uuid? = null,
    val immediateSource: TodoTemplateSource? = null,
) {
    companion object {
        val byDeadline = compareBy<CalendarTodo>({ it.deadline == null }, { it.deadline ?: it.publishAt }, { it.id })
    }
}

/** Projects one account's current protocol records into a device calendar snapshot. */
@Suppress("DestructuringDeclaration")
fun buildCalendarSnapshot(
    records: Collection<VersionedRecord>,
    dates: LocalDateRange,
    zone: TimeZone?,
    generatedAt: Instant,
): CalendarSnapshot = projectCalendarSnapshot(
    records.mapNotNull { record -> record.value?.let { record.id to it } },
    dates, zone, generatedAt,
)

internal fun projectCalendarSnapshot(
    records: Collection<Pair<Uuid, RecordValue>>,
    dates: LocalDateRange,
    zone: TimeZone?,
    generatedAt: Instant,
): CalendarSnapshot {
    require(!dates.isEmpty()) { "The snapshot date range cannot be empty" }
    val settings = records.firstNotNullOfOrNull { (_, value) -> value as? RecordValue.Settings }
    val displayZone = zone ?: TimeZone.of(settings?.defaultZoneId ?: "UTC")
    val window = CalendarWindow(dates, displayZone)
    val resolver = EventResolver(records.mapNotNull { (id, record) ->
        (record as? SharedTime)?.let { id to it }
    }.toMap())
    val events = mutableListOf<CalendarEvent>()
    val todos = mutableMapOf<String, CalendarTodo>()

    for ((id, value) in records) {
        when (value) {
            is RecordValue.Event -> events.addAll(window.events(id, value.event, resolver))
            is RecordValue.Todo -> if (window.includes(value.todo)) {
                val key = id.toString()
                todos[key] = value.todo.snapshot(key)
            }
            is RecordValue.TodoTemplateHistory -> window.addOccurrences(id, value.history, todos)
            else -> Unit
        }
    }
    // A stored instance takes precedence over the generated instance, including its original dates.
    for ((_, value) in records) {
        @Suppress("DestructuringDeclaration")
        val occurrence = (value as? RecordValue.TodoOccurrence)?.occurrence ?: continue
        val key = occurrence.id.recordKey()
        if (window.includes(occurrence.todo)) {
            todos[key] = occurrence.todo.snapshot(key)
        } else {
            todos.remove(key)
        }
    }

    val categories = records.mapNotNull { (id, value) ->
        (value as? RecordValue.Category)?.let { id to it.category }
    }.toMap()
    val order = records.firstNotNullOfOrNull { (_, value) -> (value as? RecordValue.CategoryOrder)?.categoryIds }
    return CalendarSnapshot(
        dates.start, dates.endInclusive, displayZone.id, generatedAt,
        events.sortedWith(eventOrder).map { it.copy(categoryId = it.categoryId?.takeIf(categories::containsKey)) },
        todos.values.sortedWith(CalendarTodo.byDeadline)
            .map { it.copy(categoryId = it.categoryId?.takeIf(categories::containsKey)) },
        orderedCategoryIds(categories, order.orEmpty()).map { id ->
            val category = categories.getValue(id)
            CalendarCategory(id, category.name, category.hue)
        },
    )
}

private val eventOrder = compareBy<CalendarEvent>({ it.date }, { it.start }, { it.eventId.toString() })

/** Projects only event occurrences, without expanding todo templates. */
fun projectCalendarEvents(
    events: List<Pair<Uuid, Event>>,
    dates: LocalDateRange,
    zone: TimeZone,
    resolver: EventResolver = EventResolver(),
): List<CalendarEvent> {
    require(!dates.isEmpty())
    if (events.isEmpty()) return emptyList()
    val window = CalendarWindow(dates, zone)
    return events.flatMap { (id, event) -> window.events(id, event, resolver) }.sortedWith(eventOrder)
}

private class CalendarWindow(private val dates: LocalDateRange, private val zone: TimeZone) {
    private val start = dates.start.atStartOfDayIn(zone)
    private val endExclusive = dates.endInclusive.plus(1, DateTimeUnit.DAY).atStartOfDayIn(zone)

    fun includes(todo: Todo): Boolean {
        if (todo.publishAt?.let { it in start..<endExclusive } == true) return true
        val deadline = todo.deadline ?: return false
        val due = if (todo.deadlineAtEndOfDay) deadline - 1.nanoseconds else deadline
        return due in start..<endExclusive
    }

    fun events(eventId: Uuid, event: Event, resolver: EventResolver): List<CalendarEvent> {
        val candidates = event.zoneId?.let { sourceDates(TimeZone.of(it)) }?.let { source ->
            minOf(dates.start, source.start.minus(1, DateTimeUnit.DAY))..maxOf(dates.endInclusive, source.endInclusive)
        } ?: dates
        return event.occurrences(candidates, resolver).mapNotNull { occurrence ->
            when (occurrence) {
                is EventOccurrence.AllDay -> if (occurrence.date in dates) {
                    CalendarEvent(eventId, event.title, occurrence.date, description = event.description, categoryId = event.categoryId)
                } else null
                is EventOccurrence.Timed -> if (start < endExclusive &&
                    occurrence.start < endExclusive && occurrence.endExclusive > start) {
                    val displayDate = maxOf(dates.start, occurrence.start.toLocalDateTime(zone).date)
                    CalendarEvent(eventId, event.title, displayDate,
                        occurrence.start, occurrence.endExclusive, event.description, event.categoryId)
                } else null
            }
        }
    }

    @Suppress("DestructuringDeclaration")
    fun addOccurrences(id: Uuid, history: TodoTemplateHistory, todos: MutableMap<String, CalendarTodo>) {
        if (start >= endExclusive) return
        for ((index, revision) in history.revisions.withIndex()) {
            val template = revision.template ?: continue
            val templateZone = TimeZone.of(template.zoneId)
            val nextRevision = history.revisions.getOrNull(index + 1)?.effectiveAt
            // Expand publication and deadline windows separately so a long deadline interval stays bounded.
            val publicationDates = sourceDates(templateZone)
            val deadlineDates = when (val rule = template.deadlineRule) {
                DeadlineRule.None -> null
                is DeadlineRule.Elapsed -> sourceDates(templateZone, rule.duration)
                is DeadlineRule.Calendar -> rule.publicationDatesFor(publicationDates)
            }
            val occurrences = revision.occurrences(id, publicationDates, nextRevision) +
                (deadlineDates?.takeUnless { it == publicationDates }
                    ?.let { revision.occurrences(id, it, nextRevision) } ?: emptySequence())
            for (occurrence in occurrences) {
                if (includes(occurrence.todo)) {
                    val key = occurrence.id.recordKey()
                    todos[key] = occurrence.todo.snapshot(key)
                }
            }
        }
    }

    private fun sourceDates(sourceZone: TimeZone, offset: Duration = Duration.ZERO): LocalDateRange =
        (start - offset).toLocalDateTime(sourceZone).date..
            (endExclusive - 1.nanoseconds - offset).toLocalDateTime(sourceZone).date
}

private fun Todo.snapshot(id: String): CalendarTodo =
    CalendarTodo(id, title, deadline, status, publishAt, description, deadlineAtEndOfDay, categoryId, immediateSource)
