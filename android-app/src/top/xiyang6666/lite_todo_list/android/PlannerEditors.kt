package top.xiyang6666.lite_todo_list.android

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateRange
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.plus
import kotlinx.serialization.json.Json
import top.xiyang6666.lite_todo_list.core.model.CalendarSelector
import top.xiyang6666.lite_todo_list.core.model.Recurrence
import top.xiyang6666.lite_todo_list.core.model.RecurrenceCondition
import top.xiyang6666.lite_todo_list.core.model.RecurrenceRule
import top.xiyang6666.lite_todo_list.core.model.TodoPublicationRule
import top.xiyang6666.lite_todo_list.core.model.TodoTemplate
import top.xiyang6666.lite_todo_list.core.model.TodoTemplateHistory
import kotlin.time.Clock
import kotlin.time.Instant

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
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    val options = RangeOption.entries.filter { allowAll || it != RangeOption.ALL }
    AlertDialog(
        onDismissRequest = close,
        title = { Text(if (allowAll) "首页待办范围" else "首页活动范围") },
        text = { Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            for (row in options.chunked(2)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (choice in row) FilterChip(option == choice, { option = choice; error = null },
                        label = { Text(choice.label) })
                }
            }
            if (option == RangeOption.CUSTOM) {
                DateRangeFields(from, { from = it }, through, { through = it })
            }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        } },
        confirmButton = {
            TextButton(onClick = {
                val dates = if (option == RangeOption.CUSTOM) parseDates(from, through) else null
                if (option == RangeOption.CUSTOM && dates == null) error = "请输入有效的日期范围"
                else save(HomeRange(option, dates))
            }) { Text("应用") }
        },
        dismissButton = { TextButton(onClick = close) { Text("取消") } },
    )
}

@Composable
internal fun TemplateEditor(
    today: LocalDate,
    deviceZone: TimeZone,
    history: TodoTemplateHistory?,
    close: () -> Unit,
    save: (TodoTemplate) -> Unit,
) {
    val template = history?.lastTemplate
    var title by rememberSaveable { mutableStateOf(template?.title.orEmpty()) }
    var description by rememberSaveable { mutableStateOf(template?.description.orEmpty()) }
    var zone by rememberSaveable { mutableStateOf(template?.zoneId ?: deviceZone.id) }
    val initialDeadline = remember(template) { DeadlineDraft.from(template?.deadlineRule) }
    var deadlineDraft by rememberSaveable(stateSaver = deadlineDraftSaver) { mutableStateOf(initialDeadline) }
    var rulesJson by rememberSaveable { mutableStateOf(Json.encodeToString(template?.rules.orEmpty())) }
    val rules = remember(rulesJson) { Json.decodeFromString<List<TodoPublicationRule>>(rulesJson) }
    var editing by rememberSaveable { mutableStateOf<Int?>(null) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    var previewTemplateJson by rememberSaveable { mutableStateOf<String?>(null) }
    var previewStart by rememberSaveable { mutableStateOf<String?>(null) }
    val scroll = rememberScrollState()

    fun candidate(): TodoTemplate {
        val zoneId = try {
            TimeZone.of(zone.trim()).id
        } catch (_: IllegalArgumentException) {
            throw IllegalArgumentException("请输入有效的时区，例如 Asia/Shanghai")
        }
        val deadline = if (template != null && deadlineDraft == initialDeadline) template.deadlineRule
            else deadlineDraft.toRule()
        return TodoTemplate(title.trim(), description.trim(), rules, zoneId, deadline)
    }

    val storedTemplate = previewTemplateJson
    val start = previewStart
    if (storedTemplate != null && start != null) {
        val draft = remember(storedTemplate) { Json.decodeFromString<TodoTemplate>(storedTemplate) }
        DeadlinePreviewDialog(draft, Instant.parse(start), close = { previewTemplateJson = null }) { save(draft) }
        return
    }

    val index = editing
    if (index != null) {
        PublicationRuleEditor(today, rules.getOrNull(index), { editing = null }) { rule ->
            val updated = rules.toMutableList()
            if (index == updated.size) updated.add(rule) else updated[index] = rule
            rulesJson = Json.encodeToString(updated)
            editing = null
        }
    } else AlertDialog(
        onDismissRequest = close,
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(if (template == null) "新建待办模板" else "编辑待办模板")
                error?.let {
                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        text = { Column(Modifier.verticalScroll(scroll), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(title, { title = it }, Modifier.fillMaxWidth(), label = { Text("标题") }, singleLine = true)
            OutlinedTextField(description, { description = it }, Modifier.fillMaxWidth(), label = { Text("备注") })
            OutlinedTextField(zone, { zone = it; error = null }, Modifier.fillMaxWidth(), label = { Text("时区") }, singleLine = true)
            DeadlineFields(deadlineDraft) {
                deadlineDraft = it
                error = null
            }
            for ((ruleIndex, rule) in rules.withIndex()) {
                Text("${rule.dateRange.start} 至 ${rule.dateRange.endInclusive}")
                Text(rule.times.sorted().joinToString("、") { it.shortLabel() })
                Row {
                    TextButton(onClick = { editing = ruleIndex }) { Text("编辑规则") }
                    TextButton(onClick = { rulesJson = Json.encodeToString(rules.filterIndexed { i, _ -> i != ruleIndex }) }) {
                        Text("移除")
                    }
                }
            }
            TextButton(onClick = { editing = rules.size }) { Text("添加发布规则") }
        } },
        confirmButton = {
            TextButton(enabled = title.isNotBlank() && rules.isNotEmpty(), onClick = {
                try {
                    val draft = candidate()
                    val now = Clock.System.now()
                    previewStart = maxOf(now, history?.revisions?.last()?.effectiveAt ?: now).toString()
                    previewTemplateJson = Json.encodeToString(draft)
                    error = null
                } catch (invalid: IllegalArgumentException) {
                    error = invalid.message ?: "请检查模板中的截止规则"
                }
            }) { Text("预览并保存") }
        },
        dismissButton = { TextButton(onClick = close) { Text("取消") } },
    )
}

private enum class RulePattern(val label: String) { DAILY("每天"), WEEKDAYS("每周"), ADVANCED("高级规则") }

@Composable
private fun PublicationRuleEditor(
    today: LocalDate,
    rule: TodoPublicationRule?,
    close: () -> Unit,
    save: (TodoPublicationRule) -> Unit,
) {
    var times by rememberSaveable { mutableStateOf(rule?.times?.sorted()?.joinToString(", ").orEmpty().ifBlank { "09:00" }) }
    ScheduleRuleDialog("发布规则", rule?.dateRange ?: today..today.plus(1, DateTimeUnit.YEAR),
        rule?.recurrence, close, fields = {
            OutlinedTextField(times, { times = it }, Modifier.fillMaxWidth(), label = { Text("发布时间点") },
                supportingText = { Text("多个时间用逗号分隔，例如 09:00, 18:00") })
        }) { dates, recurrence ->
        val clockTimes = times.split(',', '，').map {
            runCatching { LocalTime.parse(it.trim()) }.getOrNull()
                ?: throw IllegalArgumentException("请输入有效的发布时间点，例如 09:00")
        }.toSet()
        save(TodoPublicationRule(dates, recurrence, clockTimes))
    }
}

@Composable
internal fun ScheduleRuleDialog(
    title: String,
    initialDates: LocalDateRange,
    existing: Recurrence?,
    close: () -> Unit,
    fields: @Composable () -> Unit,
    apply: (LocalDateRange, Recurrence) -> Unit,
) {
    val simple = (existing?.conditions?.singleOrNull()?.rules?.singleOrNull()
        as? RecurrenceRule.Include)?.selector as? CalendarSelector.DaysOfWeek
    var pattern by rememberSaveable { mutableStateOf(when {
        existing == null || existing == Recurrence.Daily -> RulePattern.DAILY
        simple != null -> RulePattern.WEEKDAYS
        else -> RulePattern.ADVANCED
    }) }
    var days by rememberSaveable { mutableStateOf(simple?.days.orEmpty().encodeWeekdays()) }
    var advancedJson by rememberSaveable {
        mutableStateOf(existing?.takeIf { it != Recurrence.Daily && simple == null }?.let { Json.encodeToString(it) })
    }
    var editingAdvanced by rememberSaveable { mutableStateOf(false) }
    var from by rememberSaveable { mutableStateOf(initialDates.start.toString()) }
    var through by rememberSaveable { mutableStateOf(initialDates.endInclusive.toString()) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    val scroll = rememberScrollState()

    if (editingAdvanced) {
        val recurrence = remember(advancedJson, pattern, days) {
            advancedJson?.let { Json.decodeFromString<Recurrence>(it) }
                ?: days.decodeWeekdays().takeIf { pattern == RulePattern.WEEKDAYS && it.isNotEmpty() }?.let(::weeklyRecurrence)
                ?: Recurrence.Daily
        }
        AdvancedRecurrenceEditor(recurrence, { editingAdvanced = false }) {
            advancedJson = Json.encodeToString(it)
            pattern = RulePattern.ADVANCED
            editingAdvanced = false
            error = null
        }
        return
    }

    AlertDialog(
        onDismissRequest = close,
        title = {
            Column {
                Text(title)
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            }
        },
        text = { Column(Modifier.verticalScroll(scroll), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (option in RulePattern.entries) {
                    FilterChip(pattern == option, {
                        if (option == RulePattern.ADVANCED) {
                            editingAdvanced = true
                        } else {
                            pattern = option
                            error = null
                        }
                    }, label = { Text(option.label) })
                }
            }
            if (pattern == RulePattern.WEEKDAYS) {
                WeekdayPicker(days.decodeWeekdays()) { days = it.encodeWeekdays() }
            }
            if (pattern == RulePattern.ADVANCED) {
                val count = remember(advancedJson) { Json.decodeFromString<Recurrence>(checkNotNull(advancedJson)).conditions.size }
                Text("已设置 $count 个条件组。点「高级规则」编辑。", style = MaterialTheme.typography.bodySmall)
            }
            DateRangeFields(from, { from = it }, through, { through = it })
            fields()
        } },
        confirmButton = {
            TextButton(onClick = {
                try {
                    val dates = requireNotNull(parseDates(from, through)) { "请输入有效的起止日期" }
                    val recurrence = when (pattern) {
                        RulePattern.DAILY -> Recurrence.Daily
                        RulePattern.ADVANCED -> Json.decodeFromString<Recurrence>(checkNotNull(advancedJson))
                        RulePattern.WEEKDAYS -> {
                            val weekdays = days.decodeWeekdays()
                            require(weekdays.isNotEmpty()) { "请选择每周发生的星期" }
                            weeklyRecurrence(weekdays)
                        }
                    }
                    apply(dates, recurrence)
                } catch (invalid: IllegalArgumentException) {
                    error = invalid.message ?: "请检查规则"
                }
            }) { Text("应用规则") }
        },
        dismissButton = { TextButton(onClick = close) { Text("取消") } },
    )
}

private fun weeklyRecurrence(days: Set<DayOfWeek>): Recurrence =
    Recurrence(listOf(RecurrenceCondition(listOf(RecurrenceRule.Include(CalendarSelector.DaysOfWeek(days))))))

@Composable
private fun DateRangeFields(from: String, setFrom: (String) -> Unit, through: String, setThrough: (String) -> Unit) {
    OutlinedTextField(from, setFrom, Modifier.fillMaxWidth(), label = { Text("开始日期") },
        placeholder = { Text("YYYY-MM-DD") }, singleLine = true)
    OutlinedTextField(through, setThrough, Modifier.fillMaxWidth(), label = { Text("结束日期") },
        placeholder = { Text("YYYY-MM-DD") }, singleLine = true)
}

private fun parseDates(from: String, through: String): LocalDateRange? = runCatching {
    (LocalDate.parse(from.trim())..LocalDate.parse(through.trim())).takeUnless { it.isEmpty() }
}.getOrNull()
