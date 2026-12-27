package top.xiyang6666.lite_todo_list.android.ui.editor

import androidx.compose.runtime.saveable.SaverScope
import kotlinx.datetime.LocalDate
import kotlinx.serialization.json.Json
import top.xiyang6666.lite_todo_list.core.model.*
import top.xiyang6666.lite_todo_list.core.record.EventResolver
import top.xiyang6666.lite_todo_list.core.record.SharedDateRange
import top.xiyang6666.lite_todo_list.core.record.SharedRecurrence
import top.xiyang6666.lite_todo_list.core.record.SharedTimeSlot
import kotlin.test.*
import kotlin.uuid.Uuid

class SlotDraftTest {
    private val id = Uuid.random()
    private val lesson = SharedTimeSlot("下午课程", eventTimeSlot("14:00", "15:30"))
    private val linked = TimeChoice(id, lesson)
    private val copied = linked.copy(id = null)
    private val first = PickerTarget.ReplaceSlot(0)
    private val initial = listOf<SlotDraft>(SlotDraft.Literal())

    @Test
    fun replaceAfterLinkingDatesKeepsOnlyTheChosenReferenceAcrossRestoration() {
        val range = Uuid.random()
        val recurrence = Uuid.random()
        val day = LocalDate(2026, 12, 12)
        val target = Json.decodeFromString<PickerTarget>(Json.encodeToString<PickerTarget>(first))
        val slots = initial.applySlots(assertIs<PickerTarget.ReplaceSlot>(target), listOf(linked))
        val encoded = with(SlotDraftSaver) { requireNotNull(SaverScope { true }.save(slots)) }
        assertFalse(encoded.contains("09:00"))
        assertFalse(encoded.contains("14:00"))
        val restored = requireNotNull(SlotDraftSaver.restore(encoded))
        val schedule = restored.toSchedule()
        assertEquals(listOf<FieldValue<DayTimeSlot>>(FieldValue.Reference(id)), schedule.slots)
        val rule = EventRule.Recurring(FieldValue.Reference(range), schedule, FieldValue.Reference(recurrence))
        val event = Event("课程", "", listOf(rule), "Asia/Shanghai")
        val saved = Json.decodeFromString<Event>(Json.encodeToString(event)).rules.single()
        assertEquals(rule, saved)
        val shared = mapOf(range to SharedDateRange("学期", day..day), recurrence to SharedRecurrence("每日", Recurrence.Daily))
        assertNull(EventResolver(shared).resolve(saved))
        assertEquals(slots, schedule.slots.map { SlotDraft.from(it) })
        for (time in listOf(lesson, lesson.copy(value = eventTimeSlot("16:00", "17:30")))) {
            val resolver = EventResolver(shared + (id to time))
            assertEquals(listOf(time.value), resolver.resolve(saved)?.slots)
            assertEquals(1, event.occurrences(day..day, resolver).size)
        }
    }

    @Test
    fun appendReplaceCopyAndCancelPreserveOtherRows() {
        val edited = SlotDraft.Literal("11:30", "12:30")
        val rows = initial.replaceSlot(0, edited)
        val replaced = rows.applySlots(first, listOf(linked))
        assertEquals(listOf<SlotDraft>(SlotDraft.Reference(id)), replaced)
        assertEquals(rows, rows.applySlots(PickerTarget.AppendSlots, emptyList()))
        val appended = rows.applySlots(PickerTarget.AppendSlots, listOf(copied, linked))
        assertEquals(listOf(edited, SlotDraft.Literal(lesson.value), SlotDraft.Reference(id)), appended)
        assertEquals(appended, appended.applySlots(first, emptyList()))
        val detached = appended.applySlots(PickerTarget.ReplaceSlot(2), listOf(copied))
        assertEquals(listOf<SlotDraft>(edited, SlotDraft.Literal(lesson.value), SlotDraft.Literal(lesson.value)), detached)
        assertFailsWith<IllegalArgumentException> { rows.applySlots(first, listOf(linked, copied)) }
    }

    @Test
    fun endOfDaySurvivesReopeningAcrossYearAndDaylightSavingBoundaries() {
        val slot = SlotDraft.Literal("00:00", "24:00")
        val saved = Json.decodeFromString<DayTimeSlot>(Json.encodeToString(slot.value()))
        assertEquals(slot, SlotDraft.Literal(saved))
        for ((day, end) in listOf(
            "2026-03-08" to "2026-03-09T04:00:00Z",
            "2026-11-01" to "2026-11-02T05:00:00Z",
            "2026-12-31" to "2027-01-01T05:00:00Z",
        )) {
            val date = LocalDate.parse(day)
            val rule = EventRule.Once(date, listOf(SlotDraft.Literal(saved)).toSchedule())
            val event = Event("课程", "", listOf(rule), "America/New_York")
            val actual = event.occurrences(date..date).single() as EventOccurrence.Timed
            assertEquals(kotlin.time.Instant.parse(end), actual.endExclusive)
        }
    }

    @Test
    fun handEnteredTimesKeepPrecisionAndValidateBeforeSubmission() {
        val value = eventTimeSlot("23:45:12.125", "24:00")
        val draft = SlotDraft.Literal(value)
        assertEquals("24:00", draft.end)
        assertEquals(value, draft.value())
        assertFailsWith<IllegalArgumentException> {
            listOf(SlotDraft.Literal("11:00", "10:00")).toSchedule()
        }
    }
}
