package top.xiyang6666.lite_todo_list.core.model

import kotlinx.serialization.Serializable
import kotlin.time.Instant
import kotlin.uuid.Uuid

@Serializable
data class Category(val name: String, val hue: Int, val createdAt: Instant) {
    init {
        require(name.isNotBlank() && name == name.trim())
        require(hue in 0..359)
    }
}

// Missing IDs can arrive later through sync. New categories follow the manually ordered ones.
internal fun orderedCategoryIds(categories: Map<Uuid, Category>, order: List<Uuid>): List<Uuid> {
    val remaining = categories.keys.toMutableSet()
    val ordered = order.filter { remaining.remove(it) }
    return ordered + remaining.sortedWith(compareBy({ categories.getValue(it).createdAt }, { it.toString() }))
}
