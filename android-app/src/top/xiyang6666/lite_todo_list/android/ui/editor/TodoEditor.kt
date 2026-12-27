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
import androidx.compose.runtime.CompositionLocalProvider
import top.xiyang6666.lite_todo_list.android.ui.components.LocalPickerToday
import top.xiyang6666.lite_todo_list.android.ui.components.TimeZoneField
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.plus
import kotlinx.datetime.LocalDate
import top.xiyang6666.lite_todo_list.android.calendar.END_OF_DAY_TIME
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
import top.xiyang6666.lite_todo_list.core.model.TodoStatus
import kotlin.time.Instant

internal fun todoDeadline(date: LocalDate, time: String, zone: TimeZone): Instant? {
    if (time == END_OF_DAY_TIME) return date.plus(1, DateTimeUnit.DAY).atStartOfDayIn(zone)
    val local = LocalDateTime(date, LocalTime.parse(time))
    return local.toInstant(zone).takeIf { it.toLocalDateTime(zone) == local }
}

internal enum class TodoInputError { TITLE, DEADLINE, PUBLICATION, ORDER, STATUS }

@Composable
private fun TodoInputError.message() = stringResource(when (this) {
    TodoInputError.TITLE -> R.string.title_required
    TodoInputError.DEADLINE -> R.string.invalid_local_deadline
    TodoInputError.PUBLICATION -> R.string.invalid_local_publication
    TodoInputError.ORDER -> R.string.publication_before_deadline
    TodoInputError.STATUS -> R.string.restore_before_scheduling
})

internal fun validateTodoTimes(
    deadline: Instant?, scheduled: Boolean, publishAt: Instant?, status: TodoStatus, now: Instant,
): TodoInputError? = when {
    deadline == null -> TodoInputError.DEADLINE
    scheduled && publishAt == null -> TodoInputError.PUBLICATION
    publishAt != null && publishAt >= deadline -> TodoInputError.ORDER
    !status.allowsPublication(publishAt, now) -> TodoInputError.STATUS
    else -> null
}

@Composable
internal fun TodoEditor(
    now: Instant,
    defaultZone: TimeZone,
    todo: Todo?,
    copying: Boolean,
    saveState: EditorSave,
    category: CategoryPicker,
    onDismiss: () -> Unit,
    onSave: (String, String, Instant, Instant?, Boolean) -> Unit,
) {
    var zoneId by rememberSaveable { mutableStateOf(defaultZone.id) }
    val zone = TimeZone.of(zoneId)
    val initialDay = now.toLocalDateTime(defaultZone).date
    val initialDeadline = todo?.deadline?.toLocalDateTime(defaultZone)
    val previousDay = initialDeadline?.date?.plus(-1, DateTimeUnit.DAY)
    val endsDay = todo == null || (todo.deadlineAtEndOfDay && previousDay != null &&
        todoDeadline(previousDay, END_OF_DAY_TIME, defaultZone) == todo.deadline)
    val initialDate = if (endsDay) previousDay ?: initialDay else checkNotNull(initialDeadline).date
    val initialTime = if (endsDay) END_OF_DAY_TIME else checkNotNull(initialDeadline).time.toString()
    val initialPublication = todo?.publishAt?.toLocalDateTime(defaultZone)
    var title by rememberSaveable { mutableStateOf(todo?.title.orEmpty()) }
    var description by rememberSaveable { mutableStateOf(todo?.description.orEmpty()) }
    var dateText by rememberSaveable { mutableStateOf(initialDate.toString()) }
    var timeText by rememberSaveable { mutableStateOf(initialTime) }
    var publicationDate by rememberSaveable { mutableStateOf((initialPublication?.date ?: initialDay).toString()) }
    var publicationTime by rememberSaveable { mutableStateOf(initialPublication?.time?.toString() ?: "09:00") }
    var scheduled by rememberSaveable { mutableStateOf(initialPublication != null) }
    var discard by rememberSaveable { mutableStateOf(false) }
    var error by rememberSaveable { mutableStateOf<TodoInputError?>(null) }
    val message = error?.message()
    val date = LocalDate.parse(dateText)
    val publication =
        if (scheduled) LocalDateTime(LocalDate.parse(publicationDate), LocalTime.parse(publicationTime)) else null
    val dirty = zone != defaultZone || category.dirty || title != todo?.title.orEmpty() || description != todo?.description.orEmpty() ||
            date != initialDate || timeText != initialTime ||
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
            val deadline = if (todo != null && zone == defaultZone && date == initialDate && timeText == initialTime) todo.deadline
                else todoDeadline(date, timeText, zone)
            val publishAt = publication?.let {
                if (zone == defaultZone && it == initialPublication) todo.publishAt
                else it.toInstant(zone).takeIf { instant -> instant.toLocalDateTime(zone) == it }
            }
            val status = if (copying || todo == null) TodoStatus.INCOMPLETE else todo.status
            error = validateTodoTimes(deadline, scheduled, publishAt, status, now)
            if (error != null || deadline == null) return@submit
            onSave(title.trim(), description.trim(), deadline, publishAt, timeText == END_OF_DAY_TIME ||
                (todo?.deadlineAtEndOfDay == true && todo.deadline == deadline && !endsDay))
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
        CompositionLocalProvider(LocalPickerToday provides now.toLocalDateTime(zone).date) {
            EditorBlock("截止时间") {
                TimeZoneField(zoneId, defaultZone, todoDeadline(date, timeText, zone) ?: now, canEdit) {
                    zoneId = it
                    error = null
                }
                if (zone != defaultZone) Text("发布和截止均按此时区输入，保存后按 ${defaultZone.id} 显示。",
                    style = MaterialTheme.typography.bodySmall)
                DateField("截止日期", date, canEdit) { dateText = it.toString(); error = null }
                TimeField("截止时间", timeText, enabled = canEdit, allowEndOfDay = true) { timeText = it; error = null }
                EditorError(message.takeIf { error == TodoInputError.DEADLINE })
            }
            EditorBlock("定时发布") {
                FieldVisibility(scheduled) {
                    DateField("发布日期", LocalDate.parse(publicationDate), canEdit) {
                        publicationDate = it.toString(); error = null
                    }
                    TimeField("发布时间", publicationTime, enabled = canEdit) { publicationTime = it; error = null }
                    EditorError(message.takeIf {
                        error == TodoInputError.PUBLICATION || error == TodoInputError.ORDER || error == TodoInputError.STATUS
                    })
                }
                TextButton(onClick = { scheduled = !scheduled; error = null }, enabled = canEdit) {
                    Text(if (scheduled) "取消定时发布" else "设置定时发布")
                }
            }
        }
    }
    ConfirmDiscard(discard, { discard = false }, onDismiss)
}
