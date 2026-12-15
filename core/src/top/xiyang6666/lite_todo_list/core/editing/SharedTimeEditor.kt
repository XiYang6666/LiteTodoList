package top.xiyang6666.lite_todo_list.core.editing

import kotlin.time.Clock
import kotlin.uuid.Uuid
import top.xiyang6666.lite_todo_list.core.record.*
import top.xiyang6666.lite_todo_list.core.sync.*

internal fun ClientState.archiveSharedTime(id: Uuid, archived: Boolean, expected: RecordValue?, clock: Clock): ClientState {
    if (expected != null) checkTarget(id, expected)
    val current = visibleValue(id.toString()) as? SharedTime ?: error("Unknown shared time")
    return save(id, when (current) {
        is SharedDateRange -> current.copy(archived = archived)
        is SharedRecurrence -> current.copy(archived = archived)
        is SharedTimeSlot -> current.copy(archived = archived)
    }, clock)
}
