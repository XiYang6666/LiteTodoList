package top.xiyang6666.lite_todo_list.core.editing

import kotlin.time.Clock
import kotlin.uuid.Uuid
import top.xiyang6666.lite_todo_list.core.EditResult
import top.xiyang6666.lite_todo_list.core.RecordEdit
import top.xiyang6666.lite_todo_list.core.model.Category
import top.xiyang6666.lite_todo_list.core.model.TodoStatus
import top.xiyang6666.lite_todo_list.core.record.*
import top.xiyang6666.lite_todo_list.core.sync.*

internal fun ClientState.checkEdit(
    id: Uuid,
    current: RecordValue?,
    expected: RecordValue?,
    edit: RecordEdit,
): EditResult? {
    val baseline = if (edit is RecordEdit.Task && current is RecordValue.Todo && expected is RecordValue.Todo)
        RecordValue.Todo(expected.todo.copy(status = current.todo.status)) else expected
    return when {
        pending.any { it.conflicted && it.operation.key == id.toString() } -> EditResult.Conflicted
        current == null && expected != null -> EditResult.Deleted
        current != null && current != baseline -> EditResult.Changed(current)
        else -> null
    }
}

internal fun ClientState.activeCategory(id: Uuid?): Uuid? =
    id?.takeIf { visibleValue(it.toString()) is RecordValue.Category }

internal fun ClientState.applyEdit(id: Uuid, current: RecordValue?, edit: RecordEdit, clock: Clock): ClientState {
    val requested = when (edit) {
        is RecordEdit.Task -> edit.todo.categoryId
        is RecordEdit.Schedule -> edit.event.categoryId
        is RecordEdit.Template -> edit.template.categoryId
        else -> null
    }
    val category = activeCategory(requested)
    if (category != requested) {
        // Only a reference inherited from this record may silently become uncategorized.
        val inherited = when (current) {
            is RecordValue.Todo -> current.todo.categoryId
            is RecordValue.Event -> current.event.categoryId
            is RecordValue.TodoTemplateHistory -> current.history.revisions.last { it.template != null }.template?.categoryId
            else -> null
        }
        require(requested == inherited) { "分类已被删除，请重新选择" }
    }
    return when (edit) {
        is RecordEdit.Task -> {
            val previous = (current as? RecordValue.Todo)?.todo
            val todo = edit.todo.copy(
                status = previous?.status ?: TodoStatus.INCOMPLETE,
                categoryId = category,
                immediateSource = if (previous == null) edit.todo.immediateSource else previous.immediateSource,
            )
            save(id, RecordValue.Todo(todo), clock)
        }
        is RecordEdit.Schedule -> saveSchedule(id, current, edit.event.copy(categoryId = category), clock)
        is RecordEdit.Template -> reviseTemplate(id, edit.template.copy(categoryId = category), clock)
        is RecordEdit.Category -> {
            require(current == null || current is RecordValue.Category)
            val created = current?.category?.createdAt ?: clock.now()
            saveCategory(id, Category(edit.name.trim(), edit.hue, created), clock)
        }
        is RecordEdit.Time -> save(id, edit.time, clock)
    }
}

internal fun ClientState.checkTarget(id: Uuid, expected: RecordValue?) {
    val key = id.toString()
    require(expected == null || visibleValue(key) == expected) { "记录已变化，请重新确认" }
    require(pending.none { it.conflicted && it.operation.key == key }) { "请先处理同步冲突" }
}

internal fun ClientState.save(id: Uuid, value: RecordValue, clock: Clock): ClientState {
    require(id != SETTINGS_ID && id != CATEGORY_ORDER_ID)
    val current = visibleValue(id.toString())
    require(current == null || current::class == value::class) { "A record cannot change its type" }
    if (value is RecordValue.Todo) {
        require(value.todo.status.allowsPublication(value.todo.publishAt, clock.now())) {
            "请先恢复为未完成，再设置未来的发布时间"
        }
    }
    return stageRecord(id, value, clock)
}

internal fun ClientState.deleteRecord(id: Uuid, expected: RecordValue?, clock: Clock): ClientState {
    require(id != SETTINGS_ID && id != CATEGORY_ORDER_ID)
    if (expected != null) checkTarget(id, expected)
    return when (val value = visibleValue(id.toString())) {
        null -> this
        is RecordValue.Todo -> deleteTodo(id, value.todo, clock)
        is SharedTime -> throw IllegalArgumentException("Archive shared times instead")
        is RecordValue.TodoTemplateHistory -> stopTemplate(id, value.history, clock)
        else -> stageRecord(id, null, clock)
    }
}
