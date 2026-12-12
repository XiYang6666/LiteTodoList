package top.xiyang6666.lite_todo_list.android.calendar

import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateRange
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.plus
import top.xiyang6666.lite_todo_list.core.sync.CalendarEvent
import java.time.ZoneId
import kotlin.time.Instant

private const val NANOS_PER_SECOND = 1_000_000_000L
internal const val NANOS_PER_MINUTE = 60 * NANOS_PER_SECOND
internal const val NANOS_PER_HOUR = 60 * NANOS_PER_MINUTE
internal const val NANOS_PER_DAY = 24 * NANOS_PER_HOUR

internal data class DayTimeRange(val start: Long, val end: Long) {
    init {
        require(start in 0 until end && end <= NANOS_PER_DAY)
    }

    companion object {
        val Default = DayTimeRange(8 * NANOS_PER_HOUR, 20 * NANOS_PER_HOUR)
    }
}

internal data class CalendarSettings(
    val firstDay: DayOfWeek = DayOfWeek.MONDAY,
    val automaticTimeRange: Boolean = true,
    val manualTimeRange: DayTimeRange = DayTimeRange.Default,
)

internal fun parseDayTime(value: String): Long =
    if (value == END_OF_DAY_TIME) NANOS_PER_DAY else LocalTime.parse(value).toNanosecondOfDay()

internal fun dayTimeLabel(nanos: Long): String =
    if (nanos == NANOS_PER_DAY) END_OF_DAY_TIME else LocalTime.fromNanosecondOfDay(nanos).toString()

internal data class TimedEventSegment(val event: CalendarEvent, val time: DayTimeRange)

internal data class WeekDay(
    val date: LocalDate,
    val allDay: List<CalendarEvent>,
    val timed: List<TimedEventSegment>,
)

internal data class TimelineBlock(
    val segment: TimedEventSegment,
    val visibleTime: DayTimeRange,
    val lane: Int,
    val laneCount: Int,
)

internal data class WeekSchedule(val days: List<WeekDay>, val axis: DayTimeRange) {
    val hasHiddenTime = days.any { day ->
        day.timed.any { it.time.start < axis.start || it.time.end > axis.end }
    }
}

@Suppress("DestructuringDeclaration")
internal fun weekSchedule(
    dates: LocalDateRange,
    events: List<CalendarEvent>,
    zone: TimeZone,
    settings: CalendarSettings,
): WeekSchedule {
    val zoneRules = ZoneId.of(zone.id).rules
    val days = dates.map { day ->
        val dayStart = day.atStartOfDayIn(zone)
        val dayEnd = day.plus(1, DateTimeUnit.DAY).atStartOfDayIn(zone)
        val midnight = java.time.LocalDate.of(day.year, day.month.ordinal + 1, day.day).atStartOfDay()
        val timed = buildList {
            for (event in events) {
                val start = event.start ?: continue
                val end = event.endExclusive ?: continue
                var cursor = maxOf(dayStart, start).toJavaInstant()
                val limit = minOf(dayEnd, end).toJavaInstant()
                // Split at clock transitions so repeated or skipped local hours are laid out correctly.
                while (cursor < limit) {
                    val offset = zoneRules.getOffset(cursor)
                    val transition = zoneRules.nextTransition(cursor)?.instant
                    val boundary = if (transition != null) minOf(transition, limit) else limit
                    val midnightSeconds = midnight.toEpochSecond(offset)
                    val from = cursor.wallNanos(midnightSeconds)
                    val through = boundary.wallNanos(midnightSeconds)
                    if (from < through) add(TimedEventSegment(event, DayTimeRange(from, through)))
                    cursor = boundary
                }
            }
        }
        WeekDay(day, events.filter { it.start == null && it.date == day }, timed)
    }
    val segments = days.flatMap { it.timed }
    val axis = when {
        !settings.automaticTimeRange -> settings.manualTimeRange
        segments.isEmpty() -> DayTimeRange.Default
        else -> DayTimeRange(
            segments.minOf { it.time.start } / NANOS_PER_HOUR * NANOS_PER_HOUR,
            (segments.maxOf { it.time.end } - 1) / NANOS_PER_HOUR * NANOS_PER_HOUR + NANOS_PER_HOUR,
        )
    }
    return WeekSchedule(days, axis)
}

internal fun WeekDay.timelineBlocks(axis: DayTimeRange): List<TimelineBlock> {
    val visible = timed.mapNotNull { segment ->
        val start = maxOf(segment.time.start, axis.start)
        val end = minOf(segment.time.end, axis.end)
        if (start < end) segment to DayTimeRange(start, end) else null
    }.sortedWith(compareBy({ it.second.start }, { it.second.end }, { it.first.event.eventId }))
    return buildList {
        val laneEnds = mutableListOf<Long>()
        val group = mutableListOf<TimelineBlock>()
        fun finishGroup() {
            addAll(group.map { it.copy(laneCount = laneEnds.size) })
            group.clear()
            laneEnds.clear()
        }
        for ((segment, time) in visible) {
            if (laneEnds.all { it <= time.start }) finishGroup()
            val freeLane = laneEnds.indexOfFirst { it <= time.start }
            val lane = if (freeLane >= 0) freeLane.also { laneEnds[it] = time.end }
            else laneEnds.size.also { laneEnds.add(time.end) }
            group.add(TimelineBlock(segment, time, lane, laneCount = 0))
        }
        finishGroup()
    }
}

private fun Instant.toJavaInstant(): java.time.Instant =
    java.time.Instant.ofEpochSecond(epochSeconds, nanosecondsOfSecond.toLong())

private fun java.time.Instant.wallNanos(midnightSeconds: Long): Long =
    ((epochSecond - midnightSeconds) * NANOS_PER_SECOND + nano).coerceIn(0, NANOS_PER_DAY)
