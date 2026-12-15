package top.xiyang6666.lite_todo_list.android.ui.conflict

import kotlinx.datetime.LocalDate
import top.xiyang6666.lite_todo_list.core.model.*
import top.xiyang6666.lite_todo_list.core.record.RecordValue
import kotlin.test.*
import kotlin.time.Instant
import kotlin.uuid.Uuid

class ConflictDiffTest {
    @Test
    fun eventExceptionsAppearEvenWhenRulesAreUnchanged() {
        val day = LocalDate(2026, 12, 13)
        val event = Event("A", "", listOf(EventRule.Once(day)))
        val edited = event.copy(exclusions = setOf(EventPatch(day)),
            additions = setOf(EventPatch(LocalDate(2026, 12, 14))))
        val changes = differences(RecordValue.Event(edited), RecordValue.Event(event)).filter { it.changed }
        assertEquals(listOf("取消", "额外添加"), changes.map { it.local })
    }

    @Test
    fun ruleTypeChangeKeepsTheSameField() {
        val day = LocalDate(2026, 12, 13)
        fun event(rule: EventRule) = RecordValue.Event(Event("A", "", listOf(rule)))
        val recurring = EventRule.Recurring(day..day, EventDaySchedule.AllDay, Recurrence.Daily)
        val changes = differences(event(EventRule.Once(day)), event(recurring)).filter { it.changed }
        assertEquals("事件规则 1", changes.single().label)
    }

    @Test
    fun sameTitleDoesNotHideChangesAndDeletionIsExplicit() {
        val todo = Todo("报告", "", Instant.parse("2026-12-13T05:00:00Z"), TodoStatus.INCOMPLETE)
        val local = RecordValue.Todo(todo)
        val remote = RecordValue.Todo(todo.copy(description = "云端", categoryId = Uuid.random()))
        assertEquals(listOf("描述", "分类"), differences(local, remote).filter { it.changed }.map { it.label })
        assertEquals("已删除", differences(local, null).first().remote)
        assertTrue(differences(local, local).none { it.changed })
    }

    @Test
    fun referenceIdentityAndOrderingAreComparedBeforeFormatting() {
        val a = Uuid.random()
        val b = Uuid.random()
        fun event(id: Uuid) = RecordValue.Event(Event("A", "", listOf(EventRule.Recurring(FieldValue.Reference(id),
            EventDaySchedule.AllDay, FieldValue.Literal(Recurrence.Daily)))))
        assertEquals("事件规则 1", differences(event(a), event(b)).single { it.changed }.label)
        assertTrue(differences(RecordValue.CategoryOrder(listOf(a, b)), RecordValue.CategoryOrder(listOf(b, a))).any { it.changed })
    }
}
