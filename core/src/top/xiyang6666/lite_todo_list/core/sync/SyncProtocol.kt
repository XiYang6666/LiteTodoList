package top.xiyang6666.lite_todo_list.core.sync

import kotlinx.datetime.TimeZone
import top.xiyang6666.lite_todo_list.core.model.Category as CategoryModel
import kotlinx.serialization.Serializable
import top.xiyang6666.lite_todo_list.core.model.Event as EventModel
import top.xiyang6666.lite_todo_list.core.model.Todo as TodoModel
import top.xiyang6666.lite_todo_list.core.model.TodoOccurrence as TodoOccurrenceModel
import top.xiyang6666.lite_todo_list.core.model.TodoOccurrenceId
import top.xiyang6666.lite_todo_list.core.model.TodoTemplateHistory as TodoTemplateHistoryModel
import kotlin.time.Instant
import kotlin.uuid.Uuid

@Serializable
sealed interface RecordValue {
    @Serializable
    data class Category(val category: CategoryModel) : RecordValue

    @Serializable
    data class CategoryOrder(val categoryIds: List<Uuid>) : RecordValue {
        init {
            require(categoryIds.distinct().size == categoryIds.size)
            require(SETTINGS_ID !in categoryIds && CATEGORY_ORDER_ID !in categoryIds)
        }
    }

    @Serializable
    data class Todo(val todo: TodoModel) : RecordValue

    @Serializable
    data class Event(val event: EventModel) : RecordValue

    @Serializable
    data class TodoTemplateHistory(val history: TodoTemplateHistoryModel) : RecordValue

    @Serializable
    data class TodoOccurrence(val occurrence: TodoOccurrenceModel) : RecordValue

    @Serializable
    data class Settings(val defaultZoneId: String) : RecordValue {
        init { TimeZone.of(defaultZoneId) }
    }
}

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

internal val CATEGORY_ORDER_ID = Uuid.parse("ffffffff-ffff-ffff-ffff-ffffffffffff")
internal val SETTINGS_ID: Uuid = Uuid.NIL

internal fun TodoOccurrenceId.recordKey(): String = "$templateId/$publishAt"

private fun recordKey(id: Uuid, value: RecordValue?): String =
    (value as? RecordValue.TodoOccurrence)?.occurrence?.id?.recordKey() ?: id.toString()
