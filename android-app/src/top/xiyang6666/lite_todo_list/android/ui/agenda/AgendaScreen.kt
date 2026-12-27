package top.xiyang6666.lite_todo_list.android.ui.agenda

import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.Spring
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import top.xiyang6666.lite_todo_list.android.ui.components.*
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlin.time.Clock
import kotlinx.datetime.LocalDate
import kotlinx.datetime.toLocalDateTime
import top.xiyang6666.lite_todo_list.android.R
import top.xiyang6666.lite_todo_list.android.agenda.*
import top.xiyang6666.lite_todo_list.android.ui.calendar.CalendarPage
import top.xiyang6666.lite_todo_list.android.ui.calendar.CalendarSettingsForm
import top.xiyang6666.lite_todo_list.android.ui.editor.*
import top.xiyang6666.lite_todo_list.core.model.Category
import top.xiyang6666.lite_todo_list.core.model.TodoStatus
import top.xiyang6666.lite_todo_list.core.sync.CalendarEvent
import top.xiyang6666.lite_todo_list.core.sync.CalendarTodo
import top.xiyang6666.lite_todo_list.core.record.RecordValue
import kotlin.time.Instant
import top.xiyang6666.lite_todo_list.android.ui.conflict.ConflictDialog
import kotlin.uuid.Uuid
import top.xiyang6666.lite_todo_list.core.RecordEdit
import top.xiyang6666.lite_todo_list.core.model.Todo

internal enum class Page(val title: String) {
    HOME("首页"),
    TODOS("待办"),
    TEMPLATES("模板"),
    EVENTS("事件"),
    CALENDAR("日历"),
}

private val Page.icon: Int
    get() = when (this) {
        Page.HOME -> R.drawable.nav_home
        Page.TODOS -> R.drawable.nav_todos
        Page.TEMPLATES -> R.drawable.nav_templates
        Page.EVENTS -> R.drawable.nav_events
        Page.CALENDAR -> R.drawable.nav_calendar
    }

internal class AgendaNavigationState(targetPage: Int, settledPage: Int) {
    val selected = Page.entries[targetPage]
    val showCreateButton = selected != Page.CALENDAR
    // 等滑动结束再把横向手势交给日历，避免中途取消当前拖动。
    val canSwipe = settledPage != Page.CALENDAR.ordinal
}

internal enum class TodoFilter(val label: String, val status: TodoStatus? = null) {
    INCOMPLETE(TodoStatus.INCOMPLETE),
    COMPLETED(TodoStatus.COMPLETED),
    CANCELLED(TodoStatus.SKIPPED),
    ALL("全部");

    constructor(status: TodoStatus) : this(status.label(), status)

    fun applyTo(todos: List<CalendarTodo>) = if (status == null) todos else todos.filter { it.status == status }
}

private class CategoryFilter(val ids: Set<Uuid?>, val toggle: (Uuid?) -> Unit)

private enum class TodoView(val title: String) { OVERDUE("逾期待办"), TRASH("回收站") }

@Composable
private fun AgendaTopBar(
    page: Page,
    modifier: Modifier,
    todoView: TodoView?,
    state: AgendaUiState,
    onBack: () -> Unit,
    onTrash: () -> Unit,
    sync: () -> Unit,
    open: (String) -> Unit,
) {
    val agenda = state.agenda
    TopAppBar(
        modifier = modifier,
        title = {
            Crossfade(todoView?.title ?: page.title, animationSpec = tween(FADE_MS)) { Text(it) }
        },
        navigationIcon = {
            if (todoView != null) TextButton(onClick = { onBack() }) { Text(stringResource(R.string.action_back)) }
        },
        actions = {
            MoreMenu(stringResource(R.string.page_menu)) { closeMenu ->
                if (page == Page.TODOS && todoView == null) {
                    MenuAction("回收站", closeMenu, icon = R.drawable.ic_delete_outline) { onTrash() }
                }
                MenuAction(if (state.syncing) stringResource(R.string.syncing) else "同步", closeMenu,
                    icon = R.drawable.ic_sync, enabled = !state.syncing) {
                    if (state.connection == null || state.workspaceMismatch) open("syncSettings") else sync()
                }
                if (agenda != null && (page == Page.EVENTS || page == Page.TEMPLATES)) {
                    MenuAction(stringResource(R.string.manage_shared_time), closeMenu, icon = R.drawable.ic_library_books) { open("sharedTime") }
                }
                if (agenda != null) MenuAction(stringResource(R.string.manage_categories), closeMenu, icon = R.drawable.ic_categories) { open("categories") }
                MenuAction(stringResource(R.string.sync_settings), closeMenu, icon = R.drawable.ic_tune) { open("syncSettings") }
                MenuAction(stringResource(R.string.calendar_settings), closeMenu, icon = R.drawable.nav_calendar) { open("calendarSettings") }
                if (state.conflicts.isNotEmpty()) {
                    MenuAction("处理同步冲突（${state.conflicts.size}）", closeMenu, icon = R.drawable.ic_warning) { open("conflict") }
                }
                state.syncStatus()?.let { status ->
                    DropdownMenuItem(text = { Text(status) }, enabled = false, onClick = {})
                }
                if (agenda != null) state.lastSyncAt?.let {
                    DropdownMenuItem(text = { Text("上次同步 ${it.label(agenda, minutePrecision = true)}") }, enabled = false, onClick = {})
                }
            }
        },
    )
}

@Composable
private fun AgendaNavigation(selected: Page, select: (Page) -> Unit) {
    NavigationBar {
        for (page in Page.entries) {
            NavigationBarItem(
                selected = selected == page,
                onClick = { select(page) },
                icon = { Icon(painterResource(page.icon), contentDescription = null, Modifier.size(24.dp)) },
                label = { Text(page.title) },
            )
        }
    }
}

@Composable
private fun CreateButton(page: Page, visible: Boolean, open: (String) -> Unit) {
    var expanded by rememberSaveable(page) { mutableStateOf(false) }
    AnimatedVisibility(visible,
        enter = fadeIn(tween(200)) + scaleIn(tween(220), initialScale = 0.8f),
        exit = fadeOut(tween(180)) + scaleOut(tween(180), targetScale = 0.8f),
    ) {
        Box {
            ExtendedFloatingActionButton(onClick = {
                if (visible) when (page) {
                    Page.HOME -> expanded = true
                    Page.TODOS -> open("todo")
                    Page.TEMPLATES -> open("template")
                    Page.EVENTS -> open("event")
                    Page.CALENDAR -> Unit
                }
            }) {
                Icon(painterResource(R.drawable.ic_add), contentDescription = null)
                Spacer(Modifier.width(8.dp))
                AnimatedContent(page, transitionSpec = {
                    (fadeIn(tween(130)) + slideInVertically { it / 4 }) togetherWith
                        (fadeOut(tween(90)) + slideOutVertically { -it / 4 }) using
                        SizeTransform { _, _ -> spring(dampingRatio = 0.9f, stiffness = 650f) }
                }) {
                    Text(when (it) {
                        Page.TODOS -> stringResource(R.string.create_todo)
                        Page.TEMPLATES -> stringResource(R.string.create_template)
                        Page.EVENTS -> stringResource(R.string.create_event)
                        else -> "新建"
                    })
                }
            }
            if (expanded) DropdownMenu(expanded = true, onDismissRequest = { expanded = false }) {
                val dismiss = { expanded = false }
                MenuAction(stringResource(R.string.create_todo), dismiss, icon = R.drawable.nav_todos) { open("todo") }
                MenuAction(stringResource(R.string.create_template), dismiss, icon = R.drawable.nav_templates) { open("template") }
                MenuAction(stringResource(R.string.create_event), dismiss, icon = R.drawable.nav_events) { open("event") }
            }
        }
    }
}

@Composable
internal fun AgendaScreen(state: AgendaUiState, actions: AgendaViewModel) {
    CompositionLocalProvider(
        LocalCategories provides state.agenda?.categories.orEmpty(),
        LocalPickerToday provides state.agenda?.today,
        LocalFirstDayOfWeek provides state.calendarSettings.firstDay,
    ) {
        AgendaContent(state, actions)
    }
}

@Composable
private fun AgendaContent(state: AgendaUiState, actions: AgendaViewModel) {
    val slidePx = with(LocalDensity.current) { 16.dp.roundToPx() }
    val agenda = state.agenda
    val categories = LocalCategories.current
    val filters = listOf(Page.TODOS, Page.EVENTS, Page.TEMPLATES).associateWith { destination ->
        key(destination) {
            var selected by rememberSaveable { mutableStateOf(arrayListOf<String>()) }
            val ids = selected.map { it.takeIf(String::isNotEmpty)?.let(Uuid::parse) }
                .filter { it == null || it in categories }.toSet()
            LaunchedEffect(agenda != null, categories.keys.toList()) {
                if (agenda != null) selected = if (categories.isEmpty()) arrayListOf()
                    else ids.mapTo(arrayListOf()) { it?.toString().orEmpty() }
            }
            CategoryFilter(ids) { id ->
                val value = id?.toString().orEmpty()
                selected = ArrayList(if (value in selected) selected - value else selected + value)
            }
        }
    }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val pageStates = rememberSaveableStateHolder()
    val pager = rememberPagerState { Page.entries.size }
    val navigation = AgendaNavigationState(pager.targetPage, pager.settledPage)
    val page = navigation.selected
    val threshold = with(LocalDensity.current) { 56.dp.toPx() }
    var drag by remember { mutableFloatStateOf(0f) }
    var todoFilter by rememberSaveable { mutableStateOf(TodoFilter.INCOMPLETE) }
    var todoView by rememberSaveable { mutableStateOf<TodoView?>(null) }
    var dialog by rememberSaveable { mutableStateOf<String?>(null) }
    var editingId by rememberSaveable { mutableStateOf<String?>(null) }
    var returnTodoId by rememberSaveable { mutableStateOf<String?>(null) }

    fun open(name: String, id: String? = null) {
        editingId = id
        dialog = name
    }

    LaunchedEffect(state.snackbarMessage) {
        state.snackbarMessage?.let {
            snackbar.showSnackbar(it)
            actions.clearMessage()
        }
    }
    val close = {
        val parent = returnTodoId
        returnTodoId = null
        if (parent == null) dialog = null else open("todoDetail", parent)
    }
    val closeMissing = {
        close()
        scope.launch { snackbar.showSnackbar("记录已不存在") }
        Unit
    }
    if (dialog == "sharedTime" && agenda != null) {
        top.xiyang6666.lite_todo_list.android.ui.editor.SharedTimeManager(agenda, actions, close)
        return
    }
    if (dialog == "categories") {
        CategoryManager(actions, close)
        return
    }
    val defaultCategory = if (editingId == null) filters[page]?.ids?.singleOrNull() else null
    val editor = editorRequest(dialog, editingId)
    if (agenda != null && editor != null) {
        val live = agenda.recordFor(editor.kind, editingId)
        RecordEditor(actions, editor.targetId, live, close) { original, save, submit ->
            if (editor.copying && original == null) {
                MissingDetail(closeMissing)
                return@RecordEditor
            }
            when (editor.kind) {
                "todo" -> {
                    val todo = (original as? RecordValue.Todo)?.todo
                    val picker = rememberCategoryPicker(todo?.categoryId ?: defaultCategory, actions)
                    TodoEditor(agenda.now, agenda.zone, todo, editor.copying, save, picker, close) { title, description, deadline, publishAt, endOfDay ->
                        submit(RecordEdit.Task(Todo(title, description, deadline, TodoStatus.INCOMPLETE, publishAt, picker.id,
                            deadlineAtEndOfDay = endOfDay)))
                    }
                }
                "event" -> {
                    val event = (original as? RecordValue.Event)?.event
                    EventEditor(agenda, actions, event, editor.copying, save,
                        rememberCategoryPicker(event?.categoryId ?: defaultCategory, actions), close) { submit(RecordEdit.Schedule(it)) }
                }
                else -> {
                    val history = (original as? RecordValue.TodoTemplateHistory)?.history
                    TemplateEditor(agenda, actions, history, editor.copying, save,
                        rememberCategoryPicker(history?.lastTemplate?.categoryId ?: defaultCategory, actions), close) {
                        submit(RecordEdit.Template(it))
                    }
                }
            }
        }
        return
    }
    BackHandler(todoView != null && dialog == null) { todoView = null }
    Scaffold(
        topBar = {
            AgendaTopBar(page, Modifier.draggable(
                state = rememberDraggableState { drag += it },
                orientation = Orientation.Horizontal,
                enabled = todoView == null && dialog == null,
                onDragStarted = { drag = 0f },
                onDragStopped = { velocity ->
                    val distance = if (kotlin.math.abs(velocity) > threshold * 12) velocity else drag
                    if (kotlin.math.abs(distance) > threshold) {
                        val next = pager.targetPage + if (distance < 0) 1 else -1
                        if (next in Page.entries.indices) pager.animateScrollToPage(next)
                    }
                },
            ), todoView, state, onBack = { todoView = null },
                onTrash = { todoView = TodoView.TRASH }, sync = { actions.synchronize() }, open = { open(it) })
        },
        bottomBar = {
            AgendaNavigation(if (todoView == null) page else Page.TODOS) {
                todoView = null
                scope.launch { pager.animateScrollToPage(it.ordinal) }
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
        floatingActionButton = {
            var lastPage by remember { mutableStateOf(Page.HOME) }
            if (navigation.showCreateButton) SideEffect { lastPage = page }
            CreateButton(
                if (navigation.showCreateButton) page else lastPage,
                agenda != null && todoView == null && navigation.showCreateButton,
            ) { open(it) }
        },
    ) { padding ->
        if (agenda == null) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                if (state.loading) CircularProgressIndicator() else Text("暂时无法读取日程")
            }
        } else AnimatedContent(
            targetState = todoView,
            transitionSpec = { horizontalMotion(targetState != null, slidePx, true).using(null) },
        ) { view ->
            pageStates.SaveableStateProvider(view?.name ?: "main") {
                if (view != null) {
                    AgendaList(Page.TODOS, view, agenda, padding, todoFilter, { todoFilter = it }, state.homeFilters,
                        state, actions, ::open, {})
                } else HorizontalPager(
                    state = pager,
                    modifier = Modifier.fillMaxSize(),
                    userScrollEnabled = navigation.canSwipe && dialog == null && todoView == null,
                ) { index ->
                    val destination = Page.entries[index]
                    if (destination == Page.CALENDAR) {
                        CalendarPage(agenda, state.calendar, state.calendarSettings, actions,
                            Modifier.fillMaxSize().padding(padding), openEvent = { open("eventDetail", it) },
                            openSettings = { open("calendarSettings") })
                    } else AgendaList(
                        destination, null, agenda, padding, todoFilter, { todoFilter = it }, state.homeFilters,
                        state, actions, ::open, { todoView = TodoView.OVERDUE }, filters[destination],
                    )
                }
            }
        }
    }

    when (dialog) {
        "todoDetail" -> if (agenda != null) {
            val todo = agenda.todos.firstOrNull { it.id == editingId }
            if (todo == null) MissingDetail(closeMissing)
            else DetailDialog(todo.title, close, actions = {
                TodoMenu(todo, agenda, actions, ::open)
            }) {
                Text(listOfNotNull(todo.status.label(), todo.statusLabel(agenda)).distinct().joinToString(" · "),
                    color = if (todo.isOverdueAt(agenda.now)) MaterialTheme.colorScheme.error else LocalContentColor.current)
                CategoryLabel(todo.categoryId, maxLines = Int.MAX_VALUE)
                todo.publishAt?.let { Text("发布时间  ${it.label(agenda)}") }
                Text(if (todo.deadline == null) NO_DEADLINE_LABEL else "截止时间  ${todo.deadlineLabel(agenda)}")
                HorizontalDivider()
                TodoSourceDetails(todo, agenda) { templateId ->
                    returnTodoId = todo.id
                    open("templateDetail", templateId.toString())
                }
                NoteDetails(todo.description)
            }
        }
        "eventDetail" -> if (agenda != null) {
            val entry = agenda.eventDefinitions.firstOrNull { it.meta.id.toString() == editingId }
            if (entry == null) MissingDetail(closeMissing)
            else DetailDialog(entry.item.title, close, actions = { EventMenu(entry.meta.id.toString(), ::open) }) {
                CategoryLabel(entry.item.categoryId)
                entry.item.zoneId?.let { Text("时区 $it") }
                entry.item.rules.forEach { EventRuleSummary(it, agenda.resolver, showConditions = true) }
                PatchList(agenda.resolver.resolve(entry.item))
                NoteDetails(entry.item.description)
            }
        }
        "templateHistory" -> if (agenda != null) {
            val entry = agenda.templates.firstOrNull { it.meta.id.toString() == editingId }
            if (entry == null) MissingDetail(closeMissing)
            else {
                val counts = remember(agenda, entry) { agenda.publicationCounts(entry.meta.id, entry.item) }
                TemplateHistoryDialog(entry.item, counts, agenda.zone, agenda.resolver, close)
            }
        }
        "templateDetail" -> if (agenda != null) {
            val entry = agenda.templates.firstOrNull { it.meta.id.toString() == editingId }
            if (entry == null) MissingDetail(closeMissing)
            else {
                @Suppress("DestructuringDeclaration")
                val template = entry.item.lastTemplate
                val active = entry.item.current != null
                DetailDialog(template.title, close, actions = { TemplateMenu(entry.meta.id, entry.item, actions, ::open, close) }) {
                    CategoryLabel(template.categoryId)
                    Text(stringResource(if (active) R.string.active else R.string.inactive))
                    TemplateRules(template, agenda.resolver, useSnapshot = !active)
                    NoteDetails(template.description)
                }
            }
        }
        "deleteTodo", "deleteEvent", "stopTemplate" -> if (agenda != null) {
            val id = Uuid.parse(checkNotNull(editingId))
            val expected = frozenRecord(id, agenda.recordFor(dialog, editingId))
            val confirm = { actions.deleteRecord(id, checkNotNull(expected)); close() }
            when (expected) {
                is RecordValue.Event -> ConfirmDialog("删除事件", "删除「${expected.event.title}」及其所有事件实例？", "删除", close, confirm)
                is RecordValue.Todo -> ConfirmDialog("删除待办", "「${expected.todo.title}」将移到回收站。", "删除", close, confirm)
                is RecordValue.TodoTemplateHistory -> ConfirmDialog("停用待办模板", "停用后不再发布新的待办，已发布的待办会保留。", "停用", close, confirm)
                else -> MissingDetail(closeMissing)
            }
        }
        "eventRange", "todoRange" -> if (agenda != null) {
            val pickingTodo = dialog == "todoRange"
            val filters = state.homeFilters
            HomeRangeDialog(if (pickingTodo) filters.todos else filters.events, pickingTodo, agenda.today, close) {
                actions.setHomeFilters(if (pickingTodo) filters.copy(todos = it) else filters.copy(events = it))
                close()
            }
        }
        "calendarSettings" -> CalendarSettingsForm(state.calendarSettings, close) {
            actions.setCalendarSettings(it)
            close()
        }
        "syncSettings" -> SyncSettingsDialog(state.connection, state.connectionState,
            { actions.cancelConnection(); close() }, actions::connect, actions::confirmConnection, actions::cancelConnection)
        "conflict" -> if (agenda != null) ConflictDialog(state.conflicts, agenda.zone, close, actions::resolve)
    }
}

@Composable
private fun AgendaList(
    destination: Page,
    view: TodoView?,
    agenda: Agenda,
    padding: PaddingValues,
    todoFilter: TodoFilter,
    selectFilter: (TodoFilter) -> Unit,
    filters: HomeFilters,
    state: AgendaUiState,
    actions: AgendaViewModel,
    open: (String, String?) -> Unit,
    showOverdue: () -> Unit,
    categoryFilter: CategoryFilter? = null,
) {
    val syncError = state.syncError
    val conflicts = state.conflicts.size
    val syncStatus = state.syncStatus()
    var templateFilter by rememberSaveable { mutableStateOf(TemplateFilter.ALL) }
    var eventFilter by rememberSaveable { mutableStateOf(EventFilter.OPEN) }
    if (destination == Page.EVENTS) {
        val boundary = agenda.scheduledEvents.asSequence().mapNotNull { it.timing.nextChange }.minOrNull()
        LaunchedEffect(boundary) {
            if (boundary != null) {
                delay((boundary - Clock.System.now()).inWholeMilliseconds + 1)
                actions.refresh()
            }
        }
    }
    LazyColumn(
        Modifier.fillMaxSize().padding(padding),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp,
            bottom = if (view != null) 20.dp else 96.dp),
    ) {
        if (destination == Page.HOME && view == null && (syncError != null || conflicts > 0 || syncStatus != null)) {
            item {
                syncStatus?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                if (conflicts > 0) TextButton(onClick = { open("conflict", null) }) {
                    Text("处理同步冲突（${conflicts}）")
                }
                if (state.summary.oversized.isNotEmpty()) {
                    Text("请缩短超限记录的内容并重新保存，或检查服务器的请求大小限制。", color = MaterialTheme.colorScheme.error)
                    TextButton(onClick = actions::retryOversized, enabled = !state.syncing) { Text("重试超限记录") }
                }
                syncError?.let {
                    TextButton(onClick = { open("syncSettings", null) }) {
                        Text(it, color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }
        if (categoryFilter != null) item {
            if (destination == Page.TODOS) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (option in TodoFilter.entries) {
                        FilterChip(todoFilter == option, { selectFilter(option) }, label = { Text(option.label) })
                    }
                }
            }
            if (destination == Page.EVENTS) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (option in EventFilter.entries) {
                        FilterChip(eventFilter == option, { eventFilter = option }, label = { Text(option.label) })
                    }
                }
            }
            if (destination == Page.TEMPLATES) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (option in TemplateFilter.entries) {
                        FilterChip(templateFilter == option, { templateFilter = option }, label = { Text(option.label) })
                    }
                }
            }
            CategoryBar(actions, categoryFilter.ids, false, categoryFilter.toggle)
            Spacer(Modifier.height(8.dp))
        }
        val categoryIds = categoryFilter?.ids.orEmpty()
        when (view) {
            TodoView.TRASH -> trashPage(agenda, actions)
            TodoView.OVERDUE -> todoEntries(agenda.overdueTodos, agenda, actions, open, "暂无逾期待办")
            null -> when (destination) {
                Page.HOME -> homePage(agenda, filters, actions, open, showOverdue)
                Page.TODOS -> todosPage(agenda.filteredByCategory(categoryIds), todoFilter, agenda.todos.isEmpty(), actions, open)
                Page.TEMPLATES -> templatesPage(agenda.filteredByCategory(categoryIds), templateFilter, agenda.templates.isEmpty(), actions, open)
                Page.EVENTS -> eventsPage(agenda, agenda.eventList(eventFilter, categoryIds), open)
                Page.CALENDAR -> Unit
            }
        }
    }
}

private fun HomeRange.label(): String = dates?.shortLabel() ?: option.label

private fun LazyListScope.homePage(
    agenda: Agenda,
    filters: HomeFilters,
    actions: AgendaViewModel,
    open: (String, String?) -> Unit,
    showOverdue: () -> Unit,
) {
    item { Text(agenda.today.shortLabel() + " · " + weekdays[agenda.today.dayOfWeek.ordinal],
        modifier = Modifier.padding(bottom = 8.dp), style = MaterialTheme.typography.headlineSmall) }
    if (agenda.overdueTodos.isNotEmpty()) {
        todoEntries(agenda.overdueTodos.take(3), agenda, actions, open, headerKey = "overdue", highlight = true, header = {
            SectionHeader("逾期待办", if (agenda.overdueTodos.size > 3) "查看全部逾期待办" else null, showOverdue)
        })
    }
    if (agenda.todayTodos.isEmpty() && agenda.todayEvents.isEmpty()) {
        item(key = "empty") { AgendaListBlock(agendaItemMotion()) { EmptyLine("今天没有待办或事件") } }
    } else {
        if (agenda.todayTodos.isNotEmpty()) {
            todoEntries(agenda.todayTodos, agenda, actions, open, headerKey = "today", header = { SectionHeader("今日待办") })
        }
        if (agenda.todayEvents.isNotEmpty()) {
            groupedAgendaRows(agenda.todayEvents, { it.rowKey() }, headerKey = "todayEvents", header = { SectionHeader("今日事件") }) {
                EventRow(it, agenda, onOpen = { open("eventDetail", it.eventId.toString()) })
            }
        }
    }
    val otherTitle = if (agenda.otherEvents.any { it.date < agenda.today }) "其他日期" else "后续日程"
    item { SectionHeader(otherTitle) }
    val todoRangeHeader: @Composable () -> Unit = {
        SectionHeader(stringResource(R.string.todo_range), filters.todos.label()) { open("todoRange", null) }
    }
    if (agenda.upcomingTodos.isEmpty()) item(key = "upcomingTodosEmpty") {
        AgendaListBlock(agendaItemMotion()) {
            todoRangeHeader()
            EmptyLine("所选范围内没有后续待办")
        }
    } else {
        todoEntries(agenda.upcomingTodos, agenda, actions, open, headerKey = "upcoming", header = todoRangeHeader)
    }
    val eventRangeHeader: @Composable () -> Unit = {
        SectionHeader(stringResource(R.string.event_range), filters.events.label()) { open("eventRange", null) }
    }
    if (agenda.otherEvents.isEmpty()) item(key = "otherEventsEmpty") {
        AgendaListBlock(agendaItemMotion()) {
            eventRangeHeader()
            if (filters.events.option != RangeOption.TODAY) EmptyLine("所选范围内没有其他日期的事件")
            else if (agenda.todayEvents.isEmpty()) EmptyLine("今天没有事件")
        }
    } else {
        groupedAgendaRows(agenda.otherEvents, { it.rowKey() }, headerKey = "otherEvents", header = eventRangeHeader) {
            EventRow(it, agenda, withDate = true) { open("eventDetail", it.eventId.toString()) }
        }
    }
    if (agenda.undatedTodos.isNotEmpty()) {
        todoEntries(agenda.undatedTodos, agenda, actions, open, headerKey = "undated", showDeadline = false,
            header = { SectionHeader("无截止时间的待办") })
    }
}

private fun LazyListScope.todosPage(
    agenda: Agenda,
    filter: TodoFilter,
    empty: Boolean,
    actions: AgendaViewModel,
    open: (String, String?) -> Unit,
) {
    val visible = filter.applyTo(agenda.todos)
    if (visible.isEmpty() || filter != TodoFilter.INCOMPLETE) {
        todoEntries(visible, agenda, actions, open, if (empty) "暂无待办" else "没有符合筛选条件的待办")
    } else {
        fun group(titleId: Int, entries: List<CalendarTodo>, highlight: Boolean = false) {
            if (entries.isEmpty()) return
            todoEntries(entries, agenda, actions, open, headerKey = "todos/$titleId", highlight = highlight,
                header = { SectionHeader(stringResource(titleId)) })
        }
        group(R.string.overdue, agenda.overdueTodos, highlight = true)
        group(R.string.published_not_overdue, visible.filter { it.isPublishedAt(agenda.now) && !it.isOverdueAt(agenda.now) })
        group(R.string.unpublished, visible.filterNot { it.isPublishedAt(agenda.now) })
    }
}

@Suppress("DestructuringDeclaration")
private fun LazyListScope.trashPage(agenda: Agenda, actions: AgendaViewModel) {
    if (agenda.deletedTodos.isEmpty()) item(key = "empty") { AgendaListBlock(agendaItemMotion()) { EmptyLine("回收站为空") } }
    groupedAgendaRows(agenda.deletedTodos, key = { it.id.toString() }) { entry ->
        ListItem(
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            supportingContent = { Text("删除于 ${entry.deletedAt.label(agenda, minutePrecision = true)}") },
            trailingContent = { TextButton(onClick = { actions.restoreTodo(entry.id) }) { Text("恢复待办") } },
        ) { Text(entry.todo.title) }
    }
}

private fun LazyListScope.todoEntries(
    todos: List<CalendarTodo>,
    agenda: Agenda,
    actions: AgendaViewModel,
    open: (String, String?) -> Unit,
    empty: String = "暂无待办",
    headerKey: String = "todos",
    highlight: Boolean = false,
    showDeadline: Boolean = true,
    header: (@Composable () -> Unit)? = null,
) {
    if (todos.isEmpty()) item(key = "empty") { AgendaListBlock(agendaItemMotion()) { EmptyLine(empty) } }
    groupedAgendaRows(todos, { it.id }, header, highlight, headerKey) { todo ->
        TodoRow(todo, agenda, actions::setTodoStatus, showDeadline, onOpen = { open("todoDetail", todo.id) },
            controls = { TodoMenu(todo, agenda, actions, open) })
    }
}

@Suppress("DestructuringDeclaration")
private fun LazyListScope.templatesPage(agenda: Agenda, filter: TemplateFilter, empty: Boolean, actions: AgendaViewModel, open: (String, String?) -> Unit) {
    val templates = agenda.templates.filter { filter.matches(it.item.current != null) }
    if (templates.isEmpty()) item(key = "empty") { AgendaListBlock(agendaItemMotion()) { EmptyLine(if (empty) "暂无待办模板" else "没有符合筛选条件的模板") } }
    groupedAgendaRows(templates, key = { it.meta.id.toString() }) { entry ->
        val id = entry.meta.id
        val template = entry.item.lastTemplate
        val active = entry.item.current != null
        ListItem(
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            modifier = Modifier.clickable { open("templateDetail", id.toString()) },
            supportingContent = {
                val status = stringResource(if (active) R.string.active else R.string.inactive)
                Column {
                    Text("$status · ${template.rules.size} 条发布规则")
                    NotePreview(template.description)
                }
            },
            trailingContent = { TemplateMenu(id, entry.item, actions, open) },
        ) { Column { Text(template.title); CategoryLabel(template.categoryId) } }
    }
}

internal data class EditorRequest(val kind: String, val targetId: Uuid?, val copying: Boolean)

internal fun editorRequest(dialog: String?, sourceId: String?): EditorRequest? {
    val kind = dialog?.removePrefix("copy:") ?: return null
    if (kind !in setOf("todo", "event", "template")) return null
    val copying = kind != dialog
    return EditorRequest(kind, if (copying) null else sourceId?.let(Uuid::parse), copying)
}

internal fun Agenda.recordFor(dialog: String?, id: String?): RecordValue? = when (dialog) {
    "todo", "deleteTodo" -> todos.firstOrNull { it.id == id }?.let {
        RecordValue.Todo(Todo(it.title, it.description, it.deadline, it.status, it.publishAt, it.categoryId,
            it.deadlineAtEndOfDay, it.immediateSource))
    }
    "event", "deleteEvent" -> eventDefinitions.firstOrNull { it.meta.id.toString() == id }?.let { RecordValue.Event(it.item) }
    else -> templates.firstOrNull { it.meta.id.toString() == id }?.let { RecordValue.TodoTemplateHistory(it.item) }
}

@Composable
private fun TodoMenu(todo: CalendarTodo, agenda: Agenda, actions: AgendaViewModel, open: (String, String?) -> Unit) {
    MoreMenu { close ->
        val standalone = !todo.isTemplateOccurrence
        if (standalone) {
            MenuAction(stringResource(R.string.action_edit), close, icon = R.drawable.ic_edit) { open("todo", todo.id) }
        }
        MenuAction(if (standalone) "复制" else "复制为独立待办", close, icon = R.drawable.ic_content_copy) { open("copy:todo", todo.id) }
        if (todo.isPublishedAt(agenda.now) && todo.status == TodoStatus.INCOMPLETE) {
            MenuAction(if (standalone) "取消待办" else "取消本次待办", close, icon = R.drawable.ic_skip) {
                actions.setTodoStatus(todo, TodoStatus.SKIPPED)
            }
        } else if (todo.showRestoreAction(agenda.now)) {
            MenuAction("恢复为未完成", close, icon = R.drawable.ic_undo) {
                actions.setTodoStatus(todo, TodoStatus.INCOMPLETE)
            }
        }
        if (standalone) {
            MenuAction(stringResource(R.string.action_delete), close, destructive = true, icon = R.drawable.ic_delete_outline) { open("deleteTodo", todo.id) }
        }
    }
}

@Composable
private fun TemplateMenu(
    id: Uuid,
    history: top.xiyang6666.lite_todo_list.core.model.TodoTemplateHistory,
    actions: AgendaViewModel,
    open: (String, String?) -> Unit,
    closeDetail: () -> Unit = {},
) {
    MoreMenu { close ->
        if (history.current != null) {
            MenuAction("立即发布独立待办", close, icon = R.drawable.ic_publish_now) {
                closeDetail()
                actions.publishTemplateNow(id, history)
            }
            MenuAction(stringResource(R.string.action_edit), close, icon = R.drawable.ic_edit) { open("template", id.toString()) }
        } else MenuAction("启用", close, icon = R.drawable.ic_play) { actions.resumeTemplate(id, RecordValue.TodoTemplateHistory(history)) }
        MenuAction("复制", close, icon = R.drawable.ic_content_copy) { open("copy:template", id.toString()) }
        MenuAction("历史版本", close, icon = R.drawable.ic_history) { open("templateHistory", id.toString()) }
        if (history.current != null) {
            MenuAction("停用", close, destructive = true, icon = R.drawable.ic_pause) { open("stopTemplate", id.toString()) }
        }
    }
}

@Composable
private fun DetailDialog(
    title: String,
    close: () -> Unit,
    actions: @Composable () -> Unit,
    content: @Composable () -> Unit,
) {
    AlertDialog(
        onDismissRequest = close,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, Modifier.weight(1f))
                actions()
            }
        },
        text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            content()
        } },
        confirmButton = { TextButton(onClick = close) { Text(stringResource(R.string.action_close)) } },
    )
}

@Composable
private fun MissingDetail(close: () -> Unit) { LaunchedEffect(Unit) { close() } }

@Composable
internal fun SectionHeader(title: String, actionLabel: String? = null, action: () -> Unit = {}) {
    FlowRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        itemVerticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
        if (actionLabel != null) TextButton(onClick = action) {
            Text(actionLabel)
        }
    }
}

internal fun LazyItemScope.agendaItemMotion(): Modifier = Modifier.animateItem(
    fadeInSpec = tween(ENTER_MS),
    placementSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow),
    fadeOutSpec = tween(EXIT_MS),
)

internal fun CalendarEvent.rowKey() = "event/$eventId/${start ?: date}/$endExclusive"

internal fun <T> LazyListScope.groupedAgendaRows(
    entries: List<T>,
    key: (T) -> Any,
    header: (@Composable () -> Unit)? = null,
    highlight: Boolean = false,
    headerKey: String = "header",
    row: @Composable (T) -> Unit,
) {
    if (header != null && entries.isNotEmpty()) item(key = headerKey) {
        AgendaListBlock(last = false, modifier = agendaItemMotion()) {
            if (highlight) Surface(color = MaterialTheme.colorScheme.errorContainer) { header() }
            else header()
        }
    }
    itemsIndexed(entries, key = { _, entry -> key(entry) }) { index, entry ->
        AgendaListBlock(first = index == 0 && header == null, last = index == entries.lastIndex,
            modifier = agendaItemMotion()) {
            row(entry)
            if (index != entries.lastIndex) HorizontalDivider(Modifier.padding(horizontal = 16.dp))
        }
    }
}

@Composable
internal fun AgendaListBlock(
    modifier: Modifier = Modifier,
    first: Boolean = true,
    last: Boolean = true,
    content: @Composable () -> Unit,
) {
    val top = if (first) 16.dp else 0.dp
    val bottom = if (last) 16.dp else 0.dp
    Surface(
        modifier = modifier.fillMaxWidth().padding(bottom = if (last) 12.dp else 0.dp),
        shape = RoundedCornerShape(topStart = top, topEnd = top, bottomStart = bottom, bottomEnd = bottom),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) { Column { content() } }
}

@Composable
internal fun EmptyLine(text: String) {
    Text(text, Modifier.padding(horizontal = 16.dp, vertical = 12.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun NoteDetails(description: String) {
    if (description.isBlank()) return
    HorizontalDivider()
    Text("备注", style = MaterialTheme.typography.labelLarge)
    androidx.compose.foundation.text.selection.SelectionContainer { Text(description) }
}

@Composable
internal fun NotePreview(description: String) {
    if (description.isNotBlank()) Text(description.trim(), maxLines = 2,
        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
internal fun EventRow(event: CalendarEvent, agenda: Agenda, withDate: Boolean = false, onOpen: (() -> Unit)? = null) {
    ListItem(
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = if (onOpen == null) Modifier else Modifier.clickable(onClick = onOpen),
        supportingContent = {
            Column {
                CategoryLabel(event.categoryId)
                Text(event.timeLabel(agenda.zone, withDate))
                NotePreview(event.description)
            }
        },
    ) { Text(event.title) }
}

@Composable
private fun TodoRow(
    todo: CalendarTodo,
    agenda: Agenda,
    onStatusChange: (CalendarTodo, TodoStatus) -> Unit,
    showDeadline: Boolean,
    onOpen: () -> Unit,
    controls: @Composable () -> Unit,
) {
    val completed = todo.status == TodoStatus.COMPLETED
    val published = todo.isPublishedAt(agenda.now)
    val overdue = todo.isOverdueAt(agenda.now)
    val publication = todo.undatedPublicationLabel(agenda)
    val timeLabel = if (showDeadline) todo.deadlineLabel(agenda, compact = true) else publication
    val status = todo.statusLabel(agenda)
    Row(Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
            Checkbox(checked = completed, enabled = published && todo.status != TodoStatus.SKIPPED,
                onCheckedChange = { onStatusChange(todo, if (it) TodoStatus.COMPLETED else TodoStatus.INCOMPLETE) })
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            val titleColor by animateColorAsState(
                if (completed) MaterialTheme.colorScheme.onSurfaceVariant else LocalContentColor.current,
                animationSpec = tween(FADE_MS),
            )
            Text(todo.title, style = MaterialTheme.typography.bodyLarge, color = titleColor,
                textDecoration = if (completed) TextDecoration.LineThrough else null)
            CategoryLabel(todo.categoryId, maxLines = Int.MAX_VALUE)
            if (timeLabel != null) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    val icon = when {
                        todo.isTemplateOccurrence -> R.drawable.ic_repeat
                        todo.immediateSource != null -> R.drawable.ic_publish_now
                        else -> null
                    }
                    if (icon != null) Icon(painterResource(icon), todo.sourceLabel(), Modifier.size(14.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f))
                    Text(timeLabel, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (showDeadline && publication != null) Text(publication, style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (status != null) Text(status, style = MaterialTheme.typography.bodyMedium,
                    color = if (overdue) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
            }
            NotePreview(todo.description)
        }
        Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) { controls() }
    }
}

@Composable
private fun CalendarTodo.statusLabel(agenda: Agenda): String? = when {
    !isPublishedAt(agenda.now) -> stringResource(R.string.unpublished)
    status == TodoStatus.SKIPPED -> status.label()
    else -> deadlineHint(agenda)
}

internal fun CalendarTodo.deadlineHint(agenda: Agenda): String? {
    if (status != TodoStatus.INCOMPLETE || !isPublishedAt(agenda.now)) return null
    val date = deadlineDate(agenda.zone) ?: return null
    val days = date.toEpochDays() - agenda.today.toEpochDays()
    return when {
        days < 0 -> "已逾期 ${-days} 天"
        isOverdueAt(agenda.now) -> "已逾期"
        days == 0L -> "今天截止"
        days == 1L -> "明天截止"
        else -> "还剩 $days 天"
    }
}

private fun LocalDate.todoDayLabel(agenda: Agenda, compact: Boolean): String =
    if (compact && year == agenda.today.year) "${month.ordinal + 1}月${day}日" else shortLabel()

internal fun CalendarTodo.undatedPublicationLabel(agenda: Agenda): String? {
    if (deadline != null) return null
    val local = publishAt?.toLocalDateTime(agenda.zone) ?: return null
    return "${local.date.todoDayLabel(agenda, compact = true)} ${local.time.shortLabel(minutePrecision = true)} 发布"
}

internal fun CalendarTodo.deadlineLabel(agenda: Agenda, compact: Boolean = false): String {
    val date = deadlineDate(agenda.zone) ?: return NO_DEADLINE_LABEL
    val day = date.todoDayLabel(agenda, compact)
    val time = if (endsDisplayDay(agenda.zone)) "当天结束"
        else checkNotNull(deadline).toLocalDateTime(agenda.zone).time.shortLabel(compact).substringBefore('.')
    return "$day $time"
}

@Composable
private fun ConfirmDialog(title: String, message: String, label: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(onDismissRequest = onDismiss, title = { Text(title) }, text = { Text(message) },
        confirmButton = { TextButton(onClick = onConfirm) { Text(label) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } })
}

internal fun AgendaUiState.syncStatus(): String? {
    if (connection == null) return if (summary.hasLocalData) "仅保存在本地" else null
    return buildList {
        if (syncing) add("正在同步")
        if (summary.pendingCount > 0) add("${summary.pendingCount} 条修改待同步")
        if (summary.conflictCount > 0) add("${summary.conflictCount} 条同步冲突")
        if (summary.oversized.isNotEmpty()) add("上传超限 " + summary.oversized.joinToString("、", limit = 3))
    }.joinToString(" · ").ifEmpty { null }
}

internal fun TodoStatus.label(): String = when (this) {
    TodoStatus.INCOMPLETE -> "未完成"
    TodoStatus.COMPLETED -> "已完成"
    TodoStatus.SKIPPED -> "已取消"
}

private fun Instant.label(agenda: Agenda, minutePrecision: Boolean = false): String {
    val local = toLocalDateTime(agenda.zone)
    return "${local.date.shortLabel()} ${local.time.shortLabel(minutePrecision).substringBefore('.')}"
}
