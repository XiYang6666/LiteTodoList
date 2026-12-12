package top.xiyang6666.lite_todo_list.core.model

import kotlinx.datetime.DateTimeUnit
import top.xiyang6666.lite_todo_list.core.sync.*
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateRange
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.plus
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Instant

sealed interface EventOccurrence {
    val date: LocalDate

    data class AllDay(override val date: LocalDate) : EventOccurrence

    data class Timed(
        override val date: LocalDate,
        val start: Instant,
        val endExclusive: Instant,
    ) : EventOccurrence
}

/** Expands rules over an inclusive range of dates in the event's own calendar. */
@Suppress("DestructuringDeclaration")
fun Event.occurrences(dates: LocalDateRange, resolver: EventResolver = EventResolver()): List<EventOccurrence> =
    resolver.resolve(this).occurrences(dates)

fun ResolvedEvent.occurrences(dates: LocalDateRange): List<EventOccurrence> {
    val zone = zoneId?.let(TimeZone::of)
    val occurrences = mutableSetOf<EventOccurrence>()
    for (rule in rules) {
        for (date in rule.recurrence.matchingDates(rule.dateRange, dates)) {
            when (val slots = rule.slots) {
                null -> occurrences.add(EventOccurrence.AllDay(date))
                else -> {
                    val eventZone = checkNotNull(zone)
                    val dayEnd = date.plus(1, DateTimeUnit.DAY).atStartOfDayIn(eventZone)
                    for (slot in slots) {
                        val start = LocalDateTime(date, slot.start).scheduledInstant(eventZone) ?: continue
                        val end = start + slot.duration
                        if (end <= dayEnd) occurrences.add(EventOccurrence.Timed(date, start, end))
                    }
                }
            }
        }
    }
    return occurrences.sortedWith(compareBy({ it.date }, { (it as? EventOccurrence.Timed)?.start },
        { (it as? EventOccurrence.Timed)?.endExclusive }))
}

/** Skips skipped local times. An overlap uses the earlier instant. */
internal fun LocalDateTime.scheduledInstant(zone: TimeZone): Instant? =
    toInstant(zone).takeIf { it.toLocalDateTime(zone) == this }
