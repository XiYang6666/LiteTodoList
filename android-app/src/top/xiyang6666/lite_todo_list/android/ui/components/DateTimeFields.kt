package top.xiyang6666.lite_todo_list.android.ui.components

import top.xiyang6666.lite_todo_list.android.R
import androidx.compose.ui.res.stringResource
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.datetime.LocalDateRange
import top.xiyang6666.lite_todo_list.android.calendar.END_OF_DAY_TIME
import top.xiyang6666.lite_todo_list.android.calendar.MONTH_PAGE_COUNT
import top.xiyang6666.lite_todo_list.android.calendar.monthAtPage
import top.xiyang6666.lite_todo_list.android.calendar.monthPage

@Composable
internal fun DateField(label: String, date: LocalDate, enabled: Boolean = true, onSelect: (LocalDate) -> Unit) {
    val focus = LocalFocusManager.current
    var picking by rememberSaveable { mutableStateOf(false) }
    PickerButton(label, date.shortLabel(), enabled = enabled) {
        focus.clearFocus()
        picking = true
    }
    if (picking) DateSelectionForm(label, date, close = { picking = false }) {
        onSelect(it)
        picking = false
    }
}

@Composable
internal fun DateSelectionForm(label: String, initial: LocalDate, close: () -> Unit, onSelect: (LocalDate) -> Unit) {
    var selectedText by rememberSaveable { mutableStateOf(initial.toString()) }
    val pager = rememberPagerState(initial.monthPage) { MONTH_PAGE_COUNT }
    val scope = rememberCoroutineScope()
    fun moveMonth(delta: Int) {
        scope.launch { pager.animateScrollToPage((pager.targetPage + delta).coerceIn(0, pager.pageCount - 1)) }
    }
    var input by rememberSaveable { mutableStateOf(selectedText) }
    var keyboard by rememberSaveable { mutableStateOf(false) }
    var invalid by rememberSaveable { mutableStateOf(false) }
    var jump by rememberSaveable { mutableStateOf(false) }
    val selected = LocalDate.parse(selectedText)
    val month = monthAtPage(pager.currentPage)
    EditorForm(
        title = "选择$label",
        primaryLabel = stringResource(R.string.action_confirm),
        scroll = rememberScrollState(),
        close = close,
        backLabel = stringResource(R.string.action_cancel),
        contentPadding = 8.dp,
        submit = {
            val date = if (keyboard) parseDateInput(input) else selected
            if (date == null) invalid = true else onSelect(date)
        },
    ) {
        InputMode(keyboard) { typing ->
            if (typing) {
                OutlinedTextField(input, { input = it; invalid = false }, Modifier.fillMaxWidth(),
                    label = { Text("输入日期") }, placeholder = { Text("YYYY-MM-DD") }, singleLine = true, isError = invalid)
                EditorError("请输入有效的日期，例如 2026-02-28".takeIf { invalid })
            } else {
                Text(selected.shortLabel(), style = MaterialTheme.typography.titleLarge)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(enabled = pager.currentPage > 0, onClick = { moveMonth(-1) }) { Text("上月") }
                    TextButton(
                        onClick = { jump = true },
                        modifier = Modifier.weight(1f),
                    ) { Text("${month.year}年${month.month.ordinal + 1}月") }
                    TextButton(enabled = pager.currentPage < pager.pageCount - 1, onClick = { moveMonth(1) }) { Text("下月") }
                }
                HorizontalPager(pager, Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) { page ->
                    CalendarMonthGrid(monthAtPage(page)) { day, modifier ->
                        val chosen = day == selected
                        Surface(
                            selected = chosen,
                            onClick = { selectedText = day.toString() },
                            modifier = modifier.semantics { contentDescription = day.shortLabel() },
                            shape = MaterialTheme.shapes.medium,
                            color = animateColorAsState(
                                if (chosen) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
                                animationSpec = tween(FADE_MS),
                            ).value,
                        ) {
                            Box(Modifier.fillMaxWidth().heightIn(min = 48.dp), contentAlignment = Alignment.Center) {
                                Text(day.day.toString())
                            }
                        }
                    }
                }
            }
        }
        TextButton(onClick = {
            if (keyboard) {
                parseDateInput(input)?.let {
                    selectedText = it.toString()
                    pager.requestScrollToPage(it.monthPage)
                }
            } else input = selectedText
            invalid = false
            keyboard = !keyboard
        }) { Text(if (keyboard) "使用日历" else stringResource(R.string.use_keyboard)) }
    }
    if (jump) CalendarJumpForm(month, chooseMonth = true, close = { jump = false }) { year, monthNumber ->
        pager.requestScrollToPage(LocalDate(year, monthNumber, 1).monthPage)
        jump = false
    }
}

internal fun parseDateInput(text: String): LocalDate? =
    runCatching { LocalDate.parse(text.trim()) }.getOrNull()?.takeIf { it.year in 1..9999 }

@Composable
internal fun TimeField(
    label: String,
    time: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    allowEndOfDay: Boolean = false,
    onSelect: (String) -> Unit,
) {
    val focus = LocalFocusManager.current
    var picking by rememberSaveable { mutableStateOf(false) }
    PickerButton(label, time, modifier, enabled) {
        focus.clearFocus()
        picking = true
    }
    if (picking) TimeSelectionForm(label, time, allowEndOfDay, close = { picking = false }) {
        onSelect(it)
        picking = false
    }
}

@Composable
private fun PickerButton(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    click: () -> Unit,
) {
    OutlinedButton(onClick = click, modifier = modifier.fillMaxWidth(), enabled = enabled) {
        Column(
            Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(2.dp),
            horizontalAlignment = Alignment.Start,
        ) {
            Text(label, style = MaterialTheme.typography.labelMedium)
            Text(value, style = MaterialTheme.typography.bodyLarge)
        }
    }
}

@Composable
internal fun TimeSelectionForm(
    label: String,
    initial: String,
    allowEndOfDay: Boolean = false,
    close: () -> Unit,
    onSelect: (String) -> Unit,
) {
    val initialTime = if (initial == END_OF_DAY_TIME) LocalTime(0, 0) else LocalTime.parse(initial)
    val hours = rememberNumberWheelState(0..23, initialTime.hour, cyclic = true)
    val minutes = rememberNumberWheelState(0..59, initialTime.minute, cyclic = true)
    var endOfDay by rememberSaveable { mutableStateOf(initial == END_OF_DAY_TIME) }
    var keyboard by rememberSaveable { mutableStateOf(false) }
    var input by rememberSaveable { mutableStateOf(initialTime.toString()) }
    var invalid by rememberSaveable { mutableStateOf(false) }
    EditorForm(
        title = "选择$label",
        primaryLabel = stringResource(R.string.action_confirm),
        scroll = rememberScrollState(),
        close = close,
        backLabel = stringResource(R.string.action_cancel),
        enabled = endOfDay || keyboard || (!hours.moving && !minutes.moving),
        submit = submit@{
            val value = when {
                endOfDay -> END_OF_DAY_TIME
                !keyboard -> dialTime(parseClockInput(input) ?: initialTime, hours.value, minutes.value).toString()
                else -> {
                    val parsed = parseClockInput(input)
                    if (parsed == null) {
                        invalid = true
                        return@submit
                    }
                    parsed.toString()
                }
            }
            onSelect(value)
        },
    ) {
        if (allowEndOfDay) FilterChip(
            selected = endOfDay,
            onClick = { endOfDay = !endOfDay },
            label = { Text("当天结束（24:00）") },
        )
        FieldVisibility(!endOfDay) {
            InputMode(keyboard, hours) { typing ->
                if (typing) {
                    OutlinedTextField(input, { input = it; invalid = false }, Modifier.fillMaxWidth(),
                        label = { Text("输入时间") }, placeholder = { Text("HH:mm 或 HH:mm:ss") },
                        singleLine = true, isError = invalid)
                    EditorError("请输入有效的时间，例如 09:30".takeIf { invalid })
                } else {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        NumberWheel("小时", hours, Modifier.weight(1f), label = ::clockDigits)
                        NumberWheel("分钟", minutes, Modifier.weight(1f), label = ::clockDigits)
                    }
                }
            }
            TextButton(onClick = {
                if (keyboard) {
                    val parsed = parseClockInput(input)
                    if (parsed != null) {
                        hours.jumpTo(parsed.hour)
                        minutes.jumpTo(parsed.minute)
                    }
                } else if (parseClockInput(input)?.let { it.hour == hours.value && it.minute == minutes.value } != true) {
                    input = dialTime(initialTime, hours.value, minutes.value).toString()
                }
                invalid = false
                keyboard = !keyboard
            }) { Text(if (keyboard) stringResource(R.string.use_wheel) else stringResource(R.string.use_keyboard)) }
        }
    }
}

private fun clockDigits(value: Int): String = value.toString().padStart(2, '0')

internal fun dialTime(previous: LocalTime, hour: Int, minute: Int): LocalTime =
    if (previous.hour == hour && previous.minute == minute) previous else LocalTime(hour, minute)

private fun parseClockInput(text: String): LocalTime? =
    runCatching { LocalTime.parse(text.trim()) }.getOrNull()

@Composable
internal fun DateRangeFields(from: String, setFrom: (String) -> Unit, through: String, setThrough: (String) -> Unit) {
    DateField("开始日期", LocalDate.parse(from)) { setFrom(it.toString()) }
    DateField("结束日期", LocalDate.parse(through)) { setThrough(it.toString()) }
    EditorError("结束日期不能早于开始日期".takeIf { dateRange(from, through) == null })
}

internal fun dateRange(from: String, through: String): LocalDateRange? =
    (LocalDate.parse(from)..LocalDate.parse(through)).takeUnless { it.isEmpty() }
