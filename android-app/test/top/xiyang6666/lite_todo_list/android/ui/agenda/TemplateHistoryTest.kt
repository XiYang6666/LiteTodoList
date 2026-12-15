package top.xiyang6666.lite_todo_list.android.ui.agenda

import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import top.xiyang6666.lite_todo_list.core.model.*
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant

class TemplateHistoryTest {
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
