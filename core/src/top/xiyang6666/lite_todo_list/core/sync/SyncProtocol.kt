package top.xiyang6666.lite_todo_list.core.sync

import kotlinx.datetime.TimeZone
import kotlinx.serialization.Serializable
import top.xiyang6666.lite_todo_list.core.model.Event
import top.xiyang6666.lite_todo_list.core.model.Todo
import top.xiyang6666.lite_todo_list.core.model.TodoOccurrence
import top.xiyang6666.lite_todo_list.core.model.TodoOccurrenceId
import top.xiyang6666.lite_todo_list.core.model.TodoTemplateHistory
import kotlin.time.Instant
import kotlin.uuid.Uuid

@Serializable
sealed interface RecordValue {
    @Serializable
    data class Task(val todo: Todo) : RecordValue

    @Serializable
    data class Activity(val event: Event) : RecordValue

    @Serializable
    data class Template(val history: TodoTemplateHistory) : RecordValue

    @Serializable
    data class Occurrence(val occurrence: TodoOccurrence) : RecordValue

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
) {
    init {
        require(baseVersion == null || baseVersion > 0)
        require(if (recordId == SETTINGS_ID) value is RecordValue.Settings else value !is RecordValue.Settings)
        require(value !is RecordValue.Occurrence || value.occurrence.id.templateId == recordId)
    }

    val key: String get() = recordKey(recordId, value)
}

@Serializable
data class SyncRequest(val cursor: Long?, val operation: SyncOperation? = null)

@Serializable
data class SyncResponse(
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

internal val SETTINGS_ID: Uuid = Uuid.NIL

internal fun TodoOccurrenceId.recordKey(): String = "$templateId/$publishAt"

private fun recordKey(id: Uuid, value: RecordValue?): String =
    (value as? RecordValue.Occurrence)?.occurrence?.id?.recordKey() ?: id.toString()
