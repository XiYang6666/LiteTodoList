package top.xiyang6666.lite_todo_list.android.ui.conflict

import top.xiyang6666.lite_todo_list.core.model.*
import top.xiyang6666.lite_todo_list.core.sync.*
import kotlin.test.*
import kotlin.time.Instant
import kotlin.uuid.Uuid

class ConflictDiffTest {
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
        fun event(id: Uuid) = RecordValue.Event(Event("A", "", listOf(EventRule(FieldValue.Reference(id),
            EventDaySchedule.AllDay, FieldValue.Literal(Recurrence.Daily)))))
        assertEquals("事件规则 1", differences(event(a), event(b)).single { it.changed }.label)
        assertTrue(differences(RecordValue.CategoryOrder(listOf(a, b)), RecordValue.CategoryOrder(listOf(b, a))).any { it.changed })
    }
}
