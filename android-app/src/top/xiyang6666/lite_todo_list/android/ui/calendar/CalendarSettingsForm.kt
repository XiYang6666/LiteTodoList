package top.xiyang6666.lite_todo_list.android.ui.calendar

import top.xiyang6666.lite_todo_list.android.R
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import kotlinx.datetime.DayOfWeek
import top.xiyang6666.lite_todo_list.android.calendar.CalendarSettings
import top.xiyang6666.lite_todo_list.android.calendar.DayTimeRange
import top.xiyang6666.lite_todo_list.android.calendar.dayTimeLabel
import top.xiyang6666.lite_todo_list.android.calendar.parseDayTime
import top.xiyang6666.lite_todo_list.android.ui.components.ChoiceDropdown
import top.xiyang6666.lite_todo_list.android.ui.components.EditorError
import top.xiyang6666.lite_todo_list.android.ui.components.EditorForm
import top.xiyang6666.lite_todo_list.android.ui.components.EditorSection
import top.xiyang6666.lite_todo_list.android.ui.components.TimeField
import top.xiyang6666.lite_todo_list.android.ui.components.weekdays

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CalendarSettingsForm(settings: CalendarSettings, close: () -> Unit, save: (CalendarSettings) -> Unit) {
    var firstDay by rememberSaveable { mutableStateOf(settings.firstDay) }
    var automatic by rememberSaveable { mutableStateOf(settings.automaticTimeRange) }
    var from by rememberSaveable { mutableStateOf(dayTimeLabel(settings.manualTimeRange.start)) }
    var through by rememberSaveable { mutableStateOf(dayTimeLabel(settings.manualTimeRange.end)) }
    val start = parseDayTime(from)
    val end = parseDayTime(through)
    EditorForm(
        title = stringResource(R.string.calendar_settings), primaryLabel = "保存设置", scroll = rememberScrollState(),
        close = close, backLabel = stringResource(R.string.action_cancel), enabled = automatic || start < end,
        submit = {
            val range = if (start < end) DayTimeRange(start, end) else settings.manualTimeRange
            save(CalendarSettings(firstDay, automatic, range))
        },
    ) {
        EditorSection("每周起始日")
        ChoiceDropdown("起始日", DayOfWeek.entries, firstDay, { weekdays[it.ordinal] }) { firstDay = it }
        EditorSection("周视图时间范围", divider = true)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(automatic, { automatic = true }, label = { Text("自动") })
            FilterChip(!automatic, { automatic = false }, label = { Text("手动") })
        }
        if (!automatic) {
            TimeField(stringResource(R.string.start_time), from) { from = it }
            TimeField(stringResource(R.string.end_time), through, allowEndOfDay = true) { through = it }
            EditorError("结束时间必须晚于开始时间".takeIf { start >= end })
        }
    }
}
