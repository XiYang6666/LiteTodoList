package top.xiyang6666.lite_todo_list.android.data

import android.content.Context
import android.system.Os
import android.util.Log
import kotlinx.serialization.json.Json
import top.xiyang6666.lite_todo_list.android.agenda.HomeFilters
import top.xiyang6666.lite_todo_list.android.agenda.HomeRange
import top.xiyang6666.lite_todo_list.android.agenda.RangeOption
import top.xiyang6666.lite_todo_list.android.calendar.CalendarSettings
import top.xiyang6666.lite_todo_list.android.calendar.DayTimeRange
import top.xiyang6666.lite_todo_list.core.LiteTodoListCore
import top.xiyang6666.lite_todo_list.core.sync.ClientState
import top.xiyang6666.lite_todo_list.core.sync.JsonStateStore
import top.xiyang6666.lite_todo_list.core.sync.SyncRequest
import top.xiyang6666.lite_todo_list.core.sync.SyncResponse
import top.xiyang6666.lite_todo_list.core.sync.SyncTransport
import top.xiyang6666.lite_todo_list.core.sync.TextStateStorage
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URI
import java.security.MessageDigest
import androidx.core.content.edit
import kotlinx.datetime.DayOfWeek

internal class Connection private constructor(val endpoint: URI, val token: String) {
    val id: String = MessageDigest.getInstance("SHA-256")
        .digest("$endpoint\n$token".encodeToByteArray()).toHexString()

    val usesLocalNetwork: Boolean
        get() {
            val host = endpoint.host.lowercase().trimEnd('.')
            if (host.endsWith(".local")) return true
            if (':' !in host && !host.all { it.isDigit() || it == '.' }) return false
            val address = runCatching { InetAddress.getByName(host) }.getOrNull() ?: return false
            val uniqueLocalV6 = address.address.size == 16 && address.address[0].toInt() and 0xfe == 0xfc
            return address.isSiteLocalAddress || address.isLinkLocalAddress || uniqueLocalV6
        }

    companion object {
        fun parse(address: String, token: String): Connection {
            val uri = runCatching { URI(address.trim()) }.getOrNull()
            val host = uri?.host?.lowercase()
            require(
                uri != null && host != null && uri.rawUserInfo == null && uri.rawQuery == null &&
                        uri.rawFragment == null && (uri.port == -1 || uri.port in 1..65535)
            ) {
                "请输入有效的服务器地址"
            }
            val scheme = uri.scheme?.lowercase()
            require(scheme == "https" || scheme == "http") {
                "请使用 HTTP 或 HTTPS 地址"
            }
            val path = uri.rawPath.trimEnd('/')
            val endpoint =
                URI("$scheme://${uri.rawAuthority}" + if (path.endsWith("/sync/v1")) path else "$path/sync/v1")
            val cleanToken = token.trim()
            require(cleanToken.isNotEmpty() && cleanToken.none(Char::isWhitespace)) { "请输入有效的 Bearer Token" }
            return Connection(endpoint, cleanToken)
        }
    }
}

internal data class DeviceSession(val core: LiteTodoListCore, val connection: Connection?)

internal class DeviceRepository(context: Context) {
    private val preferences = context.getSharedPreferences("calendar-connection", Context.MODE_PRIVATE)
    private val dataDirectory = context.noBackupFilesDir
    private val stores = mutableMapOf<String, JsonStateStore<ClientState>>()

    fun homeFilters(): HomeFilters {
        val (defaultEvents, defaultTodos) = HomeFilters()
        return HomeFilters(
            HomeRange.decode(preferences.getString("homeEvents", null))?.takeUnless { it.option == RangeOption.ALL }
                ?: defaultEvents,
            HomeRange.decode(preferences.getString("homeTodos", null)) ?: defaultTodos,
        )
    }

    fun saveHomeFilters(filters: HomeFilters) {
        preferences.edit {
            putString("homeEvents", filters.events.encode())
                .putString("homeTodos", filters.todos.encode())
        }
    }

    fun calendarSettings(): CalendarSettings {
        @Suppress("DestructuringDeclaration")
        val defaults = CalendarSettings()
        val savedFirstDay = preferences.getString("calendarFirstDay", null)
        val firstDay = DayOfWeek.entries.firstOrNull { it.name == savedFirstDay } ?: defaults.firstDay
        val range = runCatching {
            DayTimeRange(
                preferences.getLong("calendarTimeStart", defaults.manualTimeRange.start),
                preferences.getLong("calendarTimeEnd", defaults.manualTimeRange.end),
            )
        }.getOrDefault(defaults.manualTimeRange)
        return CalendarSettings(firstDay, preferences.getBoolean("calendarTimeAutomatic", true), range)
    }

    fun saveCalendarSettings(settings: CalendarSettings) {
        preferences.edit {
            putString("calendarFirstDay", settings.firstDay.name)
                .putBoolean("calendarTimeAutomatic", settings.automaticTimeRange)
                .putLong("calendarTimeStart", settings.manualTimeRange.start)
                .putLong("calendarTimeEnd", settings.manualTimeRange.end)
        }
    }

    fun load(): DeviceSession {
        val address = preferences.getString("endpoint", null)
        val token = preferences.getString("token", null)
        return session(if (address != null && token != null) Connection.parse(address, token) else null)
    }

    fun connect(connection: Connection): DeviceSession {
        val editor = preferences.edit().putString("endpoint", connection.endpoint.toString())
            .putString("token", connection.token)
        if (!preferences.getBoolean("firstConnectionVerified", false)) editor.putString(
            "firstConnection",
            connection.id
        )
        if (!editor.commit()) throw IOException("Could not save connection")
        return session(connection)
    }

    fun verifyFirstConnection(connection: Connection, transport: SyncTransport) {
        if (preferences.getBoolean("firstConnectionVerified", false) ||
            preferences.getString("firstConnection", null) != connection.id
        ) return
        // Confirm the account before uploading edits made in the unbound workspace.
        transport.exchange(SyncRequest(cursor = null))
        if (!preferences.edit().putBoolean("firstConnectionVerified", true).commit()) {
            throw IOException("Could not save verified connection")
        }
    }

    @Synchronized
    private fun session(connection: Connection?): DeviceSession {
        val firstConnection = preferences.getString("firstConnection", null)
        // Attach the offline workspace once, then isolate cursors and queued edits by connection.
        val key = if (connection == null || connection.id == firstConnection) "local" else connection.id
        val store = stores.getOrPut(key) {
            JsonStateStore(
                AndroidFileStateStorage(File(dataDirectory, "calendar-$key.json")),
                ClientState.serializer(),
                ClientState(),
            )
        }
        return DeviceSession(LiteTodoListCore(store), connection)
    }
}

private class AndroidFileStateStorage(private val file: File) : TextStateStorage {
    @Synchronized
    override fun read(): String? = if (file.exists()) file.readText() else null

    @Synchronized
    override fun update(transform: (String?) -> String): String {
        val current = read()
        val next = transform(current)
        if (next == current) return next
        val directory = checkNotNull(file.parentFile)
        val temporary = File.createTempFile("calendar-", ".tmp", directory)
        try {
            temporary.outputStream().use { output ->
                output.write(next.encodeToByteArray())
                output.fd.sync()
            }
            Os.rename(temporary.path, file.path)
        } finally {
            temporary.delete()
        }
        return next
    }
}

internal class HttpStatusException(val status: Int) : IOException("Sync failed with HTTP $status")

internal class AndroidSyncTransport(private val settings: Connection) : SyncTransport {
    override fun exchange(request: SyncRequest): SyncResponse {
        val endpoint = settings.endpoint
        Log.d(SYNC_LOG, "Connecting to ${endpoint.scheme}://${endpoint.rawAuthority}")
        val connection = settings.endpoint.toURL().openConnection() as HttpURLConnection
        try {
            val body = Json.encodeToString(request).encodeToByteArray()
            connection.requestMethod = "POST"
            connection.connectTimeout = 5_000
            connection.readTimeout = 10_000
            connection.instanceFollowRedirects = false
            connection.doOutput = true
            connection.setFixedLengthStreamingMode(body.size)
            connection.setRequestProperty("Content-Type", "application/json")
            connection.setRequestProperty("Authorization", "Bearer ${settings.token}")
            connection.outputStream.use { it.write(body) }
            val status = connection.responseCode
            Log.i(SYNC_LOG, "POST /sync/v1 -> HTTP $status")
            if (status != 200) throw HttpStatusException(status)
            return connection.inputStream.bufferedReader().use { Json.decodeFromString(it.readText()) }
        } finally {
            connection.disconnect()
        }
    }
}

internal const val SYNC_LOG = "LiteTodoSync"
