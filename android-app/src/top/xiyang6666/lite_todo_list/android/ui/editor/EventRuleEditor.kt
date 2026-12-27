package top.xiyang6666.lite_todo_list.android.ui.editor

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.Json
import top.xiyang6666.lite_todo_list.android.R
import top.xiyang6666.lite_todo_list.android.agenda.Agenda
import top.xiyang6666.lite_todo_list.android.ui.agenda.AgendaViewModel
import top.xiyang6666.lite_todo_list.android.ui.components.*
import top.xiyang6666.lite_todo_list.core.model.*
import top.xiyang6666.lite_todo_list.core.record.SharedTimeSlot

@Composable
internal fun TimeSlotEditor(
    start: String, end: String, menu: (@Composable () -> Unit)? = null, change: (String, String) -> Unit,
) {
    val from = rememberPicker()
    val through = rememberPicker()
    val startLabel = stringResource(R.string.start_time)
    val endLabel = stringResource(R.string.end_time)
    Column(Modifier.fillMaxWidth()) {
        TimeEntryHeader(menu) {
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                if (stackTimeFields(maxWidth.value, LocalDensity.current.fontScale, start, end)) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        PickerButton(startLabel, start, from, paired = through)
                        PickerButton(endLabel, end, through, paired = from)
                    }
                } else {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PickerButton(startLabel, start, from, Modifier.weight(1f), paired = through)
                        PickerButton(endLabel, end, through, Modifier.weight(1f), paired = from)
                    }
                }
            }
        }
        // Keep the same panel while switching endpoints, including during its exit animation.
        var lastEnd by remember { mutableStateOf(false) }
        val editingEnd = when {
            through.expanded -> true
            from.expanded -> false
            else -> lastEnd
        }
        SideEffect { lastEnd = editingEnd }
        TimePickerPanel(if (editingEnd) through else from, if (editingEnd) endLabel else startLabel,
            if (editingEnd) end else start, allowEndOfDay = editingEnd) {
            if (editingEnd) change(start, it) else change(it, end)
        }
    }
}

// Reserve button padding plus room for four Chinese label characters or the precise time.
internal fun stackTimeFields(widthDp: Float, fontScale: Float, start: String, end: String): Boolean {
    val textWidth = maxOf(56, maxOf(start.length, end.length) * 9)
    return widthDp < 2 * (48 + textWidth * fontScale) + 8
}

internal val SlotDraftSaver = Saver<List<SlotDraft>, String>(
    save = { Json.encodeToString(it) },
    restore = { Json.decodeFromString<List<SlotDraft>>(it) },
)

@Composable
internal fun EventRuleEditor(
    agenda: Agenda, actions: AgendaViewModel, rule: EventRule?, adding: Boolean, close: () -> Unit, save: (EventRule) -> Unit,
) {
    val initialSlots = (rule?.daySchedule as? EventDaySchedule.TimeSlots)?.slots
    var allDay by rememberSaveable { mutableStateOf(initialSlots == null) }
    // Submit reads the current list from state, even when the button retains its callback.
    var slots by rememberSaveable(stateSaver = SlotDraftSaver) {
        mutableStateOf<List<SlotDraft>>(initialSlots?.map { SlotDraft.from(it) } ?: listOf(SlotDraft.Literal()))
    }
    // A removed or replaced row must not transfer its open wheels to another slot.
    var slotRevision by rememberSaveable { mutableIntStateOf(0) }
    val recurring = rule as? EventRule.Recurring
    fun schedule() = if (allDay) EventDaySchedule.AllDay else slots.toSchedule()
    ScheduleRuleForm(
        agenda, actions, stringResource(if (adding) R.string.add_event_rule else R.string.edit_event_rule),
        RuleDatesDraft.initial(rule, agenda.resolver, agenda.today), recurring?.dateRange, recurring?.recurrence, close,
        onOnce = { save(EventRule.Once(it, schedule())) },
        onRecurring = { dates, repeat, anchor -> save(EventRule.Recurring(dates, schedule(), repeat, anchor)) },
        onSlots = { target, choices ->
            slots = slots.applySlots(target, choices)
            if (target is PickerTarget.ReplaceSlot) slotRevision++
        },
    ) {
        fun setSlots(updated: List<SlotDraft>) {
            slots = updated
            clearError()
        }
        EditorBlock(TimeKind.SLOT.label) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(allDay, { allDay = true; clearError() }, label = { Text(stringResource(R.string.rule_all_day)) })
                FilterChip(!allDay, { allDay = false }, label = { Text(stringResource(R.string.rule_time_slots)) })
            }
            if (!allDay) {
                for ((i, draft) in slots.withIndex()) key(slotRevision, i) {
                    val id = (draft as? SlotDraft.Reference)?.id?.toString()
                    val linked = lookup(id) as? SharedTimeSlot
                    val destination = PickerTarget.ReplaceSlot(i)
                    SharedFieldControls(id, linked, { choose(destination) },
                        { create(destination) { SharedTimeSlot(TimeKind.SLOT.label, (draft as SlotDraft.Literal).value()) } },
                        {
                            val literal = linked?.let { SlotDraft.Literal(it.value) } ?: SlotDraft.Literal()
                            setSlots(slots.replaceSlot(i, literal))
                        },
                        if (slots.size > 1) ({
                            setSlots(slots.filterIndexed { j, _ -> i != j })
                            slotRevision++
                        }) else null,
                        "时段 ${i + 1}", isSlot = true) { menu ->
                        if (draft is SlotDraft.Literal) TimeSlotEditor(draft.start, draft.end, menu) { start, end ->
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
    }
}
