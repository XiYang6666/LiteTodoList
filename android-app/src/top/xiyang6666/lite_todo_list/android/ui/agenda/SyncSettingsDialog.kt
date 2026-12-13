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

@Composable
internal fun SyncSettingsDialog(connection: Connection?, onDismiss: () -> Unit, onSave: (Connection) -> Unit) {
    var address by rememberSaveable { mutableStateOf(connection?.endpoint?.toString().orEmpty()) }
    val token = remember { TextFieldState(connection?.token.orEmpty()) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.sync_settings)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    address, { address = it }, Modifier.fillMaxWidth(), label = { Text("服务器地址") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri), singleLine = true,
                )
                OutlinedSecureTextField(
                    state = token,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("访问令牌（Bearer Token）") },
                    textObfuscationMode = TextObfuscationMode.Hidden,
                )
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(enabled = address.isNotBlank() && token.text.isNotBlank(), onClick = {
                try {
                    onSave(Connection.parse(address, token.text.toString()))
                } catch (invalid: IllegalArgumentException) {
                    error = invalid.message ?: "无法使用该连接"
                }
            }) { Text("保存并同步") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) } },
    )
}
