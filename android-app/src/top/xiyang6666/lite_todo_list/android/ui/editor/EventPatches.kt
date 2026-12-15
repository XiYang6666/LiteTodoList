package top.xiyang6666.lite_todo_list.android.ui.editor

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.datetime.LocalDate
import kotlinx.serialization.Serializable
import kotlin.uuid.Uuid
import top.xiyang6666.lite_todo_list.android.agenda.Agenda
import top.xiyang6666.lite_todo_list.android.ui.components.LocalPickerGroup
import top.xiyang6666.lite_todo_list.android.ui.components.DateField
import top.xiyang6666.lite_todo_list.android.ui.components.EditorBlock
import top.xiyang6666.lite_todo_list.android.ui.components.EditorError
import top.xiyang6666.lite_todo_list.core.model.*
import top.xiyang6666.lite_todo_list.core.record.ResolvedEvent
import top.xiyang6666.lite_todo_list.core.record.SharedTimeSlot

@Serializable
internal data class PatchDraft(
    val exclusions: Set<EventPatch>,
    val additions: Set<EventPatch>,
) {
    constructor(event: Event?) : this(event?.exclusions.orEmpty(), event?.additions.orEmpty())

    fun remove(times: Set<EventPatch>) = PatchDraft(exclusions - times, additions - times)
}

private fun ResolvedEvent.patchOrder() = compareBy<EventPatch>(
    { it.date }, { fixedTime(it)?.literalSlot?.start }, { fixedTime(it)?.literalSlot?.duration },
)

@Composable
internal fun PatchList(source: ResolvedEvent, remove: ((EventPatch) -> Unit)? = null) {
    val inactive = remember(source) { source.inactivePatches() }
    for (patch in (source.exclusions + source.additions).sortedWith(source.patchOrder())) {
        val excluded = patch in source.exclusions
        val action = if (excluded) "取消" else "额外添加"
        val reason = when {
            patch !in inactive -> ""
            excluded -> "（失效，规则未匹配）"
            source.fixedTime(patch) in source.originalTimes(patch.date) -> "（与规则重合）"
            else -> "（失效，时段不可用）"
        }
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Text("$action ${patch.date} ${patch.slot?.slotSummary(source.resolver) ?: "全天"}$reason", Modifier.weight(1f),
                color = if (reason.isEmpty()) LocalContentColor.current else MaterialTheme.colorScheme.error)
            if (remove != null) TextButton({ remove(patch) }) {
                Text(if (excluded && reason.isEmpty()) "恢复" else "移除")
            }
        }
    }
}

@Composable
internal fun PatchEditor(agenda: Agenda, source: ResolvedEvent, draft: PatchDraft,
    ready: Boolean, change: (PatchDraft) -> Unit) {
    var adding by rememberSaveable { mutableStateOf<Boolean?>(null) }
    val inactive = remember(source) { source.inactivePatches() }
    EditorBlock("例外事件") {
        Text("按事件所在时区的日期和完整时段匹配。修改一次日程时，先取消原时段，再单独添加新时段。",
            style = MaterialTheme.typography.bodySmall)
        Row {
            TextButton({ adding = false }, enabled = ready) { Text("取消某次") }
            TextButton({ adding = true }, enabled = ready) { Text("额外添加一次") }
        }
        if (!ready) Text("请先完成规则和时区设置。")
        else {
            PatchList(source) { change(draft.remove(setOf(it))) }
            if (inactive.isNotEmpty()) {
                Text("失效或重合的例外会保留，规则再次变化时可能生效。")
                TextButton({ change(draft.remove(inactive)) }) { Text("清理失效和重合记录（${inactive.size}）") }
            }
        }
    }
    if (ready) adding?.let { add ->
        CompositionLocalProvider(LocalPickerGroup provides null) {
            PatchDialog(agenda, source, add, { adding = null }) { patch ->
                change(if (add) draft.copy(additions = draft.additions + patch)
                    else draft.copy(exclusions = draft.exclusions + patch))
                adding = null
            }
        }
    }
}

@Composable
private fun PatchDialog(agenda: Agenda, source: ResolvedEvent, add: Boolean,
    close: () -> Unit, select: (EventPatch) -> Unit) {
    var day by rememberSaveable { mutableStateOf(agenda.today.toString()) }
    var allDay by rememberSaveable { mutableStateOf(true) }
    var start by rememberSaveable { mutableStateOf("09:00") }
    var end by rememberSaveable { mutableStateOf("10:00") }
    var picking by rememberSaveable { mutableStateOf(false) }
    var link by rememberSaveable { mutableStateOf<String?>(null) }
    if (picking) {
        SharedValuePicker(agenda, TimeKind.SLOT, multiple = false, close = { picking = false }) { choices ->
            val choice = choices.single()
            val time = (choice.time as SharedTimeSlot).value
            start = time.start.toString()
            end = time.endLabel()
            link = choice.id?.toString()
            picking = false
        }
        return
    }
    val date = LocalDate.parse(day)
    val original = source.originalTimes(date)
    val reference = link?.let { FieldValue.Reference<DayTimeSlot>(Uuid.parse(it)) }
    val slot = when {
        allDay -> null
        reference != null -> reference
        else -> runCatching { FieldValue.Literal(eventTimeSlot(start, end)) }.getOrNull()
    }
    val patch = EventPatch(date, slot)
    val fixed = source.fixedTime(patch)
    val error = when {
        !add -> null
        !allDay && slot == null -> "结束时间必须晚于开始时间"
        fixed == null -> "关联时段不可用，请重新选择"
        fixed in source.exclusions -> "此时段已取消，请在例外列表中恢复"
        fixed in source.additionTimes || fixed in original -> "此时段已存在"
        patch in source.copy(additions = setOf(patch)).inactivePatches() -> "此时段在当前时区不可用"
        else -> null
    }
    AlertDialog(onDismissRequest = close, title = { Text(if (add) "额外添加一次" else "选择要取消的时段") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                DateField("日期", date) { day = it.toString() }
                if (add) {
                    CheckRow("全天", allDay) { allDay = it }
                    if (!allDay) {
                        Text("时区 ${source.zoneId}")
                        if (reference == null) {
                            TimeSlotEditor(start, end) { a, b -> start = a; end = b }
                        } else {
                            Text(reference.slotSummary(source.resolver))
                            TextButton({
                                source.resolver.slot(reference)?.let {
                                    start = it.start.toString()
                                    end = it.endLabel()
                                }
                                link = null
                            }) { Text("解除关联") }
                        }
                        TextButton({ picking = true }) { Text("选择共享时段") }
                    }
                    EditorError(error)
                } else {
                    val choices = original - source.exclusions - source.additionTimes
                    if (choices.isEmpty()) Text("当天没有可取消的原始时段。额外添加的时段可在例外列表中移除。")
                    for (choice in choices.sortedWith(source.patchOrder())) {
                        TextButton({ select(choice) }) { Text("取消 ${choice.literalSlot?.slotLabel() ?: "全天"}") }
                    }
                }
            }
        },
        confirmButton = { if (add) TextButton({ select(patch) }, enabled = error == null) { Text("添加") } },
        dismissButton = { TextButton(close) { Text("返回") } })
}
