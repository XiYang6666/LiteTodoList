package top.xiyang6666.lite_todo_list.android.ui.agenda

import top.xiyang6666.lite_todo_list.android.R
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.datetime.LocalDate
import top.xiyang6666.lite_todo_list.android.agenda.HomeRange
import top.xiyang6666.lite_todo_list.android.agenda.RangeOption
import top.xiyang6666.lite_todo_list.android.ui.components.DateRangeFields
import top.xiyang6666.lite_todo_list.android.ui.components.dateRange

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun HomeRangeDialog(
    current: HomeRange,
    allowAll: Boolean,
    today: LocalDate,
    close: () -> Unit,
    save: (HomeRange) -> Unit,
) {
    var option by rememberSaveable { mutableStateOf(current.option) }
    var from by rememberSaveable { mutableStateOf((current.dates?.start ?: today).toString()) }
    var through by rememberSaveable { mutableStateOf((current.dates?.endInclusive ?: today).toString()) }
    val options = RangeOption.entries.filter { allowAll || it != RangeOption.ALL }
    val dates = if (option == RangeOption.CUSTOM) dateRange(from, through) else null
    AlertDialog(
        onDismissRequest = close,
        title = { Text(if (allowAll) stringResource(R.string.todo_range) else stringResource(R.string.event_range)) },
        text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(if (allowAll) "今日截止、已逾期和无截止时间的待办始终显示。" else "今天的事件始终显示。",
                style = MaterialTheme.typography.bodySmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (choice in options) FilterChip(option == choice, { option = choice },
                    label = { Text(choice.label) })
            }
            if (option == RangeOption.CUSTOM) {
                DateRangeFields(from, { from = it }, through, { through = it })
            }
        } },
        confirmButton = {
            TextButton(enabled = option != RangeOption.CUSTOM || dates != null,
                onClick = { save(HomeRange(option, dates)) }) { Text("应用") }
        },
        dismissButton = { TextButton(onClick = close) { Text(stringResource(R.string.action_cancel)) } },
    )
}
