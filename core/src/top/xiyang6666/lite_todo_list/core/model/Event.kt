package top.xiyang6666.lite_todo_list.core.model

import kotlinx.datetime.LocalDateRange
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerialName
import kotlin.uuid.Uuid
import kotlinx.serialization.KSerializer
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlin.time.Duration
import kotlin.time.Duration.Companion.nanoseconds

@Serializable
data class Event(
    val title: String,
    val description: String,
    val rules: List<EventRule>,
    val zoneId: String? = null,
    val categoryId: Uuid? = null,
    val exclusions: Set<EventPatch> = emptySet(),
    val additions: Set<EventPatch> = emptySet(),
) {
    init {
        require(rules.isNotEmpty()) { "An event needs at least one rule" }
        require(exclusions.none { it.slot is FieldValue.Reference }) { "Exclusions must use fixed times" }
        require(exclusions.none { it in additions }) { "An occurrence cannot be both added and excluded" }
        require(zoneId != null || (rules.none { it.daySchedule is EventDaySchedule.TimeSlots } &&
            additions.none { it.slot != null })) {
            "A timed event needs a time zone"
        }
        zoneId?.let { TimeZone.of(it) }
    }
}

/** Event-local date and exact slot. A null slot identifies only the all-day occurrence. */
@Serializable
data class EventPatch(val date: LocalDate, val slot: FieldValue<DayTimeSlot>? = null) {
    constructor(date: LocalDate, slot: DayTimeSlot) : this(date, FieldValue.Literal(slot))

    val literalSlot get() = (slot as? FieldValue.Literal)?.value
}

@Serializable
sealed interface EventRule {
    val daySchedule: EventDaySchedule

    @Serializable
    @SerialName("once")
    data class Once(
        val date: LocalDate,
        override val daySchedule: EventDaySchedule = EventDaySchedule.AllDay,
    ) : EventRule

    @Serializable
    @SerialName("recurring")
    data class Recurring(
        val dateRange: FieldValue<@Serializable(with = LocalDateRangeSerializer::class) LocalDateRange>,
        override val daySchedule: EventDaySchedule,
        val recurrence: FieldValue<Recurrence>,
    ) : EventRule {
        constructor(dateRange: LocalDateRange, daySchedule: EventDaySchedule, recurrence: Recurrence) :
            this(FieldValue.Literal(dateRange), daySchedule, FieldValue.Literal(recurrence))

        init {
            (recurrence as? FieldValue.Literal)?.value?.requireStandalone()
            require(dateRange !is FieldValue.Literal || !dateRange.value.isEmpty()) { "The rule date range cannot be empty" }
        }
    }
}

@Serializable
sealed interface EventDaySchedule {
    @Serializable
    data object AllDay : EventDaySchedule

    @Serializable
    data class TimeSlots(val slots: List<FieldValue<DayTimeSlot>>) : EventDaySchedule {
        constructor(slots: Collection<DayTimeSlot>) : this(slots.map { FieldValue.Literal(it) })

        init {
            require(slots.isNotEmpty()) { "A timed rule needs at least one slot" }
        }
    }
}

@Serializable
data class DayTimeSlot(
    val start: LocalTime,
    val duration: Duration,
) {
    init {
        val remaining = (NANOS_PER_DAY - start.toNanosecondOfDay()).nanoseconds
        require(duration > Duration.ZERO && duration <= remaining) {
            "A slot must have a positive duration and end within its calendar day"
        }
    }
}

private const val NANOS_PER_DAY = 86_400_000_000_000L

internal object LocalDateRangeSerializer : KSerializer<LocalDateRange> {
    @Serializable
    private data class Bounds(val start: LocalDate, val endInclusive: LocalDate)

    private val bounds = Bounds.serializer()
    override val descriptor = bounds.descriptor

    override fun serialize(encoder: Encoder, value: LocalDateRange) =
        encoder.encodeSerializableValue(bounds, Bounds(value.start, value.endInclusive))

    override fun deserialize(decoder: Decoder): LocalDateRange =
        decoder.decodeSerializableValue(bounds).let { (start, endInclusive) -> start..endInclusive }
}
