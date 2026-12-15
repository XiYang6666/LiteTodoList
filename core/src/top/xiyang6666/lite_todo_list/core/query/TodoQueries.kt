package top.xiyang6666.lite_todo_list.core.query

import kotlin.time.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateRange
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import top.xiyang6666.lite_todo_list.core.LiteTodoListCore.Item
import top.xiyang6666.lite_todo_list.core.model.Todo
import top.xiyang6666.lite_todo_list.core.model.TodoOccurrence
import top.xiyang6666.lite_todo_list.core.model.TodoOccurrenceId
import top.xiyang6666.lite_todo_list.core.record.visibleItems
import top.xiyang6666.lite_todo_list.core.record.RecordValue
import top.xiyang6666.lite_todo_list.core.sync.*

internal fun ClientState.todos(): List<Item<Todo>> = visibleItems().mapNotNull { (value, meta) ->
    (value as? RecordValue.Todo)?.let { Item(it.todo, meta) }
}

internal fun ClientState.publishedManualTodos(now: Instant): List<Item<Todo>> {
    return todos().filter { it.item.isPublishedAt(now) }
}

internal fun ClientState.scheduledManualTodos(now: Instant): List<Item<Todo>> {
    return todos().filterNot { it.item.isPublishedAt(now) }
}

/** Dates are inclusive in each template revision's own time zone. */
internal fun ClientState.publishedTodoOccurrences(dates: LocalDateRange, now: Instant): List<TodoOccurrence> {
    return todoOccurrences(dates).filter { it.id.publishAt <= now }
}

/** Published occurrences across the full recorded template history. */
@Suppress("DestructuringDeclaration")
internal fun ClientState.publishedTodoOccurrences(now: Instant): List<TodoOccurrence> {
    val items = visibleItems()
    var first: LocalDate? = null
    var last: LocalDate? = null
    for ((value, _) in items) {
        when (value) {
            is RecordValue.TodoTemplateHistory -> for (revision in value.history.revisions) {
                val template = revision.template ?: continue
                if (revision.effectiveAt > now) continue
                val zone = TimeZone.of(template.zoneId)
                val start = revision.effectiveAt.toLocalDateTime(zone).date
                val end = now.toLocalDateTime(zone).date
                first = first?.let { minOf(it, start) } ?: start
                last = last?.let { maxOf(it, end) } ?: end
            }
            is RecordValue.TodoOccurrence -> if (value.occurrence.id.publishAt <= now) {
                val date = value.occurrence.date
                first = first?.let { minOf(it, date) } ?: date
                last = last?.let { maxOf(it, date) } ?: date
            }
            else -> Unit
        }
    }
    val start = first ?: return emptyList()
    val end = checkNotNull(last)
    return todoOccurrences(start..end, items).filter { it.id.publishAt <= now }
}

/** Dates are inclusive in each template revision's own time zone. */
internal fun ClientState.scheduledTodoOccurrences(dates: LocalDateRange, now: Instant): List<TodoOccurrence> {
    return todoOccurrences(dates).filter { it.id.publishAt > now }
}

private fun ClientState.todoOccurrences(dates: LocalDateRange, items: List<Item<RecordValue>> = visibleItems()): List<TodoOccurrence> {
    val occurrences = mutableMapOf<TodoOccurrenceId, TodoOccurrence>()
    for ((value, meta) in items) {
        if (value is RecordValue.TodoTemplateHistory) {
            for (occurrence in value.history.occurrences(meta.id, dates)) occurrences[occurrence.id] = occurrence
        }
    }
    // A saved occurrence survives even if another device had a different template revision when it acted.
    for ((value, _) in items) {
        if (value is RecordValue.TodoOccurrence && value.occurrence.date in dates) {
            occurrences[value.occurrence.id] = value.occurrence
        }
    }
    return occurrences.values.sortedWith(compareBy({ it.id.publishAt }, { it.id.templateId.toString() }))
}
