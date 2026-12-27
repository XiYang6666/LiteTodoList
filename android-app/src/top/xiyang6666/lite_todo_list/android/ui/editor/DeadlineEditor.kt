package top.xiyang6666.lite_todo_list.android.ui.editor

import top.xiyang6666.lite_todo_list.android.R
import androidx.compose.ui.res.stringResource
import top.xiyang6666.lite_todo_list.android.ui.components.weekdays
import top.xiyang6666.lite_todo_list.android.ui.components.FieldVisibility
import top.xiyang6666.lite_todo_list.android.ui.components.NO_DEADLINE_LABEL
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalTime
import kotlinx.datetime.Month
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import top.xiyang6666.lite_todo_list.android.ui.components.ChoiceDropdown
import top.xiyang6666.lite_todo_list.android.ui.components.EditorForm
import top.xiyang6666.lite_todo_list.android.ui.components.EditorSave
import top.xiyang6666.lite_todo_list.android.ui.components.DurationField
import top.xiyang6666.lite_todo_list.android.ui.components.durationLabel
import top.xiyang6666.lite_todo_list.android.ui.components.DurationInput
import top.xiyang6666.lite_todo_list.android.ui.components.IntegerWheelField
import top.xiyang6666.lite_todo_list.android.ui.components.NumberPickerField
import top.xiyang6666.lite_todo_list.android.ui.components.TimeField
import top.xiyang6666.lite_todo_list.android.ui.components.shortLabel
import top.xiyang6666.lite_todo_list.core.model.DeadlineResolution
import top.xiyang6666.lite_todo_list.core.model.DeadlineRule
import top.xiyang6666.lite_todo_list.core.model.TodoDeadlinePreview
import top.xiyang6666.lite_todo_list.core.model.TodoTemplate
import kotlin.time.Duration.Companion.nanoseconds
import kotlin.time.Instant

internal enum class DeadlineKind(val label: String, val example: String, val offsetLabel: String? = null) {
    NONE(NO_DEADLINE_LABEL, "发布后不会逾期"),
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
    fun summary(): String {
        fun period(zero: String, unit: String) = if (offset.toIntOrNull() == 0) "发布$zero" else "发布 $offset ${unit}后"
        val nthWeekday = "第 $ordinal 个${weekdays[weekday.ordinal]}"
        val schedule = when (kind) {
            DeadlineKind.NONE -> return NO_DEADLINE_LABEL
            DeadlineKind.ELAPSED -> return "发布后 ${durationLabel(hours, minutes)}"
            DeadlineKind.AFTER_DAYS -> period("当天", "天")
            DeadlineKind.IN_WEEK -> "${period("当周", "周")} · ${weekdays[weekday.ordinal]}"
            DeadlineKind.DAY_IN_MONTH -> "${period("当月", "个月")} · $day 日"
            DeadlineKind.WEEKDAY_IN_MONTH -> "${period("当月", "个月")} · $nthWeekday"
            DeadlineKind.DAY_IN_YEAR_MONTH -> "${period("当年", "年")} · ${month.ordinal + 1} 月 $day 日"
            DeadlineKind.WEEKDAY_IN_YEAR_MONTH -> "${period("当年", "年")} · ${month.ordinal + 1} 月$nthWeekday"
        }
        return "$schedule · ${if (endOfDay) "当天结束" else time}"
    }

    fun toRule(): DeadlineRule {
        if (kind == DeadlineKind.NONE) return DeadlineRule.None
        if (kind == DeadlineKind.ELAPSED) {
            val input = DurationInput(hours, minutes)
            input.error?.let { throw IllegalArgumentException(it) }
            return DeadlineRule.Elapsed(checkNotNull(input.duration))
        }
        val amount = offset.trim().toIntOrNull()
        require(amount != null && amount >= 0) { "偏移量必须是大于或等于 0 的整数" }
        val cutoff = if (endOfDay) null else parseCutoff()
        return when (kind) {
            DeadlineKind.NONE, DeadlineKind.ELAPSED -> error("Expected a calendar rule")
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
        throw IllegalArgumentException("请输入有效的截止时间，例如 18:00")
    }

    companion object {
        fun from(rule: DeadlineRule?): DeadlineDraft {
            val draft = when (rule) {
                null -> DeadlineDraft()
                DeadlineRule.None -> DeadlineDraft(DeadlineKind.NONE)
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

@Suppress("DestructuringDeclaration")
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
    ChoiceDropdown(stringResource(R.string.deadline_rule), DeadlineKind.entries, draft.kind, { it.label }, { it.example }) {
        update(draft.copy(kind = it))
    }
    if (draft.kind == DeadlineKind.NONE) return
    if (draft.kind == DeadlineKind.ELAPSED) {
        DurationField(draft.hours, draft.minutes) { hours, minutes ->
            update(draft.copy(hours = hours, minutes = minutes))
        }
        return
    }
    IntegerWheelField(checkNotNull(draft.kind.offsetLabel), draft.offset, 0..Int.MAX_VALUE) {
        update(draft.copy(offset = it))
    }
    if (draft.kind == DeadlineKind.DAY_IN_YEAR_MONTH || draft.kind == DeadlineKind.WEEKDAY_IN_YEAR_MONTH) {
        ChoiceDropdown("月份", Month.entries, draft.month, { "${it.ordinal + 1} 月" }) {
            update(draft.copy(month = it))
        }
    }
    if (draft.kind == DeadlineKind.DAY_IN_MONTH || draft.kind == DeadlineKind.DAY_IN_YEAR_MONTH) {
        NumberPickerField("几号", draft.day.toIntOrNull() ?: 1, 1..31, label = { "$it 日" }) {
            update(draft.copy(day = it.toString()))
        }
    }
    if (draft.kind == DeadlineKind.WEEKDAY_IN_MONTH || draft.kind == DeadlineKind.WEEKDAY_IN_YEAR_MONTH) {
        NumberPickerField("第几个", draft.ordinal, 1..5, label = { "第 $it 个" }) {
            update(draft.copy(ordinal = it))
        }
    }
    if (draft.kind in weekdayKinds) {
        ChoiceDropdown(SelectorKind.WEEKDAY.label, DayOfWeek.entries, draft.weekday, { weekdays[it.ordinal] }) {
            update(draft.copy(weekday = it))
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(draft.endOfDay, { update(draft.copy(endOfDay = true)) }, label = { Text("当天结束") })
        FilterChip(!draft.endOfDay, { update(draft.copy(endOfDay = false)) }, label = { Text("指定时间") })
    }
    FieldVisibility(!draft.endOfDay) {
        TimeField("截止时间", draft.time) { update(draft.copy(time = it)) }
    }
}

private val weekdayKinds = setOf(DeadlineKind.IN_WEEK, DeadlineKind.WEEKDAY_IN_MONTH, DeadlineKind.WEEKDAY_IN_YEAR_MONTH)
@Composable
internal fun DeadlinePreviewDialog(
    template: TodoTemplate,
    after: Instant,
    saveState: EditorSave,
    close: () -> Unit,
    save: () -> Unit,
) {
    val result by produceState<Result<List<TodoDeadlinePreview>>?>(null, template, after) {
        value = withContext(Dispatchers.Default) { runCatching { template.upcomingDeadlines(after, limit = 5) } }
    }
    val previews = result?.getOrNull()
    val zone = remember(template.zoneId) { TimeZone.of(template.zoneId) }
    EditorForm(
        title = "发布与截止时间预览",
        primaryLabel = "保存待办模板",
        scroll = rememberScrollState(),
        close = close,
        submit = save,
        enabled = previews != null,
        saveState = saveState,
        backLabel = "返回编辑",
    ) {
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
}

@Composable
private fun PreviewRow(preview: TodoDeadlinePreview, zone: TimeZone) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text("发布 · ${preview.publishAt.labelIn(zone)}", style = MaterialTheme.typography.bodyMedium)
        when (val due = preview.resolution) {
            is DeadlineResolution.Resolved -> {
                val deadline = due.deadline
                val label = when {
                    deadline == null -> NO_DEADLINE_LABEL
                    due.atEndOfDay -> "截止 · ${(deadline - 1.nanoseconds).toLocalDateTime(zone).date.shortLabel()} 当天结束"
                    else -> "截止 · ${deadline.labelIn(zone)}"
                }
                Text(label, style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            is DeadlineResolution.Failure -> Text("无法生成 · ${due.message()}", color = MaterialTheme.colorScheme.error)
        }
    }
}

private fun Instant.labelIn(zone: TimeZone): String {
    val local = toLocalDateTime(zone)
    return "${local.date.shortLabel()} ${local.time.shortLabel()}"
}

internal fun DeadlineResolution.Failure.message(): String = when (this) {
    DeadlineResolution.Failure.MISSING_DATE -> "目标周期没有这个日期"
    DeadlineResolution.Failure.UNAVAILABLE_LOCAL_TIME -> "目标时区没有这个当地时间"
    DeadlineResolution.Failure.NOT_AFTER_PUBLICATION -> "截止时间必须晚于发布时间"
    DeadlineResolution.Failure.OUT_OF_RANGE -> "截止日期超出可计算范围"
}
