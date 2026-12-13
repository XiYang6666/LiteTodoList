package top.xiyang6666.lite_todo_list.android.ui.components

import top.xiyang6666.lite_todo_list.android.R
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.*
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.datetime.LocalDate

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CalendarJumpForm(initial: LocalDate, chooseMonth: Boolean, close: () -> Unit, select: (Int, Int) -> Unit) {
    val wheel = rememberNumberWheelState(1..9999, initial.year)
    var keyboard by rememberSaveable { mutableStateOf(false) }
    var input by rememberSaveable { mutableStateOf("") }
    var month by rememberSaveable { mutableIntStateOf(initial.month.ordinal + 1) }
    val typedYear = input.toIntOrNull()?.takeIf { it in 1..9999 }
    ModalBottomSheet(onDismissRequest = close, sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).verticalScroll(rememberScrollState())) {
            Text(if (chooseMonth) "选择年月" else "选择年份", style = MaterialTheme.typography.titleLarge)
            InputMode(keyboard, wheel) { typing ->
                if (!typing) {
                    NumberWheel("年份", wheel) { it.toString().padStart(4, '0') }
                } else {
                    NumberInput("输入年份", input, typedYear == null) { input = it }
                    EditorError("请输入 0001 至 9999 之间的年份".takeIf { typedYear == null })
                }
            }
            TextButton(onClick = {
                if (!keyboard) {
                    input = wheel.value.toString()
                    keyboard = true
                } else {
                    typedYear?.let(wheel::jumpTo)
                    keyboard = false
                }
            }) { Text(stringResource(if (keyboard) R.string.use_wheel else R.string.use_keyboard)) }
            if (chooseMonth) {
                EditorSection("月份", divider = true)
                MonthTiles(month, null) { month = it }
            }
            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), Arrangement.SpaceBetween) {
                TextButton(onClick = close) { Text(stringResource(R.string.action_cancel)) }
                Button(enabled = if (keyboard) typedYear != null else !wheel.moving, onClick = {
                    if (keyboard) typedYear?.let { select(it, month) } else select(wheel.value, month)
                }) { Text(stringResource(R.string.action_confirm)) }
            }
        }
    }
}

@Composable
internal fun MonthTiles(selected: Int, current: Int?, select: (Int) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (quarter in 0..3) {
            if (quarter > 0) HorizontalDivider()
            Text("第 ${quarter + 1} 季度", style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (month in quarter * 3 + 1..quarter * 3 + 3) {
                    Surface(selected = month == selected, onClick = { select(month) },
                        modifier = Modifier.weight(1f).semantics {
                            contentDescription = "${month}月" + if (month == current) "，本月" else ""
                        },
                        shape = MaterialTheme.shapes.small,
                        color = when (month) {
                            selected -> MaterialTheme.colorScheme.primaryContainer
                            current -> MaterialTheme.colorScheme.secondaryContainer
                            else -> MaterialTheme.colorScheme.surface
                        },
                    ) {
                        Box(Modifier.fillMaxWidth().heightIn(min = 56.dp), contentAlignment = Alignment.Center) {
                            Text("${month}月", style = MaterialTheme.typography.titleMedium)
                        }
                    }
                }
            }
        }
    }
}
