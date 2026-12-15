package top.xiyang6666.lite_todo_list.android.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import top.xiyang6666.lite_todo_list.core.LiteTodoListCore
import top.xiyang6666.lite_todo_list.core.sync.ClientState
import top.xiyang6666.lite_todo_list.core.sync.LocalSyncSummary
import top.xiyang6666.lite_todo_list.core.storage.StateStore
import top.xiyang6666.lite_todo_list.core.storage.TextStateStorage
import top.xiyang6666.lite_todo_list.core.sync.WorkspaceMismatch
import kotlin.uuid.Uuid

internal class VerifiedConnection(val connection: Connection, val workspaceId: Uuid)

internal data class SwitchPreview(val target: VerifiedConnection, val first: Boolean, val summary: LocalSyncSummary)

internal fun DeviceSession.preview(target: VerifiedConnection): SwitchPreview? {
    if (workspaceId == target.workspaceId) return null
    val summary = core.syncSummary
    if (workspaceId == null && !summary.hasLocalData) return null
    return SwitchPreview(target, workspaceId == null, summary)
}

// Keep the offline file in place. One atomic replacement binds it to its first workspace
// and selects the active credentials. A crash leaves either complete binding readable.
@Serializable
private class Binding(val endpoint: String, val token: String, val workspaceId: Uuid, val firstWorkspace: Uuid)

internal class WorkspaceSessions(
    private val metadata: TextStateStorage,
    private val store: (String) -> StateStore<ClientState>,
) {
    fun load(): DeviceSession = open(metadata.read()?.let { Json.decodeFromString<Binding>(it) })

    fun apply(verified: VerifiedConnection): DeviceSession {
        val previous = metadata.read()
        val first = previous?.let { Json.decodeFromString<Binding>(it).firstWorkspace } ?: verified.workspaceId
        val connection = verified.connection
        val next = Binding(connection.endpoint.toString(), connection.token, verified.workspaceId, first)
        val session = open(next)
        metadata.update { current ->
            check(current == previous)
            Json.encodeToString(next)
        }
        return session
    }

    private fun open(binding: Binding?): DeviceSession {
        val id = binding?.workspaceId
        val key = if (id == binding?.firstWorkspace) "local" else id.toString()
        val data = store(key)
        val storedId = data.read().workspaceId
        if (storedId != null && storedId != id) throw WorkspaceMismatch()
        return DeviceSession(LiteTodoListCore(data), binding?.let { Connection.parse(it.endpoint, it.token) }, id)
    }
}
