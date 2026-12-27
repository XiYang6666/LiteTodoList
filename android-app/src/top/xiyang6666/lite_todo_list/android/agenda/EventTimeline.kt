package top.xiyang6666.lite_todo_list.android.agenda

import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlinx.datetime.toLocalDateTime
import top.xiyang6666.lite_todo_list.core.LiteTodoListCore
import top.xiyang6666.lite_todo_list.core.model.Event
import top.xiyang6666.lite_todo_list.core.model.EventOccurrence
import top.xiyang6666.lite_todo_list.core.model.occurrences
import top.xiyang6666.lite_todo_list.core.model.originalTimes
import top.xiyang6666.lite_todo_list.core.record.EventResolver
import top.xiyang6666.lite_todo_list.core.record.ResolvedEvent
import top.xiyang6666.lite_todo_list.core.record.ResolvedEventRule
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal enum class EventStatus(val label: String) {
    INVALID("规则异常"), ACTIVE("进行中"), UPCOMING("待开始"), ENDED("已结束")
}

internal enum class EventFilter(val label: String) {
    OPEN("未结束"), ACTIVE("进行中"), ENDED("已结束"), ALL("全部");

    fun matches(status: EventStatus) = when (this) {
        OPEN -> status != EventStatus.ENDED
        ACTIVE -> status == EventStatus.ACTIVE
        ENDED -> status == EventStatus.ENDED
        ALL -> true
    }
}

internal data class EventTiming(
    val status: EventStatus,
    val time: Instant?,
    val allDay: LocalDate? = null,
    val nextChange: Instant? = time?.takeIf { status == EventStatus.ACTIVE || status == EventStatus.UPCOMING },
)

internal data class ScheduledEvent(val entry: LiteTodoListCore.Item<Event>, val timing: EventTiming)

internal data class EventList(val entries: List<ScheduledEvent>, val hasEvents: Boolean)

internal fun Agenda.eventList(filter: EventFilter, categoryIds: Set<Uuid?>): EventList {
    val entries = filteredByCategory(categoryIds).scheduledEvents.filter { filter.matches(it.timing.status) }
    return EventList(entries, hasEvents = eventDefinitions.isNotEmpty())
}

private val timingOrder = compareBy<EventTiming> { it.status }
    .thenBy { if (it.status != EventStatus.ENDED) it.time else null }
    .thenByDescending { it.time }

// A shorter overlapping slot can start before the displayed slot ends.
private fun List<EventTiming>.representative(): EventTiming? {
    val best = minWithOrNull(timingOrder) ?: return null
    if (best.status != EventStatus.ACTIVE) return best
    return best.copy(nextChange = asSequence().mapNotNull { it.nextChange }.minOrNull())
}

internal fun List<LiteTodoListCore.Item<Event>>.schedule(resolver: EventResolver, now: Instant, zone: TimeZone) =
    map { ScheduledEvent(it, it.item.timing(resolver, now, zone)) }
        .sortedWith(compareBy(timingOrder) { row: ScheduledEvent -> row.timing }.thenBy { it.entry.item.title })

internal fun Event.timing(resolver: EventResolver, now: Instant, zone: TimeZone): EventTiming {
    val invalid = EventTiming(EventStatus.INVALID, null)
    val resolved = resolver.resolve(this)
    if (resolved.rules.size != rules.size) return invalid
    // Evaluate additions independently, including dates outside every original rule.
    val extra = resolved.additionTimes.map { ResolvedEventRule.Once(it.date, it.literalSlot?.let(::listOf)) }
    val timing = (resolved.rules + extra).mapIndexedNotNull { index, rule ->
        val source = resolved.copy(rules = listOf(rule), additions = emptySet(),
            exclusions = if (index < resolved.rules.size) exclusions else emptySet())
        val today = now.toLocalDateTime(if (rule.slots == null) zone else TimeZone.of(checkNotNull(zoneId))).date
        source.nearest(rule, today, now, zone)
    }.representative()
    return timing ?: if (exclusions.any { it in resolved.originalTimes(it.date) }) {
        EventTiming(EventStatus.ENDED, null)
    } else invalid
}

// Slots cannot cross midnight in their source calendar. Only expand one matching day at a time.
private fun ResolvedEvent.nearest(rule: ResolvedEventRule, today: LocalDate, now: Instant, zone: TimeZone): EventTiming? {
    fun onDate(date: LocalDate) = occurrences(date..date).mapNotNull { occurrence ->
        val start: Instant
        val end: Instant
        val allDay = (occurrence as? EventOccurrence.AllDay)?.date
        when (occurrence) {
            is EventOccurrence.AllDay -> {
                start = date.atStartOfDayIn(zone)
                end = date.plus(1, DateTimeUnit.DAY).atStartOfDayIn(zone)
                if (start == end) return@mapNotNull null
            }
            is EventOccurrence.Timed -> {
                start = occurrence.start
                end = occurrence.endExclusive
            }
        }
        when {
            now < start -> EventTiming(EventStatus.UPCOMING, start, allDay)
            now < end -> EventTiming(EventStatus.ACTIVE, end, allDay)
            else -> EventTiming(EventStatus.ENDED, end, allDay)
        }
    }.representative()

    if (rule is ResolvedEventRule.Once) return onDate(rule.date)
    rule as ResolvedEventRule.Recurring
    val range = rule.dateRange
    var lastToday: EventTiming? = null
    for (date in rule.matchingDates(today..range.endInclusive)) {
        val timing = onDate(date) ?: continue
        if (timing.status != EventStatus.ENDED) return timing
        lastToday = timing
    }
    if (lastToday != null) return lastToday
    var date = minOf(today.minus(1, DateTimeUnit.DAY), range.endInclusive)
    while (date >= range.start) {
        if (rule.recurrence.matches(date, rule.anchor)) onDate(date)?.let { return it }
        if (date == range.start) break
        date = date.minus(1, DateTimeUnit.DAY)
    }
    return null
}
