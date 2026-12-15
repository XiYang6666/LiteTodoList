package top.xiyang6666.lite_todo_list.core.sync

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import top.xiyang6666.lite_todo_list.core.model.Todo
import top.xiyang6666.lite_todo_list.core.model.TodoOccurrenceId
import kotlin.time.Instant
import kotlin.uuid.Uuid

@Serializable
data class ClientState(
    val workspaceId: Uuid? = null,
    val cursor: Long? = null,
    val records: Map<String, VersionedRecord> = emptyMap(),
    val pending: List<PendingEdit> = emptyList(),
    val deletedTodos: Map<Uuid, DeletedTodo> = emptyMap(),
    // Keep the existing on-disk field name.
    @SerialName("todoDrafts")
    val recordDrafts: Map<String, PendingEdit> = emptyMap(),
)

@Serializable
data class DeletedTodo(val id: Uuid, val todo: Todo, val deletedAt: Instant)

@Serializable
data class PendingEdit(
    val operation: SyncOperation,
    val updatedAt: Instant,
    val conflicted: Boolean = false,
    // Queues written before this field existed may already have attempted an upload.
    val submitted: Boolean = true,
    // Retained for persisted pending lists from earlier versions.
    val todoDeletion: Boolean = false,
    val ordered: Boolean = false,
)

@Serializable
data class SyncConflict(
    val key: String,
    val queue: List<PendingEdit>,
    val draft: PendingEdit?,
    val remote: VersionedRecord?,
) {
    val operationId get() = queue.first { it.conflicted }.operation.operationId
    val recordId get() = queue.first().operation.recordId
    val local get() = (draft ?: queue.last()).operation.value
    val occurrenceId: TodoOccurrenceId? get() = (local as? RecordValue.TodoOccurrence)?.occurrence?.id
}

enum class ConflictResolution { KEEP_LOCAL, ACCEPT_REMOTE }
enum class ConflictResolutionResult { Resolved, Changed, AlreadyResolved }

internal fun ClientState.conflict(key: String): SyncConflict? {
    val queue = pending.filter { it.operation.key == key }
    if (queue.none { it.conflicted }) return null
    return SyncConflict(key, queue, recordDrafts[key], records[key])
}


data class LocalSyncSummary(val pendingCount: Int, val conflictCount: Int, val hasLocalData: Boolean)

fun ClientState.syncSummary(): LocalSyncSummary {
    val conflicts = pending.filter { it.conflicted }.mapTo(mutableSetOf()) { it.operation.key }
    val changed = pending.mapTo(mutableSetOf()) { it.operation.key } + recordDrafts.keys
    return LocalSyncSummary((changed - conflicts).size, conflicts.size,
        changed.isNotEmpty() || records.isNotEmpty() || deletedTodos.isNotEmpty())
}
