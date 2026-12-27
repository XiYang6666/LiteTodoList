package top.xiyang6666.lite_todo_list.android.ui.agenda

import top.xiyang6666.lite_todo_list.core.record.SharedTime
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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import top.xiyang6666.lite_todo_list.android.data.SwitchPreview
import top.xiyang6666.lite_todo_list.android.data.preview
import top.xiyang6666.lite_todo_list.core.sync.WorkspaceMismatch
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
import top.xiyang6666.lite_todo_list.core.LiteTodoListCore
import top.xiyang6666.lite_todo_list.core.RecordEdit
import top.xiyang6666.lite_todo_list.core.EditResult
import top.xiyang6666.lite_todo_list.core.record.RecordValue
import top.xiyang6666.lite_todo_list.android.ui.editor.message
import top.xiyang6666.lite_todo_list.core.model.DeadlineResolution
import top.xiyang6666.lite_todo_list.core.model.TodoTemplateHistory
import top.xiyang6666.lite_todo_list.core.model.TodoStatus
import top.xiyang6666.lite_todo_list.core.sync.CalendarTodo
import top.xiyang6666.lite_todo_list.core.sync.ConflictResolution
import top.xiyang6666.lite_todo_list.core.sync.ConflictResolutionResult
import top.xiyang6666.lite_todo_list.core.sync.LocalSyncSummary
import top.xiyang6666.lite_todo_list.core.sync.SyncConflict
import javax.net.ssl.SSLException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import kotlin.time.Clock
import kotlin.time.Instant
import kotlin.uuid.Uuid

internal const val LOCAL_NETWORK_PERMISSION = "android.permission.ACCESS_LOCAL_NETWORK"

internal sealed interface ConnectionState {
    data class Idle(val error: String? = null) : ConnectionState
    data object Verifying : ConnectionState
    data class Confirm(val preview: SwitchPreview) : ConnectionState
    data object Switching : ConnectionState
    data object Connected : ConnectionState
}

internal data class AgendaUiState(
    val connectionState: ConnectionState = ConnectionState.Idle(),
    val agenda: Agenda? = null,
    val homeFilters: HomeFilters = HomeFilters(),
    val calendar: CalendarSelection = CalendarSelection(),
    val calendarSettings: CalendarSettings = CalendarSettings(),
    val loading: Boolean = true,
    val connection: Connection? = null,
    val summary: LocalSyncSummary = LocalSyncSummary(0, 0, false),
    val conflicts: List<SyncConflict> = emptyList(),
    val syncing: Boolean = false,
    val workspaceMismatch: Boolean = false,
    val lastSyncAt: Instant? = null,
    val syncError: String? = null,
    val requestLocalNetworkPermission: Boolean = false,
    val snackbarMessage: String? = null,
    val edit: EditAttempt? = null,
    val sessionKey: String = "local",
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
    private var permissionCandidate: Connection? = null
    private val writes = Mutex()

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
                val (agenda, conflicts, summary) = withContext(Dispatchers.IO) {
                    Triple(active.core.agenda(snapshot.homeFilters, snapshot.calendar, Clock.System.now(),
                        TimeZone.currentSystemDefault(), snapshot.calendarSettings), active.core.conflicts, active.core.syncSummary)
                }
                if (session !== active) return@launch
                calendarJob?.cancel()
                periods = CalendarPeriods(agenda)
                mutableState.update { it.copy(agenda = agenda, conflicts = conflicts, summary = summary, loading = false) }
                // Navigation can change while the background refresh is reading the store.
                updatePeriod(state.value.calendar)
            } catch (error: Exception) {
                displayError(error, "无法读取日程")
            }
        }
    }

    fun submitEdit(token: String, sessionKey: String, id: Uuid?, expected: RecordValue?, draft: RecordEdit) {
        val active = session ?: return
        if (state.value.edit?.saving == true || state.value.connectionState == ConnectionState.Switching) return
        val attempt = EditAttempt(token, draft)
        mutableState.update { it.copy(edit = attempt) }
        viewModelScope.launch {
            val completed = try {
                val result = writes.withLock {
                    if (active !== session || sessionKey != state.value.sessionKey) EditResult.SessionChanged
                    else withContext(Dispatchers.IO) { active.core.saveEdited(id, expected, draft) }
                }
                attempt.copy(result = result)
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                attempt.copy(error = if (error is IllegalArgumentException) error.message ?: "内容无效" else "保存失败，请重试")
            }
            if (session === active) {
                mutableState.update { it.copy(edit = completed) }
                refresh()
            }
        }
    }

    fun clearEdit(token: String) {
        mutableState.update { if (it.edit?.token == token) it.copy(edit = null) else it }
    }

    fun archiveTime(id: Uuid, time: SharedTime) = change("共享时间已变化，请重新确认") {
        archiveSharedTime(id, !time.archived, time)
    }

    fun removeCategory(id: Uuid, expected: RecordValue.Category) = change("分类已变化，请重新确认") {
        deleteCategory(id, expected)
    }

    fun sortCategories(ids: List<Uuid>, expected: List<Uuid>) = change("分类已变化，请重新排序") {
        reorderCategories(ids, expected)
    }

    fun deleteRecord(id: Uuid, expected: RecordValue) = change("记录已变化，请重新确认") { delete(id, expected) }

    fun restoreTodo(id: Uuid) = change("恢复待办失败") { this.restoreTodo(id) }

    fun publishTemplateNow(id: Uuid, history: TodoTemplateHistory) = change("发布待办失败，请重试") {
        val message = try {
            when (val result = publishTodoNow(id, history)) {
                is DeadlineResolution.Resolved -> "已从「${history.lastTemplate.title}」发布，可单独编辑或删除"
                is DeadlineResolution.Failure -> "无法发布，${result.message()}"
            }
        } catch (error: IllegalArgumentException) {
            error.message ?: "待办模板已变化，请重新确认"
        }
        mutableState.update { it.copy(snackbarMessage = message) }
    }

    fun resumeTemplate(id: Uuid, expected: RecordValue.TodoTemplateHistory) = change("待办模板已变化，请重新确认") {
        check(saveEdited(id, expected, RecordEdit.Template(expected.history.lastTemplate)) is EditResult.Saved)
    }

    fun setTodoStatus(todo: CalendarTodo, status: TodoStatus) = change("更新待办失败") {
        this.setTodoStatus(todo, status)
    }

    fun resolve(conflict: SyncConflict, keepLocal: Boolean) = change("冲突已变化或已解决，请重新查看", sync = keepLocal) {
        val resolution = if (keepLocal) ConflictResolution.KEEP_LOCAL else ConflictResolution.ACCEPT_REMOTE
        check(resolveConflict(conflict, resolution) == ConflictResolutionResult.Resolved)
    }

    private fun connectionState(next: ConnectionState) {
        mutableState.update { it.copy(connectionState = next) }
    }

    fun cancelConnection() {
        if (state.value.connectionState == ConnectionState.Switching) return
        permissionCandidate = null
        connectionJob?.cancel()
        connectionState(ConnectionState.Idle())
    }

    private fun needsPermission(connection: Connection) = Build.VERSION.SDK_INT >= 37 && connection.usesLocalNetwork &&
        getApplication<Application>().checkSelfPermission(LOCAL_NETWORK_PERMISSION) != PackageManager.PERMISSION_GRANTED

    fun connect(connection: Connection) {
        if (state.value.connectionState !is ConnectionState.Idle) return
        if (needsPermission(connection)) {
            permissionCandidate = connection
            mutableState.update { it.copy(requestLocalNetworkPermission = true, connectionState = ConnectionState.Verifying) }
            return
        }
        verifyAndSwitch(connection, null)
    }

    fun confirmConnection(preview: SwitchPreview) {
        if ((state.value.connectionState as? ConnectionState.Confirm)?.preview !== preview) return
        verifyAndSwitch(preview.target.connection, preview)
    }

    private fun verifyAndSwitch(connection: Connection, confirmed: SwitchPreview?) {
        val active = session ?: return
        connectionState(ConnectionState.Verifying)
        connectionJob = viewModelScope.launch {
            try {
                val verified = confirmed?.target ?: withContext(Dispatchers.IO) { repository.verify(connection) }
                // The probe cannot upload. Drain the old session before computing the final warning.
                syncJob?.join()
                writes.withLock {
                    check(session === active)
                    val preview = withContext(Dispatchers.IO) { active.preview(verified) }
                    if (preview != null && preview != confirmed) {
                        connectionState(ConnectionState.Confirm(preview))
                        return@withLock
                    }
                    connectionState(ConnectionState.Switching)
                    val next = withContext(Dispatchers.IO) { repository.apply(verified) }
                    open(next)
                    connectionState(ConnectionState.Connected)
                }
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                val message = when (error) {
                    is HttpStatusException -> if (error.status == 401 || error.status == 403) "认证失败，请检查访问令牌"
                        else "服务器返回 HTTP ${error.status}"
                    is WorkspaceMismatch -> "数据空间与本地记录不符，已停止切换"
                    is SocketTimeoutException -> "连接服务器超时，请重试"
                    else -> "无法验证或保存连接，请检查服务器与本地存储"
                }
                connectionState(ConnectionState.Idle(message))
            }
        }
    }

    fun retryOversized() = change("无法重新提交超限记录", sync = true) { retryOversizedUploads() }

    fun synchronize() = synchronize(promptForPermission = true)

    fun permissionRequestStarted() {
        mutableState.update { it.copy(requestLocalNetworkPermission = false) }
    }

    fun onLocalNetworkPermissionResult(granted: Boolean) {
        val candidate = permissionCandidate
        permissionCandidate = null
        if (candidate != null) {
            if (granted) verifyAndSwitch(candidate, null)
            else connectionState(ConnectionState.Idle("连接局域网服务器需要允许「本地网络」权限"))
        } else if (granted) synchronize(promptForPermission = false)
    }

    private fun synchronize(promptForPermission: Boolean) {
        val active = session ?: return
        val connection = active.connection ?: return
        if (syncJob?.isActive == true || state.value.connectionState !is ConnectionState.Idle || state.value.workspaceMismatch) return
        if (needsPermission(connection)) {
            Log.w(SYNC_LOG, "Local network permission required")
            mutableState.update { it.copy(
                syncError = "连接局域网服务器需要允许「本地网络」权限",
                requestLocalNetworkPermission = promptForPermission,
            ) }
            return
        }
        mutableState.update { it.copy(syncing = true, syncError = null) }
        syncJob = viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val transport = AndroidSyncTransport(connection)
                    active.core.synchronize(checkNotNull(active.workspaceId), transport)
                }
                mutableState.update { it.copy(lastSyncAt = Clock.System.now()) }
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                Log.w(SYNC_LOG, "Sync failed: ${error.javaClass.simpleName}")
                val message = when (error) {
                    is WorkspaceMismatch -> "服务器数据空间已变化，已暂停同步，请重新验证连接"
                    is HttpStatusException -> if (error.status == 401 || error.status == 403) {
                        "认证失败，请检查访问令牌"
                    } else "服务器返回 HTTP ${error.status}"
                    is UnknownHostException -> "找不到服务器，请检查地址"
                    is SocketTimeoutException -> "连接服务器超时，将保留本地更改"
                    is ConnectException -> "无法连接服务器，请检查地址和监听端口"
                    is SSLException -> "HTTPS 连接失败，请检查服务器证书"
                    else -> "同步失败，将保留本地更改"
                }
                mutableState.update { it.copy(syncError = message, workspaceMismatch = error is WorkspaceMismatch) }
            } finally {
                if (session === active) {
                    mutableState.update { it.copy(syncing = false) }
                    refresh()
                }
            }
        }
    }

    fun clearMessage() {
        mutableState.update { it.copy(snackbarMessage = null) }
    }

    private suspend fun open(next: DeviceSession, promptForPermission: Boolean = false) {
        syncJob?.cancel()
        // A transport may still be returning from a blocking request. Wait before using its store again.
        syncJob?.join()
        refreshJob?.cancel()
        calendarJob?.cancel()
        periods = null
        session = next
        mutableState.value = AgendaUiState(
            connection = next.connection, sessionKey = next.workspaceId?.toString() ?: "local",
            homeFilters = repository.homeFilters(), calendarSettings = repository.calendarSettings(),
        )
        refresh()
        synchronize(promptForPermission)
    }

    private fun change(message: String, sync: Boolean = false, update: LiteTodoListCore.() -> Unit) {
        val active = session ?: return
        viewModelScope.launch {
            try {
                writes.withLock {
                    if (session !== active) return@launch
                    withContext(Dispatchers.IO) { active.core.update() }
                }
                if (session === active) {
                    refresh()
                    if (sync) synchronize()
                }
            } catch (error: Exception) {
                if (session === active) {
                    refresh()
                    displayError(error, message)
                }
            }
        }
    }

    private fun displayError(error: Exception, message: String) {
        if (error is CancellationException) throw error
        mutableState.update { it.copy(snackbarMessage = message, loading = false) }
    }
}
