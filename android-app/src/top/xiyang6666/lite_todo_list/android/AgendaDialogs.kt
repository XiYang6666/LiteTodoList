package top.xiyang6666.lite_todo_list.android

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimeInput
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import top.xiyang6666.lite_todo_list.core.sync.CalendarTodo
import kotlin.time.Instant

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TodoEditor(
    initialDay: LocalDate,
    zone: TimeZone,
    todo: CalendarTodo?,
    onDismiss: () -> Unit,
    onSave: (String, String, Instant, Instant?) -> Unit,
) {
    val initialDeadline = todo?.deadline?.toLocalDateTime(zone)
    var title by rememberSaveable { mutableStateOf(todo?.title.orEmpty()) }
    var description by rememberSaveable { mutableStateOf(todo?.description.orEmpty()) }
    var dateText by rememberSaveable { mutableStateOf((initialDeadline?.date ?: initialDay).toString()) }
    var timeText by rememberSaveable { mutableStateOf(initialDeadline?.time?.toString() ?: "23:59") }
    var publication by rememberSaveable {
        mutableStateOf(todo?.publishAt?.toLocalDateTime(zone)?.toString()?.replace('T', ' ').orEmpty())
    }
    var picker by rememberSaveable { mutableStateOf<String?>(null) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    val date = LocalDate.parse(dateText)
    val time = LocalTime.parse(timeText)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (todo == null) "新建待办" else "编辑待办") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(title, { title = it }, Modifier.fillMaxWidth(), label = { Text("标题") }, singleLine = true)
                OutlinedTextField(description, { description = it }, Modifier.fillMaxWidth(), label = { Text("备注") })
                Text("截止时间 · ${zone.id}", style = MaterialTheme.typography.labelMedium)
                TextButton(onClick = { picker = "date" }) { Text(date.shortLabel()) }
                TextButton(onClick = { picker = "time" }) { Text(time.shortLabel()) }
                OutlinedTextField(publication, { publication = it }, Modifier.fillMaxWidth(),
                    label = { Text("发布时间（可选）") }, placeholder = { Text("YYYY-MM-DD HH:mm") }, singleLine = true)
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(enabled = title.isNotBlank(), onClick = {
                val local = LocalDateTime(date, time)
                val deadline = if (local == initialDeadline) checkNotNull(todo).deadline else local.toInstant(zone)
                val publishAt = if (publication.isBlank()) null else runCatching {
                    val time = LocalDateTime.parse(publication.trim().replace(' ', 'T'))
                    val previous = todo?.publishAt
                    if (previous?.toLocalDateTime(zone) == time) previous
                    else time.toInstant(zone).also { require(it.toLocalDateTime(zone) == time) }
                }.getOrNull()
                error = when {
                    deadline.toLocalDateTime(zone) != local -> "该时区没有这个截止时间"
                    publication.isNotBlank() && publishAt == null -> "请输入有效的当地发布时间"
                    publishAt != null && publishAt >= deadline -> "发布时间必须早于截止时间"
                    else -> {
                        onSave(title.trim(), description.trim(), deadline, publishAt)
                        null
                    }
                }
            }) { Text("保存") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
    when (picker) {
        "date" -> {
            val state = rememberDatePickerState(initialSelectedDateMillis = date.atStartOfDayIn(TimeZone.UTC).toEpochMilliseconds())
            DatePickerDialog(
                onDismissRequest = { picker = null },
                confirmButton = {
                    TextButton(enabled = state.selectedDateMillis != null, onClick = {
                        val selected = checkNotNull(state.selectedDateMillis)
                        dateText = Instant.fromEpochMilliseconds(selected).toLocalDateTime(TimeZone.UTC).date.toString()
                        error = null
                        picker = null
                    }) { Text("确定") }
                },
                dismissButton = { TextButton(onClick = { picker = null }) { Text("取消") } },
            ) { DatePicker(state) }
        }
        "time" -> {
            val state = rememberTimePickerState(initialHour = time.hour, initialMinute = time.minute, is24Hour = true)
            AlertDialog(
                onDismissRequest = { picker = null },
                title = { Text("选择截止时间") },
                text = { TimeInput(state) },
                confirmButton = {
                    TextButton(onClick = {
                        timeText = LocalTime(state.hour, state.minute).shortLabel()
                        error = null
                        picker = null
                    }) { Text("确定") }
                },
                dismissButton = { TextButton(onClick = { picker = null }) { Text("取消") } },
            )
        }
    }
}

@Composable
internal fun SyncSettingsDialog(connection: Connection?, onDismiss: () -> Unit, onSave: (Connection) -> Unit) {
    var address by rememberSaveable { mutableStateOf(connection?.endpoint?.toString().orEmpty()) }
    var token by remember { mutableStateOf(connection?.token.orEmpty()) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("同步设置") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    address, { address = it }, Modifier.fillMaxWidth(), label = { Text("服务器地址") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri), singleLine = true,
                )
                OutlinedTextField(
                    token, { token = it }, Modifier.fillMaxWidth(), label = { Text("Bearer Token") },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), singleLine = true,
                )
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(enabled = address.isNotBlank() && token.isNotBlank(), onClick = {
                try {
                    onSave(Connection.parse(address, token))
                } catch (invalid: IllegalArgumentException) {
                    error = invalid.message ?: "无法使用该连接"
                }
            }) { Text("保存并同步") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}
