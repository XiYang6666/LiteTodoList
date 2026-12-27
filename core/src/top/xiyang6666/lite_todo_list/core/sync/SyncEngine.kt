package top.xiyang6666.lite_todo_list.core.sync

import kotlin.uuid.Uuid
import top.xiyang6666.lite_todo_list.core.storage.StateStore

internal class SyncEngine(private val store: StateStore<ClientState>) {
    fun synchronize(workspaceId: Uuid, transport: SyncTransport) {
        val initial = store.read()
        var remaining = (initial.pending.size + initial.recordDrafts.size).coerceAtLeast(1)
        while (remaining > 0) {
            val prepared = store.update {
                if (it.workspaceId != null && it.workspaceId != workspaceId) throw WorkspaceMismatch()
                it.copy(workspaceId = workspaceId).prepareUpload()
            }
            val edit = prepared.pending.getOrNull(prepared.nextUploadIndex())
            val response = try {
                transport.exchange(SyncRequest(workspaceId, prepared.cursor, edit?.upload()))
            } catch (error: UploadTooLarge) {
                if (edit == null) throw error
                store.update { it.rejectUpload(edit) }
                if (remaining > 1) remaining--
                continue
            }
            val state = store.update { it.applyResponse(edit?.operation, response) }
            if (edit == null || (state.nextUploadIndex() < 0 && state.nextRecordDraft() == null)) return
            if (edit.batch?.more != true || response.result !is OperationResult.Applied) remaining--
        }
    }
}
