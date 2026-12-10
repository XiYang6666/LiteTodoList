package top.xiyang6666.lite_todo_list.core.model

import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateRange
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.Serializable
import kotlin.time.Duration
import kotlin.time.Duration.Companion.nanoseconds
import kotlin.time.Instant
import kotlin.uuid.Uuid

@Serializable
data class TodoTemplate(
    val title: String,
    val description: String,
    val rules: List<TodoPublicationRule>,
    val zoneId: String,
    val deadlineAfter: Duration,
) {
    init {
        require(rules.isNotEmpty()) { "A template needs at least one rule" }
        require(deadlineAfter.isFinite() && deadlineAfter > Duration.ZERO) {
            "The deadline interval must be finite and positive"
        }
        TimeZone.of(zoneId)
    }

    internal fun todoAt(publishAt: Instant): Todo =
        Todo(title, description, publishAt + deadlineAfter, TodoStatus.PENDING, publishAt)

    internal fun publications(dates: LocalDateRange): Sequence<Pair<LocalDate, Instant>> = sequence {
        val zone = TimeZone.of(zoneId)
        for (rule in rules) {
            for (date in rule.recurrence.matchingDates(rule.dateRange, dates)) {
                for (time in rule.times) {
                    val instant = LocalDateTime(date, time).scheduledInstant(zone) ?: continue
                    yield(date to instant)
                }
            }
        }
    }
}

@Serializable
data class TodoPublicationRule(
    @Serializable(with = LocalDateRangeSerializer::class)
    val dateRange: LocalDateRange,
    val recurrence: Recurrence,
    val times: Set<LocalTime>,
) {
    init {
        require(!dateRange.isEmpty()) { "The rule date range cannot be empty" }
        require(times.isNotEmpty()) { "A publication rule needs at least one time" }
    }
}

@Serializable
data class TodoOccurrenceId(val templateId: Uuid, val publishAt: Instant)

@Serializable
data class TodoOccurrence(val id: TodoOccurrenceId, val date: LocalDate, val todo: Todo) {
    init { require(todo.publishAt == id.publishAt) }
}

@Serializable
data class TodoTemplateRevision(val effectiveAt: Instant, val template: TodoTemplate?) {
    internal fun occurrences(
        templateId: Uuid,
        dates: LocalDateRange,
        endExclusive: Instant?,
    ): Sequence<TodoOccurrence> {
        val template = template ?: return emptySequence()
        val zone = TimeZone.of(template.zoneId)
        val first = maxOf(dates.start, effectiveAt.toLocalDateTime(zone).date)
        val last = endExclusive?.toLocalDateTime(zone)?.date?.let { minOf(dates.endInclusive, it) }
            ?: dates.endInclusive
        return template.publications(first..last)
            .filter { (_, instant) -> instant >= effectiveAt && (endExclusive == null || instant < endExclusive) }
            .distinctBy { (_, instant) -> instant }
            .map { (date, instant) -> TodoOccurrence(TodoOccurrenceId(templateId, instant), date, template.todoAt(instant)) }
    }
}

@Serializable
data class TodoTemplateHistory(val revisions: List<TodoTemplateRevision>) {
    init {
        require(revisions.isNotEmpty() && revisions.first().template != null)
        require(revisions.zipWithNext().all { (earlier, later) -> earlier.effectiveAt < later.effectiveAt })
    }

    val current: TodoTemplate? get() = revisions.last().template

    internal fun revise(template: TodoTemplate?, now: Instant): TodoTemplateHistory {
        // A publication at the edit instant belongs to the previous revision.
        val effectiveAt = maxOf(now, revisions.last().effectiveAt) + 1.nanoseconds
        return TodoTemplateHistory(revisions + TodoTemplateRevision(effectiveAt, template))
    }

    /** Retains the server's history and reapplies each revision from the divergent local suffix. */
    internal fun rebaseOnto(remote: TodoTemplateHistory, now: Instant): TodoTemplateHistory {
        val shared = revisions.zip(remote.revisions).takeWhile { (local, confirmed) -> local == confirmed }.size
        val localEdits = revisions.drop(shared)
        if (localEdits.isEmpty()) return if (current == remote.current) remote else remote.revise(current, now)

        // Overlapping revisions may only take effect after the server's append-only history.
        val merged = remote.revisions.toMutableList()
        for (revision in localEdits) {
            val latest = merged.last().effectiveAt
            val effectiveAt = if (revision.effectiveAt > latest) revision.effectiveAt
                else maxOf(latest, now) + 1.nanoseconds
            merged.add(revision.copy(effectiveAt = effectiveAt))
        }
        return TodoTemplateHistory(merged)
    }

    internal fun occurrence(id: TodoOccurrenceId): TodoOccurrence? {
        val template = revisions.lastOrNull { it.effectiveAt <= id.publishAt }?.template ?: return null
        val date = id.publishAt.toLocalDateTime(TimeZone.of(template.zoneId)).date
        return template.publications(date..date)
            .firstOrNull { (_, instant) -> instant == id.publishAt }
            ?.let { TodoOccurrence(id, date, template.todoAt(id.publishAt)) }
    }

    internal fun occurrences(templateId: Uuid, dates: LocalDateRange): Sequence<TodoOccurrence> =
        revisions.asSequence().withIndex().flatMap { (index, revision) ->
            revision.occurrences(templateId, dates, revisions.getOrNull(index + 1)?.effectiveAt)
        }
}
