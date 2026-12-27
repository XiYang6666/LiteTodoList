package top.xiyang6666.lite_todo_list.core.editing

import kotlin.time.Clock
import kotlin.time.Instant
import kotlin.uuid.Uuid
import top.xiyang6666.lite_todo_list.core.model.DeadlineResolution
import top.xiyang6666.lite_todo_list.core.model.Todo
import top.xiyang6666.lite_todo_list.core.model.TodoTemplate
import top.xiyang6666.lite_todo_list.core.model.TodoTemplateHistory
import top.xiyang6666.lite_todo_list.core.model.TodoTemplateRevision
import top.xiyang6666.lite_todo_list.core.model.TodoTemplateSource
import top.xiyang6666.lite_todo_list.core.record.*
import top.xiyang6666.lite_todo_list.core.sync.*

internal fun ClientState.reviseTemplate(id: Uuid, input: TodoTemplate, clock: Clock): ClientState {
    val resolver = SharedTimeResolver(sharedTimes())
    val template = requireNotNull(resolver.snapshot(input)) { "共享时间已失效，请重新选择" }
    val existing = visibleValue(id.toString()) as? RecordValue.TodoTemplateHistory
    val now = clock.now()
    val history = existing?.history?.revise(template, now) ?: TodoTemplateHistory(
        listOf(TodoTemplateRevision(now, template))
    )
    requireUploadableRevision(id, history.revisions.last())
    return save(id, RecordValue.TodoTemplateHistory(history), clock)
}

internal fun ClientState.stopTodoTemplate(id: Uuid, expected: RecordValue?, clock: Clock): ClientState {
    if (expected != null) checkTarget(id, expected)
    val template = visibleValue(id.toString()) as? RecordValue.TodoTemplateHistory ?: error("Unknown todo template")
    return stopTemplate(id, template.history, clock)
}

internal fun ClientState.stopTemplate(id: Uuid, history: TodoTemplateHistory, clock: Clock): ClientState =
    if (history.current == null) this
    else stageRecord(id, RecordValue.TodoTemplateHistory(history.revise(null, clock.now())), clock)

internal fun TodoTemplateHistory.publishNow(id: Uuid, now: Instant, publish: (Todo) -> Unit): DeadlineResolution {
    val template = requireNotNull(current) { "待办模板已停用" }
    val due = template.deadlineAt(now)
    if (due is DeadlineResolution.Resolved) {
        publish(template.publishedTodo(now, due).copy(immediateSource = TodoTemplateSource(id, template.title)))
    }
    return due
}
