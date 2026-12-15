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
import top.xiyang6666.lite_todo_list.core.sync.*

@Composable
internal fun TimeSlotEditor(start: String, end: String, change: (String, String) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val scale = LocalDensity.current.fontScale
        if (stackTimeFields(maxWidth.value, scale, start, end)) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                TimeField(stringResource(R.string.start_time), start) { change(it, end) }
                TimeField(stringResource(R.string.end_time), end, allowEndOfDay = true) { change(start, it) }
            }
        } else {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TimeField(stringResource(R.string.start_time), start, Modifier.weight(1f)) { change(it, end) }
                TimeField(stringResource(R.string.end_time), end, Modifier.weight(1f), allowEndOfDay = true) { change(start, it) }
            }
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
    val recurring = rule as? EventRule.Recurring
    fun schedule() = if (allDay) EventDaySchedule.AllDay else slots.toSchedule()
    ScheduleRuleForm(
        agenda, actions, stringResource(if (adding) R.string.add_event_rule else R.string.edit_event_rule),
        RuleDatesDraft.initial(rule, agenda.resolver, agenda.today), recurring?.dateRange, recurring?.recurrence, close,
        onOnce = { save(EventRule.Once(it, schedule())) },
        onRecurring = { dates, repeat -> save(EventRule.Recurring(dates, schedule(), repeat)) },
        onSlots = { target, choices -> slots = slots.applySlots(target, choices) },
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
                slots.forEachIndexed { i, draft ->
                    val id = (draft as? SlotDraft.Reference)?.id?.toString()
                    val linked = lookup(id) as? SharedTimeSlot
                    val destination = PickerTarget.ReplaceSlot(i)
                    SharedFieldControls(id, linked, { choose(destination) },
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
    }
}
