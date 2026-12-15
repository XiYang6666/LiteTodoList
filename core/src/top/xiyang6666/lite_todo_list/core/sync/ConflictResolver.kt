package top.xiyang6666.lite_todo_list.core.sync

import kotlin.time.Clock
import top.xiyang6666.lite_todo_list.core.record.RecordValue
import top.xiyang6666.lite_todo_list.core.record.SETTINGS_ID
import top.xiyang6666.lite_todo_list.core.record.SharedTimeResolver
import top.xiyang6666.lite_todo_list.core.record.sharedTimes
import top.xiyang6666.lite_todo_list.core.record.visibleValue

internal data class ConflictResolutionChange(val state: ClientState, val result: ConflictResolutionResult)

internal fun ClientState.resolveConflict(
    expected: SyncConflict,
    resolution: ConflictResolution,
    clock: Clock,
): ConflictResolutionChange {
    val key = expected.key
    val conflict = conflict(key)
        ?: return ConflictResolutionChange(this, ConflictResolutionResult.AlreadyResolved)
    if (conflict != expected || conflict.queue.any { it.submitted && !it.conflicted }) {
        return ConflictResolutionChange(this, ConflictResolutionResult.Changed)
    }
    val cleared = copy(
        pending = pending.filterNot { it.operation.key == key },
        recordDrafts = recordDrafts - key,
    )
    if (resolution == ConflictResolution.ACCEPT_REMOTE) {
        return ConflictResolutionChange(cleared.removeRestoredTodos(), ConflictResolutionResult.Resolved)
    }
    val id = conflict.recordId
    val local = visibleValue(key)
    val remote = records[key]?.value
    val value = if (local is RecordValue.TodoTemplateHistory && remote is RecordValue.TodoTemplateHistory) {
        val now = clock.now()
        val rebased = local.history.rebaseOnto(remote.history, now)
        RecordValue.TodoTemplateHistory(SharedTimeResolver(cleared.sharedTimes()).refresh(rebased, now))
    } else local
    val resolved = if (key == id.toString() && id != SETTINGS_ID) cleared.stageRecord(id, value, clock)
        else cleared.enqueue(id, value, clock)
    return ConflictResolutionChange(resolved.removeRestoredTodos(), ConflictResolutionResult.Resolved)
}
