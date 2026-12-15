package top.xiyang6666.lite_todo_list.core.sync

import kotlin.time.Instant
import kotlin.uuid.Uuid
import kotlinx.serialization.Serializable
import top.xiyang6666.lite_todo_list.core.record.CATEGORY_ORDER_ID
import top.xiyang6666.lite_todo_list.core.record.RecordValue
import top.xiyang6666.lite_todo_list.core.record.SETTINGS_ID
import top.xiyang6666.lite_todo_list.core.record.SharedTime
import top.xiyang6666.lite_todo_list.core.record.recordKey

@Serializable
data class VersionedRecord(
    val id: Uuid,
    val version: Long,
    val updatedAt: Instant,
    val value: RecordValue?,
) {
    /** Storage key shared by clients and servers, including for individual template occurrences. */
    val key: String get() = recordKey(id, value)
}

@Serializable
data class SyncOperation(
    val operationId: Uuid,
    val recordId: Uuid,
    val baseVersion: Long?,
    val value: RecordValue?,
    val sharedEditAt: Instant? = null,
) {
    init {
        require(sharedEditAt == null || value is SharedTime)
        require((recordId == CATEGORY_ORDER_ID) == (value is RecordValue.CategoryOrder))
        require(baseVersion == null || baseVersion > 0)
        require(if (recordId == SETTINGS_ID) value is RecordValue.Settings else value !is RecordValue.Settings)
        require(value !is RecordValue.TodoOccurrence || value.occurrence.id.templateId == recordId)
    }

    val key: String get() = recordKey(recordId, value)
}

@Serializable
data class WorkspaceInfo(val workspaceId: Uuid)

class WorkspaceMismatch : IllegalStateException("Data workspace changed")

@Serializable
data class SyncRequest(val workspaceId: Uuid, val cursor: Long?, val operation: SyncOperation? = null)

@Serializable
data class SyncResponse(
    val workspaceId: Uuid,
    val cursor: Long,
    val records: List<VersionedRecord>,
    val result: OperationResult? = null,
)

@Serializable
sealed interface OperationResult {
    @Serializable
    data class Applied(val version: Long) : OperationResult

    @Serializable
    data object Conflict : OperationResult
}

fun interface SyncTransport {
    fun exchange(request: SyncRequest): SyncResponse
}
