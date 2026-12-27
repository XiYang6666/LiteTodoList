package top.xiyang6666.lite_todo_list.android.ui.editor

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.Role
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.json.Json
import top.xiyang6666.lite_todo_list.android.calendar.MONTH_PAGE_COUNT
import top.xiyang6666.lite_todo_list.android.calendar.monthPage
import top.xiyang6666.lite_todo_list.android.calendar.monthAtPage
import top.xiyang6666.lite_todo_list.android.ui.components.ConfirmDiscard
import top.xiyang6666.lite_todo_list.android.ui.components.DayMark
import top.xiyang6666.lite_todo_list.android.ui.components.PickerCalendar
import top.xiyang6666.lite_todo_list.android.ui.components.EditorForm
import top.xiyang6666.lite_todo_list.android.ui.components.LocalPickerToday
import kotlinx.serialization.Serializable
import kotlin.uuid.Uuid
import top.xiyang6666.lite_todo_list.android.agenda.Agenda
import top.xiyang6666.lite_todo_list.android.ui.components.LocalPickerGroup
import top.xiyang6666.lite_todo_list.android.ui.components.DateField
import top.xiyang6666.lite_todo_list.android.ui.components.EditorBlock
import top.xiyang6666.lite_todo_list.android.ui.components.EditorError
import top.xiyang6666.lite_todo_list.core.model.*
import top.xiyang6666.lite_todo_list.core.record.ResolvedEvent
import top.xiyang6666.lite_todo_list.core.record.ResolvedEventRule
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
    { it.date }, { fixedTime(it)?.literalSlot?.start }, { fixedTime(it)?.literalSlot?.end?.toNanosecondOfDay() ?: Long.MAX_VALUE },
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
            TextButton({ adding = false }, enabled = ready) { Text("批量取消或恢复") }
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
        val today = agenda.now.toLocalDateTime(source.zoneId?.let(TimeZone::of) ?: agenda.zone).date
        if (add) CompositionLocalProvider(LocalPickerGroup provides null, LocalPickerToday provides today) {
            AdditionDialog(agenda, source, today, { adding = null }) { patch ->
                change(draft.copy(additions = draft.additions + patch))
                adding = null
            }
        } else ExclusionEditor(source, today, draft, { adding = null }) {
            change(it)
            adding = null
        }
    }
}

internal fun PatchDraft.dayMark(date: LocalDate, originals: Set<EventPatch>, initial: PatchDraft): DayMark? {
    if (exclusions.any { it.date == date && it !in initial.exclusions } ||
        initial.exclusions.any { it.date == date && it !in exclusions } ||
        initial.additions.any { it.date == date && it !in additions }) return DayMark.CHANGED
    if (originals.any { it !in exclusions } || additions.any { it.date == date }) return DayMark.AVAILABLE
    return if (originals.isEmpty()) null else DayMark.CANCELLED
}

internal fun PatchDraft.setExcluded(times: Set<EventPatch>, selected: Boolean) =
    copy(exclusions = if (selected) exclusions + times else exclusions - times)

@Composable
private fun ExclusionEditor(source: ResolvedEvent, today: LocalDate, initial: PatchDraft,
    close: () -> Unit, apply: (PatchDraft) -> Unit) {
    var json by rememberSaveable { mutableStateOf(Json.encodeToString(initial)) }
    val draft = remember(json) { Json.decodeFromString<PatchDraft>(json) }
    fun update(value: PatchDraft) { json = Json.encodeToString(value) }
    val firstDay = (source.rules.singleOrNull() as? ResolvedEventRule.Once)?.date ?: today
    var selected by rememberSaveable { mutableStateOf(firstDay.toString()) }
    val pager = rememberPagerState(firstDay.monthPage) { MONTH_PAGE_COUNT }
    val month = monthAtPage(pager.currentPage)
    val day = LocalDate.parse(selected).takeIf { it.monthPage == pager.currentPage } ?: month
    val originals = remember(source, day) { source.originalTimes(day) }
    val extra = initial.additions.filter { it.date == day }
    val inactive = remember(source) { source.inactivePatches() }
    val choices = originals - extra.filter { it in draft.additions }.mapNotNull(source::fixedTime).toSet()
    val cancelled = (draft.exclusions - initial.exclusions).size
    val restored = (initial.exclusions - draft.exclusions).size
    val removed = (initial.additions - draft.additions).size
    var discard by rememberSaveable { mutableStateOf(false) }
    val requestClose = { if (draft == initial) close() else discard = true }
    EditorForm("取消或恢复时段", "确定（取消 $cancelled · 恢复 $restored · 移除 $removed）",
        rememberScrollState(), requestClose, { apply(draft) }, enabled = draft != initial) {
        Text("实心圆有事件，空心圆已取消，方块待确认。", style = MaterialTheme.typography.bodySmall)
        PickerCalendar(pager, day, today, mark = { date ->
            val times = remember(source, date) { source.originalTimes(date) }
            draft.dayMark(date, times, initial)
        }) { selected = it.toString() }
        HorizontalDivider()
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("$day · ${source.zoneId.orEmpty()}", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            if (choices.size > 1) {
                val all = choices.all { it in draft.exclusions }
                TextButton({ update(draft.setExcluded(choices, !all)) }) { Text(if (all) "全部恢复" else "全部取消") }
            }
        }
        if (choices.isEmpty() && extra.isEmpty()) Text("当天没有可操作的时段")
        for (patch in choices.sortedWith(source.patchOrder())) {
            ExclusionRow(patch in draft.exclusions, "取消 ${patch.literalSlot?.slotLabel() ?: "全天"}") {
                update(draft.setExcluded(setOf(patch), it))
            }
        }
        for (patch in extra.sortedWith(source.patchOrder())) {
            val reason = if (patch in inactive) "（失效或与规则重合）" else ""
            ExclusionRow(patch !in draft.additions, "移除额外添加的 ${patch.slot?.slotSummary(source.resolver) ?: "全天"}$reason") {
                update(draft.copy(additions = if (it) draft.additions - patch else draft.additions + patch))
            }
        }
    }
    ConfirmDiscard(discard, { discard = false }, close)
}

@Composable
private fun ExclusionRow(checked: Boolean, label: String, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(checked, role = Role.Checkbox, onValueChange = change),
        verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked, null, Modifier.padding(horizontal = 12.dp))
        Text(label)
    }
}

@Composable
private fun AdditionDialog(agenda: Agenda, source: ResolvedEvent, today: LocalDate,
    close: () -> Unit, select: (EventPatch) -> Unit) {
    var day by rememberSaveable { mutableStateOf(today.toString()) }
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
        !allDay && slot == null -> "结束时间必须晚于开始时间"
        fixed == null -> "关联时段不可用，请重新选择"
        fixed in source.exclusions -> "此时段已取消，请在例外列表中恢复"
        fixed in source.additionTimes || fixed in original -> "此时段已存在"
        patch in source.copy(additions = setOf(patch)).inactivePatches() -> "此时段在当前时区不可用"
        else -> null
    }
    AlertDialog(onDismissRequest = close, title = { Text("额外添加一次") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                DateField("日期", date) { day = it.toString() }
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
            }
        },
        confirmButton = { TextButton({ select(patch) }, enabled = error == null) { Text("添加") } },
        dismissButton = { TextButton(close) { Text("返回") } })
}
