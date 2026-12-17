package top.xiyang6666.lite_todo_list.android.ui.components

import top.xiyang6666.lite_todo_list.android.R
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.painterResource
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.runtime.remember
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
    val picker = rememberPicker()
    if (picker.sheet) {
        PickerButton(label, date.shortLabel(), picker, enabled = enabled)
        DatePickerPanel(picker, label, date, onSelect = onSelect)
    } else {
        Column(Modifier.fillMaxWidth()) {
            DatePickerPanel(picker, label, date, fieldEnabled = enabled, onSelect = onSelect)
        }
    }
}

@Composable
internal fun DatePickerPanel(
    picker: PickerHandle,
    label: String,
    initial: LocalDate,
    fieldEnabled: Boolean? = null,
    onSelect: (LocalDate) -> Unit,
) {
    var selectedText by rememberSaveable(initial) { mutableStateOf(initial.toString()) }
    var input by rememberSaveable(initial) { mutableStateOf(selectedText) }
    var keyboard by rememberSaveable { mutableStateOf(false) }
    var invalid by rememberSaveable { mutableStateOf(false) }
    val selected = LocalDate.parse(selectedText)
    val pager = key(initial) { rememberPagerState(initial.monthPage) { MONTH_PAGE_COUNT } }
    val currentDate by rememberUpdatedState(initial)
    fun reset(typing: Boolean) {
        selectedText = currentDate.toString()
        input = selectedText
        invalid = false
        keyboard = typing
        pager.requestScrollToPage(currentDate.monthPage)
    }
    fun open(typing: Boolean) {
        reset(typing)
        picker.toggle()
    }
    fun switchMode() {
        if (!keyboard) keyboard = true
        else {
            val parsed = parseDateInput(input)
            if (parsed == null) invalid = true else {
                selectedText = parsed.toString()
                pager.requestScrollToPage(parsed.monthPage)
                keyboard = false
            }
        }
    }
    if (fieldEnabled != null) {
        DateCapsule(label, if (picker.expanded) selected else initial, fieldEnabled,
            expanded = picker.expanded, keyboard = keyboard && picker.expanded,
            toggle = { if (picker.expanded) picker.close() else open(false) },
            switchMode = { if (picker.expanded) switchMode() else open(true) })
    }
    PickerPanel(picker) {
        var jump by rememberSaveable { mutableStateOf(false) }
        val scope = rememberCoroutineScope()
        val month = monthAtPage(pager.currentPage)
        // Sheets and boundary chips open externally, without going through the capsule.
        if (fieldEnabled == null) DisposableEffect(Unit) {
            onDispose { reset(typing = false) }
        }
        fun moveMonth(delta: Int) {
            scope.launch { pager.animateScrollToPage((pager.targetPage + delta).coerceIn(0, pager.pageCount - 1)) }
        }
        fun choose(date: LocalDate) {
            if (!picker.expanded) return
            picker.close()
            onSelect(date)
        }
        fun submit() {
            val parsed = parseDateInput(input)
            if (parsed == null) invalid = true else choose(parsed)
        }
        SideEffect { picker.changed(input != initial.toString()) }
        if (fieldEnabled == null) {
            PickerHeader(label, selected.shortLabel(), keyboard, R.drawable.nav_calendar, "使用日历", picker,
                toggle = ::switchMode)
        }
        InputMode(keyboard) { typing ->
            if (typing) {
                PickerInput(input, { input = it; invalid = false }, "输入日期", "YYYY-MM-DD",
                    "请输入有效的日期，例如 2026-02-28".takeIf { invalid }, ::submit)
                PickerActions(picker, submit = ::submit)
            } else {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(enabled = pager.currentPage > 0, onClick = { moveMonth(-1) }) { Text("上月") }
                    TextButton(
                        onClick = { jump = true },
                        modifier = Modifier.weight(1f),
                    ) { Text("${month.year}年${month.month.ordinal + 1}月") }
                    TextButton(enabled = pager.currentPage < pager.pageCount - 1, onClick = { moveMonth(1) }) { Text("下月") }
                }
                val dayHeight = 48.dp
                HorizontalPager(pager, Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) { page ->
                    CalendarMonthGrid(monthAtPage(page), pickerRowHeight = dayHeight) { day, modifier ->
                        val chosen = day == selected
                        Surface(
                            selected = chosen,
                            onClick = { choose(day) },
                            modifier = modifier.semantics { contentDescription = day.shortLabel() },
                            shape = MaterialTheme.shapes.medium,
                            color = animateColorAsState(
                                if (chosen) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
                                animationSpec = tween(FADE_MS),
                            ).value,
                        ) {
                            Box(Modifier.fillMaxWidth().heightIn(min = dayHeight), contentAlignment = Alignment.Center) {
                                Text(day.day.toString())
                            }
                        }
                    }
                }
            }
        }
        if (jump) CalendarJumpForm(month, chooseMonth = true, close = { jump = false }) { year, monthNumber ->
            pager.requestScrollToPage(LocalDate(year, monthNumber, 1).monthPage)
            jump = false
        }
    }
}

internal fun parseDateInput(text: String): LocalDate? =
    runCatching { LocalDate.parse(text.trim()) }.getOrNull()?.takeIf { it.year in 1..9999 }

@Composable
internal fun TimeField(
    label: String,
    time: String,
    enabled: Boolean = true,
    allowEndOfDay: Boolean = false,
    onSelect: (String) -> Unit,
) {
    val picker = rememberPicker()
    PickerButton(label, time, picker, enabled = enabled)
    TimePickerPanel(picker, label, time, allowEndOfDay, onSelect = onSelect)
}

@Composable
internal fun TimePickerPanel(
    picker: PickerHandle,
    label: String,
    initial: String,
    allowEndOfDay: Boolean = false,
    adding: Boolean = false,
    errorFor: (String) -> String? = { null },
    onSelect: (String) -> Unit,
) {
    PickerPanel(picker) {
        val requester = remember { BringIntoViewRequester() }
        val scope = rememberCoroutineScope()
        val active by rememberUpdatedState(picker)
        Column(Modifier.fillMaxWidth().bringIntoViewRequester(requester)
            .animateContentSize(tween(FIELD_MS)) { before, after ->
                if (after.height > before.height && active.expanded && !active.sheet) {
                    scope.launch { requester.bringIntoView() }
                }
            }, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            // Reset only the wheel and input state when switching endpoints.
            key(allowEndOfDay) {
                TimePickerContent(picker, label, initial, allowEndOfDay, adding, errorFor, onSelect)
            }
        }
    }
}

@Composable
private fun TimePickerContent(
    picker: PickerHandle, label: String, initial: String, allowEndOfDay: Boolean, adding: Boolean,
    errorFor: (String) -> String?, onSelect: (String) -> Unit,
) {
    val initialTime = if (initial == END_OF_DAY_TIME) LocalTime(0, 0) else LocalTime.parse(initial)
    val hours = rememberNumberWheelState(0..23, initialTime.hour, cyclic = true)
    val minutes = rememberNumberWheelState(0..59, initialTime.minute, cyclic = true)
    var endOfDay by rememberSaveable { mutableStateOf(initial == END_OF_DAY_TIME) }
    var keyboard by rememberSaveable { mutableStateOf(false) }
    var input by rememberSaveable { mutableStateOf(initialTime.toString()) }
    val moving = !endOfDay && !keyboard && (hours.moving || minutes.moving)
    val dial = dialTime(parseClockInput(input) ?: initialTime, hours.value, minutes.value).toString()
    val value = when {
        endOfDay -> END_OF_DAY_TIME
        keyboard -> parseTimeInput(input, allowEndOfDay)
        else -> dial
    }
    val error = if (moving) null else value?.let(errorFor)
    val ready = !moving && value != null && error == null
    SideEffect {
        if (adding) picker.changed(value != initial || moving)
        else picker.liveEdit(ready && value == initial, invalid = value == null || error != null)
    }
    LaunchedEffect(value, ready, picker.expanded) {
        if (picker.expanded && !adding && ready && value != initial) onSelect(value)
    }
    fun finish() {
        if (!picker.expanded || !ready) return
        if (adding || value != initial) onSelect(value)
        picker.close()
    }
    fun switchMode() {
        if (keyboard) {
            if (value == null) return
            endOfDay = value == END_OF_DAY_TIME
            if (!endOfDay) {
                val parsed = LocalTime.parse(value)
                hours.jumpTo(parsed.hour)
                minutes.jumpTo(parsed.minute)
            }
        } else {
            input = dial
        }
        keyboard = !keyboard
    }
    if (picker.sheet || adding) Text("$label  ${value ?: initial}", style = MaterialTheme.typography.titleMedium)
    FieldVisibility(!endOfDay) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.weight(1f)) {
                InputMode(keyboard) { typing ->
                    if (typing) {
                        PickerInput(input, { input = it }, "输入时间", "HH:mm 或 HH:mm:ss",
                            "请输入有效的时间，例如 09:30".takeIf { value == null }, ::finish)
                    } else {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            NumberWheel("小时", hours, Modifier.weight(1f), label = ::clockDigits)
                            NumberWheel("分钟", minutes, Modifier.weight(1f), label = ::clockDigits)
                        }
                    }
                }
            }
            IconButton(onClick = ::switchMode, enabled = !endOfDay && !moving && value != null) {
                Icon(painterResource(if (keyboard) R.drawable.ic_wheel else R.drawable.ic_keyboard),
                    stringResource(if (keyboard) R.string.use_wheel else R.string.use_keyboard))
            }
        }
    }
    if (allowEndOfDay) {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            FilterChip(
                selected = value == END_OF_DAY_TIME,
                enabled = !moving,
                onClick = {
                    if (keyboard && input.trim() == END_OF_DAY_TIME) input = dial
                    else endOfDay = !endOfDay
                },
                label = { Text("当天结束（24:00）") },
            )
        }
    }
    EditorError(error)
    if (adding) TextButton(onClick = ::finish, enabled = ready) { Text("添加") }
}

internal fun parseTimeInput(text: String, allowEndOfDay: Boolean): String? =
    if (allowEndOfDay && text.trim() == END_OF_DAY_TIME) END_OF_DAY_TIME else parseClockInput(text)?.toString()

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
