package top.xiyang6666.lite_todo_list.android.ui.editor

import top.xiyang6666.lite_todo_list.android.R
import androidx.compose.ui.res.stringResource
import top.xiyang6666.lite_todo_list.android.ui.components.shortLabel
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import top.xiyang6666.lite_todo_list.android.ui.agenda.CategoryPicker
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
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
import top.xiyang6666.lite_todo_list.android.agenda.lastTemplate
import top.xiyang6666.lite_todo_list.android.ui.components.ConfirmDiscard
import top.xiyang6666.lite_todo_list.android.ui.components.DateRangeFields
import top.xiyang6666.lite_todo_list.android.ui.components.EditorBlock
import top.xiyang6666.lite_todo_list.android.ui.components.EditorError
import top.xiyang6666.lite_todo_list.android.ui.components.EditorForm
import top.xiyang6666.lite_todo_list.android.ui.components.EditorSave
import top.xiyang6666.lite_todo_list.android.ui.components.EditorSection
import top.xiyang6666.lite_todo_list.android.ui.components.MenuAction
import top.xiyang6666.lite_todo_list.android.ui.components.MoreMenu
import top.xiyang6666.lite_todo_list.android.ui.components.RuleCard
import top.xiyang6666.lite_todo_list.android.ui.components.TimeSelectionForm
import top.xiyang6666.lite_todo_list.android.ui.components.dateRange
import top.xiyang6666.lite_todo_list.android.ui.components.weekdays
import top.xiyang6666.lite_todo_list.core.model.DateSelector
import top.xiyang6666.lite_todo_list.core.model.Recurrence
import top.xiyang6666.lite_todo_list.core.model.RecurrenceCondition
import top.xiyang6666.lite_todo_list.core.model.RecurrenceConditionGroup
import top.xiyang6666.lite_todo_list.core.model.TodoPublicationRule
import top.xiyang6666.lite_todo_list.core.model.TodoTemplate
import top.xiyang6666.lite_todo_list.core.model.TodoTemplateHistory
import kotlin.time.Clock
import kotlin.time.Instant

@Composable
internal fun TemplateEditor(
    today: LocalDate,
    deviceZone: TimeZone,
    history: TodoTemplateHistory?,
    saveState: EditorSave,
    category: CategoryPicker,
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
    var errorField by rememberSaveable { mutableStateOf<String?>(null) }
    var deadlineError by rememberSaveable { mutableStateOf<String?>(null) }
    var discard by rememberSaveable { mutableStateOf(false) }
    var previewTemplateJson by rememberSaveable { mutableStateOf<String?>(null) }
    var previewStart by rememberSaveable { mutableStateOf<String?>(null) }
    val scroll = rememberScrollState()

    val storedTemplate = previewTemplateJson
    val start = previewStart
    if (storedTemplate != null && start != null) {
        val draft = remember(storedTemplate) { Json.decodeFromString<TodoTemplate>(storedTemplate) }
        DeadlinePreviewDialog(draft, Instant.parse(start), saveState, close = { previewTemplateJson = null }) { save(draft) }
        return
    }

    val index = editing
    if (index != null) {
        PublicationRuleEditor(today, rules.getOrNull(index), { editing = null }) { rule ->
            val updated = rules.toMutableList()
            if (index == updated.size) updated.add(rule) else updated[index] = rule
            rulesJson = Json.encodeToString(updated)
            if (errorField == "rules") errorField = null
            editing = null
        }
        return
    }

    val dirty = category.dirty || title != template?.title.orEmpty() || description != template?.description.orEmpty() ||
        zone != (template?.zoneId ?: deviceZone.id) || deadlineDraft != initialDeadline || rules != template?.rules.orEmpty()
    EditorForm(
        title = if (template == null) stringResource(R.string.create_template) else "编辑待办模板",
        primaryLabel = "预览待办模板",
        scroll = scroll,
        close = { if (dirty) discard = true else close() },
        submit = submit@{
            val zoneId = runCatching { TimeZone.of(zone.trim()).id }.getOrNull()
            errorField = when {
                title.isBlank() -> "title"
                zoneId == null -> "zone"
                rules.isEmpty() -> "rules"
                else -> null
            }
            deadlineError = null
            if (errorField != null) return@submit
            val deadline = try {
                if (template != null && deadlineDraft == initialDeadline) template.deadlineRule else deadlineDraft.toRule()
            } catch (invalid: IllegalArgumentException) {
                deadlineError = invalid.message ?: "请检查待办模板的截止规则"
                return@submit
            }
            val draft = TodoTemplate(title.trim(), description.trim(), rules, checkNotNull(zoneId), deadline, category.id)
            val now = Clock.System.now()
            previewStart = maxOf(now, history?.revisions?.last()?.effectiveAt ?: now).toString()
            previewTemplateJson = Json.encodeToString(draft)
        },
    ) {
        EditorBlock(stringResource(R.string.basic_info)) {
            OutlinedTextField(title, { title = it; if (errorField == "title") errorField = null },
                Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.title)) }, singleLine = true, isError = errorField == "title")
            EditorError(stringResource(R.string.title_required).takeIf { errorField == "title" })
            OutlinedTextField(description, { description = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.description)) })
            category.Field()
        }
        EditorBlock(stringResource(R.string.publication_rule)) {
            OutlinedTextField(zone, { zone = it; if (errorField == "zone") errorField = null },
                Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.time_zone)) }, singleLine = true, isError = errorField == "zone")
            EditorError(stringResource(R.string.invalid_zone).takeIf { errorField == "zone" })
            rules.forEachIndexed { ruleIndex, rule ->
                RuleCard(stringResource(R.string.publication_rule), edit = { editing = ruleIndex }, remove = {
                    rulesJson = Json.encodeToString(rules.filterIndexed { i, _ -> i != ruleIndex })
                }) { PublicationRuleSummary(rule) }
            }
            TextButton(onClick = { editing = rules.size }) { Text("添加发布规则") }
            EditorError("请至少添加一条发布规则".takeIf { errorField == "rules" })
        }
        EditorBlock(stringResource(R.string.deadline_rule)) {
            DeadlineFields(deadlineDraft) {
                deadlineDraft = it
                deadlineError = null
            }
            EditorError(deadlineError)
        }
    }
    ConfirmDiscard(discard, { discard = false }, close)
}

internal enum class RulePattern(val label: String) { DAILY("每天"), WEEKDAYS("每周"), ADVANCED("高级重复") }

@Composable
internal fun PublicationRuleSummary(rule: TodoPublicationRule, showConditions: Boolean = false) {
    Text(rule.dateRange.shortLabel())
    Text(rule.times.sorted().joinToString("、"), style = MaterialTheme.typography.bodyMedium)
    RecurrenceSummary(rule.recurrence, showConditions)
}

internal fun Recurrence.summaryLabel(showConditions: Boolean): String? {
    val weekly = (conditionGroups.singleOrNull()?.conditions?.singleOrNull()
        as? RecurrenceCondition.Include)?.selector as? DateSelector.DaysOfWeek
    return when {
        this == Recurrence.Daily -> RulePattern.DAILY.label
        weekly != null -> weekly.days.sorted().joinToString("、") { weekdays[it.ordinal] }
        !showConditions -> "${RulePattern.ADVANCED.label} · ${conditionGroups.size} 个条件组"
        else -> null
    }
}

@Composable
internal fun RecurrenceSummary(recurrence: Recurrence, showConditions: Boolean) {
    val label = recurrence.summaryLabel(showConditions)
    if (label != null) Text(label, style = MaterialTheme.typography.bodySmall)
    else recurrence.conditionGroups.forEachIndexed { index, group ->
        Text("条件组 ${index + 1}", style = MaterialTheme.typography.titleSmall)
        group.conditions.forEach { ConditionSummary(it) }
    }
}

@Composable
private fun PublicationRuleEditor(
    today: LocalDate,
    rule: TodoPublicationRule?,
    close: () -> Unit,
    save: (TodoPublicationRule) -> Unit,
) {
    var encodedTimes by rememberSaveable { mutableStateOf(rule?.times?.sorted()?.joinToString(",") ?: "09:00") }
    val times = remember(encodedTimes) {
        encodedTimes.split(',').filter(String::isNotEmpty).map(LocalTime::parse).toSet()
    }
    var editingTime by rememberSaveable { mutableStateOf<String?>(null) }
    var duplicate by rememberSaveable { mutableStateOf(false) }
    fun updateTime(previous: LocalTime?, selected: LocalTime) {
        val updated = replacePublicationTime(times, previous, selected)
        duplicate = updated == null
        if (updated != null) encodedTimes = updated.sorted().joinToString(",")
    }
    ScheduleRuleForm(stringResource(R.string.publication_rule), rule?.dateRange ?: today..today.plus(1, DateTimeUnit.YEAR),
        rule?.recurrence, close, fieldsReady = times.isNotEmpty(), fields = {
            EditorSection("发布时间", divider = true)
            for (time in times.sorted()) key(time) {
                ListItem(
                    modifier = Modifier.clickable(onClickLabel = "编辑发布时间 $time") { editingTime = time.toString() },
                    trailingContent = {
                        MoreMenu("管理发布时间 $time") { closeMenu ->
                            MenuAction("移除发布时间", closeMenu, destructive = true) {
                                encodedTimes = (times - time).sorted().joinToString(",")
                                duplicate = false
                            }
                        }
                    },
                ) { Text(time.toString()) }
            }
            TextButton(onClick = { editingTime = "" }) { Text("添加发布时间") }
            EditorError("请至少添加一个发布时间".takeIf { times.isEmpty() })
            EditorError("该发布时间已存在".takeIf { duplicate })
            editingTime?.let { current ->
                TimeSelectionForm("发布时间", current.ifEmpty { "09:00" }, close = { editingTime = null }) {
                    updateTime(current.takeIf(String::isNotEmpty)?.let(LocalTime::parse), LocalTime.parse(it))
                    editingTime = null
                }
            }
        }) { dates, recurrence ->
        require(times.isNotEmpty()) { "请至少添加一个发布时间" }
        save(TodoPublicationRule(dates, recurrence, times))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ScheduleRuleForm(
    title: String,
    initialDates: LocalDateRange,
    existing: Recurrence?,
    close: () -> Unit,
    fieldsReady: Boolean = true,
    fields: @Composable () -> Unit,
    apply: (LocalDateRange, Recurrence) -> Unit,
) {
    val repeat = rememberRepeatDraft(existing)
    var from by rememberSaveable { mutableStateOf(initialDates.start.toString()) }
    var through by rememberSaveable { mutableStateOf(initialDates.endInclusive.toString()) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    var errorSection by rememberSaveable { mutableStateOf<String?>(null) }
    val scroll = rememberScrollState()

    val dates = dateRange(from, through)

    EditorForm(
        title = title,
        primaryLabel = stringResource(R.string.action_apply_rule),
        scroll = scroll,
        close = close,
        backLabel = stringResource(R.string.action_cancel),
        enabled = dates != null && fieldsReady,
        submit = submit@{
            if (dates == null) return@submit
            val recurrence = repeat.value ?: run {
                error = "请至少选择一周中的一天"
                errorSection = "recurrence"
                return@submit
            }
            try {
                apply(dates, recurrence)
            } catch (invalid: IllegalArgumentException) {
                error = invalid.message ?: "请检查时间设置"
                errorSection = "time"
            }
        },
    ) {
        EditorBlock(TimeKind.DATES.label) {
            DateRangeFields(from, { from = it }, through, { through = it })
            fields()
            EditorError(error.takeIf { errorSection == "time" })
        }
        EditorBlock(TimeKind.REPEAT.label) {
            RecurrenceEditor(repeat) { if (errorSection == "recurrence") error = null }
            EditorError(error.takeIf { errorSection == "recurrence" })
        }
    }
}

private fun weeklyRecurrence(days: Set<DayOfWeek>): Recurrence =
    Recurrence(listOf(RecurrenceConditionGroup(listOf(RecurrenceCondition.Include(DateSelector.DaysOfWeek(days))))))

internal fun replacePublicationTime(times: Set<LocalTime>, previous: LocalTime?, selected: LocalTime): Set<LocalTime>? =
    if (selected != previous && selected in times) null else (if (previous == null) times else times - previous) + selected

internal class RepeatDraft(
    patternState: androidx.compose.runtime.MutableState<RulePattern>,
    daysState: androidx.compose.runtime.MutableState<String>,
    advancedState: androidx.compose.runtime.MutableState<String?>,
) {
    var pattern by patternState
    var days by daysState
    var advancedJson by advancedState
    val advanced get() = advancedJson?.let { Json.decodeFromString<Recurrence>(it) }
    val value: Recurrence? get() = when (pattern) {
        RulePattern.DAILY -> Recurrence.Daily
        RulePattern.WEEKDAYS -> days.decodeWeekdays().takeIf { it.isNotEmpty() }?.let(::weeklyRecurrence)
        RulePattern.ADVANCED -> advanced
    }
}

@Composable
internal fun rememberRepeatDraft(existing: Recurrence?): RepeatDraft {
    val simple = (existing?.conditionGroups?.singleOrNull()?.conditions?.singleOrNull()
        as? RecurrenceCondition.Include)?.selector as? DateSelector.DaysOfWeek
    val pattern = rememberSaveable { mutableStateOf(when {
        existing == null || existing == Recurrence.Daily -> RulePattern.DAILY
        simple != null -> RulePattern.WEEKDAYS
        else -> RulePattern.ADVANCED
    }) }
    val days = rememberSaveable { mutableStateOf(simple?.days.orEmpty().encodeWeekdays()) }
    val advancedJson = rememberSaveable {
        mutableStateOf(existing?.takeIf { it != Recurrence.Daily && simple == null }?.let { Json.encodeToString(it) })
    }
    return RepeatDraft(pattern, days, advancedJson)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun RecurrenceEditor(draft: RepeatDraft, changed: () -> Unit = {}) = with(draft) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for (option in RulePattern.entries) {
            FilterChip(pattern == option, {
                if (option == RulePattern.ADVANCED && advancedJson == null) {
                    val weekdays = days.decodeWeekdays()
                    advancedJson = Json.encodeToString(
                        if (pattern == RulePattern.WEEKDAYS && weekdays.isNotEmpty()) weeklyRecurrence(weekdays)
                        else Recurrence.Daily,
                    )
                }
                pattern = option
                changed()
            }, label = { Text(option.label) })
        }
    }
    when (pattern) {
        RulePattern.DAILY -> Unit
        RulePattern.WEEKDAYS -> WeekdayPicker(days.decodeWeekdays()) {
            days = it.encodeWeekdays()
            changed()
        }
        RulePattern.ADVANCED -> AdvancedRecurrenceEditor(checkNotNull(advanced)) {
            advancedJson = Json.encodeToString(it)
            changed()
        }
    }
}
