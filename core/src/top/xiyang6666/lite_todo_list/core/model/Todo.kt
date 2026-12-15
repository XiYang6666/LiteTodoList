package top.xiyang6666.lite_todo_list.core.model

import kotlinx.serialization.Serializable
import kotlin.uuid.Uuid
import kotlin.time.Instant

@Serializable
data class Todo(
    val title: String,
    val description: String,
    val deadline: Instant,
    val status: TodoStatus,
    val publishAt: Instant? = null,
    val categoryId: Uuid? = null,
    val deadlineAtEndOfDay: Boolean = false,
) {
    init {
        require(publishAt == null || publishAt < deadline) { "Publication must precede the deadline" }
    }

    fun isPublishedAt(now: Instant): Boolean = publishAt == null || publishAt <= now

    fun isOverdueAt(now: Instant): Boolean = status == TodoStatus.INCOMPLETE && now >= deadline
}

enum class TodoStatus { INCOMPLETE, COMPLETED, SKIPPED }
