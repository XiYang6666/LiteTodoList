package top.xiyang6666.lite_todo_list.core.record

import kotlin.uuid.Uuid
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateRange
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import top.xiyang6666.lite_todo_list.core.model.*

@Serializable
sealed interface SharedTime : RecordValue {
    val name: String
    val archived: Boolean
}

@Serializable
@SerialName("top.xiyang6666.lite_todo_list.core.sync.SharedDateRange")
data class SharedDateRange(
    override val name: String,
    @Serializable(with = LocalDateRangeSerializer::class) val value: LocalDateRange,
    override val archived: Boolean = false,
) : SharedTime {
    init { require(name.isNotBlank() && !value.isEmpty()) }
}

@Serializable
@SerialName("top.xiyang6666.lite_todo_list.core.sync.SharedRecurrence")
data class SharedRecurrence(
    override val name: String,
    val value: Recurrence,
    override val archived: Boolean = false,
) : SharedTime {
    init {
        require(name.isNotBlank())
        value.requireStandalone()
    }
}

@Serializable
@SerialName("top.xiyang6666.lite_todo_list.core.sync.SharedTimeSlot")
data class SharedTimeSlot(
    override val name: String,
    val value: DayTimeSlot,
    override val archived: Boolean = false,
) : SharedTime {
    init { require(name.isNotBlank()) }
}

data class ResolvedEvent(
    val zoneId: String?,
    val rules: List<ResolvedEventRule>,
    val exclusions: Set<EventPatch> = emptySet(),
    val additions: Set<EventPatch> = emptySet(),
    val resolver: EventResolver = EventResolver(),
) {
    /** Keep the stored reference for editing, but compare and expand its current local time. */
    fun fixedTime(patch: EventPatch): EventPatch? {
        val field = patch.slot as? FieldValue.Reference ?: return patch
        return resolver.slot(field)?.let { EventPatch(patch.date, it) }
    }

    val additionTimes get() = additions.mapNotNullTo(mutableSetOf(), ::fixedTime)
}

sealed interface ResolvedEventRule {
    val slots: List<DayTimeSlot>? // null denotes an all-day rule
    fun matchingDates(query: LocalDateRange): Sequence<LocalDate>
    fun literal(): EventRule

    data class Once(val date: LocalDate, override val slots: List<DayTimeSlot>?) : ResolvedEventRule {
        override fun matchingDates(query: LocalDateRange) = if (date in query) sequenceOf(date) else emptySequence()
        override fun literal() = EventRule.Once(date, slots.schedule())
    }

    data class Recurring(
        val dateRange: LocalDateRange,
        val recurrence: Recurrence,
        override val slots: List<DayTimeSlot>?,
        val anchor: LocalDate = dateRange.start,
    ) : ResolvedEventRule {
        override fun matchingDates(query: LocalDateRange) = recurrence.matchingDates(dateRange, query, anchor)
        override fun literal() = EventRule.Recurring(FieldValue.Literal(dateRange), slots.schedule(),
            FieldValue.Literal(recurrence), anchor.takeIf { it < dateRange.start })
    }
}

private fun List<DayTimeSlot>?.schedule() = this?.let { EventDaySchedule.TimeSlots(it) } ?: EventDaySchedule.AllDay

fun Event.references(id: Uuid): Boolean = additions.any { it.slot?.references(id) == true } || rules.any { rule ->
    (rule is EventRule.Recurring && (rule.dateRange.references(id) || rule.recurrence.references(id))) ||
        (rule.daySchedule as? EventDaySchedule.TimeSlots)?.slots?.any { it.references(id) } == true
}

fun TodoTemplate.references(id: Uuid): Boolean = rules.any {
    it.dateRange.references(id) || it.recurrence.references(id)
}

/** Apply one library change, preserving unrelated snapshots and stopped histories. */
fun TodoTemplateHistory.withSharedTime(id: Uuid, time: SharedTime, at: kotlin.time.Instant): TodoTemplateHistory {
    val template = current ?: return this
    if (!template.references(id)) return this
    val rules = template.rules.map { rule ->
        when {
            rule.dateRange.references(id) && time is SharedDateRange -> rule.copy(linkedDates = time.value)
            rule.recurrence.references(id) && time is SharedRecurrence -> rule.copy(linkedRepeat = time.value)
            else -> rule
        }
    }
    return if (rules == template.rules) this else revise(template.copy(rules = rules), at)
}

open class SharedTimeResolver(val library: Map<Uuid, SharedTime> = emptyMap()) {
    fun dates(field: FieldValue<LocalDateRange>) = baseDates(field)?.let(field::adjustedDates)
    fun recurrence(field: FieldValue<Recurrence>) = baseRepeat(field)?.let(field::adjustedRepeat)

    fun baseDates(field: FieldValue<LocalDateRange>) = when (field) {
        is FieldValue.Literal -> field.value
        is FieldValue.Reference -> (library[field.id] as? SharedDateRange)?.value
    }

    private fun baseRepeat(field: FieldValue<Recurrence>) = when (field) {
        is FieldValue.Literal -> field.value
        is FieldValue.Reference -> (library[field.id] as? SharedRecurrence)?.value
    }

    fun snapshot(rule: TodoPublicationRule): TodoPublicationRule? {
        val dates = baseDates(rule.dateRange) ?: return null
        val repeat = baseRepeat(rule.recurrence) ?: return null
        return rule.copy(
            linkedDates = dates.takeIf { rule.dateRange is FieldValue.Reference },
            linkedRepeat = repeat.takeIf { rule.recurrence is FieldValue.Reference },
        )
    }

    fun snapshot(template: TodoTemplate): TodoTemplate? =
        template.copy(rules = template.rules.map { snapshot(it) ?: return null })

    /** A new or rebased template may have been edited offline against an older library. */
    fun refresh(history: TodoTemplateHistory, at: kotlin.time.Instant): TodoTemplateHistory {
        val current = history.current ?: return history
        val resolved = snapshot(current) ?: return history
        return if (resolved == current) history else history.revise(resolved, at)
    }
}

class EventResolver(library: Map<Uuid, SharedTime> = emptyMap()) : SharedTimeResolver(library) {
    fun slot(field: FieldValue<DayTimeSlot>) = when (field) {
        is FieldValue.Literal -> field.value
        is FieldValue.Reference -> (library[field.id] as? SharedTimeSlot)?.value
    }

    fun resolve(rule: EventRule): ResolvedEventRule? {
        val slots = (rule.daySchedule as? EventDaySchedule.TimeSlots)?.slots?.map { slot(it) ?: return null }
        return when (rule) {
            is EventRule.Once -> ResolvedEventRule.Once(rule.date, slots)
            is EventRule.Recurring -> {
                val base = baseDates(rule.dateRange) ?: return null
                ResolvedEventRule.Recurring(rule.dateRange.adjustedDates(base),
                    recurrence(rule.recurrence) ?: return null, slots, rule.intervalAnchor ?: base.start)
            }
        }
    }

    fun resolve(event: Event) = ResolvedEvent(event.zoneId, event.rules.mapNotNull { resolve(it) },
        event.exclusions, event.additions, this)
}
