package top.xiyang6666.lite_todo_list.android.ui.editor

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.Json
import top.xiyang6666.lite_todo_list.android.agenda.Agenda
import top.xiyang6666.lite_todo_list.android.ui.agenda.AgendaViewModel
import top.xiyang6666.lite_todo_list.android.ui.components.*
import top.xiyang6666.lite_todo_list.core.model.*
import top.xiyang6666.lite_todo_list.core.sync.*
import kotlin.uuid.Uuid


@Composable
internal fun TimeSlotEditor(start: String, end: String, change: (String, String) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TimeField("开始时间", start, Modifier.weight(1f)) { change(it, end) }
        TimeField("结束时间", end, Modifier.weight(1f), allowEndOfDay = true) { change(start, it) }
    }
}

private typealias SlotDraft = Triple<String?, String, String>

private fun slotDraft(value: DayTimeSlot?, id: Uuid? = null): SlotDraft =
    Triple(id?.toString(), value?.start?.toString() ?: "09:00", value?.endLabel() ?: "10:00")

private fun FieldValue<*>.link() = (this as? FieldValue.Reference)?.id?.toString()

@Composable
internal fun EventRuleEditor(
    agenda: Agenda, actions: AgendaViewModel, rule: EventRule?, close: () -> Unit, save: (EventRule) -> Unit,
) {
    val resolver = agenda.resolver
    val initialDates = rule?.let { resolver.dates(it.dateRange) } ?: (agenda.today..agenda.today)
    var from by rememberSaveable { mutableStateOf(initialDates.start.toString()) }
    var through by rememberSaveable { mutableStateOf(initialDates.endInclusive.toString()) }
    var rangeId by rememberSaveable { mutableStateOf(rule?.dateRange?.link()) }
    var repeatId by rememberSaveable { mutableStateOf(rule?.recurrence?.link()) }
    var repeatSeed by rememberSaveable { mutableStateOf(rule?.let { resolver.recurrence(it.recurrence) }?.let { Json.encodeToString(it) }) }
    var revision by rememberSaveable { mutableIntStateOf(0) }
    val repeat = key(revision) { rememberRepeatDraft(repeatSeed?.let { Json.decodeFromString<Recurrence>(it) }) }
    val initialSlots = (rule?.daySchedule as? EventDaySchedule.TimeSlots)?.slots
    var allDay by rememberSaveable { mutableStateOf(initialSlots == null) }
    var slotsJson by rememberSaveable {
        mutableStateOf(Json.encodeToString(initialSlots?.map {
            slotDraft(resolver.slot(it), (it as? FieldValue.Reference)?.id)
        } ?: listOf(slotDraft(null))))
    }
    val slots = remember(slotsJson) { Json.decodeFromString<List<SlotDraft>>(slotsJson) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    var picker by rememberSaveable { mutableStateOf<TimeKind?>(null) }
    var index by rememberSaveable { mutableIntStateOf(-1) }
    var creating by rememberSaveable { mutableStateOf<String?>(null) }
    // An independent save can finish just before the refreshed agenda arrives.
    var created by rememberSaveable { mutableStateOf("{}") }
    val extra = remember(created) { Json.decodeFromString<Map<String, SharedTime>>(created) }
    fun lookup(id: String?): SharedTime? = id?.let { resolver.library[Uuid.parse(it)] ?: extra[it] }
    val range = lookup(rangeId) as? SharedDateRange
    val pattern = lookup(repeatId) as? SharedRecurrence
    fun setSlots(updated: List<SlotDraft>) {
        slotsJson = Json.encodeToString(updated)
        error = null
    }
    fun apply(choices: List<TimeChoice>) {
        val first = choices.first()
        val id = first.id?.toString()
        when (val time = first.time) {
            is SharedDateRange -> {
                from = time.value.start.toString()
                through = time.value.endInclusive.toString()
                rangeId = id
            }
            is SharedRecurrence -> {
                repeatSeed = Json.encodeToString(time.value)
                revision++
                repeatId = id
            }
            is SharedTimeSlot -> {
                val values = choices.map { slotDraft((it.time as SharedTimeSlot).value, it.id) }
                setSlots(if (index == -1) slots + values else slots.toMutableList().also { it[index] = values.single() })
            }
        }
        picker = null
        error = null
    }
    fun create(i: Int = -1, value: () -> SharedTime) {
        try {
            index = i
            creating = Json.encodeToString<SharedTime>(value())
        } catch (ex: IllegalArgumentException) {
            error = ex.message
        }
    }
    fun currentDates() = requireNotNull(dateRange(from, through)) { "日期范围无效" }
    fun currentRepeat() = requireNotNull(repeat.value) { "请至少选择一周中的一天" }
    fun submit() {
        try {
            val dates = rangeId?.let { FieldValue.Reference(Uuid.parse(it)) } ?: FieldValue.Literal(currentDates())
            val recurrence = repeatId?.let { FieldValue.Reference(Uuid.parse(it)) } ?: FieldValue.Literal(currentRepeat())
            val schedule = if (allDay) EventDaySchedule.AllDay else EventDaySchedule.TimeSlots(
                slots.mapIndexed { i, draft ->
                    draft.first?.let { FieldValue.Reference(Uuid.parse(it)) } ?: try {
                        FieldValue.Literal(eventTimeSlot(draft.second, draft.third))
                    } catch (ex: IllegalArgumentException) {
                        throw IllegalArgumentException("时段 ${i + 1} · ${ex.message}")
                    }
                }
            )
            save(EventRule(dates, schedule, recurrence))
        } catch (ex: IllegalArgumentException) {
            error = ex.message
        }
    }
    EditorForm("事件规则", "应用规则", rememberScrollState(), close, submit = ::submit, backLabel = "取消",
        saveState = EditorSave(error = error)) {
        EditorBlock(if (rangeId == null) null else "日期范围") {
            FieldControls(rangeId, range, { picker = TimeKind.DATES },
                { create { SharedDateRange("日期范围", currentDates()) } },
                { apply(listOf(TimeChoice(null, range ?: SharedDateRange("日期范围", agenda.today..agenda.today)))) },
                label = "日期范围") {
                DateRangeFields(from, { from = it; error = null }, through, { through = it; error = null })
            }
        }
        EditorBlock("时段") {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(allDay, { allDay = true; error = null }, label = { Text("全天") })
                FilterChip(!allDay, { allDay = false }, label = { Text("分时段") })
            }
            if (!allDay) {
                slots.forEachIndexed { i, draft ->
                    val linked = lookup(draft.first) as? SharedTimeSlot
                    FieldControls(draft.first, linked, { index = i; picker = TimeKind.SLOT },
                        { create(i) { SharedTimeSlot("时段", eventTimeSlot(draft.second, draft.third)) } },
                        { setSlots(slots.toMutableList().also { it[i] = slotDraft(linked?.value) }) },
                        if (slots.size > 1) ({ setSlots(slots.filterIndexed { j, _ -> i != j }) }) else null,
                        "时段 ${i + 1}") {
                        TimeSlotEditor(draft.second, draft.third) { start, end ->
                            setSlots(slots.toMutableList().also { it[i] = Triple(null, start, end) })
                        }
                    }
                }
                FlowRow {
                    TextButton({ setSlots(slots + slotDraft(null)) }) { Text("＋ 添加时段") }
                    TextButton({ index = -1; picker = TimeKind.SLOT }) { Text("使用已有时段") }
                }
            }
        }
        EditorBlock(if (repeatId == null) null else "重复设置") {
            FieldControls(repeatId, pattern, { picker = TimeKind.REPEAT },
                { create { SharedRecurrence("重复规则", currentRepeat()) } },
                { apply(listOf(TimeChoice(null, pattern ?: SharedRecurrence("重复规则", Recurrence.Daily)))) },
                label = "重复设置") {
                key(revision) { RecurrenceEditor(repeat) { error = null } }
            }
            IntervalHint(if (repeatId != null) pattern?.value else repeat.value,
                if (rangeId != null) range?.value?.start else dateRange(from, through)?.start)
        }
    }
    picker?.let { kind ->
        SharedValuePicker(agenda, kind, kind == TimeKind.SLOT && index == -1, { picker = null }, ::apply)
    }
    creating?.let { json ->
        val time = Json.decodeFromString<SharedTime>(json)
        SharedTimeEditor(agenda, actions, time.kind, null, time, { creating = null }) { id, saved, link ->
            created = Json.encodeToString(extra + (id.toString() to saved))
            if (link) apply(listOf(TimeChoice(id, saved)))
        }
    }
}

@Composable
private fun FieldControls(
    id: String?, time: SharedTime?, choose: () -> Unit, create: () -> Unit, detach: () -> Unit,
    remove: (() -> Unit)? = null, label: String, content: @Composable () -> Unit,
) {
    var details by rememberSaveable(id) { mutableStateOf(false) }
    if (id == null) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            TextButton(choose) { Text("使用已有") }
            MoreMenu { hide ->
                MenuAction("保存到共享库", hide, action = create)
                if (remove != null) MenuAction("移除时段", hide, destructive = true, action = remove)
            }
        }
        content()
    } else {
        LinkedValueCard(time) {
            MoreMenu { hide ->
                MenuAction("更换关联", hide, action = choose)
                MenuAction(if (time != null) "解除关联并编辑" else "改为手动填写", hide, action = detach)
                if (time != null) MenuAction("查看共享内容", hide) { details = true }
                if (remove != null) MenuAction("移除时段", hide, destructive = true, action = remove)
            }
        }
    }
    if (details && time != null) {
        AlertDialog(onDismissRequest = { details = false }, title = { Text(time.name) },
            text = { Column(Modifier.verticalScroll(rememberScrollState())) {
                TimeSummary(time)
                Text("可在事件页的「管理共享时间」中修改。")
            } }, confirmButton = { TextButton({ details = false }) { Text("关闭") } })
    }
}

@Composable
private fun LinkedValueCard(time: SharedTime?, menu: @Composable () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = MaterialTheme.shapes.medium) {
        Row(Modifier.fillMaxWidth().padding(12.dp)) {
            Column(Modifier.weight(1f)) {
                if (time == null) EditorError("关联不可用，请同步或更换关联")
                else {
                    Text("🔗 ${time.name}${if (time.archived) "（已归档）" else ""}", color = MaterialTheme.colorScheme.primary)
                    TimeSummary(time)
                }
            }
            menu()
        }
    }
}
