package top.xiyang6666.lite_todo_list.android

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalTime
import kotlinx.datetime.Month
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import top.xiyang6666.lite_todo_list.core.model.DeadlineResolution
import top.xiyang6666.lite_todo_list.core.model.DeadlineRule
import top.xiyang6666.lite_todo_list.core.model.TodoDeadlinePreview
import top.xiyang6666.lite_todo_list.core.model.TodoTemplate
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.nanoseconds
import kotlin.time.Instant

internal enum class DeadlineKind(val label: String, val example: String, val offsetLabel: String? = null) {
    ELAPSED("发布后经过指定时长", "发布 1 小时 30 分钟后"),
    AFTER_DAYS("发布后按天数计算", "发布 3 天后", "几天后（0 表示当天）"),
    IN_WEEK("按周选星期几", "两周后的周五", "几周后（0 表示本周）"),
    DAY_IN_MONTH("按月选几号", "下个月 20 号", "几个月后（0 表示本月）"),
    WEEKDAY_IN_MONTH("按月选第几个星期几", "本月第三个周四", "几个月后（0 表示本月）"),
    DAY_IN_YEAR_MONTH("按年选月日", "明年 3 月 20 日", "几年后（0 表示今年）"),
    WEEKDAY_IN_YEAR_MONTH("按年选某月第几个星期几", "明年 3 月第二个周一", "几年后（0 表示今年）"),
}

internal data class DeadlineDraft(
    val kind: DeadlineKind = DeadlineKind.ELAPSED,
    val hours: String = "8",
    val minutes: String = "0",
    val offset: String = "0",
    val day: String = "1",
    val ordinal: Int = 1,
    val weekday: DayOfWeek = DayOfWeek.MONDAY,
    val month: Month = Month.JANUARY,
    val endOfDay: Boolean = true,
    val time: String = "18:00",
) {
    fun toRule(): DeadlineRule {
        if (kind == DeadlineKind.ELAPSED) {
            val elapsedHours = hours.trim().ifEmpty { "0" }.toLongOrNull()
            val elapsedMinutes = minutes.trim().ifEmpty { "0" }.toIntOrNull()
            require(elapsedHours != null && elapsedHours >= 0) { "小时数必须是大于或等于 0 的整数" }
            require(elapsedMinutes != null && elapsedMinutes in 0..59) { "分钟数必须是 0 到 59 的整数" }
            val duration = elapsedHours.hours + elapsedMinutes.minutes
            require(duration.isFinite() && duration.isPositive()) { "发布后的截止时长必须大于零且在可计算范围内" }
            return DeadlineRule.Elapsed(duration)
        }
        val amount = offset.trim().toIntOrNull()
        require(amount != null && amount >= 0) { "偏移量必须是大于或等于 0 的整数" }
        val cutoff = if (endOfDay) null else parseCutoff()
        return when (kind) {
            DeadlineKind.ELAPSED -> error("Elapsed deadlines are handled before calendar rules")
            DeadlineKind.AFTER_DAYS -> DeadlineRule.AfterDays(amount, cutoff)
            DeadlineKind.IN_WEEK -> DeadlineRule.WeekdayInWeek(amount, weekday, cutoff)
            DeadlineKind.DAY_IN_MONTH -> DeadlineRule.DayInMonth(amount, dayOfMonth(), cutoff)
            DeadlineKind.WEEKDAY_IN_MONTH -> DeadlineRule.NthWeekdayInMonth(amount, ordinal, weekday, cutoff)
            DeadlineKind.DAY_IN_YEAR_MONTH -> DeadlineRule.DayInYearMonth(amount, month, dayOfMonth(), cutoff)
            DeadlineKind.WEEKDAY_IN_YEAR_MONTH -> DeadlineRule.NthWeekdayInYearMonth(amount, month, ordinal, weekday, cutoff)
        }
    }

    private fun dayOfMonth(): Int {
        val date = day.trim().toIntOrNull()
        require(date != null && date in 1..31) { "日期必须是 1 到 31" }
        return date
    }

    private fun parseCutoff(): LocalTime = try {
        LocalTime.parse(time.trim())
    } catch (_: IllegalArgumentException) {
        throw IllegalArgumentException("请输入有效的截止时刻，例如 18:00")
    }

    companion object {
        fun from(rule: DeadlineRule?): DeadlineDraft {
            val draft = when (rule) {
                null -> DeadlineDraft()
                is DeadlineRule.Elapsed -> DeadlineDraft(
                    hours = rule.duration.inWholeHours.toString(),
                    minutes = (rule.duration.inWholeMinutes % 60).toString(),
                )
                is DeadlineRule.AfterDays -> DeadlineDraft(DeadlineKind.AFTER_DAYS, offset = rule.days.toString())
                is DeadlineRule.WeekdayInWeek -> DeadlineDraft(DeadlineKind.IN_WEEK, offset = rule.weeks.toString(),
                    weekday = rule.weekday)
                is DeadlineRule.DayInMonth -> DeadlineDraft(DeadlineKind.DAY_IN_MONTH, offset = rule.months.toString(),
                    day = rule.day.toString())
                is DeadlineRule.NthWeekdayInMonth -> DeadlineDraft(DeadlineKind.WEEKDAY_IN_MONTH,
                    offset = rule.months.toString(), ordinal = rule.ordinal, weekday = rule.weekday)
                is DeadlineRule.DayInYearMonth -> DeadlineDraft(DeadlineKind.DAY_IN_YEAR_MONTH,
                    offset = rule.years.toString(), day = rule.day.toString(), month = rule.month)
                is DeadlineRule.NthWeekdayInYearMonth -> DeadlineDraft(DeadlineKind.WEEKDAY_IN_YEAR_MONTH,
                    offset = rule.years.toString(), ordinal = rule.ordinal, weekday = rule.weekday, month = rule.month)
            }
            val cutoff = (rule as? DeadlineRule.Calendar)?.cutoffTime ?: return draft
            return draft.copy(endOfDay = false, time = cutoff.toString())
        }
    }
}

internal val deadlineDraftSaver = listSaver<DeadlineDraft, Any>(
    save = {
        listOf(it.kind.name, it.hours, it.offset, it.day, it.ordinal, it.weekday.name, it.month.name,
            it.endOfDay, it.time, it.minutes)
    },
    restore = {
        DeadlineDraft(
            kind = DeadlineKind.valueOf(it[0] as String), hours = it[1] as String, offset = it[2] as String,
            day = it[3] as String, ordinal = it[4] as Int, weekday = DayOfWeek.valueOf(it[5] as String),
            month = Month.valueOf(it[6] as String), endOfDay = it[7] as Boolean, time = it[8] as String,
            minutes = it.getOrNull(9) as? String ?: "0",
        )
    },
)

@Composable
internal fun DeadlineFields(draft: DeadlineDraft, update: (DeadlineDraft) -> Unit) {
    ChoiceDropdown("截止规则", DeadlineKind.entries, draft.kind, { it.label }, { it.example }) {
        update(draft.copy(kind = it))
    }
    if (draft.kind == DeadlineKind.ELAPSED) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(draft.hours, { update(draft.copy(hours = it)) }, Modifier.weight(1f),
                label = { Text("小时") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
            OutlinedTextField(draft.minutes, { update(draft.copy(minutes = it)) }, Modifier.weight(1f),
                label = { Text("分钟（0–59）") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
        }
        return
    }
    OutlinedTextField(draft.offset, { update(draft.copy(offset = it)) }, Modifier.fillMaxWidth(),
        label = { Text(checkNotNull(draft.kind.offsetLabel)) }, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
    if (draft.kind == DeadlineKind.DAY_IN_YEAR_MONTH || draft.kind == DeadlineKind.WEEKDAY_IN_YEAR_MONTH) {
        ChoiceDropdown("月份", Month.values().asList(), draft.month, { "${it.ordinal + 1} 月" }) {
            update(draft.copy(month = it))
        }
    }
    if (draft.kind == DeadlineKind.DAY_IN_MONTH || draft.kind == DeadlineKind.DAY_IN_YEAR_MONTH) {
        OutlinedTextField(draft.day, { update(draft.copy(day = it)) }, Modifier.fillMaxWidth(),
            label = { Text("几号（1–31）") }, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
    }
    if (draft.kind == DeadlineKind.WEEKDAY_IN_MONTH || draft.kind == DeadlineKind.WEEKDAY_IN_YEAR_MONTH) {
        ChoiceDropdown("第几个", (1..5).toList(), draft.ordinal, { "第 ${it} 个" }) {
            update(draft.copy(ordinal = it))
        }
    }
    if (draft.kind in weekdayKinds) {
        ChoiceDropdown("星期", DayOfWeek.values().asList(), draft.weekday, { weekdayNames[it.ordinal] }) {
            update(draft.copy(weekday = it))
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(draft.endOfDay, { update(draft.copy(endOfDay = true)) }, label = { Text("当天结束") })
        FilterChip(!draft.endOfDay, { update(draft.copy(endOfDay = false)) }, label = { Text("指定时刻") })
    }
    if (!draft.endOfDay) {
        OutlinedTextField(draft.time, { update(draft.copy(time = it)) }, Modifier.fillMaxWidth(),
            label = { Text("截止时刻") }, placeholder = { Text("HH:mm") }, singleLine = true)
    }
}

private val weekdayKinds = setOf(DeadlineKind.IN_WEEK, DeadlineKind.WEEKDAY_IN_MONTH, DeadlineKind.WEEKDAY_IN_YEAR_MONTH)
private val weekdayNames = listOf("星期一", "星期二", "星期三", "星期四", "星期五", "星期六", "星期日")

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

@Composable
internal fun DeadlinePreviewDialog(
    template: TodoTemplate,
    after: Instant,
    close: () -> Unit,
    save: () -> Unit,
) {
    val result by produceState<Result<List<TodoDeadlinePreview>>?>(null, template, after) {
        value = withContext(Dispatchers.Default) { runCatching { template.upcomingDeadlines(after, limit = 5) } }
    }
    val previews = result?.getOrNull()
    val zone = remember(template.zoneId) { TimeZone.of(template.zoneId) }
    AlertDialog(
        onDismissRequest = close,
        title = { Text("发布与截止预览") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("接下来 5 次 · ${zone.id}", style = MaterialTheme.typography.labelMedium)
                when {
                    result == null -> CircularProgressIndicator()
                    previews == null -> Text("无法计算预览，请检查发布规则", color = MaterialTheme.colorScheme.error)
                    previews.isEmpty() -> Text("没有后续匹配的发布时间")
                    else -> {
                        previews.forEach { PreviewRow(it, zone) }
                        if (previews.any { it.resolution is DeadlineResolution.Failure }) {
                            Text("截止时间无效的待办不会生成。", color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(save, enabled = previews != null) { Text("保存待办模板") } },
        dismissButton = { TextButton(close) { Text("返回编辑") } },
    )
}

@Composable
private fun PreviewRow(preview: TodoDeadlinePreview, zone: TimeZone) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text("发布 · ${preview.publishAt.labelIn(zone)}", style = MaterialTheme.typography.bodyMedium)
        when (val due = preview.resolution) {
            is DeadlineResolution.Resolved -> {
                val label = if (due.atEndOfDay) {
                    "${(due.deadline - 1.nanoseconds).toLocalDateTime(zone).date.shortLabel()} 当天结束"
                } else due.deadline.labelIn(zone)
                Text("截止 · $label", style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            is DeadlineResolution.Failure -> Text("无法生成 · ${due.message()}", color = MaterialTheme.colorScheme.error)
        }
    }
}

private fun Instant.labelIn(zone: TimeZone): String {
    val local = toLocalDateTime(zone)
    return "${local.date.shortLabel()} ${local.time}"
}

private fun DeadlineResolution.Failure.message(): String = when (this) {
    DeadlineResolution.Failure.MISSING_DATE -> "目标周期没有这个日期"
    DeadlineResolution.Failure.UNAVAILABLE_LOCAL_TIME -> "目标时区没有这个当地时间"
    DeadlineResolution.Failure.NOT_AFTER_PUBLICATION -> "截止时间必须晚于发布时间"
    DeadlineResolution.Failure.OUT_OF_RANGE -> "截止日期超出可计算范围"
}
