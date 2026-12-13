package top.xiyang6666.lite_todo_list.android.ui.editor

import androidx.compose.ui.res.stringResource
import top.xiyang6666.lite_todo_list.android.R
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.res.painterResource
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
        TimeField(stringResource(R.string.start_time), start, Modifier.weight(1f)) { change(it, end) }
        TimeField(stringResource(R.string.end_time), end, Modifier.weight(1f), allowEndOfDay = true) { change(start, it) }
    }
}

internal val SlotDraftSaver = Saver<List<SlotDraft>, String>(
    save = { Json.encodeToString(it) },
    restore = { Json.decodeFromString<List<SlotDraft>>(it) },
)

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
    // Submit reads the current list from state, even when the button retains its callback.
    var slots by rememberSaveable(stateSaver = SlotDraftSaver) {
        mutableStateOf<List<SlotDraft>>(initialSlots?.map { SlotDraft.from(it) } ?: listOf(SlotDraft.Literal()))
    }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    var targetJson by rememberSaveable { mutableStateOf<String?>(null) }
    val target = targetJson?.let { Json.decodeFromString<PickerTarget>(it) }
    var creating by rememberSaveable { mutableStateOf<String?>(null) }
    // An independent save can finish just before the refreshed agenda arrives.
    var created by rememberSaveable { mutableStateOf("{}") }
    val extra = remember(created) { Json.decodeFromString<Map<String, SharedTime>>(created) }
    fun lookup(id: String?): SharedTime? = id?.let { resolver.library[Uuid.parse(it)] ?: extra[it] }
    val range = lookup(rangeId) as? SharedDateRange
    val pattern = lookup(repeatId) as? SharedRecurrence
    fun setSlots(updated: List<SlotDraft>) {
        slots = updated
        error = null
    }
    fun choose(destination: PickerTarget) {
        targetJson = Json.encodeToString(destination)
    }
    fun dismiss() {
        targetJson = null
        creating = null
    }
    fun apply(destination: PickerTarget, choices: List<TimeChoice>) {
        when (destination) {
            PickerTarget.DateRange -> {
                val choice = choices.single()
                val dates = (choice.time as SharedDateRange).value
                from = dates.start.toString()
                through = dates.endInclusive.toString()
                rangeId = choice.id?.toString()
            }
            PickerTarget.Recurrence -> {
                val choice = choices.single()
                repeatSeed = Json.encodeToString((choice.time as SharedRecurrence).value)
                revision++
                repeatId = choice.id?.toString()
            }
            is PickerTarget.Slots -> setSlots(slots.applySlots(destination, choices))
        }
        dismiss()
        error = null
    }
    fun create(destination: PickerTarget, value: () -> SharedTime) {
        try {
            creating = Json.encodeToString<SharedTime>(value())
            choose(destination)
        } catch (ex: IllegalArgumentException) {
            error = ex.message
        }
    }
    fun currentDates() = requireNotNull(dateRange(from, through)) { "日期范围无效" }
    fun currentRepeat() = requireNotNull(repeat.value) { "请至少选择一周中的一天" }
    EditorForm(stringResource(R.string.event_rule), stringResource(R.string.action_apply_rule), rememberScrollState(), close, backLabel = stringResource(R.string.action_cancel),
        saveState = EditorSave(error = error), submit = {
            try {
                val dates = rangeId?.let { FieldValue.Reference(Uuid.parse(it)) } ?: FieldValue.Literal(currentDates())
                val recurrence = repeatId?.let { FieldValue.Reference(Uuid.parse(it)) } ?: FieldValue.Literal(currentRepeat())
                val schedule = if (allDay) EventDaySchedule.AllDay else slots.toSchedule()
                save(EventRule(dates, schedule, recurrence))
            } catch (ex: IllegalArgumentException) {
                error = ex.message
            }
    }) {
        EditorBlock(if (rangeId == null) null else TimeKind.DATES.label) {
            FieldControls(rangeId, range, { choose(PickerTarget.DateRange) },
                { create(PickerTarget.DateRange) { SharedDateRange(TimeKind.DATES.label, currentDates()) } },
                { apply(PickerTarget.DateRange, listOf(TimeChoice(null, range ?: SharedDateRange(TimeKind.DATES.label, agenda.today..agenda.today)))) },
                label = TimeKind.DATES.label) {
                DateRangeFields(from, { from = it; error = null }, through, { through = it; error = null })
            }
        }
        EditorBlock(TimeKind.SLOT.label) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(allDay, { allDay = true; error = null }, label = { Text("全天") })
                FilterChip(!allDay, { allDay = false }, label = { Text("分时段") })
            }
            if (!allDay) {
                slots.forEachIndexed { i, draft ->
                    val id = (draft as? SlotDraft.Reference)?.id?.toString()
                    val linked = lookup(id) as? SharedTimeSlot
                    val destination = PickerTarget.ReplaceSlot(i)
                    FieldControls(id, linked, { choose(destination) },
                        { create(destination) { SharedTimeSlot(TimeKind.SLOT.label, (draft as SlotDraft.Literal).value()) } },
                        {
                            val literal = linked?.let { SlotDraft.Literal(it.value) } ?: SlotDraft.Literal()
                            setSlots(slots.replaceSlot(i, literal))
                        },
                        if (slots.size > 1) ({ setSlots(slots.filterIndexed { j, _ -> i != j }) }) else null,
                        "时段 ${i + 1}", isSlot = true) {
                        if (draft is SlotDraft.Literal) TimeSlotEditor(draft.start, draft.end) { start, end ->
                            setSlots(slots.replaceSlot(i, SlotDraft.Literal(start, end)))
                        }
                    }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton({ setSlots(slots + SlotDraft.Literal()) }) {
                        ActionLabel(R.drawable.ic_add, "添加时段")
                    }
                    TextButton({ choose(PickerTarget.AppendSlots) }) {
                        ActionLabel(R.drawable.ic_library_books, "选择已有${TimeKind.SLOT.label}")
                    }
                }
            }
        }
        EditorBlock(if (repeatId == null) null else TimeKind.REPEAT.label) {
            FieldControls(repeatId, pattern, { choose(PickerTarget.Recurrence) },
                { create(PickerTarget.Recurrence) { SharedRecurrence(TimeKind.REPEAT.label, currentRepeat()) } },
                { apply(PickerTarget.Recurrence, listOf(TimeChoice(null, pattern ?: SharedRecurrence(TimeKind.REPEAT.label, Recurrence.Daily)))) },
                label = TimeKind.REPEAT.label) {
                key(revision) { RecurrenceEditor(repeat) { error = null } }
            }
            IntervalHint(if (repeatId != null) pattern?.value else repeat.value,
                if (rangeId != null) range?.value?.start else dateRange(from, through)?.start)
        }
    }
    if (target != null) {
        val json = creating
        if (json == null) {
            SharedValuePicker(agenda, target.kind, target == PickerTarget.AppendSlots, ::dismiss) { apply(target, it) }
        } else {
            val time = Json.decodeFromString<SharedTime>(json)
            SharedTimeEditor(agenda, actions, time.kind, null, time, ::dismiss) { id, saved, link ->
                created = Json.encodeToString(extra + (id.toString() to saved))
                if (link) apply(target, listOf(TimeChoice(id, saved)))
            }
        }
    }
}

@Composable
private fun FieldControls(
    id: String?, time: SharedTime?, choose: () -> Unit, create: () -> Unit, detach: () -> Unit,
    remove: (() -> Unit)? = null, label: String, isSlot: Boolean = false, content: @Composable () -> Unit,
) {
    var details by rememberSaveable(id) { mutableStateOf(false) }
    if (id == null) {
        FlowRow(
            Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            Text(label, style = MaterialTheme.typography.titleMedium)
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (!isSlot) TextButton(choose, Modifier.weight(1f, fill = false)) {
                    ActionLabel(R.drawable.ic_library_books, "选择已有$label")
                }
                MoreMenu { hide ->
                    if (isSlot) MenuAction("替换当前时段", hide, icon = R.drawable.ic_swap_horiz, action = choose)
                    MenuAction("保存到共享时间库", hide, icon = R.drawable.ic_bookmark_add, action = create)
                    if (remove != null) MenuAction("移除时段", hide, destructive = true, icon = R.drawable.ic_delete_outline, action = remove)
                }
            }
        }
        content()
    } else {
        LinkedValueCard(time) {
            MoreMenu { hide ->
                MenuAction("更换关联", hide, icon = R.drawable.ic_swap_horiz, action = choose)
                MenuAction(if (time != null) "解除关联并编辑" else "改为手动填写", hide,
                    icon = if (time != null) R.drawable.ic_link_off else R.drawable.ic_edit, action = detach)
                if (time != null) MenuAction("查看共享时间", hide) { details = true }
                if (remove != null) MenuAction("移除时段", hide, destructive = true, icon = R.drawable.ic_delete_outline, action = remove)
            }
        }
    }
    if (details && time != null) {
        AlertDialog(onDismissRequest = { details = false }, title = { Text(time.name) },
            text = { Column(Modifier.verticalScroll(rememberScrollState())) {
                TimeSummary(time)
                Text("可在事件页的「管理共享时间」中修改。")
            } }, confirmButton = { TextButton({ details = false }) { Text(stringResource(R.string.action_close)) } })
    }
}

@Composable
private fun LinkedValueCard(time: SharedTime?, menu: @Composable () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = MaterialTheme.shapes.medium) {
        Row(Modifier.fillMaxWidth().padding(12.dp)) {
            Column(Modifier.weight(1f)) {
                if (time == null) EditorError("共享时间不可用，请同步或更换关联")
                else {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(painterResource(R.drawable.ic_link), "已关联", Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                        Text(time.name + if (time.archived) "（已归档）" else "", color = MaterialTheme.colorScheme.primary)
                    }
                    TimeSummary(time)
                }
            }
            menu()
        }
    }
}
