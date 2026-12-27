package top.xiyang6666.lite_todo_list.core.model

import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateRange
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.Serializable
import kotlin.time.Duration.Companion.nanoseconds
import kotlin.time.Instant
import kotlin.uuid.Uuid

@Serializable
data class TodoTemplate(
    val title: String,
    val description: String,
    val rules: List<TodoPublicationRule>,
    val zoneId: String,
    val deadlineRule: DeadlineRule,
    val categoryId: Uuid? = null,
) {
    init {
        require(rules.isNotEmpty()) { "A template needs at least one rule" }
        TimeZone.of(zoneId)
    }

    fun deadlineAt(publishAt: Instant): DeadlineResolution =
        deadlineRule.resolve(publishAt, TimeZone.of(zoneId))

    /** Previews the next distinct publication times, including attempts with an invalid deadline. */
    fun upcomingDeadlines(after: Instant, limit: Int): List<TodoDeadlinePreview> {
        require(limit > 0)
        val zone = TimeZone.of(zoneId)
        val start = after.toLocalDateTime(zone).date
        val upcoming = rules.flatMap { rule ->
            rule.publications(start..rule.dates.endInclusive, zone)
                .map { (_, publishAt) -> publishAt }
                .filter { it > after }
                .distinct()
                .take(limit)
                .toList()
        }
        return upcoming.distinct().sorted().take(limit).map {
            TodoDeadlinePreview(it, deadlineRule.resolve(it, zone))
        }
    }

    internal fun occurrence(templateId: Uuid, date: LocalDate, publishAt: Instant, zone: TimeZone): TodoOccurrence? {
        val due = deadlineRule.resolve(publishAt, zone) as? DeadlineResolution.Resolved ?: return null
        return TodoOccurrence(TodoOccurrenceId(templateId, publishAt), date, publishedTodo(publishAt, due))
    }

    internal fun publishedTodo(publishAt: Instant, due: DeadlineResolution.Resolved) =
        Todo(title, description, due.deadline, TodoStatus.INCOMPLETE, publishAt, categoryId, due.atEndOfDay)

    internal fun publications(dates: LocalDateRange): Sequence<Pair<LocalDate, Instant>> {
        val zone = TimeZone.of(zoneId)
        return rules.asSequence().flatMap { it.publications(dates, zone) }
    }
}

data class TodoDeadlinePreview(val publishAt: Instant, val resolution: DeadlineResolution)

@Serializable
data class TodoPublicationRule(
    val dateRange: FieldValue<@Serializable(with = LocalDateRangeSerializer::class) LocalDateRange>,
    val recurrence: FieldValue<Recurrence>,
    val times: Set<LocalTime>,
    // Only linked fields need a frozen value. Historical publications never consult the live library.
    @Serializable(with = LocalDateRangeSerializer::class) val linkedDates: LocalDateRange? = null,
    val linkedRepeat: Recurrence? = null,
    val intervalAnchor: LocalDate? = null,
) {
    constructor(dateRange: LocalDateRange, recurrence: Recurrence, times: Set<LocalTime>) :
        this(FieldValue.Literal(dateRange), FieldValue.Literal(recurrence), times)

    val baseDates get() = (dateRange as? FieldValue.Literal)?.value ?: requireNotNull(linkedDates)
    val dates get() = dateRange.adjustedDates(baseDates)
    val anchor get() = intervalAnchor ?: baseDates.start
    val repeat get() = recurrence.adjustedRepeat((recurrence as? FieldValue.Literal)?.value ?: requireNotNull(linkedRepeat))

    init {
        require(intervalAnchor == null || (dateRange is FieldValue.Literal && intervalAnchor <= dateRange.value.start))
        require(dateRange !is FieldValue.Literal || !dateRange.value.isEmpty())
        (recurrence as? FieldValue.Literal)?.value?.requireStandalone()
        linkedRepeat?.requireStandalone()
        require(linkedDates == null || !linkedDates.isEmpty())
        require(times.isNotEmpty()) { "A publication rule needs at least one time" }
    }

    fun literal() = TodoPublicationRule(FieldValue.Literal(dates), FieldValue.Literal(repeat), times,
        intervalAnchor = anchor.takeIf { it < dates.start })

    internal fun publications(dates: LocalDateRange, zone: TimeZone): Sequence<Pair<LocalDate, Instant>> = sequence {
        val orderedTimes = times.sorted()
        for (date in repeat.matchingDates(this@TodoPublicationRule.dates, dates, anchor)) {
            for (time in orderedTimes) {
                val instant = LocalDateTime(date, time).scheduledInstant(zone) ?: continue
                yield(date to instant)
            }
        }
    }
}

@Serializable
data class TodoOccurrenceId(val templateId: Uuid, val publishAt: Instant)

@Serializable
data class TodoOccurrence(
    val id: TodoOccurrenceId,
    val date: LocalDate,
    val todo: Todo,
) {
    init { require(todo.publishAt == id.publishAt) }
}

@Serializable
data class TodoTemplateRevision(val effectiveAt: Instant, val template: TodoTemplate?) {
    init {
        template?.rules?.forEach { rule ->
            require((rule.dateRange is FieldValue.Reference) == (rule.linkedDates != null))
            require((rule.recurrence is FieldValue.Reference) == (rule.linkedRepeat != null))
        }
    }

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
            .mapNotNull { (date, instant) -> template.occurrence(templateId, date, instant, zone) }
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
        val zone = TimeZone.of(template.zoneId)
        val date = id.publishAt.toLocalDateTime(zone).date
        return template.publications(date..date)
            .firstOrNull { (_, instant) -> instant == id.publishAt }
            ?.let { template.occurrence(id.templateId, date, id.publishAt, zone) }
    }

    internal fun occurrences(templateId: Uuid, dates: LocalDateRange): Sequence<TodoOccurrence> =
        revisions.asSequence().withIndex().flatMap { (index, revision) ->
            revision.occurrences(templateId, dates, revisions.getOrNull(index + 1)?.effectiveAt)
        }
}
