package top.xiyang6666.lite_todo_list.android.ui.editor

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
import top.xiyang6666.lite_todo_list.core.sync.CalendarTodo
import kotlin.time.Instant

@Composable
internal fun TodoEditor(
    initialDay: LocalDate,
    zone: TimeZone,
    todo: CalendarTodo?,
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
    var error by rememberSaveable { mutableStateOf<String?>(null) }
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
        title = if (todo == null) "新建待办" else "编辑待办",
        primaryLabel = "保存待办", scroll = rememberScrollState(), close = requestClose, saveState = saveState,
        submit = submit@{
            if (title.isBlank()) {
                error = "请输入标题"
                return@submit
            }
            val local = LocalDateTime(date, time)
            val deadline = if (local == initialDeadline) todo.deadline else local.toInstant(zone)
            val publishAt = publication?.let {
                if (it == initialPublication) todo.publishAt
                else it.toInstant(zone).takeIf { instant -> instant.toLocalDateTime(zone) == it }
            }
            error = when {
                deadline.toLocalDateTime(zone) != local -> "该时区没有这个截止时间"
                publication != null && publishAt == null -> "该时区没有这个发布时间"
                publishAt != null && publishAt >= deadline -> "发布时间必须早于截止时间"
                else -> {
                    onSave(title.trim(), description.trim(), deadline, publishAt)
                    null
                }
            }
        },
    ) {
        EditorBlock("基本信息") {
            OutlinedTextField(
                title,
                { title = it; error = null },
                Modifier.fillMaxWidth(),
                label = { Text("标题") },
                singleLine = true,
                enabled = canEdit,
                isError = error != null && title.isBlank()
            )
            EditorError(error.takeIf { title.isBlank() })
            OutlinedTextField(
                description, { description = it }, Modifier.fillMaxWidth(),
                label = { Text("备注") }, enabled = canEdit
            )
            category.Field()
        }
        EditorBlock("截止时间") {
            Text(zone.id, style = MaterialTheme.typography.bodySmall)
            DateField("截止日期", date, canEdit) { dateText = it.toString(); error = null }
            TimeField("截止时间", timeText, enabled = canEdit) { timeText = it; error = null }
            EditorError(error.takeIf { it == "该时区没有这个截止时间" })
        }
        EditorBlock("定时发布") {
            FieldVisibility(scheduled) {
                DateField("发布日期", LocalDate.parse(publicationDate), canEdit) {
                    publicationDate = it.toString(); error = null
                }
                TimeField("发布时间", publicationTime, enabled = canEdit) { publicationTime = it; error = null }
                EditorError(error.takeIf { title.isNotBlank() && it != "该时区没有这个截止时间" })
            }
            TextButton(onClick = { scheduled = !scheduled; error = null }, enabled = canEdit) {
                Text(if (scheduled) "取消定时发布" else "设置发布时间")
            }
        }
    }
    ConfirmDiscard(discard, { discard = false }, onDismiss)
}
