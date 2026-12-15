package top.xiyang6666.lite_todo_list.android.ui.agenda

import kotlinx.datetime.TimeZone
import top.xiyang6666.lite_todo_list.android.agenda.*
import top.xiyang6666.lite_todo_list.android.calendar.CalendarSelection
import top.xiyang6666.lite_todo_list.core.LiteTodoListCore
import top.xiyang6666.lite_todo_list.android.ui.editor.*
import top.xiyang6666.lite_todo_list.core.record.SharedDateRange
import top.xiyang6666.lite_todo_list.core.record.SharedRecurrence
import top.xiyang6666.lite_todo_list.core.record.SharedTimeResolver
import kotlin.uuid.Uuid
import kotlin.time.Clock
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import top.xiyang6666.lite_todo_list.core.model.*
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant

class TemplateHistoryTest {
    @Test
    fun historicalRulesKeepValuesAndAnchorButUseCurrentLinkNames() {
        val dates = Uuid.random()
        val repeat = Uuid.random()
        val first = LocalDate(2026, 12, 15)
        val next = LocalDate(2026, 12, 16)
        val rule = TodoPublicationRule(FieldValue.Reference(dates), FieldValue.Reference(repeat),
            setOf(LocalTime(9, 0)), first..first, Recurrence.Daily)
        val changed = Recurrence(listOf(RecurrenceConditionGroup(listOf(
            RecurrenceCondition.Include(DateSelector.Dates(setOf(next)))))))
        val library = SharedTimeResolver(mapOf(
            dates to SharedDateRange("新学期", next..next),
            repeat to SharedRecurrence("指定日期", changed, archived = true),
        ))
        val snapshot = PublicationValues(first..first, Recurrence.Daily, first)
        assertEquals(snapshot, rule.displayValues(library, useSnapshot = true))
        assertEquals(PublicationValues(next..next, changed, next), rule.displayValues(library, useSnapshot = false))
        assertEquals("新学期", linkedFieldName(rule.dateRange, library, TimeKind.DATES))
        assertEquals("指定日期（已归档）", linkedFieldName(rule.recurrence, library, TimeKind.REPEAT))
        val empty = SharedTimeResolver()
        assertEquals("原关联已删除", linkedFieldName(rule.dateRange, empty, TimeKind.DATES))
        assertEquals(snapshot, rule.displayValues(empty, useSnapshot = true))
    }

    @Test
    fun countsOnlyPublishedInstancesAndKeepsOriginalVersionNumbers() {
        val start = Instant.parse("2026-12-15T00:00:00Z")
        var now = start
        val core = LiteTodoListCore(clock = object : Clock { override fun now() = now })
        val day = LocalDate(2026, 12, 15)
        val rule = TodoPublicationRule(day..day, Recurrence.Daily, (9..13).map { LocalTime(it, 0) }.toSet())
        val template = TodoTemplate("日报", "", listOf(rule, rule), "Asia/Shanghai", DeadlineRule.AfterDays(0))
        val id = core.saveTodoTemplate(template)
        core.saveTodoTemplate(template)
        fun history() = core.todoTemplateHistories.single { it.meta.id == id }.item
        core.saveTodoTemplate(template.copy(title = "第二版"), id)
        now = start + 2.hours
        core.setTodoStatus(TodoOccurrenceId(id, now), TodoStatus.COMPLETED)
        core.saveTodoTemplate(template.copy(title = "第三版"), id)
        core.publishTodoNow(id, history())
        core.saveTodoTemplate(template.copy(deadlineRule = DeadlineRule.AfterDays(0, LocalTime(11, 0))), id)
        now = start + 3.hours
        core.stopTodoTemplate(id)
        core.saveTodoTemplate(template, id)
        val agenda = core.agenda(HomeFilters(), CalendarSelection(), now, TimeZone.UTC)
        val history = history()
        val counts = agenda.publicationCounts(id, history)
        assertEquals(listOf(0, 2, 0, 0, 0, 0), counts)
        assertEquals(listOf(5, 4, 1, 0), history.visibleVersions(counts, showAll = false))
        assertEquals(listOf(5, 4, 3, 2, 1, 0), history.visibleVersions(counts, showAll = true))
    }

    @Test
    fun comparesEachVersionWithItsPredecessorAcrossStopAndResume() {
        val day = LocalDate(2026, 12, 15)
        val rule = TodoPublicationRule(day..day, Recurrence.Daily, setOf(LocalTime(9, 0)))
        val first = TodoTemplate("报告", "", listOf(rule), "Asia/Shanghai", DeadlineRule.AfterDays(0))
        val edited = first.copy(title = "日报", deadlineRule = DeadlineRule.AfterDays(1))
        val later = edited.copy(rules = listOf(rule.copy(times = setOf(LocalTime(18, 0)))))
        val start = Instant.parse("2026-12-14T23:00:00Z")
        val history = TodoTemplateHistory(listOf(first, edited, null, edited, later, later).mapIndexed { i, template ->
            TodoTemplateRevision(start + i.hours, template)
        })
        assertEquals(listOf("创建", "修改标题、截止规则", "停用", "重新启用", "修改发布规则", "保存"),
            history.revisions.indices.map { history.changeLabel(it) })
    }
}
