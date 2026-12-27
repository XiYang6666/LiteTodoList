package top.xiyang6666.lite_todo_list.core.sync

import kotlin.time.Clock
import kotlin.uuid.Uuid
import top.xiyang6666.lite_todo_list.core.record.RecordValue
import top.xiyang6666.lite_todo_list.core.record.SharedDateRange
import top.xiyang6666.lite_todo_list.core.record.SharedRecurrence
import top.xiyang6666.lite_todo_list.core.record.SharedTime
import top.xiyang6666.lite_todo_list.core.record.SharedTimeSlot
import top.xiyang6666.lite_todo_list.core.record.references
import top.xiyang6666.lite_todo_list.core.record.visibleItems
import top.xiyang6666.lite_todo_list.core.record.withSharedTime

internal fun ClientState.nextUploadIndex(): Int {
    val blocked = pending.filter { it.conflicted || it.tooLarge }.mapTo(mutableSetOf()) { it.operation.key }
    return pending.indexOfFirst { it.operation.key !in blocked && !dependsOnRejected(it.operation) }
}

private fun ClientState.dependsOnRejected(op: SyncOperation): Boolean = pending.any { edit ->
    if (!edit.tooLarge) return@any false
    val id = edit.operation.recordId
    val failed = edit.operation.value
    when (val value = op.value) {
        is RecordValue.TodoTemplateHistory -> value.history.revisions.any { it.template?.references(id) == true }
        is RecordValue.Event -> value.event.references(id)
        is RecordValue.TodoOccurrence -> id == op.recordId && failed is RecordValue.TodoTemplateHistory
        is SharedTime -> failed is RecordValue.TodoTemplateHistory &&
            failed.history.revisions.any { it.template?.references(op.recordId) == true }
        else -> false
    }
}

internal fun ClientState.prepareUpload(): ClientState {
    var state = removeConfirmedRecordDrafts()
    while (true) {
        val index = state.nextUploadIndex()
        val draft = if (index < 0) state.nextRecordDraft() ?: return state else null
        val edit = draft?.value ?: state.pending[index]
        if (edit.submitted) return state
        val planned = state.planUpload(edit)
        state = if (draft != null) state.copy(pending = state.pending + planned, recordDrafts = state.recordDrafts - draft.key)
            else state.copy(pending = state.pending.toMutableList().also { it[index] = planned })
        if (planned.submitted) return state
    }
}

internal fun ClientState.nextRecordDraft(): Map.Entry<String, PendingEdit>? {
    if (recordDrafts.isEmpty()) return null
    val blocked = pending.mapTo(mutableSetOf()) { it.operation.key }
    return recordDrafts.entries.firstOrNull { it.key !in blocked && !dependsOnRejected(it.value.operation) }
}

internal fun ClientState.enqueue(
    id: Uuid,
    value: RecordValue?,
    clock: Clock,
    implicitValue: RecordValue.TodoOccurrence? = null,
): ClientState {
    val operation = SyncOperation(Uuid.random(), id, null, value)
    val record = records[operation.key]
    val edit = PendingEdit(operation.copy(baseVersion = record?.version), clock.now())
    if (value is RecordValue.TodoOccurrence) {
        val index = pending.indexOfLast { it.operation.key == operation.key }
        val previous = pending.getOrNull(index)
        if (previous == null) {
            if (value == (record?.value ?: implicitValue)) return this
        } else {
            if (value == previous.operation.value) return this
            if (previous.operation.value is RecordValue.TodoOccurrence && !previous.submitted && !previous.conflicted) {
                val predecessor = pending.subList(0, index).lastOrNull { it.operation.key == operation.key }
                val reverted = if (predecessor != null) {
                    value == predecessor.operation.value
                } else {
                    previous.operation.baseVersion == record?.version && value == (record?.value ?: implicitValue)
                }
                val edits = pending.toMutableList()
                if (reverted) {
                    edits.removeAt(index)
                } else {
                    edits[index] = edit.copy(operation = previous.operation.copy(value = value))
                }
                return copy(pending = edits)
            }
        }
    }
    return copy(pending = pending + edit)
}

internal fun ClientState.stageRecord(id: Uuid, value: RecordValue?, clock: Clock): ClientState {
    val key = id.toString()
    // A rejected upload never reached the server. A corrected draft can replace it.
    if (pending.any { it.operation.key == key && it.tooLarge }) {
        return copy(pending = pending.filterNot { it.operation.key == key && it.tooLarge }).stageRecord(id, value, clock)
    }
    if (value is SharedTime && value !is SharedTimeSlot) {
        val now = clock.now()
        val linked = visibleItems().any { entry ->
            val history = (entry.item as? RecordValue.TodoTemplateHistory)?.history
            history != null && history.withSharedTime(id, value, now) != history
        }
        if (linked) {
            // Preserve ordering across offline edits, including a template created before this change.
            val dependencies = recordDrafts.filterValues { draft ->
                when (val record = draft.operation.value) {
                    is SharedDateRange, is SharedRecurrence -> true
                    is RecordValue.TodoTemplateHistory -> record.history.revisions.any { it.template?.references(id) == true }
                    else -> false
                }
            }
            val operation = SyncOperation(Uuid.random(), id, records[key]?.version, value, now)
            val edit = PendingEdit(operation, now)
            return copy(pending = pending + dependencies.values + edit, recordDrafts = recordDrafts - dependencies.keys)
        }
    }
    val previous = recordDrafts[key]
    if (previous != null && previous.operation.value == value) return this
    val operation = previous?.operation?.copy(value = value)
        ?: SyncOperation(Uuid.random(), id, records[key]?.version, value)
    val draft = PendingEdit(operation, clock.now())
    return copy(recordDrafts = recordDrafts + (key to draft)).removeConfirmedRecordDrafts()
}

internal fun ClientState.removeConfirmedRecordDrafts(): ClientState {
    if (recordDrafts.isEmpty()) return this
    val uploading = pending.mapTo(mutableSetOf()) { it.operation.key }
    val drafts = recordDrafts.filter { (key, draft) ->
        key in uploading || draft.operation.value != records[key]?.value
    }
    return if (drafts.size == recordDrafts.size) this else copy(recordDrafts = drafts)
}
