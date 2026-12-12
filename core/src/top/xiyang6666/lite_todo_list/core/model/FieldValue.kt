package top.xiyang6666.lite_todo_list.core.model

import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlin.uuid.Uuid

@Serializable(with = FieldSerializer::class)
sealed interface FieldValue<out T> {
    data class Literal<T>(val value: T) : FieldValue<T>
    data class Reference(val id: Uuid) : FieldValue<Nothing>
}

@Serializable
private data class StoredField<T>(val value: T? = null, val ref: Uuid? = null) {
    init { require((value == null) != (ref == null)) }
}

class FieldSerializer<T : Any>(serializer: KSerializer<T>) : KSerializer<FieldValue<T>> {
    private val wire = StoredField.serializer(serializer)
    override val descriptor = wire.descriptor

    override fun serialize(encoder: Encoder, value: FieldValue<T>) {
        encoder.encodeSerializableValue(wire, when (value) {
            is FieldValue.Literal -> StoredField(value = value.value)
            is FieldValue.Reference -> StoredField(ref = value.id)
        })
    }

    override fun deserialize(decoder: Decoder): FieldValue<T> {
        val field = decoder.decodeSerializableValue(wire)
        return field.ref?.let { FieldValue.Reference(it) } ?: FieldValue.Literal(requireNotNull(field.value))
    }
}
