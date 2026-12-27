package top.xiyang6666.lite_todo_list.core.model

import kotlinx.serialization.Serializable
import kotlin.uuid.Uuid
import kotlin.time.Instant

@Serializable
data class TodoTemplateSource(val templateId: Uuid, val titleAtPublication: String)

@Serializable
data class Todo(
    val title: String,
    val description: String,
    val deadline: Instant?,
    val status: TodoStatus,
    val publishAt: Instant? = null,
    val categoryId: Uuid? = null,
    val deadlineAtEndOfDay: Boolean = false,
    val immediateSource: TodoTemplateSource? = null,
) {
    init {
        require(deadline != null || !deadlineAtEndOfDay) { "End of day requires a deadline" }
        require(deadline == null || publishAt == null || publishAt < deadline) { "Publication must precede the deadline" }
    }

    fun isPublishedAt(now: Instant): Boolean = publishAt == null || publishAt <= now

    fun isOverdueAt(now: Instant): Boolean = status == TodoStatus.INCOMPLETE && deadline != null && now >= deadline
}

enum class TodoStatus {
    INCOMPLETE, COMPLETED, SKIPPED;

    fun allowsPublication(publishAt: Instant?, now: Instant): Boolean =
        this == INCOMPLETE || publishAt == null || publishAt <= now
}
