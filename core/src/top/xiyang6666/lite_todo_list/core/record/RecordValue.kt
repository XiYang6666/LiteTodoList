package top.xiyang6666.lite_todo_list.core.record

import kotlin.uuid.Uuid
import kotlinx.datetime.TimeZone
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import top.xiyang6666.lite_todo_list.core.model.Category as CategoryModel
import top.xiyang6666.lite_todo_list.core.model.Event as EventModel
import top.xiyang6666.lite_todo_list.core.model.Todo as TodoModel
import top.xiyang6666.lite_todo_list.core.model.TodoOccurrence as TodoOccurrenceModel
import top.xiyang6666.lite_todo_list.core.model.TodoTemplateHistory as TodoTemplateHistoryModel

// Keep wire discriminators independent of Kotlin package moves.
@Serializable
sealed interface RecordValue {
    @Serializable
    @SerialName("top.xiyang6666.lite_todo_list.core.sync.RecordValue.Category")
    data class Category(val category: CategoryModel) : RecordValue

    @Serializable
    @SerialName("top.xiyang6666.lite_todo_list.core.sync.RecordValue.CategoryOrder")
    data class CategoryOrder(val categoryIds: List<Uuid>) : RecordValue {
        init {
            require(categoryIds.distinct().size == categoryIds.size)
            require(SETTINGS_ID !in categoryIds && CATEGORY_ORDER_ID !in categoryIds)
        }
    }

    @Serializable
    @SerialName("top.xiyang6666.lite_todo_list.core.sync.RecordValue.Todo")
    data class Todo(val todo: TodoModel) : RecordValue

    @Serializable
    @SerialName("top.xiyang6666.lite_todo_list.core.sync.RecordValue.Event")
    data class Event(val event: EventModel) : RecordValue

    @Serializable
    @SerialName("top.xiyang6666.lite_todo_list.core.sync.RecordValue.TodoTemplateHistory")
    data class TodoTemplateHistory(val history: TodoTemplateHistoryModel) : RecordValue

    @Serializable
    @SerialName("top.xiyang6666.lite_todo_list.core.sync.RecordValue.TodoOccurrence")
    data class TodoOccurrence(val occurrence: TodoOccurrenceModel) : RecordValue

    @Serializable
    @SerialName("top.xiyang6666.lite_todo_list.core.sync.RecordValue.Settings")
    data class Settings(val defaultZoneId: String) : RecordValue {
        init { TimeZone.of(defaultZoneId) }
    }
}
