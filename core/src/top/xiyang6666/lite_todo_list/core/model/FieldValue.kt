package top.xiyang6666.lite_todo_list.core.model

import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateRange
import kotlinx.serialization.SerialName
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlin.uuid.Uuid

@Serializable(with = FieldSerializer::class)
sealed interface FieldValue<out T> {
    data class Literal<T>(val value: T) : FieldValue<T>
    data class Reference<out T>(val id: Uuid, val adjustment: Adjustment<T>? = null) : FieldValue<T>
}

fun FieldValue<*>.references(id: Uuid) = this is FieldValue.Reference && this.id == id

@Serializable
sealed interface Adjustment<out T> {
    @Serializable
    @SerialName("dateRange")
    data class DateRange(val startLimit: LocalDate? = null, val endLimit: LocalDate? = null) : Adjustment<LocalDateRange> {
        fun applyTo(base: LocalDateRange) =
            maxOf(base.start, startLimit ?: base.start)..minOf(base.endInclusive, endLimit ?: base.endInclusive)
    }

    @Serializable
    @SerialName("repeat")
    data class Repeat(val rule: Recurrence) : Adjustment<Recurrence> {
        init {
            require(rule.conditionGroups.first().conditions.first() == RecurrenceCondition.Include(DateSelector.Base))
            require(rule.conditionGroups.sumOf { group -> group.conditions.count { it.selector == DateSelector.Base } } == 1)
        }

        // (base AND extra conditions) OR additional groups, using the existing matcher.
        fun applyTo(base: Recurrence): Recurrence {
            val extra = rule.conditionGroups.first().conditions.drop(1)
            val groups = base.conditionGroups.map { RecurrenceConditionGroup(it.conditions + extra) }
            return Recurrence(groups + rule.conditionGroups.drop(1))
        }
    }
}

@Serializable
private data class StoredField<T>(
    val value: T? = null,
    val ref: Uuid? = null,
    val adjustment: Adjustment<T>? = null,
) {
    init {
        require((value == null) != (ref == null))
        require(ref != null || adjustment == null)
    }
}

class FieldSerializer<T : Any>(private val serializer: KSerializer<T>) : KSerializer<FieldValue<T>> {
    private val wire = StoredField.serializer(serializer)
    override val descriptor = wire.descriptor

    override fun serialize(encoder: Encoder, value: FieldValue<T>) {
        encoder.encodeSerializableValue(wire, when (value) {
            is FieldValue.Literal -> StoredField(value = value.value)
            is FieldValue.Reference -> StoredField(ref = value.id, adjustment = value.adjustment)
        })
    }

    override fun deserialize(decoder: Decoder): FieldValue<T> {
        val field = decoder.decodeSerializableValue(wire)
        when (field.adjustment) {
            is Adjustment.DateRange -> require(serializer == LocalDateRangeSerializer)
            is Adjustment.Repeat -> require(serializer == Recurrence.serializer())
            null -> Unit
        }
        return field.ref?.let { FieldValue.Reference(it, field.adjustment) } ?: FieldValue.Literal(requireNotNull(field.value))
    }
}

internal fun FieldValue<LocalDateRange>.adjustedDates(base: LocalDateRange) =
    ((this as? FieldValue.Reference)?.adjustment as? Adjustment.DateRange)?.applyTo(base) ?: base

internal fun FieldValue<Recurrence>.adjustedRepeat(base: Recurrence) =
    ((this as? FieldValue.Reference)?.adjustment as? Adjustment.Repeat)?.applyTo(base) ?: base
