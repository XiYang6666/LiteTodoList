import top.xiyang6666.lite_todo_list.core.*
import top.xiyang6666.lite_todo_list.core.model.Todo
import top.xiyang6666.lite_todo_list.core.model.TodoStatus
import top.xiyang6666.lite_todo_list.core.record.RecordValue
import top.xiyang6666.lite_todo_list.core.storage.MemoryStateStore
import top.xiyang6666.lite_todo_list.core.sync.*
import kotlin.test.*
import kotlin.time.Clock
import kotlin.time.Instant

class EditBaselineTest {
    private val now = Instant.parse("2026-12-13T08:00:00Z")
    private val store = MemoryStateStore(ClientState())
    private val core = LiteTodoListCore(store, object : Clock { override fun now() = now })
    private val todo = Todo("A", "", now, TodoStatus.INCOMPLETE)
    private val original = RecordValue.Todo(todo)
    private val draft = RecordEdit.Task(todo.copy(title = "B"))

    @Test
    fun staleEditorAndStaleConfirmationNeverReplaceNewerContent() {
        val id = core.saveTodo(todo)
        core.saveTodo(todo.copy(description = "new"), id)
        val before = store.read()
        val changed = assertIs<EditResult.Changed>(core.saveEdited(id, original, draft))
        assertEquals(before, store.read())
        core.saveTodo(todo.copy(description = "newer"), id)
        assertIs<EditResult.Changed>(core.saveEdited(id, changed.current, draft))
        core.delete(id)
        assertEquals(EditResult.Deleted, core.saveEdited(id, original, draft))
        val saved = assertIs<EditResult.Saved>(core.saveEdited(null, null, draft))
        assertNotEquals(id, saved.id)
        assertEquals("B", core.todoList.single().item.title)
    }

    @Test
    fun completionSurvivesEditingAndUnresolvedConflictsRejectWrites() {
        val id = core.saveTodo(todo)
        core.setTodoStatus(id, TodoStatus.COMPLETED)
        assertEquals(EditResult.Saved(id), core.saveEdited(id, original, draft))
        assertEquals(TodoStatus.COMPLETED, core.todoList.single().item.status)
        store.update { it.copy(pending = listOf(it.recordDrafts.values.single().copy(conflicted = true, submitted = true)),
            recordDrafts = emptyMap()) }
        assertEquals(EditResult.Conflicted, core.saveEdited(id, original, draft))
        assertFailsWith<IllegalArgumentException> { core.delete(id, original) }
    }

    @Test
    fun categoryOrderAndDestructiveActionsCheckRenderedValue() {
        val a = core.createCategory("A", 1)
        val b = core.createCategory("B", 2)
        val ids = core.categoryList.map { it.meta.id }
        val baseline = RecordValue.Category(core.categoryList.first { it.meta.id == a }.item)
        core.updateCategory(a, "changed", 3)
        assertFailsWith<IllegalArgumentException> { core.deleteCategory(a, baseline) }
        core.reorderCategories(ids.reversed())
        assertFailsWith<IllegalArgumentException> { core.reorderCategories(listOf(a, b), ids) }
    }

    @Test
    fun summaryCountsDistinctKeysAndRetainsPendingDeletion() {
        val id = core.saveTodo(todo)
        val draft = store.read().recordDrafts.values.single()
        store.update { it.copy(pending = listOf(draft.copy(submitted = true))) }
        core.delete(id)
        assertEquals(LocalSyncSummary(1, 0, true), core.syncSummary)
        store.update { it.copy(pending = listOf(draft.copy(submitted = true, conflicted = true))) }
        assertEquals(LocalSyncSummary(0, 1, true), core.syncSummary)
        core.saveTodo(todo)
        assertEquals(LocalSyncSummary(1, 1, true), core.syncSummary)
    }

    @Test
    fun mismatchedResponseKeepsSubmittedOperationAndBlocksAnotherWorkspace() {
        val first = kotlin.uuid.Uuid.random()
        val second = kotlin.uuid.Uuid.random()
        core.saveTodo(todo)
        assertFailsWith<WorkspaceMismatch> {
            core.synchronize(first) { SyncResponse(second, 1, emptyList(), OperationResult.Applied(1)) }
        }
        val submitted = store.read()
        assertNull(submitted.cursor)
        assertTrue(submitted.pending.single().submitted)
        assertFailsWith<WorkspaceMismatch> { core.synchronize(second) { error("Unexpected upload") } }
        assertEquals(submitted, store.read())
    }
}
