package top.xiyang6666.lite_todo_list.core.sync

import kotlin.uuid.Uuid
import top.xiyang6666.lite_todo_list.core.storage.StateStore

internal class SyncEngine(private val store: StateStore<ClientState>) {
    fun synchronize(workspaceId: Uuid, transport: SyncTransport) {
        val initial = store.read()
        repeat((initial.pending.size + initial.recordDrafts.size).coerceAtLeast(1)) {
            val prepared = store.update {
                if (it.workspaceId != null && it.workspaceId != workspaceId) throw WorkspaceMismatch()
                it.copy(workspaceId = workspaceId).prepareUpload()
            }
            val operation = prepared.pending.getOrNull(prepared.nextUploadIndex())?.operation
            val response = transport.exchange(SyncRequest(workspaceId, prepared.cursor, operation))
            val state = store.update { it.applyResponse(operation, response) }
            if (operation == null || (state.nextUploadIndex() < 0 && state.nextRecordDraft() == null)) return
        }
    }
}
