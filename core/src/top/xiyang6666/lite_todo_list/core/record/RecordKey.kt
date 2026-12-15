package top.xiyang6666.lite_todo_list.core.record

import kotlin.uuid.Uuid
import top.xiyang6666.lite_todo_list.core.model.TodoOccurrenceId

internal val CATEGORY_ORDER_ID = Uuid.parse("ffffffff-ffff-ffff-ffff-ffffffffffff")
internal val SETTINGS_ID: Uuid = Uuid.NIL

internal fun TodoOccurrenceId.recordKey(): String = "$templateId/$publishAt"

internal fun recordKey(id: Uuid, value: RecordValue?): String =
    (value as? RecordValue.TodoOccurrence)?.occurrence?.id?.recordKey() ?: id.toString()
