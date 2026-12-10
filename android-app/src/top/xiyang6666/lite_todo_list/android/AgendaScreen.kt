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
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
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
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import kotlin.uuid.Uuid

private enum class Page(val title: String, val icon: String) {
    HOME("主页", "⌂"), TODOS("待办", "✓"), TEMPLATES("模板", "▤"), EVENTS("事件", "◷"), CALENDAR("日历", "▦")
}

private enum class TodoFilter(val label: String) {
    ALL("全部"), OPEN("未完成"), DONE("已完成"), TRASH("回收站")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AgendaScreen(state: AgendaUiState, actions: AgendaViewModel) {
    val agenda = state.agenda
    val snackbar = remember { SnackbarHostState() }
    val pageStates = rememberSaveableStateHolder()
    var page by rememberSaveable { mutableStateOf(Page.HOME) }
    var todoFilter by rememberSaveable { mutableStateOf(TodoFilter.ALL) }
    var dialog by rememberSaveable { mutableStateOf<String?>(null) }
    var editingId by rememberSaveable { mutableStateOf<String?>(null) }
    var createMenu by rememberSaveable { mutableStateOf(false) }

    fun open(name: String, id: String? = null) {
        editingId = id
        dialog = name
    }

    LaunchedEffect(state.error) {
        state.error?.let {
            snackbar.showSnackbar(it)
            actions.clearError()
        }
    }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(page.title) },
                actions = {
                    TextButton(enabled = !state.syncing, onClick = {
                        if (state.connection == null) open("connection") else actions.synchronize()
                    }) { Text(if (state.syncing) "同步中" else "同步") }
                    TextButton(onClick = { open("connection") }) { Text("设置") }
                },
            )
        },
        bottomBar = {
            NavigationBar {
                for (destination in Page.entries) {
                    NavigationBarItem(page == destination, { page = destination },
                        icon = { Text(destination.icon, style = MaterialTheme.typography.titleLarge) },
                        label = { Text(destination.title) })
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
        floatingActionButton = {
            if (agenda != null) {
                when (page) {
                    Page.HOME -> Box {
                        ExtendedFloatingActionButton(onClick = { createMenu = true }) { Text("新建") }
                        DropdownMenu(expanded = createMenu, onDismissRequest = { createMenu = false }) {
                            for ((label, target) in listOf("新建待办" to "todo", "新建模板" to "template", "新建事件" to "event")) {
                                DropdownMenuItem(text = { Text(label) }, onClick = {
                                    createMenu = false
                                    open(target)
                                })
                            }
                        }
                    }
                    Page.TODOS -> ExtendedFloatingActionButton(onClick = { open("todo") }) { Text("新建待办") }
                    Page.TEMPLATES -> ExtendedFloatingActionButton(onClick = { open("template") }) { Text("新建模板") }
                    Page.EVENTS -> ExtendedFloatingActionButton(onClick = { open("event") }) { Text("新建事件") }
                    Page.CALENDAR -> Unit
                }
            }
        },
    ) { padding ->
        if (agenda == null) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                if (state.loading) CircularProgressIndicator() else Text("暂时无法读取日程")
            }
        } else pageStates.SaveableStateProvider(page.name) {
            LazyColumn(
                Modifier.fillMaxSize().padding(padding),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp,
                    bottom = if (page == Page.CALENDAR) 20.dp else 96.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (state.syncError != null || state.conflicts.isNotEmpty()) {
                    item {
                        state.syncError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                        if (state.conflicts.isNotEmpty()) {
                            TextButton(onClick = { open("conflict") }) { Text("处理同步冲突（${state.conflicts.size}）") }
                        }
                    }
                }
                if (page == Page.HOME && state.syncError == null && state.lastSyncAt != null) {
                    item {
                        Text("上次同步 ${state.lastSyncAt.label(agenda)}", style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                when (page) {
                    Page.HOME -> homePage(agenda, state.homeFilters, actions::toggleTodo, ::open)
                    Page.TODOS -> todosPage(agenda, todoFilter, { todoFilter = it }, actions, ::open)
                    Page.TEMPLATES -> templatesPage(agenda, actions, ::open)
                    Page.EVENTS -> eventsPage(agenda, ::open)
                    Page.CALENDAR -> calendarPage(agenda, state.calendar, actions)
                }
            }
        }
    }

    val close = { dialog = null }
    when (dialog) {
        "event" -> if (agenda != null) {
            val id = editingId?.let(Uuid::parse)
            val event = agenda.eventDefinitions.firstOrNull { it.meta.id == id }?.item
            if (id == null || event != null) EventEditor(agenda.today, agenda.zone, event, close) {
                actions.saveEvent(id, it)
                close()
            }
        }
        "deleteEvent" -> {
            val entry = agenda?.eventDefinitions?.firstOrNull { it.meta.id.toString() == editingId }
            if (entry != null) ConfirmDialog("删除事件", "删除「${entry.item.title}」及其所有日历安排？", "删除", close) {
                actions.deleteEvent(entry.meta.id)
                close()
            }
        }
        "todo" -> if (agenda != null) {
            val todo = agenda.todos.firstOrNull { it.id == editingId }
            TodoEditor(agenda.today, agenda.zone, todo, close) { title, description, deadline, publishAt ->
                actions.saveTask(editingId?.let(Uuid::parse), title, description, deadline, publishAt)
                close()
            }
        }
        "deleteTodo" -> {
            val todo = agenda?.todos?.firstOrNull { it.id == editingId }
            if (todo != null) ConfirmDialog("删除待办", "「${todo.title}」将移到回收站。", "删除", close) {
                actions.deleteTodo(Uuid.parse(todo.id))
                close()
            }
        }
        "template" -> if (agenda != null) {
            val history = agenda.templates.firstOrNull { it.meta.id.toString() == editingId }?.item
            TemplateEditor(agenda.today, agenda.zone, history, close) {
                actions.saveTemplate(editingId?.let(Uuid::parse), it)
                close()
            }
        }
        "stopTemplate" -> ConfirmDialog("停用模板", "停用后不再发布新的待办，已发布的待办会保留。", "停用", close) {
            editingId?.let { actions.stopTemplate(Uuid.parse(it)) }
            close()
        }
        "eventRange", "todoRange" -> if (agenda != null) {
            val pickingTodo = dialog == "todoRange"
            val filters = state.homeFilters
            HomeRangeDialog(if (pickingTodo) filters.todos else filters.events, pickingTodo, agenda.today, close) {
                actions.setHomeFilters(if (pickingTodo) filters.copy(todos = it) else filters.copy(events = it))
                close()
            }
        }
        "connection" -> ConnectionDialog(state.connection, close) {
            actions.connect(it)
            close()
        }
        "conflict" -> state.conflicts.firstOrNull()?.let { conflict ->
            AlertDialog(
                onDismissRequest = close,
                title = { Text("同步冲突") },
                text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("本机版本　${conflict.local.summary()}")
                    Text("服务器版本　${conflict.remote?.value.summary()}")
                } },
                confirmButton = { TextButton(onClick = { actions.resolve(conflict, true); close() }) { Text("保留本机更改") } },
                dismissButton = { TextButton(onClick = { actions.resolve(conflict, false); close() }) { Text("采用服务器版本") } },
            )
        }
    }
}

private fun LazyListScope.homePage(
    agenda: Agenda,
    filters: HomeFilters,
    toggle: (CalendarTodo, Boolean) -> Unit,
    open: (String, String?) -> Unit,
) {
    item {
        Text(agenda.today.shortLabel(), style = MaterialTheme.typography.headlineMedium)
        SectionHeader("活动", filters.events.label()) { open("eventRange", null) }
    }
    if (agenda.events.isEmpty()) item { EmptyLine("这个范围内没有活动") }
    items(agenda.events) { EventRow(it, agenda, withDate = true) }
    item { SectionHeader("未完成待办", filters.todos.label()) { open("todoRange", null) } }
    if (agenda.homeTodos.isEmpty()) item { EmptyLine("这个范围内没有未完成待办") }
    items(agenda.homeTodos, key = { it.id }) { TodoRow(it, agenda, toggle) }
}

private fun LazyListScope.todosPage(
    agenda: Agenda,
    filter: TodoFilter,
    select: (TodoFilter) -> Unit,
    actions: AgendaViewModel,
    open: (String, String?) -> Unit,
) {
    item {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            for (option in TodoFilter.entries) {
                FilterChip(filter == option, { select(option) }, label = { Text(option.label) })
            }
        }
    }
    if (filter == TodoFilter.TRASH) {
        if (agenda.deletedTodos.isEmpty()) item { EmptyLine("回收站为空") }
        items(agenda.deletedTodos, key = { it.id.toString() }) { entry ->
            ListItem(headlineContent = { Text(entry.todo.title) },
                supportingContent = { Text("删除于 ${entry.deletedAt.label(agenda)}") },
                trailingContent = { TextButton(onClick = { actions.recoverTodo(entry.id) }) { Text("恢复") } })
        }
    } else {
        val visible = agenda.todos.filter {
            when (filter) {
                TodoFilter.OPEN -> it.status == TodoStatus.PENDING
                TodoFilter.DONE -> it.status == TodoStatus.RESOLVED
                else -> true
            }
        }
        if (visible.isEmpty()) item { EmptyLine("没有待办") }
        items(visible, key = { it.id }) { todo ->
            TodoRow(todo, agenda, actions::toggleTodo) {
                if ('/' !in todo.id) {
                    TextButton(onClick = { open("todo", todo.id) }) { Text("编辑") }
                    TextButton(onClick = { open("deleteTodo", todo.id) }) { Text("删除") }
                } else if (todo.status == TodoStatus.PENDING) {
                    TextButton(onClick = { actions.setTodoSkipped(todo, true) }) { Text("跳过") }
                }
                if (todo.status == TodoStatus.SKIPPED && todo.isPublishedAt(agenda.now)) {
                    TextButton(onClick = { actions.setTodoSkipped(todo, false) }) { Text("重新打开") }
                }
            }
        }
    }
}

private fun LazyListScope.templatesPage(agenda: Agenda, actions: AgendaViewModel, open: (String, String?) -> Unit) {
    if (agenda.templates.isEmpty()) item { EmptyLine("还没有重复待办模板") }
    items(agenda.templates, key = { it.meta.id.toString() }) { entry ->
        val id = entry.meta.id
        val template = entry.item.lastTemplate
        val active = entry.item.current != null
        ListItem(
            headlineContent = { Text(template.title) },
            supportingContent = {
                Column {
                    Text("${if (active) "启用中" else "已停用"} · ${template.rules.size} 条规则")
                    template.rules.forEach { rule ->
                        val times = rule.times.sorted().joinToString("、") { it.shortLabel() }
                        Text("${rule.dateRange.start} 至 ${rule.dateRange.endInclusive} · $times")
                    }
                }
            },
            trailingContent = { Column {
                if (active) {
                    TextButton(onClick = { open("template", id.toString()) }) { Text("编辑") }
                    TextButton(onClick = { open("stopTemplate", id.toString()) }) { Text("停用") }
                } else TextButton(onClick = { actions.resumeTemplate(id) }) { Text("恢复") }
            } },
        )
    }
}

@Composable
internal fun SectionHeader(title: String, actionLabel: String? = null, action: () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        if (actionLabel != null) TextButton(onClick = action) { Text(actionLabel) }
    }
}

@Composable
internal fun EmptyLine(text: String) {
    Text(text, Modifier.padding(vertical = 12.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
internal fun EventRow(event: CalendarEvent, agenda: Agenda, withDate: Boolean = false) {
    val start = event.start?.toLocalDateTime(agenda.zone)
    val end = event.endExclusive?.toLocalDateTime(agenda.zone)
    val date = if (withDate) "${event.date.shortLabel()} · " else ""
    val time = if (start != null && end != null) {
        val endLabel = if (start.date != end.date) "${end.date.shortLabel()} ${end.time.shortLabel()}" else end.time.shortLabel()
        "${start.time.shortLabel()}–$endLabel"
    } else "全天"
    ListItem(headlineContent = { Text(event.title) }, supportingContent = {
        Column {
            Text(date + time)
            if (event.description.isNotBlank()) Text(event.description)
        }
    })
}

@Composable
private fun TodoRow(
    todo: CalendarTodo,
    agenda: Agenda,
    toggle: (CalendarTodo, Boolean) -> Unit,
    controls: (@Composable () -> Unit)? = null,
) {
    val finished = todo.status == TodoStatus.RESOLVED
    val published = todo.isPublishedAt(agenda.now)
    val overdue = todo.status == TodoStatus.PENDING && published && todo.deadline < agenda.now
    val deadline = todo.deadline.label(agenda)
    val status = when {
        !published -> "未发布"
        todo.status == TodoStatus.SKIPPED -> "已跳过"
        overdue -> "逾期"
        else -> null
    }
    ListItem(
        headlineContent = { Text(todo.title, textDecoration = if (finished) TextDecoration.LineThrough else null) },
        supportingContent = { Column {
            Text(listOfNotNull(status, "截止 $deadline").joinToString(" · "),
                color = if (overdue) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
            if (todo.description.isNotBlank()) Text(todo.description)
        } },
        leadingContent = { Checkbox(checked = finished, enabled = published && todo.status != TodoStatus.SKIPPED,
            onCheckedChange = { toggle(todo, it) }) },
        trailingContent = controls?.let { { Column { it() } } },
    )
}

@Composable
private fun ConfirmDialog(title: String, message: String, label: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(onDismissRequest = onDismiss, title = { Text(title) }, text = { Text(message) },
        confirmButton = { TextButton(onClick = onConfirm) { Text(label) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } })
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

private fun Instant.label(agenda: Agenda): String {
    val local = toLocalDateTime(agenda.zone)
    return "${local.date.shortLabel()} ${local.time.shortLabel()}"
}
