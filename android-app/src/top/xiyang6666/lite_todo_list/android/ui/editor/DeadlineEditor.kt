package top.xiyang6666.lite_todo_list.android.ui.editor

import top.xiyang6666.lite_todo_list.android.ui.components.FieldVisibility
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
import top.xiyang6666.lite_todo_list.android.ui.components.IntegerStepper
import top.xiyang6666.lite_todo_list.android.ui.components.IntegerWheelField
import top.xiyang6666.lite_todo_list.android.ui.components.NumberPickerField
import top.xiyang6666.lite_todo_list.android.ui.components.TimeField
import top.xiyang6666.lite_todo_list.android.ui.components.shortLabel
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
    fun summary(): String {
        val schedule = when (kind) {
            DeadlineKind.ELAPSED -> return "发布后 $hours 小时 $minutes 分钟"
            DeadlineKind.AFTER_DAYS -> "发布后第 $offset 天"
            DeadlineKind.IN_WEEK -> "发布后第 $offset 周 · ${weekdayNames[weekday.ordinal]}"
            DeadlineKind.DAY_IN_MONTH -> "发布后第 $offset 月 · $day 日"
            DeadlineKind.WEEKDAY_IN_MONTH -> "发布后第 $offset 月 · 第 $ordinal 个${weekdayNames[weekday.ordinal]}"
            DeadlineKind.DAY_IN_YEAR_MONTH -> "发布后第 $offset 年 · ${month.ordinal + 1} 月 $day 日"
            DeadlineKind.WEEKDAY_IN_YEAR_MONTH ->
                "发布后第 $offset 年 · ${month.ordinal + 1} 月第 $ordinal 个${weekdayNames[weekday.ordinal]}"
        }
        return "$schedule · ${if (endOfDay) "当天结束" else time}"
    }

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
    ChoiceDropdown("截止规则", DeadlineKind.entries, draft.kind, { it.label }, { it.example }) {
        update(draft.copy(kind = it))
    }
    if (draft.kind == DeadlineKind.ELAPSED) {
        IntegerStepper("小时", draft.hours, 0L..Long.MAX_VALUE) { update(draft.copy(hours = it)) }
        val minutes = draft.minutes.toIntOrNull()?.coerceIn(0, 59) ?: 0
        NumberPickerField("分钟", minutes, 0..59, cyclic = true) {
            update(draft.copy(minutes = it.toString()))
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
        ChoiceDropdown("星期", DayOfWeek.entries, draft.weekday, { weekdayNames[it.ordinal] }) {
            update(draft.copy(weekday = it))
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(draft.endOfDay, { update(draft.copy(endOfDay = true)) }, label = { Text("当天结束") })
        FilterChip(!draft.endOfDay, { update(draft.copy(endOfDay = false)) }, label = { Text("指定时刻") })
    }
    FieldVisibility(!draft.endOfDay) {
        TimeField("截止时刻", draft.time) { update(draft.copy(time = it)) }
    }
}

private val weekdayKinds = setOf(DeadlineKind.IN_WEEK, DeadlineKind.WEEKDAY_IN_MONTH, DeadlineKind.WEEKDAY_IN_YEAR_MONTH)
private val weekdayNames = listOf("星期一", "星期二", "星期三", "星期四", "星期五", "星期六", "星期日")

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
        title = "发布与截止预览",
        primaryLabel = "保存模板",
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
