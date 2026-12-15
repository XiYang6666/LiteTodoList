package top.xiyang6666.lite_todo_list.core

import top.xiyang6666.lite_todo_list.core.model.Event
import top.xiyang6666.lite_todo_list.core.model.Todo
import top.xiyang6666.lite_todo_list.core.model.TodoTemplate
import top.xiyang6666.lite_todo_list.core.record.RecordValue
import top.xiyang6666.lite_todo_list.core.record.SharedTime
import kotlin.uuid.Uuid

/** Only fields owned by the editor. History and completion state come from the current record. */
sealed interface RecordEdit {
    data class Task(val todo: Todo) : RecordEdit
    data class Schedule(val event: Event) : RecordEdit
    data class Template(val template: TodoTemplate) : RecordEdit
    data class Category(val name: String, val hue: Int) : RecordEdit
    data class Time(val time: SharedTime) : RecordEdit
}

sealed interface EditResult {
    data class Saved(val id: Uuid) : EditResult
    data class Changed(val current: RecordValue) : EditResult
    data object Deleted : EditResult
    data object Conflicted : EditResult
    data object SessionChanged : EditResult
}
