package top.xiyang6666.lite_todo_list.android

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.datetime.toLocalDateTime
import top.xiyang6666.lite_todo_list.core.model.TodoStatus
import top.xiyang6666.lite_todo_list.core.sync.CalendarEvent
import top.xiyang6666.lite_todo_list.core.sync.CalendarTodo
import top.xiyang6666.lite_todo_list.core.sync.RecordValue
import kotlin.time.Instant

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AgendaScreen(state: AgendaUiState, actions: AgendaViewModel) {
    val agenda = state.agenda
    val snackbar = remember { SnackbarHostState() }
    var dialog by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(state.error) {
        state.error?.let {
            snackbar.showSnackbar(it)
            actions.clearError()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("日程") },
                actions = {
                    TextButton(
                        enabled = !state.syncing,
                        onClick = { if (state.connection == null) dialog = "connection" else actions.synchronize() },
                    ) { Text(if (state.syncing) "同步中" else "同步") }
                    TextButton(onClick = { dialog = "connection" }) { Text("设置") }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
        floatingActionButton = {
            if (agenda != null) {
                ExtendedFloatingActionButton(onClick = { dialog = "todo" }) { Text("新建待办") }
            }
        },
    ) { padding ->
        if (agenda == null) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                if (state.loading) CircularProgressIndicator() else Text("暂时无法读取日程")
            }
        } else {
            LazyColumn(
                Modifier.fillMaxSize().padding(padding),
                contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 96.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                item {
                    DayHeader(agenda, actions::changeDay, actions::showToday)
                    val status = when {
                        state.syncing -> "正在同步"
                        state.connection == null -> "数据保存在本机"
                        state.syncError != null -> state.syncError
                        state.lastSyncAt != null -> "上次同步 ${state.lastSyncAt.inAgendaZone(agenda)}"
                        else -> "等待同步"
                    }
                    Text(status, style = MaterialTheme.typography.bodySmall,
                        color = if (state.syncError != null) MaterialTheme.colorScheme.error
                        else MaterialTheme.colorScheme.onSurfaceVariant)
                    if (state.conflicts.isNotEmpty()) {
                        TextButton(onClick = { dialog = "conflict" }) { Text("处理同步冲突（${state.conflicts.size}）") }
                    }
                }
                if (agenda.events.isNotEmpty()) {
                    item { SectionTitle("活动") }
                    items(agenda.events) { EventRow(it, agenda) }
                }
                if (agenda.overdue.isNotEmpty()) {
                    item { SectionTitle("逾期未完成") }
                    items(agenda.overdue, key = { it.id }) { TodoRow(it, agenda, actions::toggleTodo) }
                }
                if (agenda.todos.isNotEmpty()) {
                    item { SectionTitle("待办") }
                    items(agenda.todos.sortedBy { it.status == TodoStatus.RESOLVED }, key = { it.id }) {
                        TodoRow(it, agenda, actions::toggleTodo)
                    }
                }
                if (agenda.events.isEmpty() && agenda.overdue.isEmpty() && agenda.todos.isEmpty()) {
                    item {
                        Text("这一天没有安排", Modifier.padding(top = 36.dp),
                            style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }

    when (dialog) {
        "todo" -> if (agenda != null) {
            NewTodoDialog(agenda.day, agenda.zone, onDismiss = { dialog = null }) { title, deadline ->
                actions.addTodo(title, deadline)
                dialog = null
            }
        }
        "connection" -> ConnectionDialog(state.connection, onDismiss = { dialog = null }) { connection ->
            actions.connect(connection)
            dialog = null
        }
        "conflict" -> state.conflicts.firstOrNull()?.let { conflict ->
            fun resolve(keepLocal: Boolean) {
                actions.resolve(conflict, keepLocal)
                dialog = null
            }
            AlertDialog(
                onDismissRequest = { dialog = null },
                title = { Text("同步冲突") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("本机版本　${conflict.local.summary()}")
                        Text("服务器版本　${conflict.remote?.value.summary()}")
                    }
                },
                confirmButton = { TextButton(onClick = { resolve(true) }) { Text("保留本机更改") } },
                dismissButton = { TextButton(onClick = { resolve(false) }) { Text("采用服务器版本") } },
            )
        }
    }
}

@Composable
private fun DayHeader(agenda: Agenda, changeDay: (Int) -> Unit, showToday: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
        val date = agenda.day
        Text(
            if (date == agenda.today) "今天 · ${date.shortLabel()}" else date.shortLabel(),
            style = MaterialTheme.typography.headlineMedium,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            TextButton(onClick = { changeDay(-1) }) { Text("前一天") }
            TextButton(enabled = date != agenda.today, onClick = showToday) { Text("今天") }
            TextButton(onClick = { changeDay(1) }) { Text("后一天") }
        }
    }
}

@Composable
private fun SectionTitle(title: String) {
    Text(title, Modifier.padding(top = 16.dp, bottom = 4.dp), style = MaterialTheme.typography.titleMedium)
}

@Composable
private fun EventRow(event: CalendarEvent, agenda: Agenda) {
    val start = event.start
    val end = event.endExclusive
    val time = if (start != null && end != null) {
        "${start.inAgendaZone(agenda)}–${end.inAgendaZone(agenda)}"
    } else "全天"
    ListItem(headlineContent = { Text(event.title) }, supportingContent = { Text(time) })
}

@Composable
private fun TodoRow(todo: CalendarTodo, agenda: Agenda, toggle: (CalendarTodo, Boolean) -> Unit) {
    val finished = todo.status == TodoStatus.RESOLVED
    val overdue = !finished && todo.deadline <= agenda.now
    val deadline = todo.deadline.inAgendaZone(agenda)
    ListItem(
        headlineContent = { Text(todo.title, textDecoration = if (finished) TextDecoration.LineThrough else null) },
        supportingContent = {
            Text(if (overdue) "逾期 · $deadline" else "截止 $deadline",
                color = if (overdue) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
        },
        leadingContent = { Checkbox(checked = finished, onCheckedChange = null) },
        modifier = Modifier.toggleable(finished, role = Role.Checkbox, onValueChange = { toggle(todo, it) }),
    )
}

private fun RecordValue?.summary(): String = when (this) {
    is RecordValue.Task -> "${todo.title} · ${todo.status.label()}"
    is RecordValue.Activity -> event.title
    is RecordValue.Template -> history.current?.title ?: "已停用模板"
    is RecordValue.Occurrence -> "${occurrence.todo.title} · ${occurrence.todo.status.label()}"
    is RecordValue.Settings -> defaultZoneId
    null -> "无记录"
}

private fun TodoStatus.label(): String = when (this) {
    TodoStatus.PENDING -> "未完成"
    TodoStatus.RESOLVED -> "已完成"
    TodoStatus.SKIPPED -> "已跳过"
}

internal fun LocalDate.shortLabel(): String = "${year}年${month.ordinal + 1}月${day}日"

internal fun LocalTime.shortLabel(): String =
    "${hour.toString().padStart(2, '0')}:${minute.toString().padStart(2, '0')}"

private fun Instant.inAgendaZone(agenda: Agenda): String {
    val local = toLocalDateTime(agenda.zone)
    val time = local.time.shortLabel()
    return if (local.date == agenda.day) time else "${local.date.shortLabel()} $time"
}
