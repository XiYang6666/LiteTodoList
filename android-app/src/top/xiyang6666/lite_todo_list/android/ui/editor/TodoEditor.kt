package top.xiyang6666.lite_todo_list.android.ui.editor

import top.xiyang6666.lite_todo_list.android.R
import androidx.compose.ui.res.stringResource
import top.xiyang6666.lite_todo_list.android.ui.components.FieldVisibility
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import top.xiyang6666.lite_todo_list.android.ui.agenda.CategoryPicker
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import top.xiyang6666.lite_todo_list.android.ui.components.ConfirmDiscard
import top.xiyang6666.lite_todo_list.android.ui.components.DateField
import top.xiyang6666.lite_todo_list.android.ui.components.EditorBlock
import top.xiyang6666.lite_todo_list.android.ui.components.EditorError
import top.xiyang6666.lite_todo_list.android.ui.components.EditorPage
import top.xiyang6666.lite_todo_list.android.ui.components.EditorSave
import top.xiyang6666.lite_todo_list.android.ui.components.TimeField
import top.xiyang6666.lite_todo_list.core.model.Todo
import kotlin.time.Instant

internal enum class TodoInputError { TITLE, DEADLINE, PUBLICATION, ORDER }

@Composable
private fun TodoInputError.message() = stringResource(when (this) {
    TodoInputError.TITLE -> R.string.title_required
    TodoInputError.DEADLINE -> R.string.invalid_local_deadline
    TodoInputError.PUBLICATION -> R.string.invalid_local_publication
    TodoInputError.ORDER -> R.string.publication_before_deadline
})

internal fun validateTodoTimes(deadline: Instant, validDeadline: Boolean, scheduled: Boolean, publishAt: Instant?): TodoInputError? = when {
    !validDeadline -> TodoInputError.DEADLINE
    scheduled && publishAt == null -> TodoInputError.PUBLICATION
    publishAt != null && publishAt >= deadline -> TodoInputError.ORDER
    else -> null
}

@Composable
internal fun TodoEditor(
    initialDay: LocalDate,
    zone: TimeZone,
    todo: Todo?,
    copying: Boolean,
    saveState: EditorSave,
    category: CategoryPicker,
    onDismiss: () -> Unit,
    onSave: (String, String, Instant, Instant?) -> Unit,
) {
    val initialDeadline = todo?.deadline?.toLocalDateTime(zone)
    val initialPublication = todo?.publishAt?.toLocalDateTime(zone)
    var title by rememberSaveable { mutableStateOf(todo?.title.orEmpty()) }
    var description by rememberSaveable { mutableStateOf(todo?.description.orEmpty()) }
    var dateText by rememberSaveable { mutableStateOf((initialDeadline?.date ?: initialDay).toString()) }
    var timeText by rememberSaveable { mutableStateOf(initialDeadline?.time?.toString() ?: "23:59") }
    var publicationDate by rememberSaveable { mutableStateOf((initialPublication?.date ?: initialDay).toString()) }
    var publicationTime by rememberSaveable { mutableStateOf(initialPublication?.time?.toString() ?: "09:00") }
    var scheduled by rememberSaveable { mutableStateOf(initialPublication != null) }
    var discard by rememberSaveable { mutableStateOf(false) }
    var error by rememberSaveable { mutableStateOf<TodoInputError?>(null) }
    val message = error?.message()
    val date = LocalDate.parse(dateText)
    val time = LocalTime.parse(timeText)
    val publication =
        if (scheduled) LocalDateTime(LocalDate.parse(publicationDate), LocalTime.parse(publicationTime)) else null
    val dirty = category.dirty || title != todo?.title.orEmpty() || description != todo?.description.orEmpty() ||
            date != (initialDeadline?.date ?: initialDay) || time != (initialDeadline?.time ?: LocalTime(23, 59)) ||
            publication != initialPublication
    val canEdit = !saveState.saving && !saveState.done
    val requestClose = {
        if (canEdit) {
            if (dirty) discard = true else onDismiss()
        }
    }

    BackHandler(onBack = requestClose)
    EditorPage(
        title = if (copying) "复制待办" else if (todo == null) stringResource(R.string.create_todo) else "编辑待办",
        primaryLabel = "保存待办", scroll = rememberScrollState(), close = requestClose, saveState = saveState,
        submit = submit@{
            if (title.isBlank()) {
                error = TodoInputError.TITLE
                return@submit
            }
            val local = LocalDateTime(date, time)
            val deadline = if (local == initialDeadline) todo.deadline else local.toInstant(zone)
            val publishAt = publication?.let {
                if (it == initialPublication) todo.publishAt
                else it.toInstant(zone).takeIf { instant -> instant.toLocalDateTime(zone) == it }
            }
            error = validateTodoTimes(deadline, deadline.toLocalDateTime(zone) == local, scheduled, publishAt)
            if (error == null) onSave(title.trim(), description.trim(), deadline, publishAt)
        },
    ) {
        EditorBlock(stringResource(R.string.basic_info)) {
            OutlinedTextField(
                title,
                { title = it; error = null },
                Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.title)) },
                singleLine = true,
                enabled = canEdit,
                isError = error == TodoInputError.TITLE
            )
            EditorError(message.takeIf { error == TodoInputError.TITLE })
            OutlinedTextField(
                description, { description = it }, Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.description)) }, enabled = canEdit
            )
            category.Field()
        }
        EditorBlock("截止时间") {
            Text(zone.id, style = MaterialTheme.typography.bodySmall)
            DateField("截止日期", date, canEdit) { dateText = it.toString(); error = null }
            TimeField("截止时间", timeText, enabled = canEdit) { timeText = it; error = null }
            EditorError(message.takeIf { error == TodoInputError.DEADLINE })
        }
        EditorBlock("定时发布") {
            FieldVisibility(scheduled) {
                DateField("发布日期", LocalDate.parse(publicationDate), canEdit) {
                    publicationDate = it.toString(); error = null
                }
                TimeField("发布时间", publicationTime, enabled = canEdit) { publicationTime = it; error = null }
                EditorError(message.takeIf { error == TodoInputError.PUBLICATION || error == TodoInputError.ORDER })
            }
            TextButton(onClick = { scheduled = !scheduled; error = null }, enabled = canEdit) {
                Text(if (scheduled) "取消定时发布" else "设置定时发布")
            }
        }
    }
    ConfirmDiscard(discard, { discard = false }, onDismiss)
}
