package top.xiyang6666.lite_todo_list.core.sync

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import top.xiyang6666.lite_todo_list.core.model.Todo
import top.xiyang6666.lite_todo_list.core.model.TodoOccurrenceId
import kotlin.time.Instant
import kotlin.uuid.Uuid

@Serializable
data class ClientState(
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
)

data class SyncConflict(
    val recordId: Uuid,
    val local: RecordValue?,
    val remote: VersionedRecord?,
    val occurrenceId: TodoOccurrenceId? = null,
)
