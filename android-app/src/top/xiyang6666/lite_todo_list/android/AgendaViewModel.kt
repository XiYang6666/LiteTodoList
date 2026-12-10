package top.xiyang6666.lite_todo_list.android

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
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.plus
import top.xiyang6666.lite_todo_list.core.LiteTodoListCore
import top.xiyang6666.lite_todo_list.core.model.Event
import top.xiyang6666.lite_todo_list.core.model.Todo
import top.xiyang6666.lite_todo_list.core.model.TodoStatus
import top.xiyang6666.lite_todo_list.core.model.TodoTemplate
import top.xiyang6666.lite_todo_list.core.sync.CalendarTodo
import top.xiyang6666.lite_todo_list.core.sync.SyncConflict
import kotlin.time.Clock
import kotlin.time.Instant
import kotlin.uuid.Uuid
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

internal const val LOCAL_NETWORK_PERMISSION = "android.permission.ACCESS_LOCAL_NETWORK"

internal data class AgendaUiState(
    val agenda: Agenda? = null,
    val homeFilters: HomeFilters = HomeFilters(),
    val calendar: CalendarSelection = CalendarSelection(),
    val loading: Boolean = true,
    val connection: Connection? = null,
    val conflicts: List<SyncConflict> = emptyList(),
    val syncing: Boolean = false,
    val lastSyncAt: Instant? = null,
    val syncError: String? = null,
    val requestLocalNetworkPermission: Boolean = false,
    val error: String? = null,
)

internal class AgendaViewModel(application: Application) : AndroidViewModel(application) {
    private val repository = DeviceRepository(application)
    private val mutableState = MutableStateFlow(AgendaUiState())
    val state = mutableState.asStateFlow()
    private var session: DeviceSession? = null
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
        mutableState.update { it.copy(calendar = CalendarSelection(day, mode)) }
        refresh()
    }

    fun moveCalendar(delta: Int) {
        val snapshot = state.value
        val day = snapshot.calendar.day ?: snapshot.agenda?.today ?: return
        val next = when (snapshot.calendar.mode) {
            CalendarMode.WEEK -> day.plus(delta * 7, DateTimeUnit.DAY)
            CalendarMode.MONTH -> day.plus(delta, DateTimeUnit.MONTH)
            CalendarMode.YEAR -> day.plus(delta, DateTimeUnit.YEAR)
        }
        setCalendar(day = next)
    }

    fun setHomeFilters(filters: HomeFilters) {
        repository.saveHomeFilters(filters)
        mutableState.update { it.copy(homeFilters = filters) }
        refresh()
    }

    fun refresh() {
        val active = session ?: return
        val snapshot = state.value
        refreshJob?.cancel()
        refreshJob = viewModelScope.launch {
            try {
                val (agenda, conflicts) = withContext(Dispatchers.IO) {
                    active.core.agenda(snapshot.homeFilters, snapshot.calendar, Clock.System.now(),
                        TimeZone.currentSystemDefault()) to active.core.conflicts
                }
                mutableState.update { it.copy(agenda = agenda, conflicts = conflicts, loading = false) }
            } catch (error: Exception) {
                displayError(error, "无法读取日程")
            }
        }
    }

    fun saveTask(id: Uuid?, title: String, description: String, deadline: Instant, publishAt: Instant?) =
        change("保存待办失败") {
            if (id == null) saveTodo(Todo(title, description, deadline, TodoStatus.PENDING, publishAt))
            else {
                val previous = todoList.first { it.meta.id == id }.item
                saveTodo(previous.copy(title = title, description = description, deadline = deadline, publishAt = publishAt), id)
            }
        }

    fun deleteTodo(id: Uuid) = change("删除待办失败") { delete(id) }

    fun saveEvent(id: Uuid?, event: Event) = change("保存事件失败") {
        if (id == null) saveEvent(event) else saveEvent(event, id)
    }

    fun deleteEvent(id: Uuid) = change("删除事件失败") { delete(id) }

    fun recoverTodo(id: Uuid) = change("恢复待办失败") { restoreTodo(id) }

    fun saveTemplate(id: Uuid?, template: TodoTemplate) = change("保存模板失败") {
        if (id == null) saveTodoTemplate(template) else saveTodoTemplate(template, id)
    }

    fun stopTemplate(id: Uuid) = change("停用模板失败") { stopTodoTemplate(id) }

    fun resumeTemplate(id: Uuid) = change("恢复模板失败") {
        val history = todoTemplateHistories.first { it.meta.id == id }.item
        saveTodoTemplate(history.lastTemplate, id)
    }

    fun toggleTodo(todo: CalendarTodo, done: Boolean) = change("更新待办失败") { setDone(todo, done) }

    fun setTodoSkipped(todo: CalendarTodo, skipped: Boolean) = change("更新待办失败") {
        setStatus(todo, if (skipped) TodoStatus.SKIPPED else TodoStatus.PENDING)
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
                displayError(error, "无法保存连接设置")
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
                        "认证失败，请检查 Token"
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

    private suspend fun open(next: DeviceSession, promptForPermission: Boolean = false) {
        syncJob?.cancel()
        // A transport may still be returning from a blocking request. Wait before using its store again.
        syncJob?.join()
        refreshJob?.cancel()
        session = next
        mutableState.value = AgendaUiState(connection = next.connection, homeFilters = repository.homeFilters())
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
