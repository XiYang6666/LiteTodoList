package top.xiyang6666.lite_todo_list.android.ui.agenda

import top.xiyang6666.lite_todo_list.android.R
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import top.xiyang6666.lite_todo_list.android.data.Connection
import top.xiyang6666.lite_todo_list.android.data.SwitchPreview
import androidx.compose.runtime.LaunchedEffect

@Composable
internal fun SyncSettingsDialog(
    connection: Connection?, state: ConnectionState, onDismiss: () -> Unit, onSave: (Connection) -> Unit,
    confirm: (SwitchPreview) -> Unit, cancel: () -> Unit,
) {
    if (state == ConnectionState.Connected) {
        LaunchedEffect(Unit) { onDismiss() }
        return
    }
    val editable = state is ConnectionState.Idle
    val canDismiss = state != ConnectionState.Switching
    var address by rememberSaveable { mutableStateOf(connection?.endpoint?.toString().orEmpty()) }
    val token = remember { TextFieldState(connection?.token.orEmpty()) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    var trust by remember { mutableStateOf<Connection?>(null) }
    AlertDialog(
        onDismissRequest = { if (canDismiss) onDismiss() },
        title = { Text(stringResource(R.string.sync_settings)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    address, { address = it; error = null }, Modifier.fillMaxWidth(), enabled = editable, label = { Text("服务器地址") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri), singleLine = true,
                )
                OutlinedSecureTextField(
                    state = token, enabled = editable,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("访问令牌（Bearer Token）") },
                    textObfuscationMode = TextObfuscationMode.Hidden,
                )
                (error ?: (state as? ConnectionState.Idle)?.error)?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(enabled = editable && address.isNotBlank() && token.text.isNotBlank(), onClick = {
                try {
                    error = null
                    val candidate = Connection.parse(address, token.text.toString())
                    if (connection != null && connection.endpoint != candidate.endpoint) trust = candidate
                    else onSave(candidate)
                } catch (invalid: IllegalArgumentException) {
                    error = invalid.message ?: "无法使用该连接"
                }
            }) { Text(when (state) {
                ConnectionState.Verifying -> "正在验证连接"
                ConnectionState.Switching -> "正在切换"
                else -> "保存并同步"
            }) }
        },
        dismissButton = { TextButton(onClick = onDismiss, enabled = canDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
    trust?.let { candidate ->
        AlertDialog(onDismissRequest = { trust = null }, title = { Text("确认服务器地址") },
            text = { Text("将向 ${candidate.endpoint} 发送访问令牌以验证连接。若数据空间相同，将继续同步本地修改。请确认信任此地址。") },
            confirmButton = { TextButton({ trust = null; onSave(candidate) }) { Text("信任并验证") } },
            dismissButton = { TextButton({ trust = null }) { Text("取消") } })
    }
    if (state is ConnectionState.Confirm) {
        val preview = state.preview
        val summary = preview.summary
        val message = if (preview.first) "连接后将把此设备的离线修改上传到服务器，并拉取服务器数据。"
            else "新连接使用不同的数据空间。本地数据将留在此设备上，重新连接原数据空间即可继续处理。"
        AlertDialog(onDismissRequest = cancel, title = { Text(if (preview.first) "同步本地数据" else "切换数据空间") },
            text = { Text("$message\n\n${summary.pendingCount} 条修改待同步 · ${summary.conflictCount} 条同步冲突") },
            confirmButton = { TextButton({ confirm(preview) }) { Text(if (preview.first) "连接并同步" else "切换数据空间") } },
            dismissButton = { TextButton(cancel) { Text("取消") } })
    }
}
