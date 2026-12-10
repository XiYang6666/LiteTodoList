package top.xiyang6666.lite_todo_list.core.model

import kotlinx.datetime.DateTimeUnit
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
fun Event.occurrences(dates: LocalDateRange): List<EventOccurrence> {
    val zone = zoneId?.let(TimeZone::of)
    val occurrences = mutableSetOf<EventOccurrence>()
    for (rule in records) {
        val first = maxOf(dates.start, rule.dateRange.start)
        val last = minOf(dates.endInclusive, rule.dateRange.endInclusive)
        for (date in first..last) {
            if (!rule.recurrence.matches(date, rule.dateRange.start)) continue
            when (val schedule = rule.daySchedule) {
                EventDaySchedule.AllDay -> occurrences.add(EventOccurrence.AllDay(date))
                is EventDaySchedule.TimeSlots -> {
                    val eventZone = checkNotNull(zone)
                    val dayEnd = date.plus(1, DateTimeUnit.DAY).atStartOfDayIn(eventZone)
                    for (slot in schedule.ranges) {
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
