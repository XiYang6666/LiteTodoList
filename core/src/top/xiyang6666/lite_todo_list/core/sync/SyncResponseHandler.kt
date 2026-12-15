package top.xiyang6666.lite_todo_list.core.sync

import top.xiyang6666.lite_todo_list.core.record.RecordValue
import top.xiyang6666.lite_todo_list.core.record.visibleValue

internal fun ClientState.applyResponse(operation: SyncOperation?, response: SyncResponse): ClientState {
    if (response.workspaceId != workspaceId) throw WorkspaceMismatch()
    require(response.cursor >= (cursor ?: 0))
    val remote = response.records.associateBy { it.key }
    var state = this
    if (operation != null) {
        state = applyOperationResult(operation, checkNotNull(response.result))
        if (operation.sharedEditAt != null && response.result is OperationResult.Applied) {
            state = state.reconcileSharedTimeRevisions(remote)
        }
    }
    return state.copy(
        cursor = response.cursor,
        records = if (cursor == null) remote else records + remote,
    ).clearConvergedConflicts().removeConfirmedRecordDrafts().removeRestoredTodos()
}

private fun ClientState.applyOperationResult(operation: SyncOperation, result: OperationResult): ClientState {
    val index = pending.indexOfFirst { it.operation == operation }
    check(index >= 0) { "The in-flight operation is missing" }
    val edits = pending.toMutableList()
    return when (result) {
        OperationResult.Conflict -> {
            edits[index] = edits[index].copy(conflicted = true)
            copy(pending = edits)
        }
        is OperationResult.Applied -> {
            edits.removeAt(index)
            copy(pending = edits).advanceBaseVersion(operation.key, result.version)
        }
    }
}

private fun ClientState.advanceBaseVersion(key: String, version: Long): ClientState {
    val index = pending.indexOfFirst { it.operation.key == key }
    val next = pending.getOrNull(index) ?: recordDrafts[key] ?: return this
    if (next.submitted) return this
    val advanced = next.copy(operation = next.operation.copy(baseVersion = version))
    return if (index >= 0) copy(pending = pending.toMutableList().also { it[index] = advanced })
    else copy(recordDrafts = recordDrafts + (key to advanced))
}

// Only an exact server prefix can advance the base of an unsent template revision.
private fun ClientState.reconcileSharedTimeRevisions(remote: Map<String, VersionedRecord>): ClientState {
    val edits = pending.toMutableList()
    var drafts = recordDrafts
    for ((key, record) in remote) {
        val confirmed = (record.value as? RecordValue.TodoTemplateHistory)?.history?.revisions ?: continue
        val index = edits.indexOfFirst { it.operation.key == key }
        val edit = edits.getOrNull(index) ?: drafts[key] ?: continue
        if (edit.submitted) continue
        val local = (edit.operation.value as? RecordValue.TodoTemplateHistory)?.history ?: continue
        if (local.revisions.take(confirmed.size) != confirmed) continue
        val advanced = edit.copy(operation = edit.operation.copy(baseVersion = record.version))
        if (index >= 0) edits[index] = advanced else drafts = drafts + (key to advanced)
    }
    return copy(pending = edits, recordDrafts = drafts)
}

internal fun ClientState.removeRestoredTodos(): ClientState {
    if (deletedTodos.isEmpty()) return this
    val pendingKeys = pending.mapTo(mutableSetOf()) { it.operation.key }
    // Preserve the snapshot until a live record is confirmed, so a rejected restore remains recoverable.
    val remaining = deletedTodos.filterKeys { id ->
        val key = id.toString()
        key in pendingKeys || key in recordDrafts || records[key]?.value !is RecordValue.Todo
    }
    return if (remaining.size == deletedTodos.size) this else copy(deletedTodos = remaining)
}

private fun ClientState.clearConvergedConflicts(): ClientState {
    val keys = pending.asSequence().filter { it.conflicted }.map { it.operation.key }.filter { key ->
        records.containsKey(key) && records[key]?.value == visibleValue(key) &&
            pending.none { it.operation.key == key && it.submitted && !it.conflicted }
    }.toSet()
    if (keys.isEmpty()) return this
    return copy(pending = pending.filterNot { it.operation.key in keys }, recordDrafts = recordDrafts - keys)
}
