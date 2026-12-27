import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import top.xiyang6666.lite_todo_list.core.LiteTodoListCore
import top.xiyang6666.lite_todo_list.core.model.DateSelector
import top.xiyang6666.lite_todo_list.core.model.DayTimeSlot
import top.xiyang6666.lite_todo_list.core.model.DeadlineRule
import top.xiyang6666.lite_todo_list.core.model.Event
import top.xiyang6666.lite_todo_list.core.model.EventDaySchedule
import top.xiyang6666.lite_todo_list.core.model.EventOccurrence
import top.xiyang6666.lite_todo_list.core.model.EventRule
import top.xiyang6666.lite_todo_list.core.model.Frequency
import top.xiyang6666.lite_todo_list.core.model.Recurrence
import top.xiyang6666.lite_todo_list.core.model.RecurrenceCondition
import top.xiyang6666.lite_todo_list.core.model.RecurrenceConditionGroup
import top.xiyang6666.lite_todo_list.core.model.TodoPublicationRule
import top.xiyang6666.lite_todo_list.core.model.occurrences
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant

class RecurrenceTest {
    @Test
    fun onceIncludesBothQueryBoundariesAndDeduplicatesSharedOccurrences() {
        val before = LocalDate(2026, 12, 12)
        val day = LocalDate(2026, 12, 13)
        val after = LocalDate(2026, 12, 14)
        val once = EventRule.Once(day)
        val event = Event("Holiday", "", listOf(once))
        for (query in listOf(before..day, day..after, day..day)) {
            assertEquals(listOf<EventOccurrence>(EventOccurrence.AllDay(day)), event.occurrences(query))
        }
        assertTrue(event.occurrences(before..before).isEmpty())
        assertTrue(event.occurrences(after..after).isEmpty())
        val slots = EventDaySchedule.TimeSlots(listOf(
            DayTimeSlot(LocalTime(23, 0), null), DayTimeSlot(LocalTime(9, 0), LocalTime(10, 0)),
        ))
        val timed = EventRule.Once(day, slots)
        assertFailsWith<IllegalArgumentException> { event.copy(rules = listOf(timed)) }
        val mixed = event.copy(rules = listOf(timed, once, EventRule.Recurring(day..day, slots, Recurrence.Daily)), zoneId = "UTC")
        val occurrences = mixed.occurrences(before..after)
        assertEquals(3, occurrences.size)
        assertEquals(listOf("2026-12-13T09:00:00Z", "2026-12-13T23:00:00Z"),
            occurrences.filterIsInstance<EventOccurrence.Timed>().map { it.start.toString() })
    }

    @Test
    fun todoAndEventUseTheRuleStartAsAnchorForTheSameQueryWindow() {
        val dates = LocalDate(2026, 12, 7)..LocalDate(2026, 12, 27)
        val query = LocalDate(2026, 12, 14)..dates.endInclusive
        val recurrence = Recurrence(listOf(RecurrenceConditionGroup(listOf(
            RecurrenceCondition.Include(DateSelector.Every(2, Frequency.WEEK)),
            RecurrenceCondition.Include(DateSelector.DaysOfWeek(setOf(DayOfWeek.MONDAY))),
        ))))
        val matched = LocalDate(2026, 12, 21)
        val event = Event("Training", "", listOf(EventRule.Recurring(dates, EventDaySchedule.AllDay, recurrence)))
        assertEquals(listOf(matched), event.occurrences(query).map { it.date })

        val core = LiteTodoListCore(clock = object : Clock {
            override fun now() = Instant.parse("2026-12-06T00:00:00Z")
        })
        val rule = TodoPublicationRule(dates, recurrence, setOf(LocalTime(9, 0), LocalTime(18, 0)))
        core.createTodoTemplate("Check results", "", listOf(rule, rule), DeadlineRule.Elapsed(1.hours), TimeZone.UTC)
        val occurrences = core.scheduledTodoOccurrences(query)
        assertEquals(listOf(matched, matched), occurrences.map { it.date })
        assertEquals(listOf(Instant.parse("2026-12-21T09:00:00Z"), Instant.parse("2026-12-21T18:00:00Z")),
            occurrences.map { it.id.publishAt })
    }

    @Test
    fun combinesConditionGroupsAndDeduplicatesOccurrences() {
        val from = LocalDate(2026, 12, 1)
        val through = LocalDate(2026, 12, 16)
        val dates = from..through
        val recurrence = Recurrence(listOf(
            RecurrenceConditionGroup(listOf(
                RecurrenceCondition.Include(DateSelector.Every(2, Frequency.WEEK)),
                RecurrenceCondition.Include(DateSelector.DaysOfWeek(setOf(DayOfWeek.WEDNESDAY))),
                RecurrenceCondition.Exclude(DateSelector.DaysOfMonth(setOf(2))),
            )),
            RecurrenceConditionGroup(listOf(RecurrenceCondition.Include(DateSelector.DaysOfMonth(setOf(12, 16))))),
        ))
        val slots = EventDaySchedule.TimeSlots(listOf(
            DayTimeSlot(LocalTime(9, 0), LocalTime(10, 0)),
            DayTimeSlot(LocalTime(15, 0), LocalTime(16, 0)),
        ))
        val timed = EventRule.Recurring(dates, slots, recurrence)
        val allDay = EventRule.Recurring(dates, EventDaySchedule.AllDay, recurrence)
        val event = Event("Training", "", listOf(timed, allDay, timed), "Asia/Shanghai")

        val instances = event.occurrences(dates)
        assertEquals(List(3) { LocalDate(2026, 12, 12) } + List(3) { through }, instances.map { it.date })
        assertEquals(listOf("2026-12-12T01:00:00Z", "2026-12-12T07:00:00Z",
            "2026-12-16T01:00:00Z", "2026-12-16T07:00:00Z"),
            instances.filterIsInstance<EventOccurrence.Timed>().map { it.start.toString() })
    }

    @Test
    fun monthsWithoutRequestedDayAreSkipped() {
        val dates = LocalDate(2028, 1, 30)..LocalDate(2028, 3, 31)
        val recurrence = Recurrence(listOf(
            RecurrenceConditionGroup(listOf(RecurrenceCondition.Include(DateSelector.DaysOfMonth(setOf(31))))),
        ))
        val event = Event("Month end", "", listOf(EventRule.Recurring(dates, EventDaySchedule.AllDay, recurrence)))
        assertEquals(listOf(LocalDate(2028, 1, 31), dates.endInclusive), event.occurrences(dates).map { it.date })
    }

    @Test
    fun daylightSavingGapsAreSkippedAndOverlapsUseEarlierInstant() {
        val gap = LocalDate(2026, 3, 8)
        val overlap = LocalDate(2026, 11, 1)
        fun occurrence(date: LocalDate, time: LocalTime): List<EventOccurrence> {
            val schedule = EventDaySchedule.TimeSlots(listOf(DayTimeSlot(time, LocalTime(time.hour + 1, time.minute))))
            val event = Event("Clock change", "",
                listOf(EventRule.Once(date, schedule)), "America/New_York")
            return event.occurrences(date..date)
        }

        assertTrue(occurrence(gap, LocalTime(2, 30)).isEmpty())
        val earlier = occurrence(overlap, LocalTime(1, 30)).single() as EventOccurrence.Timed
        assertEquals(Instant.parse("2026-11-01T05:30:00Z"), earlier.start)
    }

    @Test
    fun malformedRulesAndSlotsAreRejected() {
        assertFailsWith<IllegalArgumentException> { Recurrence(emptyList()) }
        assertFailsWith<IllegalArgumentException> { RecurrenceConditionGroup(emptyList()) }
        assertFailsWith<IllegalArgumentException> { DateSelector.Every(0, Frequency.DAY) }
        assertFailsWith<IllegalArgumentException> { DayTimeSlot(LocalTime(23, 0), LocalTime(1, 0)) }
    }
}
