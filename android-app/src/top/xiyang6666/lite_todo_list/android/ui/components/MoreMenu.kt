package top.xiyang6666.lite_todo_list.android.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics

@Composable
internal fun MoreMenu(label: String = "更多操作", content: @Composable (() -> Unit) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { expanded = true }, modifier = Modifier.semantics { contentDescription = label }) {
            Text("⋮", style = MaterialTheme.typography.titleLarge)
        }
        DropdownMenu(expanded, onDismissRequest = { expanded = false }) { content { expanded = false } }
    }
}

@Composable
internal fun MenuAction(label: String, close: () -> Unit, destructive: Boolean = false, action: () -> Unit) {
    DropdownMenuItem(text = { Text(label) }, onClick = { close(); action() },
        colors = if (destructive) MenuDefaults.itemColors(textColor = MaterialTheme.colorScheme.error)
        else MenuDefaults.itemColors())
}
