package top.xiyang6666.lite_todo_list.android.ui.editor

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import kotlin.time.Duration.Companion.nanoseconds
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import top.xiyang6666.lite_todo_list.android.ui.components.TimeZoneField
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.json.Json
import top.xiyang6666.lite_todo_list.android.R
import top.xiyang6666.lite_todo_list.android.ui.agenda.NotePreview
import top.xiyang6666.lite_todo_list.android.agenda.Agenda
import top.xiyang6666.lite_todo_list.android.agenda.EventFilter
import top.xiyang6666.lite_todo_list.android.agenda.EventStatus
import top.xiyang6666.lite_todo_list.android.agenda.EventTiming
import top.xiyang6666.lite_todo_list.android.calendar.END_OF_DAY_TIME
import top.xiyang6666.lite_todo_list.android.ui.agenda.AgendaListBlock
import top.xiyang6666.lite_todo_list.android.ui.agenda.AgendaViewModel
import top.xiyang6666.lite_todo_list.android.ui.agenda.CategoryLabel
import top.xiyang6666.lite_todo_list.android.ui.agenda.CategoryPicker
import top.xiyang6666.lite_todo_list.android.ui.agenda.EmptyLine
import top.xiyang6666.lite_todo_list.android.ui.agenda.agendaItemMotion
import top.xiyang6666.lite_todo_list.android.ui.agenda.groupedAgendaRows
import top.xiyang6666.lite_todo_list.android.ui.components.ActionLabel
import top.xiyang6666.lite_todo_list.android.ui.components.ConfirmDiscard
import top.xiyang6666.lite_todo_list.android.ui.components.EditorBlock
import top.xiyang6666.lite_todo_list.android.ui.components.EditorError
import top.xiyang6666.lite_todo_list.android.ui.components.EditorForm
import top.xiyang6666.lite_todo_list.android.ui.components.EditorSave
import top.xiyang6666.lite_todo_list.android.ui.components.FieldVisibility
import top.xiyang6666.lite_todo_list.android.ui.components.MenuAction
import top.xiyang6666.lite_todo_list.android.ui.components.MoreMenu
import top.xiyang6666.lite_todo_list.android.ui.components.RuleCard
import top.xiyang6666.lite_todo_list.android.ui.components.shortLabel
import top.xiyang6666.lite_todo_list.core.model.*
import top.xiyang6666.lite_todo_list.core.model.DayTimeSlot
import top.xiyang6666.lite_todo_list.core.model.Event
import top.xiyang6666.lite_todo_list.core.model.EventDaySchedule
import top.xiyang6666.lite_todo_list.core.model.EventRule
import top.xiyang6666.lite_todo_list.core.record.EventResolver
import top.xiyang6666.lite_todo_list.core.record.ResolvedEvent
import top.xiyang6666.lite_todo_list.core.record.ResolvedEventRule
import top.xiyang6666.lite_todo_list.core.record.SharedTimeSlot

private fun EventTiming.summary(agenda: Agenda): String {
    if (status == EventStatus.ENDED && time == null) return "全部场次已取消"
    val local = time?.toLocalDateTime(agenda.zone) ?: return "请检查共享时间或重复条件"
    val date = allDay ?: local.date
    val day = if (date == agenda.today) "今天" else date.shortLabel()
    val whenText = if (allDay != null) "$day 全天" else "$day ${local.time.shortLabel()}"
    return when (status) {
        EventStatus.UPCOMING -> "下次 $whenText"
        EventStatus.ACTIVE -> if (allDay != null) "今天全天" else "$whenText 结束"
        EventStatus.ENDED -> if (allDay != null) "最后一次 $whenText" else "最后一次于 $whenText 结束"
        EventStatus.INVALID -> error("Invalid events have no time")
    }
}

internal fun LazyListScope.eventsPage(agenda: Agenda, filter: EventFilter, open: (String, String?) -> Unit) {
    val entries = agenda.scheduledEvents.filter { filter.matches(it.timing.status) }
    if (entries.isEmpty()) item(key = "empty") {
        AgendaListBlock(agendaItemMotion()) {
            EmptyLine(if (agenda.eventDefinitions.isEmpty()) stringResource(R.string.empty_events) else "没有符合当前筛选条件的事件")
        }
    }
    groupedAgendaRows(entries, key = { it.entry.meta.id.toString() }) { row ->
        val event = row.entry.item
        val id = row.entry.meta.id.toString()
        val status = row.timing.status
        val colors = MaterialTheme.colorScheme
        val accent = when (status) {
            EventStatus.ACTIVE -> colors.primary
            EventStatus.INVALID -> colors.error
            EventStatus.UPCOMING, EventStatus.ENDED -> colors.onSurfaceVariant
        }
        ListItem(
            colors = ListItemDefaults.colors(containerColor = Color.Transparent,
                headlineColor = if (status == EventStatus.ENDED) colors.onSurfaceVariant else colors.onSurface),
            modifier = Modifier.clickable { open("eventDetail", id) },
            overlineContent = { Text("${status.label} · ${row.timing.summary(agenda)}", color = accent) },
            supportingContent = {
                Column {
                    val rule = event.rules.singleOrNull()
                    Text(when {
                        rule == null -> "共 ${event.rules.size} 条事件规则"
                        agenda.resolver.resolve(rule) == null -> "共享时间不可用"
                        else -> rule.heading(agenda.resolver) + " · " + rule.timeSummary(agenda.resolver)
                    }, maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                    NotePreview(event.description)
                }
            },
            trailingContent = { EventMenu(id, open) },
        ) { Column { Text(event.title); CategoryLabel(event.categoryId) } }
    }
}

@Composable
internal fun EventMenu(id: String, open: (String, String?) -> Unit) {
    MoreMenu { close ->
        MenuAction(stringResource(R.string.action_edit), close, icon = R.drawable.ic_edit) { open("event", id) }
        MenuAction("复制", close, icon = R.drawable.ic_content_copy) { open("copy:event", id) }
        MenuAction(stringResource(R.string.action_delete), close, destructive = true, icon = R.drawable.ic_delete_outline) { open("deleteEvent", id) }
    }
}

@Composable
internal fun EventEditor(
    agenda: Agenda,
    actions: AgendaViewModel,
    event: Event?,
    duplicating: Boolean,
    saveState: EditorSave,
    category: CategoryPicker,
    close: () -> Unit,
    save: (Event) -> Unit,
) {
    var title by rememberSaveable { mutableStateOf(event?.title.orEmpty()) }
    var description by rememberSaveable { mutableStateOf(event?.description.orEmpty()) }
    var zone by rememberSaveable { mutableStateOf(event?.zoneId ?: agenda.zone.id) }
    var rulesJson by rememberSaveable { mutableStateOf(Json.encodeToString(event?.rules.orEmpty())) }
    val rules = remember(rulesJson) { Json.decodeFromString<List<EventRule>>(rulesJson) }
    val initial = remember(event) { PatchDraft(event) }
    var patchesJson by rememberSaveable { mutableStateOf(Json.encodeToString(initial)) }
    var editing by rememberSaveable { mutableStateOf<Int?>(null) }
    var errorField by rememberSaveable { mutableStateOf<String?>(null) }
    var discard by rememberSaveable { mutableStateOf(false) }
    val scroll = rememberScrollState()
    var copying by rememberSaveable { mutableStateOf(false) }
    var seed by rememberSaveable { mutableStateOf<String?>(null) }
    fun duplicate(rule: EventRule) {
        seed = Json.encodeToString(rule)
        editing = rules.size
        copying = false
    }
    if (copying) {
        CopyRulePicker(agenda, { copying = false }, ::duplicate)
        return
    }
    val index = editing
    if (index != null) {
        val ruleZone = TimeZone.of(zone)
        val ruleAgenda = agenda.copy(zone = ruleZone, today = agenda.now.toLocalDateTime(ruleZone).date)
        EventRuleEditor(ruleAgenda, actions, rules.getOrNull(index) ?: seed?.let { Json.decodeFromString<EventRule>(it) },
            index == rules.size, { editing = null; seed = null }) { rule ->
            val updated = rules.toMutableList()
            if (index == updated.size) updated.add(rule) else updated[index] = rule
            rulesJson = Json.encodeToString(updated)
            errorField = null
            editing = null
            seed = null
        }
        return
    }

    val patches = remember(patchesJson) { Json.decodeFromString<PatchDraft>(patchesJson) }
    val timed = rules.any { it.daySchedule is EventDaySchedule.TimeSlots } || patches.additions.any { it.slot != null }
    val zoneId = if (timed) runCatching { TimeZone.of(zone.trim()).id }.getOrNull()
        else event?.zoneId ?: agenda.zone.id
    val source = remember(zoneId, rules, patches, agenda.resolver) {
        ResolvedEvent(zoneId, rules.mapNotNull { agenda.resolver.resolve(it) }, patches.exclusions, patches.additions, agenda.resolver)
    }
    val ready = rules.isNotEmpty() && source.rules.size == rules.size && zoneId != null
    var confirming by rememberSaveable { mutableStateOf(false) }
    fun commit() = save(Event(title.trim(), description.trim(), rules, if (timed) zoneId else event?.zoneId,
        category.id, patches.exclusions, patches.additions))
    val newlyInactive = remember(source, event, agenda.resolver) {
        source.inactivePatches() - event?.let { agenda.resolver.resolve(it).inactivePatches() }.orEmpty()
    }
    if (confirming) {
        AlertDialog(onDismissRequest = { confirming = false }, title = { Text("例外事件有变化") },
            text = { Text("本次修改将使 ${newlyInactive.size} 条例外失效或与规则重合。记录会保留，规则再次变化时可能生效。") },
            confirmButton = { TextButton({ confirming = false; commit() }) { Text("继续保存") } },
            dismissButton = { TextButton({ confirming = false }) { Text("返回检查") } })
    }
    val dirty = patches != initial || category.dirty || title != event?.title.orEmpty() || description != event?.description.orEmpty() ||
        zone != (event?.zoneId ?: agenda.zone.id) || rules != event?.rules.orEmpty()
    EditorForm(
        title = if (duplicating) "复制事件" else if (event == null) stringResource(R.string.create_event) else "编辑事件",
        primaryLabel = "保存事件",
        scroll = scroll,
        close = { if (dirty) discard = true else close() },
        saveState = saveState,
        submit = {
            errorField = when {
                title.isBlank() -> "title"
                rules.isEmpty() -> "rules"
                timed && zoneId == null -> "zone"
                else -> null
            }
            if (errorField == null) {
                if (newlyInactive.isNotEmpty() && ready) confirming = true else commit()
            }
        },
    ) {
        EditorBlock(stringResource(R.string.basic_info)) {
            OutlinedTextField(title, { title = it; if (errorField == "title") errorField = null },
                Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.title)) }, singleLine = true, isError = errorField == "title")
            EditorError(stringResource(R.string.title_required).takeIf { errorField == "title" })
            OutlinedTextField(description, { description = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.description)) })
            category.Field()
        }
        EditorBlock(stringResource(R.string.event_rule)) {
            FieldVisibility(timed) {
                TimeZoneField(zone, agenda.zone, agenda.now) {
                    zone = it
                    if (errorField == "zone") errorField = null
                }
                EditorError(stringResource(R.string.invalid_zone).takeIf { errorField == "zone" })
            }
            rules.forEachIndexed { ruleIndex, rule ->
                val resolved = agenda.resolver.resolve(rule)
                    ?.takeUnless { it is ResolvedEventRule.Recurring && it.dateRange.isEmpty() }
                RuleCard(stringResource(R.string.event_rule), edit = { editing = ruleIndex }, duplicate = resolved?.let { { duplicate(it.literal()) } }, remove = {
                    rulesJson = Json.encodeToString(rules.filterIndexed { i, _ -> i != ruleIndex })
                    errorField = null
                }) { EventRuleSummary(rule, agenda.resolver) }
            }
            FlowRow {
                TextButton(onClick = { editing = rules.size }) { ActionLabel(R.drawable.ic_add, stringResource(R.string.add_event_rule)) }
                if (agenda.eventDefinitions.isNotEmpty()) {
                    TextButton({ copying = true }) { ActionLabel(R.drawable.ic_content_copy, stringResource(R.string.rule_copy_from)) }
                }
            }
            EditorError("请至少添加一条事件规则".takeIf { errorField == "rules" })
        }
        PatchEditor(agenda, source, patches, ready) {
            if (!timed && it.additions.any { patch -> patch.slot != null }) zone = checkNotNull(zoneId)
            patchesJson = Json.encodeToString(it)
        }
    }
    ConfirmDiscard(discard, { discard = false }, close)
}


internal val EventRule.typeLabel get() = when (this) {
    is EventRule.Once -> R.string.rule_once
    is EventRule.Recurring -> R.string.rule_recurring
}

@Composable
private fun EventRule.heading(resolver: EventResolver) =
    stringResource(R.string.rule_summary, stringResource(typeLabel), dateSummary(resolver))

@Composable
internal fun EventRuleSummary(rule: EventRule, resolver: EventResolver, showConditions: Boolean = false) {
    val recurring = rule as? EventRule.Recurring
    val missingDates = recurring != null && resolver.dates(recurring.dateRange) == null
    Text(rule.heading(resolver), color = if (missingDates) MaterialTheme.colorScheme.error else Color.Unspecified)
    if (recurring != null) LinkedFieldLabel(recurring.dateRange, resolver, TimeKind.DATES)
    when (val schedule = rule.daySchedule) {
        EventDaySchedule.AllDay -> Text(stringResource(R.string.rule_all_day), style = MaterialTheme.typography.bodyMedium)
        is EventDaySchedule.TimeSlots -> schedule.slots.forEach { field ->
            Text(field.slotSummary(resolver), style = MaterialTheme.typography.bodyMedium,
                color = if (resolver.slot(field) == null) MaterialTheme.colorScheme.error else Color.Unspecified)
        }
    }
    if (rule is EventRule.Recurring) {
        val recurrence = resolver.recurrence(rule.recurrence)
        if (recurrence == null) EditorError("重复规则不可用")
        else {
            RecurrenceSummary(recurrence, showConditions)
            if (showConditions) IntervalHint(recurrence, resolver.baseDates(rule.dateRange)?.start)
        }
        LinkedFieldLabel(rule.recurrence, resolver, TimeKind.REPEAT)
    }
    if (resolver.resolve(rule) == null) EditorError(stringResource(R.string.rule_unavailable))
}

@Composable
internal fun IntervalHint(recurrence: Recurrence?, start: LocalDate?) {
    if (start != null && recurrence?.conditionGroups?.any { group ->
            group.conditions.any { it.selector is DateSelector.Every }
        } == true) {
        Text("间隔重复从规则开始日期 ${start.shortLabel()} 起算。", style = MaterialTheme.typography.bodySmall)
    }
}

internal fun EventRule.dateSummary(resolver: EventResolver): String = when (this) {
    is EventRule.Once -> date.shortLabel()
    is EventRule.Recurring -> resolver.dates(dateRange)?.shortLabel() ?: "日期范围不可用"
}

internal fun DayTimeSlot.slotLabel(): String = "$start–${endLabel()}"

internal fun FieldValue<DayTimeSlot>.slotSummary(resolver: EventResolver): String = when (this) {
    is FieldValue.Literal -> value.slotLabel()
    is FieldValue.Reference -> (resolver.library[id] as? SharedTimeSlot)?.let {
        "${it.value.slotLabel()} · 关联 ${it.linkedName()}"
    } ?: "关联时段不可用"
}

internal fun EventRule.timeSummary(resolver: EventResolver): String = when (val schedule = daySchedule) {
    EventDaySchedule.AllDay -> "全天"
    is EventDaySchedule.TimeSlots -> schedule.slots.joinToString("、") { it.slotSummary(resolver) }
}

private const val DAY_NANOS = 86_400_000_000_000L

internal fun eventTimeSlot(start: String, end: String): DayTimeSlot {
    val first = parseTime(start)
    val last = if (end.trim() == END_OF_DAY_TIME) DAY_NANOS else parseTime(end).toNanosecondOfDay()
    val duration = last - first.toNanosecondOfDay()
    require(duration > 0) { "结束时间必须晚于开始时间" }
    return DayTimeSlot(first, duration.nanoseconds)
}

private fun parseTime(text: String): LocalTime = runCatching { LocalTime.parse(text.trim()) }.getOrElse {
    throw IllegalArgumentException("请输入有效的时间，例如 09:00")
}

internal fun DayTimeSlot.endLabel(): String {
    val end = start.toNanosecondOfDay() + duration.inWholeNanoseconds
    return if (end == DAY_NANOS) END_OF_DAY_TIME else LocalTime.fromNanosecondOfDay(end).toString()
}
