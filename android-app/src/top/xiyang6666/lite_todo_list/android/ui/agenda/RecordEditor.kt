package top.xiyang6666.lite_todo_list.android.ui.agenda

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import kotlinx.serialization.json.Json
import top.xiyang6666.lite_todo_list.android.ui.components.EditorSave
import top.xiyang6666.lite_todo_list.core.EditResult
import top.xiyang6666.lite_todo_list.core.RecordEdit
import top.xiyang6666.lite_todo_list.core.sync.RecordValue
import kotlin.uuid.Uuid

internal data class EditAttempt(
    val token: String, val draft: RecordEdit, val result: EditResult? = null, val error: String? = null,
) {
    val saving get() = result == null && error == null
}

@Composable
internal fun frozenRecord(id: Uuid?, value: RecordValue?): RecordValue? {
    val encoded = rememberSaveable(id?.toString()) { Json.encodeToString(value) }
    return remember(encoded) { Json.decodeFromString<RecordValue?>(encoded) }
}

/** Keep the original and the form in the same saveable scope, including across rotation. */
@Composable
internal fun RecordEditor(
    actions: AgendaViewModel, id: Uuid?, live: RecordValue?, close: () -> Unit,
    saved: (Uuid, RecordEdit) -> Unit = { _, _ -> },
    content: @Composable (RecordValue?, EditorSave, (RecordEdit) -> Unit) -> Unit,
) {
    val state by actions.state.collectAsState()
    val token = rememberSaveable { Uuid.random().toString() }
    val owner = rememberSaveable { state.sessionKey }
    var baseline by rememberSaveable { mutableStateOf(Json.encodeToString(live)) }
    val original = remember(baseline) { Json.decodeFromString<RecordValue?>(baseline) }
    val attempt = state.edit?.takeIf { it.token == token }
    val result = attempt?.result
    if (id != null && original == null) {
        LaunchedEffect(token) { close() }
        return
    }
    fun dismiss() = actions.clearEdit(token)
    key(baseline) {
        content(original, EditorSave(saving = attempt?.saving == true, error = attempt?.error)) {
            actions.submitEdit(token, owner, id, original, it)
        }
    }
    when (result) {
        null -> Unit
        is EditResult.Saved -> LaunchedEffect(token, result) {
            dismiss()
            saved(result.id, attempt.draft)
            close()
        }
        else -> AlertDialog(onDismissRequest = ::dismiss, title = { Text(when (result) {
            EditResult.Deleted -> "原记录已被删除"
            EditResult.Conflicted -> "请先处理同步冲突"
            EditResult.SessionChanged -> "数据空间已切换"
            else -> "编辑期间记录已变化"
        }) }, text = { Text(when (result) {
            EditResult.Deleted -> "草稿已保留。另存将创建一条新记录。"
            EditResult.Conflicted -> "草稿已保留。请处理此记录的同步冲突后再保存。"
            EditResult.SessionChanged -> "不能将原数据空间的修改写入当前空间。"
            else -> "覆盖保存将替换最新内容。加载最新版本将放弃当前草稿。"
        }) }, confirmButton = {
            Column {
                if (result is EditResult.Changed) {
                    TextButton({ actions.submitEdit(token, owner, id, result.current, attempt.draft) }) { Text("覆盖保存") }
                    TextButton({ baseline = Json.encodeToString<RecordValue>(result.current); dismiss() }) { Text("加载最新版本") }
                }
                if (result == EditResult.Deleted) {
                    TextButton({ actions.submitEdit(token, owner, null, null, attempt.draft) }) { Text("另存为新记录") }
                    TextButton({ dismiss(); close() }) { Text("放弃修改") }
                }
            }
        }, dismissButton = { TextButton(::dismiss) { Text("继续编辑") } })
    }
}
