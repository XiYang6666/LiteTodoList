package top.xiyang6666.lite_todo_list.core.model

import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateRange
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.Month
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlin.time.Duration
import kotlin.time.Duration.Companion.nanoseconds
import kotlin.time.Instant

@Serializable
sealed interface DeadlineRule {
    @Serializable
    @SerialName("none")
    data object None : DeadlineRule

    @Serializable
    @SerialName("elapsed")
    data class Elapsed(val duration: Duration) : DeadlineRule {
        init { require(duration.isFinite() && duration > Duration.ZERO) }
    }

    @Serializable
    sealed interface Calendar : DeadlineRule {
        /** Null means the end of the selected day in the template's time zone. */
        val cutoffTime: LocalTime?
    }

    @Serializable
    @SerialName("afterDays")
    data class AfterDays(val days: Int, override val cutoffTime: LocalTime? = null) : Calendar {
        init { require(days >= 0) }
    }

    @Serializable
    @SerialName("weekdayInWeek")
    data class WeekdayInWeek(
        val weeks: Int,
        val weekday: DayOfWeek,
        override val cutoffTime: LocalTime? = null,
    ) : Calendar {
        init { require(weeks >= 0) }
    }

    @Serializable
    @SerialName("dayInMonth")
    data class DayInMonth(
        val months: Int,
        val day: Int,
        override val cutoffTime: LocalTime? = null,
    ) : Calendar {
        init { require(months >= 0 && day in 1..31) }
    }

    @Serializable
    @SerialName("nthWeekdayInMonth")
    data class NthWeekdayInMonth(
        val months: Int,
        val ordinal: Int,
        val weekday: DayOfWeek,
        override val cutoffTime: LocalTime? = null,
    ) : Calendar {
        init { require(months >= 0 && ordinal in 1..5) }
    }

    @Serializable
    @SerialName("dayInYearMonth")
    data class DayInYearMonth(
        val years: Int,
        val month: Month,
        val day: Int,
        override val cutoffTime: LocalTime? = null,
    ) : Calendar {
        init { require(years >= 0 && day in 1..31) }
    }

    @Serializable
    @SerialName("nthWeekdayInYearMonth")
    data class NthWeekdayInYearMonth(
        val years: Int,
        val month: Month,
        val ordinal: Int,
        val weekday: DayOfWeek,
        override val cutoffTime: LocalTime? = null,
    ) : Calendar {
        init { require(years >= 0 && ordinal in 1..5) }
    }

    fun resolve(publishAt: Instant, zone: TimeZone): DeadlineResolution = when (this) {
        None -> DeadlineResolution.Resolved(null)
        is Elapsed -> resolvedAfter(publishAt, publishAt + duration)
        is Calendar -> resolveCalendar(publishAt, zone)
    }
}

sealed interface DeadlineResolution {
    data class Resolved(val deadline: Instant?, val atEndOfDay: Boolean = false) : DeadlineResolution

    enum class Failure : DeadlineResolution {
        MISSING_DATE, UNAVAILABLE_LOCAL_TIME, NOT_AFTER_PUBLICATION, OUT_OF_RANGE,
    }
}

private fun DeadlineRule.Calendar.resolveCalendar(publishAt: Instant, zone: TimeZone): DeadlineResolution =
    runCatching {
        val publicationDate = publishAt.toLocalDateTime(zone).date
        val date = targetDate(publicationDate) ?: return DeadlineResolution.Failure.MISSING_DATE
        val time = cutoffTime
        val deadline = if (time == null) {
            date.plus(1, DateTimeUnit.DAY).atStartOfDayIn(zone)
                .takeIf { (it - 1.nanoseconds).toLocalDateTime(zone).date == date }
        } else {
            LocalDateTime(date, time).scheduledInstant(zone)
        } ?: return DeadlineResolution.Failure.UNAVAILABLE_LOCAL_TIME
        resolvedAfter(publishAt, deadline, atEndOfDay = time == null)
    }.getOrDefault(DeadlineResolution.Failure.OUT_OF_RANGE)

private fun resolvedAfter(publishAt: Instant, deadline: Instant, atEndOfDay: Boolean = false): DeadlineResolution =
    if (deadline > publishAt) DeadlineResolution.Resolved(deadline, atEndOfDay)
    else DeadlineResolution.Failure.NOT_AFTER_PUBLICATION

private fun DeadlineRule.Calendar.targetDate(publicationDate: LocalDate): LocalDate? = when (this) {
    is DeadlineRule.AfterDays -> publicationDate.plus(days, DateTimeUnit.DAY)
    is DeadlineRule.WeekdayInWeek -> publicationDate.weekStart().plus(weeks, DateTimeUnit.WEEK)
        .plus(weekday.ordinal, DateTimeUnit.DAY)
    is DeadlineRule.DayInMonth -> publicationDate.monthStart().plus(months, DateTimeUnit.MONTH)
        .let { first -> dayOfMonth(first, day) }
    is DeadlineRule.NthWeekdayInMonth -> publicationDate.monthStart().plus(months, DateTimeUnit.MONTH)
        .let { first -> nthWeekday(first, ordinal, weekday) }
    is DeadlineRule.DayInYearMonth -> dayOfMonth(publicationDate.monthInYear(month, years), day)
    is DeadlineRule.NthWeekdayInYearMonth -> nthWeekday(publicationDate.monthInYear(month, years), ordinal, weekday)
}

private fun LocalDate.weekStart(): LocalDate = minus(dayOfWeek.ordinal, DateTimeUnit.DAY)

private fun LocalDate.monthStart(): LocalDate = LocalDate(year, month, 1)

private fun LocalDate.monthInYear(month: Month, years: Int): LocalDate =
    LocalDate(year, month, 1).plus(years, DateTimeUnit.YEAR)

private fun LocalDate.monthEnd(): LocalDate = monthStart().plus(1, DateTimeUnit.MONTH).minus(1, DateTimeUnit.DAY)

private fun dayOfMonth(first: LocalDate, day: Int): LocalDate? =
    first.plus(day - 1, DateTimeUnit.DAY).takeIf { it.month == first.month }

private fun nthWeekday(first: LocalDate, ordinal: Int, weekday: DayOfWeek): LocalDate? {
    val offset = (weekday.ordinal - first.dayOfWeek.ordinal + 7) % 7
    return dayOfMonth(first, 1 + offset + (ordinal - 1) * 7)
}

/** Bounds source dates for deadline-only queries, before exact filtering of generated instances. */
internal fun DeadlineRule.Calendar.publicationDatesFor(deadlineDates: LocalDateRange): LocalDateRange? = runCatching {
    val first = deadlineDates.start
    val last = deadlineDates.endInclusive
    when (this) {
        is DeadlineRule.AfterDays -> first.minus(days, DateTimeUnit.DAY)..last.minus(days, DateTimeUnit.DAY)
        is DeadlineRule.WeekdayInWeek -> first.weekStart().minus(weeks, DateTimeUnit.WEEK)..
            last.weekStart().minus(weeks, DateTimeUnit.WEEK).plus(6, DateTimeUnit.DAY)
        is DeadlineRule.DayInMonth -> publicationMonths(first, last, months)
        is DeadlineRule.NthWeekdayInMonth -> publicationMonths(first, last, months)
        is DeadlineRule.DayInYearMonth -> publicationYears(first, last, month, years)
        is DeadlineRule.NthWeekdayInYearMonth -> publicationYears(first, last, month, years)
    }
}.getOrNull()

private fun publicationMonths(first: LocalDate, last: LocalDate, months: Int): LocalDateRange =
    first.monthStart().minus(months, DateTimeUnit.MONTH)..
        last.monthStart().minus(months, DateTimeUnit.MONTH).monthEnd()

private fun publicationYears(first: LocalDate, last: LocalDate, month: Month, years: Int): LocalDateRange? {
    val firstYear = first.year + if (first.month.ordinal > month.ordinal) 1 else 0
    val lastYear = last.year - if (last.month.ordinal < month.ordinal) 1 else 0
    if (firstYear > lastYear) return null
    return LocalDate(firstYear, 1, 1).minus(years, DateTimeUnit.YEAR)..
        LocalDate(lastYear, 12, 31).minus(years, DateTimeUnit.YEAR)
}
