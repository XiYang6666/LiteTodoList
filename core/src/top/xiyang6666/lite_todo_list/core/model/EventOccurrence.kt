package top.xiyang6666.lite_todo_list.core.model

import kotlinx.datetime.DateTimeUnit
import top.xiyang6666.lite_todo_list.core.record.EventResolver
import top.xiyang6666.lite_todo_list.core.record.ResolvedEvent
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

private fun EventPatch.occurrence(zone: TimeZone?): EventOccurrence? {
    if (slot == null) return EventOccurrence.AllDay(date)
    val time = literalSlot ?: return null
    val eventZone = zone ?: return null
    val start = LocalDateTime(date, time.start).scheduledInstant(eventZone) ?: return null
    val end = if (time.end == null) date.plus(1, DateTimeUnit.DAY).atStartOfDayIn(eventZone)
        else LocalDateTime(date, time.end).scheduledInstant(eventZone) ?: return null
    if (end <= start) return null
    return EventOccurrence.Timed(date, start, end)
}

private fun ResolvedEvent.ruleTimes(dates: LocalDateRange) = sequence {
    for (rule in rules) {
        for (date in rule.matchingDates(dates)) {
            val slots = rule.slots
            if (slots == null) yield(EventPatch(date))
            else for (slot in slots) yield(EventPatch(date, slot))
        }
    }
}

/** Selectable original occurrences, before applying either set of exceptions. */
fun ResolvedEvent.originalTimes(date: LocalDate): Set<EventPatch> {
    val zone = zoneId?.let(TimeZone::of)
    return ruleTimes(date..date).filter { it.occurrence(zone) != null }.toSet()
}

/** Recompute against current shared values. Never discard exceptions during resolution. */
fun ResolvedEvent.inactivePatches(): Set<EventPatch> {
    val zone = zoneId?.let(TimeZone::of)
    val originals = mutableMapOf<LocalDate, Set<EventPatch>>()
    return (exclusions + additions).filterTo(mutableSetOf()) { patch ->
        val fixed = fixedTime(patch) ?: return@filterTo true
        val matches = fixed in originals.getOrPut(patch.date) { originalTimes(patch.date) }
        if (patch in exclusions) !matches
        else (matches && fixed !in exclusions) || fixed.occurrence(zone) == null
    }
}

fun ResolvedEvent.occurrences(dates: LocalDateRange): List<EventOccurrence> {
    val zone = zoneId?.let(TimeZone::of)
    val times = ruleTimes(dates).filterNot { it in exclusions } +
        additions.asSequence().filter { it.date in dates }.mapNotNull(::fixedTime)
    return times.mapNotNull { it.occurrence(zone) }.toSet()
        .sortedWith(compareBy({ it.date }, { (it as? EventOccurrence.Timed)?.start },
            { (it as? EventOccurrence.Timed)?.endExclusive }))
}

/** Skips skipped local times. An overlap uses the earlier instant. */
internal fun LocalDateTime.scheduledInstant(zone: TimeZone): Instant? =
    toInstant(zone).takeIf { it.toLocalDateTime(zone) == this }
