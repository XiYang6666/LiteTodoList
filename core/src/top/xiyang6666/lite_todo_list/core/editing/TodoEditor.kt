package top.xiyang6666.lite_todo_list.core.editing

import kotlin.time.Clock
import kotlin.uuid.Uuid
import top.xiyang6666.lite_todo_list.core.model.Todo
import top.xiyang6666.lite_todo_list.core.model.TodoOccurrenceId
import top.xiyang6666.lite_todo_list.core.model.TodoStatus
import top.xiyang6666.lite_todo_list.core.record.*
import top.xiyang6666.lite_todo_list.core.sync.*

internal fun ClientState.setTodoStatus(id: Uuid, status: TodoStatus, clock: Clock): ClientState {
    val todo = (visibleValue(id.toString()) as? RecordValue.Todo)?.todo ?: error("Unknown todo")
    val restoring = status == TodoStatus.INCOMPLETE && todo.status != TodoStatus.INCOMPLETE
    require(restoring || todo.isPublishedAt(clock.now())) { "The todo has not been published" }
    return stageRecord(id, RecordValue.Todo(todo.copy(status = status)), clock)
}

internal fun ClientState.setTodoStatus(id: TodoOccurrenceId, status: TodoStatus, clock: Clock): ClientState {
    require(id.publishAt <= clock.now()) { "The todo occurrence has not been published" }
    val existing = (visibleValue(id.recordKey()) as? RecordValue.TodoOccurrence)?.occurrence
    val template = visibleValue(id.templateId.toString()) as? RecordValue.TodoTemplateHistory
    val generated = template?.history?.occurrence(id)
    val occurrence = existing ?: generated ?: error("Unknown todo occurrence")
    return enqueue(
        id.templateId,
        RecordValue.TodoOccurrence(occurrence.copy(todo = occurrence.todo.copy(status = status))),
        clock,
        generated?.let { RecordValue.TodoOccurrence(it) },
    )
}

internal fun ClientState.restoreTodo(id: Uuid, clock: Clock): ClientState {
    val deleted = deletedTodos[id] ?: return this
    if (visibleValue(id.toString()) != null) return this
    return stageRecord(id, RecordValue.Todo(deleted.todo), clock).removeRestoredTodos()
}

internal fun ClientState.deleteTodo(id: Uuid, todo: Todo, clock: Clock): ClientState {
    val deleted = DeletedTodo(id, todo, clock.now())
    return copy(deletedTodos = deletedTodos + (id to deleted)).stageRecord(id, null, clock)
}
