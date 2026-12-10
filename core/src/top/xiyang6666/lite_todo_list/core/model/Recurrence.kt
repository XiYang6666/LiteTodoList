package top.xiyang6666.lite_todo_list.core.model

import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateRange
import kotlinx.datetime.Month
import kotlinx.serialization.Serializable

@Serializable
data class Recurrence(val conditions: List<RecurrenceCondition>) {
    init {
        require(conditions.isNotEmpty()) { "Use CalendarSelector.Always to match every date" }
    }

    fun matches(date: LocalDate, anchor: LocalDate): Boolean =
        date >= anchor && conditions.any { condition -> condition.rules.all { it.matches(date, anchor) } }

    /** Filters the requested window while keeping the original rule start as the recurrence anchor. */
    internal fun matchingDates(ruleDates: LocalDateRange, queryDates: LocalDateRange): Sequence<LocalDate> {
        val first = maxOf(ruleDates.start, queryDates.start)
        val last = minOf(ruleDates.endInclusive, queryDates.endInclusive)
        return (first..last).asSequence().filter { matches(it, ruleDates.start) }
    }

    companion object {
        val Daily = Recurrence(listOf(RecurrenceCondition(listOf(RecurrenceRule.Include(CalendarSelector.Always)))))
    }
}

@Serializable
data class RecurrenceCondition(
    val rules: List<RecurrenceRule>
) {
    init {
        require(rules.isNotEmpty()) { "A condition group cannot be empty" }
    }
}

@Serializable
sealed interface RecurrenceRule {
    val selector: CalendarSelector

    @Serializable
    data class Include(override val selector: CalendarSelector) : RecurrenceRule

    @Serializable
    data class Exclude(override val selector: CalendarSelector) : RecurrenceRule

    fun matches(date: LocalDate, anchor: LocalDate): Boolean {
        val matches = selector.matches(date, anchor)
        return if (this is Include) matches else !matches
    }
}

@Serializable
sealed interface CalendarSelector {
    @Serializable
    data object Always : CalendarSelector

    @Serializable
    data class Every(val interval: Int, val frequency: Frequency) : CalendarSelector {
        init {
            require(interval > 0) { "A recurrence interval must be positive" }
        }
    }

    @Serializable
    data class DaysOfWeek(val days: Set<DayOfWeek>) : CalendarSelector {
        init { require(days.isNotEmpty()) }
    }

    @Serializable
    data class DaysOfMonth(val days: Set<Int>) : CalendarSelector {
        init { require(days.isNotEmpty() && days.all { it in 1..31 }) }
    }

    @Serializable
    data class DaysOfYear(val days: Set<Int>) : CalendarSelector {
        init { require(days.isNotEmpty() && days.all { it in 1..366 }) }
    }

    @Serializable
    data class MonthDaysOfYear(val dates: Set<Pair<Month, Int>>) : CalendarSelector {
        init {
            require(dates.isNotEmpty() && dates.all { (month, day) ->
                val lastDay = when (month) {
                    Month.FEBRUARY -> 29
                    Month.APRIL, Month.JUNE, Month.SEPTEMBER, Month.NOVEMBER -> 30
                    else -> 31
                }
                day in 1..lastDay
            })
        }
    }

    @Serializable
    data class WeekdayOccurrencesInMonth(val weeks: Set<Int>) : CalendarSelector {
        init { require(weeks.isNotEmpty() && weeks.all { it in 1..5 }) }
    }

    @Serializable
    data class WeekdayOccurrencesInYear(val weeks: Set<Int>) : CalendarSelector {
        init { require(weeks.isNotEmpty() && weeks.all { it in 1..53 }) }
    }

    @Serializable
    data class MonthsOfYear(val months: Set<Month>) : CalendarSelector {
        init { require(months.isNotEmpty()) }
    }

    fun matches(date: LocalDate, anchor: LocalDate): Boolean = when (this) {
        Always -> true
        is Every -> periodsBetween(anchor, date, frequency).let { it >= 0 && it % interval == 0L }
        is DaysOfWeek -> date.dayOfWeek in days
        is DaysOfMonth -> date.day in days
        is DaysOfYear -> date.dayOfYear in days
        is MonthDaysOfYear -> (date.month to date.day) in dates
        is WeekdayOccurrencesInMonth -> ((date.day - 1) / 7 + 1) in weeks
        is WeekdayOccurrencesInYear -> ((date.dayOfYear - 1) / 7 + 1) in weeks
        is MonthsOfYear -> date.month in months
    }
}

enum class Frequency { DAY, WEEK, MONTH, YEAR }

private fun periodsBetween(anchor: LocalDate, date: LocalDate, frequency: Frequency): Long {
    val years = date.year.toLong() - anchor.year
    val days = date.toEpochDays() - anchor.toEpochDays()
    return when (frequency) {
        Frequency.DAY -> days
        Frequency.WEEK -> (days + anchor.dayOfWeek.ordinal).floorDiv(7L)
        Frequency.MONTH -> years * 12 + date.month.ordinal - anchor.month.ordinal
        Frequency.YEAR -> years
    }
}
