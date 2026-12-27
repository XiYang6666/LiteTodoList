import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.serialization.json.Json
import top.xiyang6666.lite_todo_list.core.model.*
import top.xiyang6666.lite_todo_list.core.model.RecurrenceCondition.Exclude
import top.xiyang6666.lite_todo_list.core.model.RecurrenceCondition.Include
import top.xiyang6666.lite_todo_list.core.record.EventResolver
import top.xiyang6666.lite_todo_list.core.record.SharedDateRange
import top.xiyang6666.lite_todo_list.core.record.SharedRecurrence
import top.xiyang6666.lite_todo_list.core.record.references
import kotlin.test.*
import kotlin.uuid.Uuid

class ReferenceAdjustmentTest {
    private val rangeId = Uuid.random()
    private val repeatId = Uuid.random()
    private fun day(n: Int) = LocalDate(2026, 12, n)
    private fun group(vararg conditions: RecurrenceCondition) = RecurrenceConditionGroup(conditions.toList())
    private val base = Recurrence(listOf(
        group(Include(DateSelector.Every(3, Frequency.DAY))),
        group(Include(DateSelector.Dates(setOf(day(8), day(9))))),
    ))
    private val resolver = EventResolver(mapOf(
        rangeId to SharedDateRange("日期", day(1)..day(31)),
        repeatId to SharedRecurrence("重复", base),
    ))
    private val dates = FieldValue.Reference(rangeId, Adjustment.DateRange(day(5), day(10)))
    private val repeat = FieldValue.Reference(repeatId, Adjustment.Repeat(Recurrence(listOf(
        group(Include(DateSelector.Base), Exclude(DateSelector.Dates(setOf(day(7), day(9))))),
        group(Include(DateSelector.Dates(setOf(day(4), day(6), day(10), day(11))))),
    ))))

    @Test
    fun matchesSharedGroupsWithOriginalAnchorAndBoundsAcrossWire() {
        val rule = EventRule.Recurring(dates, EventDaySchedule.AllDay, repeat)
        val restored = Json.decodeFromString<EventRule>(Json.encodeToString<EventRule>(rule))
        assertEquals(rule, restored)
        val event = Event("课程", "", listOf(restored))
        assertTrue(event.references(rangeId) && event.references(repeatId))
        val expected = listOf(day(6), day(8), day(10))
        assertEquals(expected, event.occurrences(day(1)..day(31), resolver).map { it.date })
        val template = resolver.snapshot(TodoPublicationRule(dates, repeat, setOf(LocalTime(8, 0))))!!
        assertEquals(base, template.linkedRepeat)
        assertEquals(day(1)..day(31), template.linkedDates)
        assertEquals(expected, template.publications(day(1)..day(31), TimeZone.UTC).map { it.first }.toList())
        assertTrue(template.copy(linkedDates = day(12)..day(31)).publications(day(1)..day(31), TimeZone.UTC).none())
    }

    @Test
    fun copyingBoundedSharedDatesKeepsTheOriginalIntervalAfterRoundTrip() {
        val adjusted = FieldValue.Reference(rangeId, Adjustment.DateRange(day(2), day(10)))
        val original = EventRule.Recurring(adjusted, EventDaySchedule.AllDay, FieldValue.Literal(base))
        val copied = resolver.resolve(original)!!.literal()
        val restored = Json.decodeFromString<EventRule>(Json.encodeToString<EventRule>(copied))
        val window = day(1)..day(12)
        val expected = Event("课程", "", listOf(original)).occurrences(window, resolver)
        assertEquals(listOf(day(4), day(7), day(8), day(9), day(10)), expected.map { it.date })
        assertEquals(expected, Event("副本", "", listOf(restored)).occurrences(window))

        val publication = resolver.snapshot(TodoPublicationRule(adjusted, FieldValue.Literal(base), setOf(LocalTime(9, 0))))!!
        val detached = Json.decodeFromString<TodoPublicationRule>(Json.encodeToString(publication.literal()))
        assertEquals(expected.map { it.date }, detached.publications(window, TimeZone.UTC).map { it.first }.toList())
        assertEquals(detached, detached.literal())
        assertEquals(day(1), detached.anchor)
    }

    @Test
    fun rejectsWrongAdjustmentAndStandaloneBase() {
        val encoded = Json.encodeToString<FieldValue<Recurrence>>(repeat)
        assertFailsWith<IllegalArgumentException> { Json.decodeFromString<FieldValue<DayTimeSlot>>(encoded) }
        val invalid = Recurrence(listOf(group(Include(DateSelector.Base))))
        assertFailsWith<IllegalArgumentException> { SharedRecurrence("无效", invalid) }
        assertFailsWith<IllegalArgumentException> { EventRule.Recurring(day(1)..day(2), EventDaySchedule.AllDay, invalid) }
    }
}
