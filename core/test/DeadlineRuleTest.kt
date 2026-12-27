import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import top.xiyang6666.lite_todo_list.core.model.FieldValue
import kotlinx.datetime.LocalTime
import kotlinx.datetime.Month
import kotlinx.datetime.TimeZone
import kotlinx.serialization.json.Json
import top.xiyang6666.lite_todo_list.core.LiteTodoListCore
import top.xiyang6666.lite_todo_list.core.model.DeadlineResolution
import top.xiyang6666.lite_todo_list.core.model.DeadlineRule
import top.xiyang6666.lite_todo_list.core.model.Recurrence
import top.xiyang6666.lite_todo_list.core.model.Todo
import top.xiyang6666.lite_todo_list.core.model.TodoPublicationRule
import top.xiyang6666.lite_todo_list.core.model.TodoTemplate
import top.xiyang6666.lite_todo_list.core.model.TodoTemplateSource
import kotlin.test.assertFailsWith
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant

class DeadlineRuleTest {
    private val publishDate = LocalDate(2026, 12, 7)
    private val publication = TodoPublicationRule(publishDate..publishDate, Recurrence.Daily, setOf(LocalTime(9, 0)))
    private val shanghai = TimeZone.of("Asia/Shanghai")
    private val publishAt = Instant.parse("2026-12-07T01:00:00Z")

    @Test
    fun noDeadlineIsAValidPreviewAndPublishesManuallyAndAutomatically() {
        val template = TodoTemplate("Read", "", listOf(publication), shanghai.id, DeadlineRule.None)
        val restored = Json.decodeFromString<TodoTemplate>(Json.encodeToString(template))
        assertEquals(template, restored)
        val preview = restored.upcomingDeadlines(publishAt - 1.hours, 1).single()
        assertEquals(DeadlineResolution.Resolved(null), preview.resolution)

        val client = LiteTodoListCore(clock = object : Clock { override fun now() = publishAt })
        val id = client.saveTodoTemplate(restored)
        assertEquals(preview.resolution, client.publishTodoNow(id, client.todoTemplateHistories.single().item))
        val snapshot = client.calendarSnapshot(publishDate..publishDate, shanghai)
        assertEquals(2, snapshot.todos.size)
        assertTrue(snapshot.todos.all { it.publishAt == publishAt && it.deadline == null && !it.deadlineAtEndOfDay })
        val tomorrow = LocalDate(2026, 12, 8)
        assertTrue(client.calendarSnapshot(tomorrow..tomorrow, shanghai).todos.isEmpty())
    }

    @Test
    fun resolvesFlatRulesInTheTemplateTimeZone() {
        assertDeadline(DeadlineRule.Elapsed(8.hours), "2026-12-07T09:00:00Z", endsDay = false)
        assertDeadline(DeadlineRule.AfterDays(3), "2026-12-10T16:00:00Z")
        assertDeadline(DeadlineRule.WeekdayInWeek(2, DayOfWeek.FRIDAY), "2026-12-25T16:00:00Z")
        assertDeadline(DeadlineRule.DayInMonth(1, 20, LocalTime(18, 0)), "2027-01-20T10:00:00Z", endsDay = false)
        assertDeadline(DeadlineRule.NthWeekdayInMonth(0, 3, DayOfWeek.THURSDAY), "2026-12-17T16:00:00Z")
        assertDeadline(DeadlineRule.DayInYearMonth(1, Month.MARCH, 20, LocalTime(18, 0)),
            "2027-03-20T10:00:00Z", endsDay = false)
        assertDeadline(DeadlineRule.NthWeekdayInYearMonth(2, Month.MARCH, 2, DayOfWeek.MONDAY), "2028-03-13T16:00:00Z")
    }

    @Test
    fun reportsMissingDatesAndNeverMovesTheDeadlineToAnotherPeriod() {
        val february = Instant.parse("2027-02-01T01:00:00Z")
        assertEquals(DeadlineResolution.Failure.MISSING_DATE, DeadlineRule.DayInMonth(0, 31).resolve(february, shanghai))
        assertEquals(DeadlineResolution.Failure.MISSING_DATE,
            DeadlineRule.DayInYearMonth(1, Month.FEBRUARY, 29).resolve(publishAt, shanghai))
        assertDeadline(DeadlineRule.DayInYearMonth(2, Month.FEBRUARY, 29), "2028-02-29T16:00:00Z")
        assertEquals(DeadlineResolution.Failure.MISSING_DATE,
            DeadlineRule.NthWeekdayInMonth(0, 5, DayOfWeek.MONDAY).resolve(february, shanghai))
        assertEquals(DeadlineResolution.Failure.NOT_AFTER_PUBLICATION,
            DeadlineRule.AfterDays(0, LocalTime(9, 0)).resolve(publishAt, shanghai))
        assertEquals(DeadlineResolution.Failure.NOT_AFTER_PUBLICATION,
            DeadlineRule.WeekdayInWeek(0, DayOfWeek.MONDAY)
                .resolve(Instant.parse("2026-12-10T01:00:00Z"), shanghai))
        assertEquals(DeadlineResolution.Resolved(Instant.parse("2028-02-29T16:00:00Z"), true),
            DeadlineRule.DayInMonth(0, 29).resolve(Instant.parse("2028-02-01T01:00:00Z"), shanghai))

        val core = coreAt("2026-12-08T00:00:00Z", "2026-12-01T00:00:00Z") { client ->
            client.createTodoTemplate("Missing deadline", "", listOf(publication), DeadlineRule.DayInMonth(2, 31), shanghai)
        }
        assertTrue(core.publishedTodoOccurrences(publishDate..publishDate).isEmpty())
    }

    @Test
    fun handlesDayEndAndLocalCutoffsAcrossDaylightSavingChanges() {
        val zone = TimeZone.of("America/New_York")
        val spring = Instant.parse("2026-03-07T14:00:00Z")
        assertEquals(DeadlineResolution.Failure.UNAVAILABLE_LOCAL_TIME,
            DeadlineRule.AfterDays(1, LocalTime(2, 30)).resolve(spring, zone))
        assertEquals(DeadlineResolution.Resolved(Instant.parse("2026-03-09T04:00:00Z"), true),
            DeadlineRule.AfterDays(1).resolve(spring, zone))
        val autumn = Instant.parse("2026-10-31T14:00:00Z")
        assertEquals(DeadlineResolution.Resolved(Instant.parse("2026-11-01T05:30:00Z")),
            DeadlineRule.AfterDays(1, LocalTime(1, 30)).resolve(autumn, zone))
    }

    @Test
    fun roundTripsElapsedAndCalendarRulesThroughTheSameField() {
        val template = TodoTemplate("Report", "", listOf(publication), shanghai.id, DeadlineRule.Elapsed(8.hours))
        val elapsed = Json.encodeToString(template)
        assertTrue("\"deadlineRule\":{\"type\":\"elapsed\"" in elapsed)
        assertEquals(template, Json.decodeFromString<TodoTemplate>(elapsed))
        val calendar = template.copy(deadlineRule = DeadlineRule.NthWeekdayInYearMonth(2, Month.MARCH, 2, DayOfWeek.MONDAY))
        val encoded = Json.encodeToString(calendar)
        assertTrue("\"deadlineRule\":{\"type\":\"nthWeekdayInYearMonth\"" in encoded)
        assertEquals(calendar, Json.decodeFromString<TodoTemplate>(encoded))
        val yearDate = template.copy(deadlineRule = DeadlineRule.DayInYearMonth(1, Month.MARCH, 20))
        val yearDateJson = Json.encodeToString(yearDate)
        assertTrue("\"deadlineRule\":{\"type\":\"dayInYearMonth\"" in yearDateJson)
        assertEquals(yearDate, Json.decodeFromString<TodoTemplate>(yearDateJson))
    }

    @Test
    fun snapshotsFindOlderPublicationsUsingTheBoundedDeadlineDateWindow() {
        val cases = listOf(
            DeadlineRule.AfterDays(3) to "2026-12-10",
            DeadlineRule.WeekdayInWeek(2, DayOfWeek.FRIDAY) to "2026-12-25",
            DeadlineRule.DayInMonth(1, 20, LocalTime(18, 0)) to "2027-01-20",
            DeadlineRule.NthWeekdayInMonth(0, 3, DayOfWeek.THURSDAY) to "2026-12-17",
            DeadlineRule.DayInYearMonth(2, Month.FEBRUARY, 29) to "2028-02-29",
            DeadlineRule.NthWeekdayInYearMonth(2, Month.MARCH, 2, DayOfWeek.MONDAY) to "2028-03-13",
        )
        for ((rule, text) in cases) {
            val core = coreAt("2026-12-08T00:00:00Z", "2026-12-01T00:00:00Z") { client ->
                client.createTodoTemplate("Report", "", listOf(publication), rule, shanghai)
            }
            val date = LocalDate.parse(text)
            val snapshot = core.calendarSnapshot(date..date, shanghai)
            assertEquals(publishAt, snapshot.todos.single().publishAt, rule.toString())
            assertEquals(rule.cutoffTime == null, snapshot.todos.single().deadlineAtEndOfDay)
        }
    }

    @Test
    fun templateEditsKeepTheOriginalDeadlinesOfEarlierPublications() {
        var now = Instant.parse("2026-12-01T00:00:00Z")
        val client = LiteTodoListCore(clock = object : Clock { override fun now() = now })
        val lastDate = LocalDate(2026, 12, 8)
        val range = publishDate..lastDate
        val original = TodoTemplate("Report", "", listOf(publication.copy(dateRange = FieldValue.Literal(range))), shanghai.id,
            DeadlineRule.Elapsed(8.hours))
        val id = client.saveTodoTemplate(original)
        now = Instant.parse("2026-12-07T10:00:00Z")
        client.saveTodoTemplate(original.copy(deadlineRule = DeadlineRule.AfterDays(2)), id)
        now = Instant.parse("2026-12-09T00:00:00Z")

        val results = client.publishedTodoOccurrences(range)
        assertEquals(listOf("2026-12-07T09:00:00Z", "2026-12-10T16:00:00Z"),
            results.map { it.todo.deadline.toString() })
        assertEquals(listOf(false, true), results.map { it.todo.deadlineAtEndOfDay })
    }

    @Test
    fun previewsTheNextDistinctAttemptsInOrderIncludingInvalidDeadlines() {
        val nearby = publishDate..LocalDate(2026, 12, 8)
        val later = LocalDate(2027, 12, 7)
        val rule = publication.copy(dateRange = FieldValue.Literal(nearby), times = linkedSetOf(LocalTime(18, 0), LocalTime(9, 0)))
        val distant = publication.copy(dateRange = FieldValue.Literal(later..later))
        val template = TodoTemplate("Report", "", listOf(distant, rule, rule), "UTC",
            DeadlineRule.WeekdayInWeek(0, DayOfWeek.MONDAY, LocalTime(20, 0)))
        val previews = template.upcomingDeadlines(Instant.parse("2026-12-07T09:00:00Z"), limit = 3)

        assertEquals(listOf("2026-12-07T18:00:00Z", "2026-12-08T09:00:00Z", "2026-12-08T18:00:00Z"),
            previews.map { it.publishAt.toString() })
        assertEquals(DeadlineResolution.Resolved(Instant.parse("2026-12-07T20:00:00Z")), previews[0].resolution)
        assertEquals(DeadlineResolution.Failure.NOT_AFTER_PUBLICATION, previews[1].resolution)
        assertEquals(DeadlineResolution.Failure.NOT_AFTER_PUBLICATION, previews[2].resolution)
        val next = template.upcomingDeadlines(previews[2].publishAt, limit = 5)
        assertEquals(Instant.parse("2027-12-07T09:00:00Z"), next.single().publishAt)
        assertTrue(template.upcomingDeadlines(next.single().publishAt, limit = 5).isEmpty())
    }

    @Test
    fun automaticPublicationStartsAtTheExactCreationInstantAndManualPublicationIsIndependent() {
        val client = LiteTodoListCore(clock = object : Clock { override fun now() = publishAt })
        val range = LocalDate(2026, 12, 6)..publishDate
        val rule = TodoPublicationRule(range, Recurrence.Daily, setOf(LocalTime(8, 0), LocalTime(9, 0), LocalTime(10, 0)))
        client.createTodoTemplate("报告", "每日", listOf(rule), DeadlineRule.Elapsed(2.hours), shanghai)
        val entry = client.todoTemplateHistories.single()
        client.publishTodoNow(entry.meta.id, entry.item)
        assertEquals(publishAt + 2.hours, client.todoList.single().item.deadline)
        val restored = Json.decodeFromString<Todo>(Json.encodeToString(client.todoList.single().item))
        assertEquals(TodoTemplateSource(entry.meta.id, "报告"), restored.immediateSource)
        assertEquals(null, client.publishedTodoOccurrences(range).single().todo.immediateSource)
        assertEquals(listOf(publishAt), client.publishedTodoOccurrences(range).map { it.id.publishAt })
        assertEquals(listOf(publishAt + 1.hours), client.scheduledTodoOccurrences(range).map { it.id.publishAt })
        assertEquals(entry, client.todoTemplateHistories.single())
    }

    @Test
    fun rejectsExpiredDeadlineStoppedAndStaleTemplatesWithoutCreatingTodos() {
        val client = LiteTodoListCore(clock = object : Clock { override fun now() = publishAt + 1.hours })
        val id = client.createTodoTemplate("报告", "", listOf(publication), DeadlineRule.AfterDays(0, LocalTime(9, 30)), shanghai)
        val history = client.todoTemplateHistories.single().item
        assertEquals(DeadlineResolution.Failure.NOT_AFTER_PUBLICATION, client.publishTodoNow(id, history))
        client.saveTodoTemplate(history.current!!.copy(deadlineRule = DeadlineRule.Elapsed(2.hours)), id)
        val active = client.todoTemplateHistories.single().item
        client.stopTodoTemplate(id)
        assertFailsWith<IllegalArgumentException> { client.publishTodoNow(id, active) }
        assertFailsWith<IllegalArgumentException> { client.publishTodoNow(id, client.todoTemplateHistories.single().item) }
        assertTrue(client.todoList.isEmpty())
    }

    private fun assertDeadline(rule: DeadlineRule, instant: String, endsDay: Boolean = true) {
        assertEquals(DeadlineResolution.Resolved(Instant.parse(instant), endsDay), rule.resolve(publishAt, shanghai))
    }

    private fun coreAt(now: String, creation: String, setup: (LiteTodoListCore) -> Unit): LiteTodoListCore {
        var instant = Instant.parse(creation)
        val client = LiteTodoListCore(clock = object : Clock { override fun now() = instant })
        setup(client)
        instant = Instant.parse(now)
        return client
    }
}
