package top.xiyang6666.lite_todo_list.core.record

import top.xiyang6666.lite_todo_list.core.LiteTodoListCore.Item
import top.xiyang6666.lite_todo_list.core.model.Metadata
import top.xiyang6666.lite_todo_list.core.sync.*

internal fun ClientState.visibleItems(): List<Item<RecordValue>> {
    val local = pending.associateBy { it.operation.key } + recordDrafts
    return (records.keys + local.keys).mapNotNull { key ->
        val edit = local[key]
        val record = records[key]
        val value = (if (edit == null) record?.value else edit.operation.value) ?: return@mapNotNull null
        val id = edit?.operation?.recordId ?: checkNotNull(record).id
        Item(projectSharedEdits(value, edit), Metadata(id, record?.version, edit?.updatedAt ?: checkNotNull(record).updatedAt))
    }
}

internal fun ClientState.visibleValue(key: String): RecordValue? {
    val edit = recordDrafts[key] ?: pending.lastOrNull { it.operation.key == key }
    val raw = (if (edit == null) records[key]?.value else edit.operation.value) ?: return null
    return projectSharedEdits(raw, edit)
}

// The server appends these same revisions atomically with the shared field. Until then,
// replay only changes after the latest local template edit (which already includes its predecessors).
private fun ClientState.projectSharedEdits(value: RecordValue, edit: PendingEdit?): RecordValue {
    if (value !is RecordValue.TodoTemplateHistory || pending.isEmpty()) return value
    val start = if (edit == null) 0 else pending.indexOf(edit).takeIf { it >= 0 }?.plus(1) ?: return value
    var history = value.history
    for (i in start until pending.size) {
        val op = pending[i].operation
        val at = op.sharedEditAt ?: continue
        history = history.withSharedTime(op.recordId, op.value as SharedTime, at)
    }
    return RecordValue.TodoTemplateHistory(history)
}

internal fun ClientState.sharedTimes() = visibleItems().mapNotNull { entry ->
    (entry.item as? SharedTime)?.let { entry.meta.id to it }
}.toMap()
