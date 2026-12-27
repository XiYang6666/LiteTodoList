package top.xiyang6666.lite_todo_list.android.ui.editor

import top.xiyang6666.lite_todo_list.android.R
import androidx.compose.ui.res.stringResource
import top.xiyang6666.lite_todo_list.android.ui.components.FieldVisibility
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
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
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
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
import top.xiyang6666.lite_todo_list.android.ui.components.NO_DEADLINE_LABEL
import top.xiyang6666.lite_todo_list.android.ui.components.TimeField
import top.xiyang6666.lite_todo_list.core.model.Todo
import top.xiyang6666.lite_todo_list.core.model.TodoStatus
import kotlin.time.Instant

internal fun todoDeadline(date: LocalDate, time: String, zone: TimeZone): Instant? {
    if (time == END_OF_DAY_TIME) return date.plus(1, DateTimeUnit.DAY).atStartOfDayIn(zone)
    val local = LocalDateTime(date, LocalTime.parse(time))
    return local.toInstant(zone).takeIf { it.toLocalDateTime(zone) == local }
}

internal data class TodoDeadlineDraft(val enabled: Boolean, val date: LocalDate, val time: String = END_OF_DAY_TIME) {
    companion object {
        fun from(todo: Todo?, today: LocalDate, zone: TimeZone): TodoDeadlineDraft {
            val local = todo?.deadline?.toLocalDateTime(zone)
                ?: return TodoDeadlineDraft(enabled = todo == null, date = today)
            if (todo.deadlineAtEndOfDay) {
                val previous = local.date.plus(-1, DateTimeUnit.DAY)
                if (todoDeadline(previous, END_OF_DAY_TIME, zone) == todo.deadline) {
                    return TodoDeadlineDraft(true, previous)
                }
            }
            return TodoDeadlineDraft(true, local.date, local.time.toString())
        }

        val saver = listSaver<TodoDeadlineDraft, Any>(
            save = { listOf(it.enabled, it.date.toString(), it.time) },
            restore = { TodoDeadlineDraft(it[0] as Boolean, LocalDate.parse(it[1] as String), it[2] as String) },
        )
    }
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
    hasDeadline: Boolean = true,
): TodoInputError? = when {
    hasDeadline && deadline == null -> TodoInputError.DEADLINE
    scheduled && publishAt == null -> TodoInputError.PUBLICATION
    deadline != null && publishAt != null && publishAt >= deadline -> TodoInputError.ORDER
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
    onSave: (String, String, Instant?, Instant?, Boolean) -> Unit,
) {
    var zoneId by rememberSaveable { mutableStateOf(defaultZone.id) }
    val zone = TimeZone.of(zoneId)
    val initialDay = now.toLocalDateTime(defaultZone).date
    val initialDeadline = TodoDeadlineDraft.from(todo, initialDay, defaultZone)
    val initialPublication = todo?.publishAt?.toLocalDateTime(defaultZone)
    var title by rememberSaveable { mutableStateOf(todo?.title.orEmpty()) }
    var description by rememberSaveable { mutableStateOf(todo?.description.orEmpty()) }
    var draft by rememberSaveable(stateSaver = TodoDeadlineDraft.saver) { mutableStateOf(initialDeadline) }
    var publicationDate by rememberSaveable { mutableStateOf((initialPublication?.date ?: initialDay).toString()) }
    var publicationTime by rememberSaveable { mutableStateOf(initialPublication?.time?.toString() ?: "09:00") }
    var scheduled by rememberSaveable { mutableStateOf(initialPublication != null) }
    var discard by rememberSaveable { mutableStateOf(false) }
    var error by rememberSaveable { mutableStateOf<TodoInputError?>(null) }
    val message = error?.message()
    val deadline = when {
        !draft.enabled -> null
        todo != null && zone == defaultZone && draft == initialDeadline -> todo.deadline
        else -> todoDeadline(draft.date, draft.time, zone)
    }
    val publication =
        if (scheduled) LocalDateTime(LocalDate.parse(publicationDate), LocalTime.parse(publicationTime)) else null
    val publishAt = publication?.let {
        if (zone == defaultZone && it == initialPublication) todo.publishAt
        else it.toInstant(zone).takeIf { instant -> instant.toLocalDateTime(zone) == it }
    }
    val deadlineChanged = if (draft.enabled) draft != initialDeadline else initialDeadline.enabled
    val dirty = category.dirty || title != todo?.title.orEmpty() || description != todo?.description.orEmpty() ||
        deadlineChanged || publication != initialPublication || (zone != defaultZone && (draft.enabled || scheduled))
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
            val status = if (copying || todo == null) TodoStatus.INCOMPLETE else todo.status
            error = validateTodoTimes(deadline, scheduled, publishAt, status, now, hasDeadline = draft.enabled)
            if (error != null) return@submit
            val endOfDay = deadline != null && (draft.time == END_OF_DAY_TIME ||
                (todo?.deadlineAtEndOfDay == true && todo.deadline == deadline && initialDeadline.time != END_OF_DAY_TIME))
            onSave(title.trim(), description.trim(), deadline, publishAt, endOfDay)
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
            @Composable
            fun InputZone() {
                TimeZoneField(zoneId, defaultZone, deadline ?: publishAt ?: now, canEdit) {
                    zoneId = it
                    error = null
                }
                if (zone != defaultZone) Text("按此时区输入，保存后按 ${defaultZone.id} 显示。",
                    style = MaterialTheme.typography.bodySmall)
            }
            EditorBlock(null) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(draft.enabled, { draft = draft.copy(enabled = true); error = null },
                        label = { Text("指定截止时间") }, enabled = canEdit)
                    FilterChip(!draft.enabled, { draft = draft.copy(enabled = false); error = null },
                        label = { Text(NO_DEADLINE_LABEL) }, enabled = canEdit)
                }
                FieldVisibility(draft.enabled) {
                    InputZone()
                    DateField("截止日期", draft.date, canEdit) { draft = draft.copy(date = it); error = null }
                    TimeField("截止时间", draft.time, enabled = canEdit, allowEndOfDay = true) {
                        draft = draft.copy(time = it); error = null
                    }
                    EditorError(message.takeIf { error == TodoInputError.DEADLINE })
                }
            }
            EditorBlock("定时发布") {
                FieldVisibility(scheduled) {
                    if (!draft.enabled) InputZone()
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
