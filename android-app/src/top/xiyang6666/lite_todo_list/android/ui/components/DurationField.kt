package top.xiyang6666.lite_todo_list.android.ui.components

import top.xiyang6666.lite_todo_list.android.R
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes

internal class DurationInput(hoursText: String, minutesText: String) {
    val hours = hoursText.trim().ifEmpty { "0" }.toLongOrNull()?.takeIf { it >= 0 }
    val minutes = minutesText.trim().ifEmpty { "0" }.toIntOrNull()?.takeIf { it in 0..59 }
    val duration = if (hours != null && minutes != null) hours.hours + minutes.minutes else null
    val error = when {
        hours == null -> "请输入有效的非负整数小时数"
        minutes == null -> "分钟数必须是 0 到 59 的整数"
        duration == null || !duration.isFinite() -> "时长超出可计算范围"
        !duration.isPositive() -> "截止时长必须大于零"
        else -> null
    }
    val wheelHours = hours?.takeIf { it <= Int.MAX_VALUE }?.toInt()
}

internal fun durationLabel(hours: String, minutes: String): String = buildString {
    val input = DurationInput(hours, minutes)
    if (input.error != null) return "请设置时长"
    if (input.hours != 0L) append("${input.hours} 小时")
    if (input.minutes != 0) {
        if (isNotEmpty()) append(' ')
        append("${input.minutes} 分钟")
    }
}

@Composable
internal fun DurationField(hours: String, minutes: String, update: (String, String) -> Unit) {
    var picking by rememberSaveable { mutableStateOf(false) }
    OutlinedButton(onClick = { picking = true }, Modifier.fillMaxWidth()) {
        Text("指定时长 · ${durationLabel(hours, minutes)}")
    }
    if (picking) DurationDialog(hours, minutes, close = { picking = false }) { h, m ->
        update(h, m)
        picking = false
    }
}

@Composable
private fun DurationDialog(
    initialHours: String,
    initialMinutes: String,
    close: () -> Unit,
    choose: (String, String) -> Unit,
) {
    var hourText by rememberSaveable { mutableStateOf(initialHours) }
    var minuteText by rememberSaveable { mutableStateOf(initialMinutes) }
    val typed = DurationInput(hourText, minuteText)
    var keyboard by rememberSaveable { mutableStateOf(typed.wheelHours == null || typed.minutes == null) }
    val hours = rememberNumberWheelState(0..Int.MAX_VALUE, typed.wheelHours ?: 0)
    val minutes = rememberNumberWheelState(0..59, typed.minutes ?: 0, cyclic = true)
    val input = if (keyboard) typed else DurationInput(hours.value.toString(), minutes.value.toString())
    val moving = !keyboard && (hours.moving || minutes.moving)
    AlertDialog(
        onDismissRequest = close,
        title = { Text("设置截止时长") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                InputMode(keyboard, hours) { typing ->
                    if (typing) {
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Box(Modifier.weight(1f)) {
                                NumberInput("小时", hourText, typed.hours == null) { hourText = it }
                            }
                            Box(Modifier.weight(1f)) {
                                NumberInput("分钟", minuteText, typed.minutes == null) { minuteText = it }
                            }
                        }
                    } else {
                        val shape = MaterialTheme.shapes.medium
                        val square = CornerSize(0.dp)
                        Row(Modifier.fillMaxWidth()) {
                            NumberWheel("小时", hours, Modifier.weight(1f),
                                shape.copy(topEnd = square, bottomEnd = square))
                            NumberWheel("分钟", minutes, Modifier.weight(1f),
                                shape.copy(topStart = square, bottomStart = square)) { it.toString().padStart(2, '0') }
                        }
                    }
                }
                EditorError(input.error.takeUnless { moving })
                if (keyboard && typed.error == null && typed.wheelHours == null) {
                    Text("此时长仅支持键盘输入", style = MaterialTheme.typography.bodySmall)
                }
                TextButton(
                    enabled = !moving && (!keyboard || (typed.wheelHours != null && typed.minutes != null)),
                    onClick = {
                        if (keyboard) {
                            hours.jumpTo(checkNotNull(typed.wheelHours))
                            minutes.jumpTo(checkNotNull(typed.minutes))
                        } else {
                            hourText = hours.value.toString()
                            minuteText = minutes.value.toString()
                        }
                        keyboard = !keyboard
                    },
                ) { Text(if (keyboard) stringResource(R.string.use_wheel) else stringResource(R.string.use_keyboard)) }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !moving && input.error == null,
                onClick = { choose(input.hours.toString(), input.minutes.toString()) },
            ) { Text(stringResource(R.string.action_confirm)) }
        },
        dismissButton = { TextButton(onClick = close) { Text(stringResource(R.string.action_cancel)) } },
    )
}
