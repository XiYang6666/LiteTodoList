package top.xiyang6666.lite_todo_list.core.sync

import kotlin.time.Instant
import kotlin.uuid.Uuid
import kotlinx.serialization.Serializable
import top.xiyang6666.lite_todo_list.core.model.Todo
import top.xiyang6666.lite_todo_list.core.model.TodoOccurrenceId
import top.xiyang6666.lite_todo_list.core.record.RecordValue
import top.xiyang6666.lite_todo_list.core.record.SharedTime

@Serializable
data class ClientState(
    val workspaceId: Uuid? = null,
    val cursor: Long? = null,
    val records: Map<String, VersionedRecord> = emptyMap(),
    val pending: List<PendingEdit> = emptyList(),
    val deletedTodos: Map<Uuid, DeletedTodo> = emptyMap(),
    val recordDrafts: Map<String, PendingEdit> = emptyMap(),
)

@Serializable
data class DeletedTodo(val id: Uuid, val todo: Todo, val deletedAt: Instant)

@Serializable
data class PendingEdit(
    val operation: SyncOperation,
    val updatedAt: Instant,
    val conflicted: Boolean = false,
    val submitted: Boolean = false,
    val batch: TemplateAppend? = null,
    val tooLarge: Boolean = false,
) {
    // Keep the complete local history visible while a prefix is being sent.
    fun upload(): SyncOperation = if (batch == null) operation else operation.copy(value = null, append = batch)
}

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


data class LocalSyncSummary(
    val pendingCount: Int, val conflictCount: Int, val hasLocalData: Boolean,
    val oversized: List<String> = emptyList(),
)

fun ClientState.syncSummary(): LocalSyncSummary {
    val conflicts = pending.filter { it.conflicted }.mapTo(mutableSetOf()) { it.operation.key }
    val changed = pending.mapTo(mutableSetOf()) { it.operation.key } + recordDrafts.keys
    val oversized = pending.filter { it.tooLarge }.associate { edit ->
        val op = edit.operation
        op.key to when (val value = op.value) {
            is RecordValue.Todo -> value.todo.title
            is RecordValue.Event -> value.event.title
            is RecordValue.TodoTemplateHistory -> value.history.revisions.last { it.template != null }.template!!.title
            is RecordValue.TodoOccurrence -> value.occurrence.todo.title
            is RecordValue.Category -> value.category.name
            is SharedTime -> value.name
            else -> op.key
        }.take(60)
    }
    return LocalSyncSummary((changed - conflicts - oversized.keys).size, conflicts.size,
        changed.isNotEmpty() || records.isNotEmpty() || deletedTodos.isNotEmpty(), oversized.values.toList())
}
