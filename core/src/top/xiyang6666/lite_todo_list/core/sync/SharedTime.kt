package top.xiyang6666.lite_todo_list.core.sync

import kotlinx.datetime.LocalDateRange
import kotlinx.serialization.Serializable
import top.xiyang6666.lite_todo_list.core.model.*
import kotlin.uuid.Uuid

@Serializable
sealed interface SharedTime : RecordValue {
    val name: String
    val archived: Boolean
}

@Serializable
data class SharedDateRange(
    override val name: String,
    @Serializable(with = LocalDateRangeSerializer::class) val value: LocalDateRange,
    override val archived: Boolean = false,
) : SharedTime {
    init { require(name.isNotBlank() && !value.isEmpty()) }
}

@Serializable
data class SharedRecurrence(
    override val name: String,
    val value: Recurrence,
    override val archived: Boolean = false,
) : SharedTime {
    init { require(name.isNotBlank()) }
}

@Serializable
data class SharedTimeSlot(
    override val name: String,
    val value: DayTimeSlot,
    override val archived: Boolean = false,
) : SharedTime {
    init { require(name.isNotBlank()) }
}

data class ResolvedEvent(val zoneId: String?, val rules: List<ResolvedEventRule>)

data class ResolvedEventRule(
    val dateRange: LocalDateRange,
    val recurrence: Recurrence,
    val slots: List<DayTimeSlot>?, // null denotes an all-day rule
) {
    fun literal() = EventRule(dateRange, slots?.let { EventDaySchedule.TimeSlots(it) }
        ?: EventDaySchedule.AllDay, recurrence)
}

fun Event.references(id: Uuid): Boolean = rules.any { rule ->
    val link = FieldValue.Reference(id)
    rule.dateRange == link || rule.recurrence == link ||
        (rule.daySchedule as? EventDaySchedule.TimeSlots)?.slots?.contains(link) == true
}

class EventResolver(val library: Map<Uuid, SharedTime> = emptyMap()) {
    fun dates(field: FieldValue<LocalDateRange>) = when (field) {
        is FieldValue.Literal -> field.value
        is FieldValue.Reference -> (library[field.id] as? SharedDateRange)?.value
    }

    fun recurrence(field: FieldValue<Recurrence>) = when (field) {
        is FieldValue.Literal -> field.value
        is FieldValue.Reference -> (library[field.id] as? SharedRecurrence)?.value
    }

    fun slot(field: FieldValue<DayTimeSlot>) = when (field) {
        is FieldValue.Literal -> field.value
        is FieldValue.Reference -> (library[field.id] as? SharedTimeSlot)?.value
    }

    fun resolve(rule: EventRule): ResolvedEventRule? {
        val slots = (rule.daySchedule as? EventDaySchedule.TimeSlots)?.slots?.map { slot(it) ?: return null }
        return ResolvedEventRule(dates(rule.dateRange) ?: return null, recurrence(rule.recurrence) ?: return null, slots)
    }

    fun resolve(event: Event) = ResolvedEvent(event.zoneId, event.rules.mapNotNull { resolve(it) })
}
