package top.xiyang6666.lite_todo_list.core.sync

import kotlinx.serialization.Serializable
import top.xiyang6666.lite_todo_list.core.model.TodoOccurrenceId
import kotlin.time.Instant
import kotlin.uuid.Uuid

@Serializable
data class ClientState(
    val cursor: Long? = null,
    val records: Map<String, VersionedRecord> = emptyMap(),
    val pending: List<PendingEdit> = emptyList(),
)

@Serializable
data class PendingEdit(
    val operation: SyncOperation,
    val updatedAt: Instant,
    val conflicted: Boolean = false,
)

data class SyncConflict(
    val recordId: Uuid,
    val local: RecordValue?,
    val remote: VersionedRecord?,
    val occurrenceId: TodoOccurrenceId? = null,
)
