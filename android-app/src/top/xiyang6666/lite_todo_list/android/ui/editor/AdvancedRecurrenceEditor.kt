package top.xiyang6666.lite_todo_list.android.ui.editor

import top.xiyang6666.lite_todo_list.android.R
import androidx.compose.ui.res.stringResource
import top.xiyang6666.lite_todo_list.android.ui.components.weekdays
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import top.xiyang6666.lite_todo_list.android.ui.components.CONTENT_MS
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.Month
import kotlinx.datetime.LocalDate
import top.xiyang6666.lite_todo_list.android.ui.components.BoundedNumberDialog
import top.xiyang6666.lite_todo_list.android.ui.components.ChoiceDropdown
import top.xiyang6666.lite_todo_list.android.ui.components.EditorForm
import top.xiyang6666.lite_todo_list.android.ui.components.IntegerWheelField
import top.xiyang6666.lite_todo_list.android.ui.components.NumberPickerField
import top.xiyang6666.lite_todo_list.core.model.*
import java.time.YearMonth

@Composable
internal fun AdvancedRecurrenceEditor(recurrence: Recurrence, update: (Recurrence) -> Unit) {
    val groups = recurrence.conditionGroups
    var editingGroup by rememberSaveable { mutableStateOf<Int?>(null) }
    var editingCondition by rememberSaveable { mutableStateOf<Int?>(null) }

    fun edit(group: Int, condition: Int? = null) {
        editingCondition = condition
        editingGroup = group
    }

    val groupIndex = editingGroup
    if (groupIndex != null) {
        val conditionIndex = editingCondition
        val existing = conditionIndex?.let { groups[groupIndex].conditions[it] }
        RecurrenceConditionEditor(existing, { editingGroup = null }) { condition ->
            val updated = groups.toMutableList()
            if (groupIndex == groups.size) {
                updated.add(RecurrenceConditionGroup(listOf(condition)))
            } else {
                val conditions = groups[groupIndex].conditions.toMutableList()
                if (conditionIndex == null) conditions.add(condition) else conditions[conditionIndex] = condition
                updated[groupIndex] = RecurrenceConditionGroup(conditions)
            }
            update(Recurrence(updated))
            editingGroup = null
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("任一条件组满足即可匹配（OR）。同组条件必须全部满足（AND）。")
        groups.forEachIndexed { groupIndex, group ->
            OutlinedCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp)) {
                    Text("条件组 ${groupIndex + 1}", style = MaterialTheme.typography.titleSmall)
                    group.conditions.forEachIndexed conditionRow@{ conditionIndex, condition ->
                        HorizontalDivider(Modifier.padding(top = 4.dp))
                        ConditionSummary(condition)
                        if (condition.selector == DateSelector.Base) return@conditionRow
                        Row {
                            TextButton(onClick = { edit(groupIndex, conditionIndex) }) { Text("编辑条件") }
                            if (group.conditions.size > 1) TextButton(onClick = {
                                val updated = groups.toMutableList()
                                updated[groupIndex] =
                                    RecurrenceConditionGroup(group.conditions.filterIndexed { i, _ -> i != conditionIndex })
                                update(Recurrence(updated))
                            }) { Text("移除条件") }
                        }
                    }
                    Row {
                        TextButton(onClick = { edit(groupIndex) }) { Text("添加条件") }
                        if (groups.size > 1 && group.conditions.first().selector != DateSelector.Base) TextButton(onClick = {
                            update(Recurrence(groups.filterIndexed { i, _ -> i != groupIndex }))
                        }) { Text("移除条件组") }
                    }
                }
            }
        }
        TextButton(onClick = { edit(groups.size) }) { Text("添加条件组") }
    }
}

internal enum class SelectorKind(val label: String, val subtitle: String, val hint: String = subtitle) {
    DATES("指定日期", "例如 2026-12-19，多个日期用逗号分隔"),
    ALWAYS("任意日期", "范围内每一天都符合这条条件"),
    EVERY("固定间隔", "每隔 2 周", "从规则开始日期起算"),
    WEEKDAY("星期几", "每周一和周五"),
    MONTH_DAY("每月几号", "每月 1 日和 15 日"),
    YEAR_DAY("一年中的第几天", "每年第 100 天", "从 1 月 1 日算作第 1 天"),
    MONTH_AND_DAY("每年的指定月日", "每年 3 月 20 日和 12 月 25 日"),
    MONTH_WEEKDAY_ORDINAL(
        "每月第几个星期几", "每月第二个周一",
        "在同组加一条「星期几」。例如选择第 2 个和周一。"
    ),
    YEAR_WEEKDAY_ORDINAL(
        "每年第几个星期几", "每年第三个周五",
        "从 1 月 1 日开始数，并在同组加一条「星期几」。"
    ),
    MONTH("月份", "每年的 3 月和 12 月"),
}

internal data class SelectorFields(
    val kind: SelectorKind = SelectorKind.WEEKDAY,
    val values: String = "",
    val frequency: Frequency = Frequency.WEEK,
    val weekdays: Set<DayOfWeek> = emptySet(),
) {
    fun toSelector(): DateSelector = when (kind) {
        SelectorKind.DATES -> DateSelector.Dates(tokens().map {
            try {
                LocalDate.parse(it)
            } catch (_: IllegalArgumentException) {
                throw IllegalArgumentException("请按 2026-12-19 格式填写有效日期")
            }
        }.toSet())
        SelectorKind.ALWAYS -> DateSelector.Always
        SelectorKind.EVERY -> {
            val count = values.trim().toIntOrNull()
            require(count != null && count > 0) { "请输入大于 0 的间隔" }
            DateSelector.Every(count, frequency)
        }

        SelectorKind.WEEKDAY -> {
            require(weekdays.isNotEmpty()) { "请至少选择一周中的一天" }
            DateSelector.DaysOfWeek(weekdays)
        }

        SelectorKind.MONTH_DAY -> DateSelector.DaysOfMonth(numbers(1..31))
        SelectorKind.YEAR_DAY -> DateSelector.DaysOfYear(numbers(1..366))
        SelectorKind.MONTH_AND_DAY -> DateSelector.MonthDaysOfYear(tokens().map { value ->
            val match = monthDay.matchEntire(value) ?: throw IllegalArgumentException("请输入有效的月日，例如 03-20")
            val (month, day) = match.destructured
            val date = runCatching { kotlinx.datetime.LocalDate(2000, month.toInt(), day.toInt()) }.getOrNull()
            requireNotNull(date) { "日期 $value 不存在" }
            date.month to date.day
        }.toSet())

        SelectorKind.MONTH_WEEKDAY_ORDINAL -> DateSelector.WeekdayOccurrencesInMonth(numbers(1..5))
        SelectorKind.YEAR_WEEKDAY_ORDINAL -> DateSelector.WeekdayOccurrencesInYear(numbers(1..53))
        SelectorKind.MONTH -> DateSelector.MonthsOfYear(numbers(1..12).map { Month.entries[it - 1] }.toSet())
    }

    private fun tokens(): List<String> = values.split(',', '，', '、').map { it.trim() }

    private fun numbers(range: IntRange): Set<Int> = tokens().map {
        val n = it.toIntOrNull()
        require(n != null && n in range) { "请输入 ${range.first}–${range.last} 范围内的数字，用逗号分隔" }
        n
    }.toSet()

    companion object {
        private val monthDay = Regex("""(\d{1,2})-(\d{1,2})""")

        fun monthDayLabel(encoded: String): String {
            val match = monthDay.matchEntire(encoded) ?: return encoded
            val (month, day) = match.destructured
            return monthDayLabel(month.toInt(), day.toInt())
        }

        fun monthDayLabel(month: Int, day: Int): String = "$month 月 $day 日"

        fun from(selector: DateSelector?): SelectorFields = when (selector) {
            null -> SelectorFields()
            DateSelector.Base -> error("关联条件不可单独编辑")
            is DateSelector.Dates -> SelectorFields(SelectorKind.DATES, selector.dates.sorted().joinToString())
            DateSelector.Always -> SelectorFields(SelectorKind.ALWAYS)
            is DateSelector.Every -> SelectorFields(
                SelectorKind.EVERY,
                selector.interval.toString(),
                selector.frequency
            )

            is DateSelector.DaysOfWeek -> SelectorFields(SelectorKind.WEEKDAY, weekdays = selector.days)
            is DateSelector.DaysOfMonth -> SelectorFields(SelectorKind.MONTH_DAY, selector.days.sorted().joinToString())
            is DateSelector.DaysOfYear -> SelectorFields(SelectorKind.YEAR_DAY, selector.days.sorted().joinToString())
            is DateSelector.MonthDaysOfYear -> SelectorFields(
                SelectorKind.MONTH_AND_DAY,
                selector.dates.sortedWith(compareBy({ it.first.ordinal }, { it.second })).joinToString { (month, day) ->
                    "${(month.ordinal + 1).toString().padStart(2, '0')}-${day.toString().padStart(2, '0')}"
                })

            is DateSelector.WeekdayOccurrencesInMonth ->
                SelectorFields(SelectorKind.MONTH_WEEKDAY_ORDINAL, selector.weeks.sorted().joinToString())

            is DateSelector.WeekdayOccurrencesInYear ->
                SelectorFields(SelectorKind.YEAR_WEEKDAY_ORDINAL, selector.weeks.sorted().joinToString())

            is DateSelector.MonthsOfYear -> SelectorFields(
                SelectorKind.MONTH,
                selector.months.sorted().joinToString { (it.ordinal + 1).toString() })
        }
    }
}

@Composable
private fun RecurrenceConditionEditor(
    existing: RecurrenceCondition?,
    close: () -> Unit,
    apply: (RecurrenceCondition) -> Unit
) {
    @Suppress("DestructuringDeclaration")
    val initial = remember(existing) { SelectorFields.from(existing?.selector) }
    var include by rememberSaveable { mutableStateOf(existing !is RecurrenceCondition.Exclude) }
    var kind by rememberSaveable { mutableStateOf(initial.kind) }
    var values by rememberSaveable { mutableStateOf(initial.values) }
    var frequency by rememberSaveable { mutableStateOf(initial.frequency) }
    var weekdays by rememberSaveable { mutableStateOf(initial.weekdays.encodeWeekdays()) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = close,
        title = {
            Column {
                Text(if (existing == null) "添加条件" else "编辑条件")
                error?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()).animateContentSize(tween(CONTENT_MS)),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(include, { include = true }, label = { Text("包含") })
                    FilterChip(!include, { include = false }, label = { Text("排除") })
                }
                ChoiceDropdown("条件类型", SelectorKind.entries, kind, { it.label }, { it.subtitle }) {
                    if (kind != it) {
                        kind = it
                        values = if (it == initial.kind) initial.values else ""
                        error = null
                    }
                }
                when (kind) {
                    SelectorKind.DATES -> OutlinedTextField(values, { values = it; error = null },
                        label = { Text(kind.label) }, supportingText = { Text(kind.hint) })
                    SelectorKind.ALWAYS -> Unit
                    SelectorKind.WEEKDAY -> WeekdayPicker(weekdays.decodeWeekdays()) { weekdays = it.encodeWeekdays() }
                    SelectorKind.MONTH_DAY -> RecurringNumberField(kind.label, 1..31, values, { "$it 日" }) {
                        values = it
                        error = null
                    }

                    SelectorKind.MONTH -> RecurringChoices(1..12, values, { "$it 月" }) { values = it; error = null }
                    SelectorKind.MONTH_AND_DAY -> MonthDayFields(values) { values = it; error = null }
                    SelectorKind.EVERY -> {
                        IntegerWheelField("间隔", values, 1..Int.MAX_VALUE) { values = it; error = null }
                        ChoiceDropdown("单位", Frequency.entries, frequency, { it.label() }) { frequency = it }
                        Text(kind.hint, style = MaterialTheme.typography.bodySmall)
                    }

                    SelectorKind.MONTH_WEEKDAY_ORDINAL -> {
                        Text(kind.hint, style = MaterialTheme.typography.bodySmall)
                        RecurringNumberField(kind.label, 1..5, values, { "第 $it 个" }) { values = it; error = null }
                    }

                    SelectorKind.YEAR_DAY, SelectorKind.YEAR_WEEKDAY_ORDINAL -> {
                        val days = kind == SelectorKind.YEAR_DAY
                        Text(kind.hint, style = MaterialTheme.typography.bodySmall)
                        RecurringNumberField(
                            kind.label, if (days) 1..366 else 1..53, values,
                            if (days) ({ "第 $it 天" }) else ({ "第 $it 个" }),
                        ) { values = it; error = null }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                try {
                    val selector = SelectorFields(kind, values, frequency, weekdays.decodeWeekdays()).toSelector()
                    apply(if (include) RecurrenceCondition.Include(selector) else RecurrenceCondition.Exclude(selector))
                } catch (invalid: IllegalArgumentException) {
                    error = invalid.message ?: "请检查条件"
                }
            }) { Text("应用条件") }
        },
        dismissButton = { TextButton(onClick = close) { Text(stringResource(R.string.action_cancel)) } },
    )
}

@Composable
private fun RecurringChoices(options: IntRange, encoded: String, label: (Int) -> String, update: (String) -> Unit) {
    val selected = encoded.split(',').mapNotNull { it.trim().toIntOrNull() }.toSet()
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        options.forEach { value ->
            FilterChip(value in selected, {
                val updated = if (value in selected) selected - value else selected + value
                update(updated.sorted().joinToString(","))
            }, label = { Text(label(value)) })
        }
    }
}

@Composable
private fun RecurringNumberField(
    title: String, range: IntRange, encoded: String, label: (Int) -> String, update: (String) -> Unit,
) {
    val selected = encoded.split(',').mapNotNull { it.trim().toIntOrNull() }.toSet()
    var adding by rememberSaveable(title) { mutableStateOf(false) }
    var lastSelected by rememberSaveable(title) { mutableIntStateOf(selected.maxOrNull() ?: range.first) }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for (value in selected.sorted()) {
            FilterChip(
                selected = true,
                onClick = { update((selected - value).sorted().joinToString(",")) },
                label = { Text("${label(value)} ×") },
            )
        }
    }
    TextButton(onClick = { adding = true }) { Text("添加数值") }
    if (adding) BoundedNumberDialog(title, range, lastSelected, label, { adding = false }) { value ->
        update((selected + value).sorted().joinToString(","))
        lastSelected = value
        adding = false
    }
}

@Composable
private fun MonthDayFields(encoded: String, update: (String) -> Unit) {
    val selected = encoded.split(',').map(String::trim).filter(String::isNotEmpty).toSet()
    var adding by rememberSaveable { mutableStateOf(false) }
    for (date in selected.sorted()) {
        TextButton(onClick = { update((selected - date).sorted().joinToString(",")) }) {
            Text("移除 ${SelectorFields.monthDayLabel(date)}")
        }
    }
    TextButton(onClick = { adding = true }) { Text("添加月日") }
    if (adding) {
        var month by rememberSaveable { mutableIntStateOf(1) }
        var day by rememberSaveable { mutableIntStateOf(1) }
        val lastDay = YearMonth.of(2000, month).lengthOfMonth()
        EditorForm(
            title = "选择月日", primaryLabel = "添加月日", scroll = rememberScrollState(),
            close = { adding = false }, backLabel = stringResource(R.string.action_cancel),
            submit = {
                val value = "${month.toString().padStart(2, '0')}-${day.toString().padStart(2, '0')}"
                update((selected + value).sorted().joinToString(","))
                adding = false
            },
        ) {
            ChoiceDropdown("月份", (1..12).toList(), month, { "$it 月" }) {
                month = it
                day = day.coerceAtMost(YearMonth.of(2000, it).lengthOfMonth())
            }
            NumberPickerField("日期", day, 1..lastDay, label = { "$it 日" }) { day = it }
        }
    }
}

@Composable
internal fun WeekdayPicker(selected: Set<DayOfWeek>, update: (Set<DayOfWeek>) -> Unit) {
    for (row in DayOfWeek.entries.chunked(4)) {
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            for (day in row) {
                FilterChip(day in selected, {
                    update(if (day in selected) selected - day else selected + day)
                }, label = { Text(day.label()) })
            }
        }
    }
}

internal fun Set<DayOfWeek>.encodeWeekdays(): String = joinToString(",") { it.name }

internal fun String.decodeWeekdays(): Set<DayOfWeek> =
    split(',').filter(String::isNotBlank).map(DayOfWeek::valueOf).toSet()

private fun DayOfWeek.label(): String = weekdays[ordinal]

private fun Frequency.label(): String = when (this) {
    Frequency.DAY -> "天"
    Frequency.WEEK -> "周"
    Frequency.MONTH -> "月"
    Frequency.YEAR -> "年"
}

@Composable
internal fun ConditionSummary(condition: RecurrenceCondition) {
    val selector = condition.selector
    if (selector == DateSelector.Base) {
        Text("包含关联的重复规则", style = MaterialTheme.typography.bodyMedium)
        return
    }
    @Suppress("DestructuringDeclaration")
    val fields = SelectorFields.from(selector)
    val subtitle = when (selector) {
        DateSelector.Base -> error("关联条件不可单独编辑")
        is DateSelector.Dates -> fields.values
        DateSelector.Always -> fields.kind.subtitle
        is DateSelector.Every -> "每隔 ${selector.interval} ${selector.frequency.label()}，从规则开始日期起算"
        is DateSelector.DaysOfWeek -> selector.days.sorted().joinToString("、") { it.label() }
        is DateSelector.DaysOfMonth -> selector.days.sorted().joinToString("、") { "$it 日" }
        is DateSelector.DaysOfYear -> selector.days.sorted().joinToString("、") { "第 $it 天" }
        is DateSelector.MonthDaysOfYear -> selector.dates.sortedWith(compareBy({ it.first.ordinal }, { it.second }))
            .joinToString("、") { (month, day) -> SelectorFields.monthDayLabel(month.ordinal + 1, day) }

        is DateSelector.WeekdayOccurrencesInMonth, is DateSelector.WeekdayOccurrencesInYear ->
            "序号 ${fields.values}，搭配同组的「${SelectorKind.WEEKDAY.label}」条件"

        is DateSelector.MonthsOfYear -> selector.months.sorted().joinToString("、") { "${it.ordinal + 1} 月" }
    }
    Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            "${if (condition is RecurrenceCondition.Include) "包含" else "排除"} ${fields.kind.label}",
            style = MaterialTheme.typography.titleSmall
        )
        Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
