package top.xiyang6666.lite_todo_list.android.ui.editor

import top.xiyang6666.lite_todo_list.core.model.FieldValue
import top.xiyang6666.lite_todo_list.core.record.EventResolver
import top.xiyang6666.lite_todo_list.core.record.SharedDateRange
import top.xiyang6666.lite_todo_list.core.record.SharedRecurrence
import top.xiyang6666.lite_todo_list.core.record.SharedTimeSlot
import top.xiyang6666.lite_todo_list.android.calendar.CalendarMode
import top.xiyang6666.lite_todo_list.android.ui.components.DayMark
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import top.xiyang6666.lite_todo_list.android.agenda.HomeFilters
import top.xiyang6666.lite_todo_list.android.agenda.HomeRange
import top.xiyang6666.lite_todo_list.android.agenda.RangeOption
import top.xiyang6666.lite_todo_list.android.agenda.agenda
import top.xiyang6666.lite_todo_list.android.agenda.eventsOn
import top.xiyang6666.lite_todo_list.android.calendar.CalendarSelection
import top.xiyang6666.lite_todo_list.android.calendar.END_OF_DAY_TIME
import top.xiyang6666.lite_todo_list.android.ui.components.dateRange
import top.xiyang6666.lite_todo_list.android.ui.components.dialTime
import top.xiyang6666.lite_todo_list.android.ui.components.timeLabel
import top.xiyang6666.lite_todo_list.android.ui.agenda.editBaseline
import top.xiyang6666.lite_todo_list.core.RecordEdit
import top.xiyang6666.lite_todo_list.core.EditResult
import top.xiyang6666.lite_todo_list.core.LiteTodoListCore
import top.xiyang6666.lite_todo_list.core.model.Event
import top.xiyang6666.lite_todo_list.core.model.EventDaySchedule
import top.xiyang6666.lite_todo_list.core.model.EventRule
import top.xiyang6666.lite_todo_list.core.model.EventPatch
import top.xiyang6666.lite_todo_list.core.model.originalTimes
import top.xiyang6666.lite_todo_list.core.model.inactivePatches
import top.xiyang6666.lite_todo_list.core.model.DeadlineRule
import top.xiyang6666.lite_todo_list.core.model.TodoTemplate
import top.xiyang6666.lite_todo_list.core.model.TodoPublicationRule
import top.xiyang6666.lite_todo_list.core.model.Recurrence
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

class EventEditorTest {
    @Test
    fun batchChangesSpanMonthsAndKeepUnrelatedExceptions() {
        val first = EventPatch(LocalDate(2026, 12, 31))
        val last = EventPatch(LocalDate(2027, 1, 1))
        val extra = EventPatch(LocalDate(2027, 1, 2))
        val event = Event("课程", "", listOf(EventRule.Recurring(first.date..last.date,
            EventDaySchedule.AllDay, Recurrence.Daily)), TimeZone.UTC.id,
            exclusions = setOf(first), additions = setOf(extra))
        val source = EventResolver().resolve(event)
        val initial = PatchDraft(event)
        fun mark(patch: EventPatch, draft: PatchDraft) =
            draft.dayMark(patch.date, source.originalTimes(patch.date), initial)
        assertEquals(DayMark.CANCELLED, mark(first, initial))
        assertEquals(DayMark.AVAILABLE, mark(last, initial))
        assertEquals(DayMark.AVAILABLE, mark(extra, initial))
        val changed = initial.setExcluded(setOf(first), false).setExcluded(setOf(last), true)
        assertEquals(DayMark.CHANGED, mark(first, changed))
        assertEquals(DayMark.CHANGED, mark(last, changed))
        assertEquals(PatchDraft(setOf(last), setOf(extra)), changed)
    }

    @Test
    fun cleanupOnlyRemovesUnmatchedExclusionsAndOverlappingAdditionsFromDraft() {
        val first = EventPatch(LocalDate(2026, 12, 14))
        val last = EventPatch(LocalDate(2026, 12, 15))
        val stale = EventPatch(LocalDate(2026, 12, 13))
        val extra = EventPatch(LocalDate(2026, 12, 16))
        val event = Event("课程", "", listOf(EventRule.Recurring(first.date..last.date,
            EventDaySchedule.AllDay, Recurrence.Daily)), TimeZone.UTC.id,
            exclusions = setOf(first, stale), additions = setOf(last, extra))
        val draft = Json.decodeFromString<PatchDraft>(Json.encodeToString(PatchDraft(event)))
        val cleaned = draft.remove(EventResolver().resolve(event).inactivePatches())
        assertEquals(PatchDraft(setOf(first), setOf(extra)), cleaned)
        assertEquals(PatchDraft(event), draft)
    }

    @Test
    fun templatesOfferOnlyDatesAndRepeatAsCopiesAndCountActiveLinksOnce() {
        val now = Instant.parse("2026-12-13T12:00:00Z")
        val core = LiteTodoListCore(clock = object : kotlin.time.Clock { override fun now() = now })
        val date = LocalDate(2026, 12, 14)
        val range = core.saveSharedTime(SharedDateRange("学期", date..date))
        val repeat = core.saveSharedTime(SharedRecurrence("每日", Recurrence.Daily))
        val rule = TodoPublicationRule(FieldValue.Reference(range), FieldValue.Reference(repeat), setOf(LocalTime(8, 0)))
        val id = core.saveTodoTemplate(TodoTemplate("上课", "", listOf(rule, rule), "UTC", DeadlineRule.Elapsed(30.minutes)))
        fun agenda() = core.agenda(HomeFilters(), CalendarSelection(), now, TimeZone.UTC)
        val active = agenda()
        assertEquals(LinkCounts(0, 1), active.linkCounts(range))
        assertEquals("已关联 1 个待办模板", active.linkCounts(repeat).label)
        assertTrue(active.choices(TimeKind.SLOT, TimeSource.TEMPLATES).isEmpty())
        for (kind in listOf(TimeKind.DATES, TimeKind.REPEAT)) {
            val choices = active.choices(kind, TimeSource.TEMPLATES)
            assertEquals(2, choices.size)
            assertTrue(choices.all { it.id == null && it.time.kind == kind })
        }
        core.stopTodoTemplate(id)
        assertEquals("未关联", agenda().linkCounts(range).label)
        assertTrue(agenda().choices(TimeKind.DATES, TimeSource.TEMPLATES).isEmpty())
    }

    @Test
    fun newRulesStartOnceAndKeepBothDatesAcrossSwitchesAndRestoration() {
        val today = LocalDate(2026, 12, 13)
        val tomorrow = LocalDate(2026, 12, 14)
        val initial = RuleDatesDraft.initial(null, EventResolver(), today)
        assertEquals(false, initial.recurring)
        assertEquals(today, initial.date)
        val repeat = initial.copy(date = tomorrow).selectRecurring()
        assertEquals(tomorrow.toString(), repeat.from)
        assertEquals(repeat.from, repeat.through)
        val changed = repeat.copy(from = today.toString())
        val once = changed.selectOnce(today)
        assertEquals(tomorrow, once.date)
        val restored = Json.decodeFromString<RuleDatesDraft>(Json.encodeToString(once))
        assertEquals(changed, restored.selectRecurring())
        val range = kotlin.uuid.Uuid.random()
        val linked = EventRule.Recurring(FieldValue.Reference(range), EventDaySchedule.AllDay, FieldValue.Literal(Recurrence.Daily))
        val resolver = EventResolver(mapOf(range to SharedDateRange("学期", tomorrow..tomorrow)))
        val edited = RuleDatesDraft.initial(linked, resolver, today)
        assertTrue(edited.recurring)
        assertEquals(tomorrow.toString(), edited.from)
        assertEquals(tomorrow, edited.selectOnce(tomorrow).date)
    }

    @Test
    fun onceOffersOnlySlotsAndIgnoresHiddenCopyOptions() {
        val today = LocalDate(2026, 12, 13)
        val tomorrow = LocalDate(2026, 12, 14)
        val slots = EventDaySchedule.TimeSlots(listOf(eventTimeSlot("09:00", "10:00")))
        val once = EventRule.Once(tomorrow, slots)
        assertEquals("2026年12月14日", once.dateSummary(EventResolver()))
        assertNull(once.copySelection(today, dates = false, slots = false, repeat = true))
        assertEquals(EventRule.Once(today, slots), once.copySelection(today, false, true, true))
        assertEquals(EventRule.Once(tomorrow), once.copySelection(today, true, false, false))
        val recurring = EventRule.Recurring(tomorrow..tomorrow, slots, Recurrence.Daily)
        assertEquals(EventRule.Recurring(today..today, EventDaySchedule.AllDay, Recurrence.Daily),
            recurring.copySelection(today, false, false, true))
        val core = LiteTodoListCore()
        core.saveEvent(Event("会议", "", listOf(once), "UTC"))
        val agenda = core.agenda(HomeFilters(), CalendarSelection(), Instant.parse("2026-12-13T12:00:00Z"), TimeZone.UTC)
        assertEquals(1, agenda.choices(TimeKind.SLOT, TimeSource.EVENTS).size)
        assertTrue(agenda.choices(TimeKind.DATES, TimeSource.EVENTS).isEmpty())
        assertTrue(agenda.choices(TimeKind.REPEAT, TimeSource.EVENTS).isEmpty())
    }

    @Test
    fun savingPrefilledSlotCreatesIndependentSharedTimeAndKeepsEditProtection() {
        val core = LiteTodoListCore()
        val seed = SharedTimeSlot("时段", eventTimeSlot("09:00", "10:00"))
        val named = seed.copy(name = "上午")
        val result = core.saveEdited(null, editBaseline(null, seed), RecordEdit.Time(named)) as EditResult.Saved
        val copy = core.saveEdited(null, editBaseline(null, named), RecordEdit.Time(named)) as EditResult.Saved
        assertTrue(copy.id != result.id)
        core.archiveSharedTime(result.id, true)
        assertTrue(core.saveEdited(result.id, editBaseline(result.id, named), RecordEdit.Time(seed)) is EditResult.Changed)
        assertEquals(named, core.sharedTimes[copy.id])
    }

    @Test
    fun mixedSlotsKeepTheirOwnNamesPrecisionAndMissingReferences() {
        val id = kotlin.uuid.Uuid.random()
        val missing = kotlin.uuid.Uuid.random()
        val wrong = kotlin.uuid.Uuid.random()
        val resolver = EventResolver(mapOf(
            id to SharedTimeSlot("晚课", eventTimeSlot("23:30:17.125", "24:00")),
            wrong to SharedRecurrence("其他类型", Recurrence.Daily),
        ))
        val day = LocalDate(2026, 12, 14)
        val slots = EventDaySchedule.TimeSlots(listOf(
            FieldValue.Reference(id), FieldValue.Literal(eventTimeSlot("09:00", "10:00")),
            FieldValue.Reference(missing), FieldValue.Reference(wrong), FieldValue.Reference(id),
        ))
        val rule = EventRule.Once(day, slots)
        assertEquals("23:30:17.125–24:00 · 关联 晚课、09:00–10:00、关联时段不可用、关联时段不可用、23:30:17.125–24:00 · 关联 晚课",
            rule.timeSummary(resolver))
        assertEquals("全天", rule.copy(daySchedule = EventDaySchedule.AllDay).timeSummary(resolver))
    }

    @Test
    fun timeFieldsStackWhenThereIsNotEnoughSpaceForBothValues() {
        assertTrue(!stackTimeFields(228f, 1f, "08:00", "09:00"))
        assertTrue(stackTimeFields(188f, 1f, "08:00", "09:00"))
        assertTrue(stackTimeFields(252f, 1.4f, "08:00", "09:00"))
        assertTrue(stackTimeFields(272f, 2f, "08:00", "09:00"))
        assertTrue(stackTimeFields(272f, 1f, "23:30:17.125", "24:00"))
    }

    @Test
    fun searchingSlotsKeepsOriginalPositionsAcrossQueriesAndDuplicateNames() {
        val choices = listOf("Morning", "Evening", "Evening").map {
            TimeChoice(null, SharedTimeSlot(it, eventTimeSlot("09:00", "10:00")))
        }
        assertEquals(listOf(1, 2), choices.matchingIndices(" EVEN "))
        assertEquals(listOf(0), choices.matchingIndices("morning"))
        assertTrue(choices.matchingIndices("noon").isEmpty())
        assertEquals(listOf(0, 1, 2), choices.matchingIndices(""))
        val evening = choices.matchingIndices("even").last()
        val morning = choices.matchingIndices("morning").single()
        val selected = intArrayOf(evening).toggleChoice(morning, multiple = true)
        assertEquals(listOf(2, 0), selected.toList())
        assertEquals(listOf(0), selected.toggleChoice(evening, multiple = true).toList())
        assertEquals(listOf(0), intArrayOf(evening).toggleChoice(morning, multiple = false).toList())
    }

    @Test
    fun detachedIntervalAnchorSurvivesEditingUntilUserChangesTheStart() {
        val start = LocalDate(2026, 12, 30)
        val from = LocalDate(2026, 12, 31)
        val dates = from..LocalDate(2027, 1, 3)
        val draft = RuleDatesDraft.initial(null, EventResolver(), start).selectRecurring().withDates(dates, start)
        val restored = Json.decodeFromString<RuleDatesDraft>(Json.encodeToString(draft))
        assertEquals(start, restored.withStart(from.toString()).intervalAnchor)
        assertNull(restored.withStart("2027-01-01").intervalAnchor)
        assertNull(restored.withDates(dates).intervalAnchor)
        val rule = EventRule.Recurring(FieldValue.Literal(dates), EventDaySchedule.AllDay,
            FieldValue.Literal(Recurrence.Daily), restored.intervalAnchor)
        assertEquals(start, RuleDatesDraft.initial(rule, EventResolver(), start).intervalAnchor)
        assertEquals(rule, rule.copySelection(start, true, true, true))
        assertNull((rule.copySelection(start, false, true, true) as EventRule.Recurring).intervalAnchor)
        assertNull((rule.copySelection(start, true, true, false) as EventRule.Recurring).intervalAnchor)
    }

    @Test
    fun sharedChoicesAndEventCopiesFollowDifferentUpdates() {
        val core = LiteTodoListCore()
        val day = LocalDate(2026, 12, 14)
        val tomorrow = LocalDate(2026, 12, 15)
        val now = Instant.parse("2026-12-14T00:00:00Z")
        fun refresh(mode: CalendarMode) = core.agenda(HomeFilters(), CalendarSelection(day, mode), now, TimeZone.UTC)
        val range = core.saveSharedTime(SharedDateRange("Term", day..day))
        val slot = core.saveSharedTime(SharedTimeSlot("Lesson", eventTimeSlot("09:00", "10:00")))
        val repeat = core.saveSharedTime(SharedRecurrence("Daily", Recurrence.Daily))
        val schedule = EventDaySchedule.TimeSlots(listOf(FieldValue.Reference(slot),
            FieldValue.Literal(eventTimeSlot("12:00", "13:00"))))
        val rule = EventRule.Recurring(FieldValue.Reference(range), schedule, FieldValue.Reference(repeat))
        core.saveEvent(Event("Class", "", listOf(rule), "UTC"))
        val initial = refresh(CalendarMode.WEEK)
        assertEquals(2, initial.todayEvents.size)
        assertEquals(slot, initial.choices(TimeKind.SLOT, TimeSource.LIBRARY).single().id)
        assertEquals(listOf(null, null), initial.choices(TimeKind.SLOT, TimeSource.EVENTS).map { it.id })
        val copy = initial.resolver.resolve(rule)!!.literal()
        core.saveEvent(Event("Copy", "", listOf(copy), "UTC"))
        core.saveSharedTime(SharedDateRange("Term", tomorrow..tomorrow), range)
        core.saveSharedTime(SharedTimeSlot("Lesson", eventTimeSlot("14:00", "15:00")), slot)
        core.archiveSharedTime(slot, true)
        for (mode in listOf(CalendarMode.WEEK, CalendarMode.MONTH)) {
            val updated = refresh(mode)
            assertTrue(updated.choices(TimeKind.SLOT, TimeSource.LIBRARY).isEmpty())
            assertEquals(4, updated.choices(TimeKind.SLOT, TimeSource.EVENTS).size)
            assertEquals(listOf("Copy", "Copy"), updated.todayEvents.map { it.title })
            assertEquals(listOf("Class", "Class"), updated.eventsOn(tomorrow).map { it.title })
            assertEquals("14:00–15:00 · 关联 Lesson（已归档）、12:00–13:00", rule.timeSummary(updated.resolver))
            assertEquals("09:00–10:00、12:00–13:00", copy.timeSummary(updated.resolver))
        }
    }

    @Test
    fun pickerKeepsPreciseTimeWhenItsHourAndMinuteHaveNotChanged() {
        val precise = LocalTime.parse("23:30:17.125")
        assertEquals(precise, dialTime(precise, 23, 30))
        assertEquals(LocalTime(23, 31), dialTime(precise, 23, 31))
        assertEquals("24:00", eventTimeSlot(precise.toString(), END_OF_DAY_TIME).endLabel())
        assertFailsWith<IllegalArgumentException> { eventTimeSlot(precise.toString(), "00:00") }
    }

    @Test
    fun publicationTimesCanBeAddedAndReplacedWithoutMergingDuplicates() {
        val morning = LocalTime.parse("09:00:30")
        val evening = LocalTime(18, 0)
        val noon = LocalTime(12, 0)
        val both = setOf(morning, evening)
        assertEquals(both, replacePublicationTime(setOf(morning), null, evening))
        assertEquals(both, replacePublicationTime(both, morning, morning))
        assertNull(replacePublicationTime(both, null, evening))
        assertNull(replacePublicationTime(both, morning, evening))
        assertEquals(setOf(morning, noon), replacePublicationTime(both, evening, noon))
        assertEquals(listOf(noon, evening), replacePublicationTime(linkedSetOf(morning, evening), morning, noon)?.toList())
    }

    @Test
    fun dateRangeAcceptsSameDayAndYearBoundaries() {
        val start = LocalDate(2026, 12, 31)
        val end = LocalDate(2027, 1, 1)
        assertEquals(start..start, dateRange(start.toString(), start.toString()))
        assertEquals(start..end, dateRange(start.toString(), end.toString()))
        assertNull(dateRange(end.toString(), start.toString()))
    }

    @Test
    fun eventTimeSlotsRoundTripMidnightAndPreserveSeconds() {
        val midnight = eventTimeSlot("23:30", "24:00")
        assertNull(midnight.end)
        assertEquals("24:00", midnight.endLabel())
        val seconds = eventTimeSlot("09:30:15", "10:45:30")
        assertEquals(LocalTime(9, 30, 15), seconds.start)
        assertEquals("10:45:30", seconds.endLabel())
        val schedule = EventDaySchedule.TimeSlots(slots = listOf(midnight, seconds))
        val encoded = Json.encodeToString(schedule)
        assertEquals(setOf("slots"), Json.parseToJsonElement(encoded).jsonObject.keys)
        assertEquals(schedule, Json.decodeFromString<EventDaySchedule.TimeSlots>(encoded))
        assertFailsWith<IllegalArgumentException> { eventTimeSlot("19:00", "08:00") }
        assertFailsWith<IllegalArgumentException> { eventTimeSlot("24:00", "24:00") }
    }

    @Test
    fun eventListUsesDefinitionsAndRefreshesOccurrencesAfterEditsAndDeletion() {
        val core = LiteTodoListCore()
        val now = Instant.parse("2026-12-10T12:00:00Z")
        val day = LocalDate(2026, 12, 10)
        fun agenda() = core.agenda(HomeFilters(), CalendarSelection(), now, TimeZone.UTC)
        val original = Event("会议", "", listOf(EventRule.Once(day, EventDaySchedule.AllDay)))
        val id = core.saveEvent(original)
        assertEquals(id, agenda().eventDefinitions.single().meta.id)
        assertEquals(1, agenda().todayEvents.size)

        val times = EventDaySchedule.TimeSlots(listOf(eventTimeSlot("09:00", "10:00"), eventTimeSlot("15:00", "16:00")))
        val edited = original.copy(title = "例会", rules = listOf(EventRule.Once(day, times)),
            zoneId = "UTC")
        core.saveEvent(edited, id)
        val state = agenda()
        assertEquals(edited, state.eventDefinitions.single().item)
        assertEquals(listOf("例会", "例会"), state.todayEvents.map { it.title })
        assertEquals(state.todayEvents, state.eventsOn(day))
        core.delete(id)
        assertTrue(agenda().eventDefinitions.isEmpty())
        assertTrue(agenda().eventsOn(day).isEmpty())
    }

    @Test
    @Suppress("DestructuringDeclaration")
    fun todayIncludesCrossMidnightEventEvenWhenTheFilterIsTomorrow() {
        val core = LiteTodoListCore()
        val today = LocalDate(2026, 12, 10)
        val tomorrow = LocalDate(2026, 12, 11)
        val schedule = EventDaySchedule.TimeSlots(listOf(eventTimeSlot("15:30", "16:30")))
        val note = "确认议程\n讨论预算\n整理会议记录"
        core.saveEvent(Event("跨日会议", note, listOf(EventRule.Once(today, schedule)), "UTC"))
        core.saveEvent(Event("明天的安排", "", listOf(EventRule.Once(tomorrow, EventDaySchedule.AllDay))))
        val state = core.agenda(HomeFilters(events = HomeRange(RangeOption.CUSTOM, tomorrow..tomorrow)),
            CalendarSelection(), Instant.parse("2026-12-10T12:00:00Z"), TimeZone.of("Asia/Shanghai"))
        assertEquals(listOf("跨日会议"), state.todayEvents.map { it.title })
        assertEquals(listOf("明天的安排"), state.otherEvents.map { it.title })
        val nextDay = core.agenda(HomeFilters(), CalendarSelection(),
            Instant.parse("2026-12-10T16:05:00Z"), state.zone)
        val ongoing = nextDay.todayEvents.single { it.start != null }
        assertEquals(note, ongoing.description)
        assertEquals(note, nextDay.eventDefinitions.single { it.meta.id == ongoing.eventId }.item.description)
        assertEquals(tomorrow, ongoing.date)
        for (withDate in listOf(false, true)) {
            assertEquals("2026年12月10日 · 23:30–2026年12月11日 00:30", ongoing.timeLabel(state.zone, withDate))
        }
        assertEquals("2026年12月11日 · 全天", state.otherEvents.single().timeLabel(state.zone, true))
    }
}
