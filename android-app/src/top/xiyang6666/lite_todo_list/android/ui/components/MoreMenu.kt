package top.xiyang6666.lite_todo_list.android.ui.components

import androidx.compose.ui.res.stringResource
import top.xiyang6666.lite_todo_list.android.R
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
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
internal fun MoreMenu(label: String = stringResource(R.string.more_actions), content: @Composable (() -> Unit) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { expanded = true }, modifier = Modifier.semantics { contentDescription = label }) {
            Icon(painterResource(R.drawable.ic_more_vert), contentDescription = null)
        }
        DropdownMenu(expanded, onDismissRequest = { expanded = false }) { content { expanded = false } }
    }
}

@Composable
internal fun ActionLabel(icon: Int, label: String) {
    Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(18.dp))
    Spacer(Modifier.width(6.dp))
    Text(label)
}

@Composable
internal fun MenuAction(
    label: String, close: () -> Unit, destructive: Boolean = false, icon: Int, enabled: Boolean = true, action: () -> Unit,
) {
    DropdownMenuItem(text = { Text(label) }, onClick = { close(); action() },
        enabled = enabled,
        leadingIcon = { Icon(painterResource(icon), contentDescription = null) },
        colors = if (destructive) MenuDefaults.itemColors(textColor = MaterialTheme.colorScheme.error,
            leadingIconColor = MaterialTheme.colorScheme.error)
        else MenuDefaults.itemColors())
}
