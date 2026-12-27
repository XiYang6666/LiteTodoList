package top.xiyang6666.lite_todo_list.android.ui.editor

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import kotlin.time.Clock
import kotlin.time.Instant
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateRange
import kotlinx.datetime.LocalTime
import top.xiyang6666.lite_todo_list.android.ui.components.TimeZoneField
import kotlinx.datetime.toLocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.plus
import kotlinx.serialization.json.Json
import top.xiyang6666.lite_todo_list.android.R
import top.xiyang6666.lite_todo_list.android.agenda.Agenda
import top.xiyang6666.lite_todo_list.android.agenda.lastTemplate
import top.xiyang6666.lite_todo_list.android.ui.agenda.AgendaViewModel
import top.xiyang6666.lite_todo_list.android.ui.agenda.CategoryPicker
import top.xiyang6666.lite_todo_list.android.ui.components.ActionLabel
import top.xiyang6666.lite_todo_list.android.ui.components.ConfirmDiscard
import top.xiyang6666.lite_todo_list.android.ui.components.EditorBlock
import top.xiyang6666.lite_todo_list.android.ui.components.EditorError
import top.xiyang6666.lite_todo_list.android.ui.components.EditorForm
import top.xiyang6666.lite_todo_list.android.ui.components.EditorSave
import top.xiyang6666.lite_todo_list.android.ui.components.MenuAction
import top.xiyang6666.lite_todo_list.android.ui.components.MoreMenu
import top.xiyang6666.lite_todo_list.android.ui.components.RuleCard
import top.xiyang6666.lite_todo_list.android.ui.components.PickerButton
import top.xiyang6666.lite_todo_list.android.ui.components.TimePickerPanel
import top.xiyang6666.lite_todo_list.android.ui.components.rememberPicker
import top.xiyang6666.lite_todo_list.android.ui.components.shortLabel
import top.xiyang6666.lite_todo_list.core.model.Recurrence
import top.xiyang6666.lite_todo_list.core.model.TodoPublicationRule
import top.xiyang6666.lite_todo_list.core.model.TodoTemplate
import top.xiyang6666.lite_todo_list.core.model.TodoTemplateHistory
import top.xiyang6666.lite_todo_list.core.record.SharedTimeResolver

@Composable
internal fun TemplateEditor(
    agenda: Agenda,
    actions: AgendaViewModel,
    history: TodoTemplateHistory?,
    copying: Boolean,
    saveState: EditorSave,
    category: CategoryPicker,
    close: () -> Unit,
    save: (TodoTemplate) -> Unit,
) {
    val deviceZone = agenda.zone
    val template = history?.lastTemplate
    var title by rememberSaveable { mutableStateOf(template?.title.orEmpty()) }
    var description by rememberSaveable { mutableStateOf(template?.description.orEmpty()) }
    var zone by rememberSaveable { mutableStateOf(template?.zoneId ?: deviceZone.id) }
    val initialDeadline = remember(template) { DeadlineDraft.from(template?.deadlineRule) }
    var deadlineDraft by rememberSaveable(stateSaver = deadlineDraftSaver) { mutableStateOf(initialDeadline) }
    var rulesJson by rememberSaveable { mutableStateOf(Json.encodeToString(template?.rules.orEmpty())) }
    val rules = remember(rulesJson) { Json.decodeFromString<List<TodoPublicationRule>>(rulesJson) }
    var seed by rememberSaveable { mutableStateOf<String?>(null) }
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
        val ruleZone = TimeZone.of(zone)
        val ruleAgenda = agenda.copy(zone = ruleZone, today = agenda.now.toLocalDateTime(ruleZone).date)
        PublicationRuleEditor(ruleAgenda, actions, rules.getOrNull(index) ?: seed?.let { Json.decodeFromString<TodoPublicationRule>(it) }, { editing = null; seed = null }) { rule ->
            val updated = rules.toMutableList()
            if (index == updated.size) updated.add(rule) else updated[index] = rule
            rulesJson = Json.encodeToString(updated)
            if (errorField in listOf("rules", "links")) errorField = null
            editing = null
            seed = null
        }
        return
    }

    val dirty = category.dirty || title != template?.title.orEmpty() || description != template?.description.orEmpty() ||
        zone != (template?.zoneId ?: deviceZone.id) || deadlineDraft != initialDeadline || rules != template?.rules.orEmpty()
    EditorForm(
        title = if (copying) "复制待办模板" else if (template == null) stringResource(R.string.create_template) else "编辑待办模板",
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
            val draft = agenda.resolver.snapshot(TodoTemplate(title.trim(), description.trim(), rules, checkNotNull(zoneId), deadline, category.id))
            if (draft == null) {
                errorField = "links"
                return@submit
            }
            val now = Clock.System.now()
            previewStart = if (copying) now.toString() else maxOf(now, history?.revisions?.last()?.effectiveAt ?: now).toString()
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
            TimeZoneField(zone, agenda.zone, agenda.now) {
                zone = it
                if (errorField == "zone") errorField = null
            }
            EditorError(stringResource(R.string.invalid_zone).takeIf { errorField == "zone" })
            rules.forEachIndexed { ruleIndex, rule ->
                RuleCard(stringResource(R.string.publication_rule), edit = { editing = ruleIndex }, duplicate = agenda.resolver.snapshot(rule)?.takeUnless { it.dates.isEmpty() }?.let { resolved -> {
                    seed = Json.encodeToString(resolved.literal())
                    editing = rules.size
                } }, remove = {
                    errorField = null
                    rulesJson = Json.encodeToString(rules.filterIndexed { i, _ -> i != ruleIndex })
                }) { PublicationRuleSummary(rule, resolver = agenda.resolver) }
            }
            TextButton(onClick = { editing = rules.size }) { ActionLabel(R.drawable.ic_add, "添加发布规则") }
            EditorError("共享时间不可用，请更换关联".takeIf { errorField == "links" })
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

internal data class PublicationValues(val dates: LocalDateRange?, val repeat: Recurrence?, val anchor: LocalDate?)

internal fun TodoPublicationRule.displayValues(resolver: SharedTimeResolver?, useSnapshot: Boolean): PublicationValues =
    if (useSnapshot || resolver == null) PublicationValues(dates, repeat, anchor)
    else PublicationValues(resolver.dates(dateRange), resolver.recurrence(recurrence), intervalAnchor ?: resolver.baseDates(dateRange)?.start)

@Composable
internal fun PublicationRuleSummary(
    rule: TodoPublicationRule,
    showConditions: Boolean = false,
    resolver: SharedTimeResolver? = null,
    useSnapshot: Boolean = false,
) {
    // Historical values and their interval anchor are frozen. Link labels always use the current library.
    val values = rule.displayValues(resolver, useSnapshot)
    val dates = values.dates
    val repeat = values.repeat
    if (dates != null) Text(dates.shortLabel()) else EditorError("日期范围不可用")
    LinkedFieldLabel(rule.dateRange, resolver, TimeKind.DATES)
    Text(rule.times.sorted().joinToString("、"), style = MaterialTheme.typography.bodyMedium)
    if (repeat == null) EditorError("重复规则不可用") else {
        RecurrenceSummary(repeat, showConditions)
        if (showConditions) IntervalHint(repeat, values.anchor)
    }
    LinkedFieldLabel(rule.recurrence, resolver, TimeKind.REPEAT)
}

@Composable
private fun PublicationRuleEditor(
    agenda: Agenda, actions: AgendaViewModel,
    rule: TodoPublicationRule?,
    close: () -> Unit,
    save: (TodoPublicationRule) -> Unit,
) {
    var encodedTimes by rememberSaveable { mutableStateOf(rule?.times?.sorted()?.joinToString(",") ?: "09:00") }
    val times = remember(encodedTimes) {
        encodedTimes.split(',').filter(String::isNotEmpty).map(LocalTime::parse).toSet()
    }
    fun duplicateError(previous: LocalTime?, value: String): String? {
        val selected = LocalTime.parse(value)
        return "该发布时间已存在".takeIf { previous != selected && selected in times }
    }
    fun updateTime(previous: LocalTime?, selected: LocalTime) {
        val updated = replacePublicationTime(times, previous, selected)
        if (updated != null) encodedTimes = updated.joinToString(",")
    }
    val dates = rule?.let { agenda.resolver.dates(it.dateRange) } ?: agenda.today..agenda.today.plus(1, DateTimeUnit.YEAR)
    ScheduleRuleForm(
        agenda, actions, stringResource(R.string.publication_rule),
        RuleDatesDraft(true, null, dates.start.toString(), dates.endInclusive.toString(), rule?.intervalAnchor),
        rule?.dateRange, rule?.recurrence, close,
        onRecurring = { range, repeat, anchor ->
            save(TodoPublicationRule(range, repeat, times.sorted().toSet(), intervalAnchor = anchor))
        },
    ) {
        EditorBlock("发布时间") {
            // Keep the active wheel in place while its time changes.
            for ((index, time) in times.withIndex()) key(times.size, index) {
                val menu: @Composable () -> Unit = {
                    MoreMenu("管理发布时间 $time") { closeMenu ->
                        MenuAction("移除发布时间", closeMenu, destructive = true, icon = R.drawable.ic_delete_outline) {
                            encodedTimes = (times - time).joinToString(",")
                        }
                    }
                }
                TimeEntryCard {
                    val picker = rememberPicker()
                    TimeEntryHeader(menu.takeIf { times.size > 1 }) {
                        PickerButton("发布时间", time.toString(), picker)
                    }
                    TimePickerPanel(picker, "发布时间", time.toString(), errorFor = { duplicateError(time, it) }) {
                        updateTime(time, LocalTime.parse(it))
                    }
                }
            }
            val adding = rememberPicker()
            TextButton(onClick = adding::toggle) { ActionLabel(R.drawable.ic_add, "添加发布时间") }
            TimePickerPanel(adding, "发布时间", "09:00", adding = true, errorFor = { duplicateError(null, it) }) {
                updateTime(null, LocalTime.parse(it))
            }
        }
    }
}

internal fun replacePublicationTime(times: Set<LocalTime>, previous: LocalTime?, selected: LocalTime): Set<LocalTime>? =
    when {
        selected != previous && selected in times -> null
        previous == null -> times + selected
        else -> times.mapTo(linkedSetOf()) { if (it == previous) selected else it }
    }
