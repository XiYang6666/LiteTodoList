package top.xiyang6666.lite_todo_list.android.ui.editor

import kotlinx.serialization.Serializable
import top.xiyang6666.lite_todo_list.core.model.DayTimeSlot
import top.xiyang6666.lite_todo_list.core.model.EventDaySchedule
import top.xiyang6666.lite_todo_list.core.model.FieldValue
import top.xiyang6666.lite_todo_list.core.record.SharedTimeSlot
import kotlin.uuid.Uuid

@Serializable
internal sealed interface SlotDraft {
    @Serializable
    data class Literal(val start: String = "09:00", val end: String = "10:00") : SlotDraft {
        constructor(slot: DayTimeSlot) : this(slot.start.toString(), slot.endLabel())

        fun value() = eventTimeSlot(start, end)
    }

    @Serializable
    data class Reference(val id: Uuid) : SlotDraft

    companion object {
        fun from(field: FieldValue<DayTimeSlot>): SlotDraft = when (field) {
            is FieldValue.Literal -> Literal(field.value)
            is FieldValue.Reference -> Reference(field.id)
        }
    }
}

@Serializable
internal sealed interface PickerTarget {
    @Serializable data object DateRange : PickerTarget
    @Serializable data object Recurrence : PickerTarget

    @Serializable
    sealed interface Slots : PickerTarget

    @Serializable data class ReplaceSlot(val index: Int) : Slots
    @Serializable data object AppendSlots : Slots

    val kind: TimeKind get() = when (this) {
        DateRange -> TimeKind.DATES
        Recurrence -> TimeKind.REPEAT
        is Slots -> TimeKind.SLOT
    }
}

internal fun List<SlotDraft>.replaceSlot(index: Int, value: SlotDraft): List<SlotDraft> =
    toMutableList().also { it[index] = value }

internal fun List<SlotDraft>.applySlots(target: PickerTarget.Slots, choices: List<TimeChoice>): List<SlotDraft> {
    if (choices.isEmpty()) return this
    val values = choices.map { choice ->
        val time = choice.time as SharedTimeSlot
        choice.id?.let { SlotDraft.Reference(it) } ?: SlotDraft.Literal(time.value)
    }
    return when (target) {
        PickerTarget.AppendSlots -> this + values
        is PickerTarget.ReplaceSlot -> replaceSlot(target.index, values.single())
    }
}

internal fun List<SlotDraft>.toSchedule(): EventDaySchedule.TimeSlots =
    EventDaySchedule.TimeSlots(mapIndexed { i, draft ->
        when (draft) {
            is SlotDraft.Reference -> FieldValue.Reference<DayTimeSlot>(draft.id)
            is SlotDraft.Literal -> try {
                FieldValue.Literal(draft.value())
            } catch (ex: IllegalArgumentException) {
                throw IllegalArgumentException("时段 ${i + 1} · ${ex.message}", ex)
            }
        }
    })
