package top.xiyang6666.lite_todo_list.core.sync

import kotlinx.serialization.json.Json
import top.xiyang6666.lite_todo_list.core.model.TodoTemplateRevision
import top.xiyang6666.lite_todo_list.core.record.RecordValue
import kotlin.uuid.Uuid

fun SyncRequest.encodeBody(): ByteArray = Json.encodeToString(this).encodeToByteArray()

// A single revision is immutable once saved. Reserve space for a full cursor and version.
internal fun requireUploadableRevision(id: Uuid, revision: TodoTemplateRevision) {
    val append = TemplateAppend(Int.MAX_VALUE, listOf(revision), more = true)
    val operation = SyncOperation(id, id, Long.MAX_VALUE, null, append = append)
    require(SyncRequest(id, Long.MAX_VALUE, operation).encodeBody().size <= MAX_SYNC_BODY_BYTES) {
        "单个模板版本过大，请缩短备注或减少规则"
    }
}

internal fun ClientState.planUpload(edit: PendingEdit): PendingEdit {
    val op = edit.operation
    val workspace = checkNotNull(workspaceId)
    val history = (op.value as? RecordValue.TodoTemplateHistory)?.history
    if (history == null) {
        return if (SyncRequest(workspace, cursor, op).encodeBody().size <= MAX_SYNC_BODY_BYTES)
            edit.copy(submitted = true) else edit.copy(tooLarge = true)
    }
    val record = records[op.key]
    val confirmed = (record?.value as? RecordValue.TodoTemplateHistory)?.history?.revisions.orEmpty()
    val offset = confirmed.size
    val revisions = history.revisions
    if (record?.version != op.baseVersion || revisions.size <= offset || revisions.take(offset) != confirmed) {
        return edit.copy(conflicted = true)
    }
    // Measure the actual JSON envelope once, then count each further UTF-8 element and its comma.
    fun batch(end: Int) = TemplateAppend(offset, revisions.subList(offset, end), more = end < revisions.size)
    var end = offset + 1
    val first = op.copy(value = null, append = batch(end))
    var bytes = SyncRequest(workspace, cursor, first).encodeBody().size
    if (bytes > MAX_SYNC_BODY_BYTES) return edit.copy(tooLarge = true)
    while (end < revisions.size) {
        val extra = Json.encodeToString(revisions[end]).encodeToByteArray().size + 1
        if (extra > MAX_SYNC_BODY_BYTES - bytes) break
        bytes += extra
        end++
    }
    return edit.copy(submitted = true, batch = batch(end))
}

internal fun ClientState.rejectUpload(edit: PendingEdit): ClientState {
    val key = edit.operation.key
    val edits = if (key in recordDrafts) pending - edit else pending.map {
        if (it == edit) it.copy(submitted = false, batch = null, tooLarge = true) else it
    }
    return copy(pending = edits)
}
