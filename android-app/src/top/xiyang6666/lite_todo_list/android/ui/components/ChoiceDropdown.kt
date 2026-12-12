package top.xiyang6666.lite_todo_list.android.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier

@Composable
internal fun <T> ChoiceDropdown(
    title: String,
    options: List<T>,
    selected: T,
    label: (T) -> String,
    example: ((T) -> String)? = null,
    choose: (T) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxWidth()) {
        OutlinedButton({ expanded = true }, Modifier.fillMaxWidth()) { Text("$title · ${label(selected)}") }
        DropdownMenu(expanded, { expanded = false }) {
            for (option in options) {
                DropdownMenuItem(text = {
                    Column {
                        Text(label(option))
                        example?.let {
                            Text(it(option), style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }, onClick = {
                    choose(option)
                    expanded = false
                })
            }
        }
    }
}
