package top.xiyang6666.lite_todo_list.android.ui.agenda

import top.xiyang6666.lite_todo_list.core.sync.SharedTime
import top.xiyang6666.lite_todo_list.android.agenda.CalendarPeriods
import android.app.Application
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import top.xiyang6666.lite_todo_list.android.agenda.Agenda
import top.xiyang6666.lite_todo_list.android.agenda.HomeFilters
import top.xiyang6666.lite_todo_list.android.agenda.agenda
import top.xiyang6666.lite_todo_list.android.agenda.lastTemplate
import top.xiyang6666.lite_todo_list.android.agenda.setTodoStatus
import top.xiyang6666.lite_todo_list.android.calendar.CalendarMode
import top.xiyang6666.lite_todo_list.android.calendar.CalendarSelection
import top.xiyang6666.lite_todo_list.android.calendar.CalendarSettings
import top.xiyang6666.lite_todo_list.android.data.AndroidSyncTransport
import top.xiyang6666.lite_todo_list.android.data.Connection
import top.xiyang6666.lite_todo_list.android.data.DeviceRepository
import top.xiyang6666.lite_todo_list.android.data.DeviceSession
import top.xiyang6666.lite_todo_list.android.data.HttpStatusException
import top.xiyang6666.lite_todo_list.android.data.SYNC_LOG
import top.xiyang6666.lite_todo_list.android.ui.components.EditorSave
import top.xiyang6666.lite_todo_list.core.LiteTodoListCore
import top.xiyang6666.lite_todo_list.core.model.Event
import top.xiyang6666.lite_todo_list.core.model.Todo
import top.xiyang6666.lite_todo_list.core.model.TodoStatus
import top.xiyang6666.lite_todo_list.core.model.TodoTemplate
import top.xiyang6666.lite_todo_list.core.sync.CalendarTodo
import top.xiyang6666.lite_todo_list.core.sync.SyncConflict
import javax.net.ssl.SSLException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import kotlin.time.Clock
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal const val LOCAL_NETWORK_PERMISSION = "android.permission.ACCESS_LOCAL_NETWORK"

internal data class AgendaUiState(
    val agenda: Agenda? = null,
    val homeFilters: HomeFilters = HomeFilters(),
    val calendar: CalendarSelection = CalendarSelection(),
    val calendarSettings: CalendarSettings = CalendarSettings(),
    val loading: Boolean = true,
    val connection: Connection? = null,
    val conflicts: List<SyncConflict> = emptyList(),
    val syncing: Boolean = false,
    val lastSyncAt: Instant? = null,
    val syncError: String? = null,
    val requestLocalNetworkPermission: Boolean = false,
    val error: String? = null,
    val editorSave: EditorSave = EditorSave(),
)

internal class AgendaViewModel(application: Application) : AndroidViewModel(application) {
    private val repository = DeviceRepository(application)
    private val mutableState = MutableStateFlow(AgendaUiState())
    val state = mutableState.asStateFlow()
    private var session: DeviceSession? = null
    private var periods: CalendarPeriods? = null
    private var calendarJob: Job? = null
    private var refreshJob: Job? = null
    private var syncJob: Job? = null
    private var connectionJob: Job? = null

    init {
        viewModelScope.launch {
            try {
                open(withContext(Dispatchers.IO) { repository.load() })
            } catch (error: Exception) {
                displayError(error, "无法打开本地日程")
            }
        }
    }

    fun setCalendar(mode: CalendarMode = state.value.calendar.mode, day: LocalDate? = state.value.calendar.day) {
        val selection = CalendarSelection(day, mode)
        val before = state.value
        mutableState.update { it.copy(calendar = selection) }
        val agenda = before.agenda ?: return
        val dates = selection.window(agenda.today, before.calendarSettings.firstDay)
        if (mode == before.calendar.mode && dates == agenda.calendarDates &&
            dates == before.calendar.window(agenda.today, before.calendarSettings.firstDay)) return
        updatePeriod(selection)
    }

    private fun updatePeriod(selection: CalendarSelection) {
        val agenda = state.value.agenda ?: return
        val cache = periods ?: return
        val dates = selection.window(agenda.today, state.value.calendarSettings.firstDay)
        calendarJob?.cancel()
        if (dates == null) return
        calendarJob = viewModelScope.launch {
            try {
                if (dates != agenda.calendarDates) {
                    val events = cache.load(dates)
                    mutableState.update { it.copy(agenda = agenda.copy(calendarDates = dates, calendarEvents = events)) }
                }
            } catch (error: Exception) {
                displayError(error, "无法读取日历")
                return@launch
            }
            try {
                cache.warmNeighbors(dates, selection.mode)
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                Log.w(SYNC_LOG, "Calendar prefetch failed: ${error.javaClass.simpleName}")
            }
        }
    }

    fun cachedEvents(dates: kotlinx.datetime.LocalDateRange) = periods?.cached(dates)

    fun setHomeFilters(filters: HomeFilters) {
        repository.saveHomeFilters(filters)
        mutableState.update { it.copy(homeFilters = filters) }
        refresh()
    }

    fun setCalendarSettings(settings: CalendarSettings) {
        repository.saveCalendarSettings(settings)
        mutableState.update { it.copy(calendarSettings = settings) }
        refresh()
    }

    fun refresh() {
        val active = session ?: return
        @Suppress("DestructuringDeclaration")
        val snapshot = state.value
        refreshJob?.cancel()
        refreshJob = viewModelScope.launch {
            try {
                val (agenda, conflicts) = withContext(Dispatchers.IO) {
                    active.core.agenda(snapshot.homeFilters, snapshot.calendar, Clock.System.now(),
                        TimeZone.currentSystemDefault(), snapshot.calendarSettings) to active.core.conflicts
                }
                calendarJob?.cancel()
                periods = CalendarPeriods(agenda)
                mutableState.update { it.copy(agenda = agenda, conflicts = conflicts, loading = false) }
                // Navigation can change while the background refresh is reading the store.
                updatePeriod(state.value.calendar)
            } catch (error: Exception) {
                displayError(error, "无法读取日程")
            }
        }
    }

    fun saveTodo(id: Uuid?, title: String, description: String, deadline: Instant, publishAt: Instant?, categoryId: Uuid?) =
        saveEditor("保存待办失败") {
            if (id == null) this.saveTodo(Todo(title, description, deadline, TodoStatus.INCOMPLETE, publishAt, categoryId))
            else {
                val previous = todoList.first { it.meta.id == id }.item
                this.saveTodo(previous.copy(title = title, description = description, deadline = deadline, publishAt = publishAt, categoryId = categoryId), id)
            }
        }

    suspend fun saveTime(id: Uuid?, time: SharedTime): Uuid {
        val active = checkNotNull(session)
        val saved = withContext(Dispatchers.IO) { active.core.saveSharedTime(time, id ?: Uuid.random()) }
        if (session === active) refresh()
        return saved
    }

    fun archiveTime(id: Uuid, archived: Boolean) = change("更新共享时间失败") { archiveSharedTime(id, archived) }

    suspend fun saveCategory(id: Uuid?, name: String, hue: Int): Uuid {
        val active = checkNotNull(session)
        val saved = withContext(Dispatchers.IO) {
            if (id == null) active.core.createCategory(name, hue)
            else id.also { active.core.updateCategory(it, name, hue) }
        }
        if (session === active) refresh()
        return saved
    }

    fun removeCategory(id: Uuid) = change("删除分类失败") { deleteCategory(id) }

    fun sortCategories(ids: List<Uuid>) = change("分类已变化，请重新排序") { reorderCategories(ids) }

    fun deleteTodo(id: Uuid) = change("删除待办失败") { delete(id) }

    fun saveEvent(id: Uuid?, event: Event) = saveEditor("保存事件失败") {
        require(id == null || eventList.any { it.meta.id == id })
        if (id == null) saveEvent(event) else saveEvent(event, id)
    }

    fun deleteEvent(id: Uuid) = change("删除事件失败") { delete(id) }

    fun restoreTodo(id: Uuid) = change("还原待办失败") { this.restoreTodo(id) }

    fun saveTemplate(id: Uuid?, template: TodoTemplate) = saveEditor("保存待办模板失败") {
        require(id == null || todoTemplateHistories.any { it.meta.id == id })
        if (id == null) saveTodoTemplate(template) else saveTodoTemplate(template, id)
    }

    fun stopTemplate(id: Uuid) = change("停用待办模板失败") { stopTodoTemplate(id) }

    fun resumeTemplate(id: Uuid) = change("重新启用待办模板失败") {
        val history = todoTemplateHistories.first { it.meta.id == id }.item
        saveTodoTemplate(history.lastTemplate, id)
    }

    fun setTodoStatus(todo: CalendarTodo, status: TodoStatus) = change("更新待办失败") {
        this.setTodoStatus(todo, status)
    }

    fun resolve(conflict: SyncConflict, keepLocal: Boolean) = change("处理冲突失败", sync = keepLocal) {
        val instance = conflict.occurrenceId
        if (keepLocal) {
            if (instance == null) this.keepLocal(conflict.recordId) else this.keepLocal(instance)
        } else {
            if (instance == null) acceptRemote(conflict.recordId) else acceptRemote(instance)
        }
    }

    fun connect(connection: Connection) {
        if (connectionJob?.isActive == true) return
        connectionJob = viewModelScope.launch {
            try {
                syncJob?.cancelAndJoin()
                val next = withContext(Dispatchers.IO) { repository.connect(connection) }
                open(next, promptForPermission = true)
            } catch (error: Exception) {
                displayError(error, "无法保存同步设置")
            }
        }
    }

    fun synchronize() = synchronize(promptForPermission = true)

    fun permissionRequestStarted() {
        mutableState.update { it.copy(requestLocalNetworkPermission = false) }
    }

    fun onLocalNetworkPermissionResult(granted: Boolean) {
        if (granted) synchronize(promptForPermission = false)
    }

    private fun synchronize(promptForPermission: Boolean) {
        val active = session ?: return
        val connection = active.connection ?: return
        if (syncJob?.isActive == true) return
        if (Build.VERSION.SDK_INT >= 37 && connection.usesLocalNetwork &&
            getApplication<Application>().checkSelfPermission(LOCAL_NETWORK_PERMISSION) != PackageManager.PERMISSION_GRANTED) {
            Log.w(SYNC_LOG, "Local network permission required")
            mutableState.update { it.copy(
                syncError = "连接本机服务需要允许「本地网络」权限",
                requestLocalNetworkPermission = promptForPermission,
            ) }
            return
        }
        mutableState.update { it.copy(syncing = true, syncError = null) }
        syncJob = viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val transport = AndroidSyncTransport(connection)
                    repository.verifyFirstConnection(connection, transport)
                    active.core.synchronize(transport)
                }
                mutableState.update { it.copy(lastSyncAt = Clock.System.now()) }
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                Log.w(SYNC_LOG, "Sync failed: ${error.javaClass.simpleName}")
                val message = when (error) {
                    is HttpStatusException -> if (error.status == 401 || error.status == 403) {
                        "认证失败，请检查 Bearer Token"
                    } else "服务器返回 HTTP ${error.status}"
                    is UnknownHostException -> "找不到服务器，请检查地址"
                    is SocketTimeoutException -> "连接服务器超时，将保留本地更改"
                    is ConnectException -> "无法连接服务器，请检查地址和监听端口"
                    is SSLException -> "HTTPS 连接失败，请检查服务器证书"
                    else -> "同步失败，将保留本地更改"
                }
                mutableState.update { it.copy(syncError = message) }
            } finally {
                if (session === active) {
                    mutableState.update { it.copy(syncing = false) }
                    refresh()
                }
            }
        }
    }

    fun clearError() {
        mutableState.update { it.copy(error = null) }
    }

    fun clearEditorSave() {
        if (!state.value.editorSave.saving) mutableState.update { it.copy(editorSave = EditorSave()) }
    }

    private fun saveEditor(message: String, update: LiteTodoListCore.() -> Unit) {
        if (state.value.editorSave.saving) return
        val active = session
        if (active == null) {
            mutableState.update { it.copy(editorSave = EditorSave(error = message)) }
            return
        }
        mutableState.update { it.copy(editorSave = EditorSave(saving = true)) }
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { active.core.update() }
                mutableState.update { it.copy(editorSave = EditorSave(done = true)) }
                refresh()
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                mutableState.update { it.copy(editorSave = EditorSave(error = message)) }
            }
        }
    }

    private suspend fun open(next: DeviceSession, promptForPermission: Boolean = false) {
        syncJob?.cancel()
        // A transport may still be returning from a blocking request. Wait before using its store again.
        syncJob?.join()
        refreshJob?.cancel()
        calendarJob?.cancel()
        periods = null
        session = next
        mutableState.value = AgendaUiState(connection = next.connection, homeFilters = repository.homeFilters(),
            calendarSettings = repository.calendarSettings())
        refresh()
        synchronize(promptForPermission)
    }

    private fun change(message: String, sync: Boolean = false, update: LiteTodoListCore.() -> Unit) {
        val active = session ?: return
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { active.core.update() }
                if (session === active) {
                    refresh()
                    if (sync) synchronize()
                }
            } catch (error: Exception) {
                displayError(error, message)
            }
        }
    }

    private fun displayError(error: Exception, message: String) {
        if (error is CancellationException) throw error
        mutableState.update { it.copy(error = message, loading = false) }
    }
}
