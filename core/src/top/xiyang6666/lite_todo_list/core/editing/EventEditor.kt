package top.xiyang6666.lite_todo_list.core.editing

import kotlin.time.Clock
import kotlin.uuid.Uuid
import top.xiyang6666.lite_todo_list.core.model.Event
import top.xiyang6666.lite_todo_list.core.record.*
import top.xiyang6666.lite_todo_list.core.sync.*

internal fun ClientState.saveSchedule(id: Uuid, current: RecordValue?, event: Event, clock: Clock): ClientState {
    val resolver = EventResolver(sharedTimes())
    // Existing exceptions may be inactive while their shared slot is unavailable.
    val previous = (current as? RecordValue.Event)?.event?.additions.orEmpty()
    require(event.rules.all { resolver.resolve(it) != null } &&
        event.additions.all { patch ->
            patch in previous || patch.slot == null || resolver.slot(patch.slot) != null
        }
    ) { "共享时间已失效，请重新选择" }
    return save(id, RecordValue.Event(event), clock)
}
