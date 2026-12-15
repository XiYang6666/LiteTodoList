package top.xiyang6666.lite_todo_list.core.sync

import kotlin.time.Clock
import kotlin.uuid.Uuid
import top.xiyang6666.lite_todo_list.core.record.visibleItems

internal fun ClientState.nextUploadIndex(): Int {
    val blocked = pending.filter { it.conflicted }.mapTo(mutableSetOf()) { it.operation.key }
    return pending.indexOfFirst { it.operation.key !in blocked }
}

internal fun ClientState.prepareUpload(): ClientState =
    migrateRecordDrafts().removeConfirmedRecordDrafts().markNextSubmitted()

internal fun ClientState.nextRecordDraft(): Map.Entry<String, PendingEdit>? {
    if (recordDrafts.isEmpty()) return null
    val blocked = pending.mapTo(mutableSetOf()) { it.operation.key }
    return recordDrafts.entries.firstOrNull { it.key !in blocked }
}

private fun ClientState.markNextSubmitted(): ClientState {
    val index = nextUploadIndex()
    if (index < 0) {
        val (key, draft) = nextRecordDraft() ?: return this
        // Persist the exact payload before sending it so a lost response can be retried verbatim.
        return copy(pending = pending + draft.copy(submitted = true), recordDrafts = recordDrafts - key)
    }
    val edit = pending[index]
    if (edit.submitted) return this
    val edits = pending.toMutableList()
    edits[index] = edit.copy(submitted = true)
    return copy(pending = edits)
}



internal fun ClientState.enqueue(
    id: Uuid,
    value: RecordValue?,
    clock: Clock,
    implicitValue: RecordValue.TodoOccurrence? = null,
): ClientState {
    val operation = SyncOperation(Uuid.random(), id, null, value)
    val record = records[operation.key]
    val edit = PendingEdit(operation.copy(baseVersion = record?.version), clock.now(),
        submitted = false)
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
    val state = migrateRecordDrafts()
    val key = id.toString()
    if (value is SharedTime && value !is SharedTimeSlot) {
        val now = clock.now()
        val linked = state.visibleItems().any { entry ->
            val history = (entry.item as? RecordValue.TodoTemplateHistory)?.history
            history != null && history.withSharedTime(id, value, now) != history
        }
        if (linked) {
            // Preserve ordering across offline edits, including a template created before this change.
            val dependencies = state.recordDrafts.filterValues { draft ->
                when (val record = draft.operation.value) {
                    is SharedDateRange, is SharedRecurrence -> true
                    is RecordValue.TodoTemplateHistory -> record.history.revisions.any { it.template?.references(id) == true }
                    else -> false
                }
            }
            val ordered = dependencies.values.map { it.copy(ordered = true) }
            val operation = SyncOperation(Uuid.random(), id, state.records[key]?.version, value, now)
            val edit = PendingEdit(operation, now, submitted = false, ordered = true)
            return state.copy(pending = state.pending + ordered + edit, recordDrafts = state.recordDrafts - dependencies.keys)
        }
    }
    val previous = state.recordDrafts[key]
    if (previous != null && previous.operation.value == value) return state
    val operation = previous?.operation?.copy(value = value)
        ?: SyncOperation(Uuid.random(), id, state.records[key]?.version, value)
    val draft = PendingEdit(operation, clock.now(), submitted = false)
    return state.copy(recordDrafts = state.recordDrafts + (key to draft)).removeConfirmedRecordDrafts()
}

internal fun ClientState.migrateRecordDrafts(): ClientState {
    if (pending.none { it.isLegacyRecordDraft }) return this
    val lastUploadIndex = mutableMapOf<String, Int>()
    for ((index, edit) in pending.withIndex()) {
        if (!edit.isLegacyRecordDraft) lastUploadIndex[edit.operation.key] = index
    }
    val (legacyDrafts, uploads) = pending.withIndex().partition { (index, edit) ->
        edit.isLegacyRecordDraft && index > (lastUploadIndex[edit.operation.key] ?: -1)
    }
    if (legacyDrafts.isEmpty()) return this
    val drafts = legacyDrafts.map { it.value }.groupBy { it.operation.key }.mapValues { (_, edits) ->
        val latest = edits.last()
        latest.copy(operation = latest.operation.copy(baseVersion = edits.first().operation.baseVersion),
            todoDeletion = false)
    }
    return copy(pending = uploads.map { it.value }, recordDrafts = drafts + recordDrafts)
}

private val PendingEdit.isLegacyRecordDraft: Boolean
    get() = !ordered && !submitted && !conflicted && operation.recordId != SETTINGS_ID &&
        operation.key == operation.recordId.toString()

internal fun ClientState.removeConfirmedRecordDrafts(): ClientState {
    if (recordDrafts.isEmpty()) return this
    val uploading = pending.mapTo(mutableSetOf()) { it.operation.key }
    val drafts = recordDrafts.filter { (key, draft) ->
        key in uploading || draft.operation.value != records[key]?.value
    }
    return if (drafts.size == recordDrafts.size) this else copy(recordDrafts = drafts)
}
