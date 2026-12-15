package top.xiyang6666.lite_todo_list.core.storage

import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json

/** A store commits the complete state or leaves the previous state available on failure. */
interface StateStore<T> {
    fun read(): T
    fun update(transform: (T) -> T): T
}

/** For tests and callers that serialize access to a temporary store. */
class MemoryStateStore<T>(private var state: T) : StateStore<T> {
    override fun read(): T = state
    override fun update(transform: (T) -> T): T = transform(state).also { state = it }
}

/** Implementations serialize transactions and replace their stored text atomically. */
interface TextStateStorage {
    fun read(): String?
    fun update(transform: (String?) -> String): String
}

class JsonStateStore<T>(
    private val storage: TextStateStorage,
    private val serializer: KSerializer<T>,
    private val initial: T,
) : StateStore<T> {
    override fun read(): T = decode(storage.read())

    override fun update(transform: (T) -> T): T {
        val text = storage.update { current -> Json.encodeToString(serializer, transform(decode(current))) }
        return decode(text)
    }

    private fun decode(text: String?): T =
        if (text == null) initial else Json.decodeFromString(serializer, text)
}
