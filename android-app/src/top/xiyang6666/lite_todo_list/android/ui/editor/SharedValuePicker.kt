package top.xiyang6666.lite_todo_list.android.ui.editor

import androidx.compose.ui.res.stringResource
import top.xiyang6666.lite_todo_list.android.R
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import kotlinx.datetime.LocalDate
import kotlinx.serialization.json.Json
import top.xiyang6666.lite_todo_list.android.agenda.Agenda
import top.xiyang6666.lite_todo_list.android.ui.components.*
import top.xiyang6666.lite_todo_list.core.model.*
import top.xiyang6666.lite_todo_list.core.record.ResolvedEventRule
import top.xiyang6666.lite_todo_list.core.record.SharedDateRange
import top.xiyang6666.lite_todo_list.core.record.SharedRecurrence
import top.xiyang6666.lite_todo_list.core.record.SharedTime
import top.xiyang6666.lite_todo_list.core.record.SharedTimeSlot
import kotlin.uuid.Uuid


internal enum class TimeKind(val label: String) { DATES("日期范围"), REPEAT("重复规则"), SLOT("时段") }

internal val SharedTime.kind get() = when (this) {
    is SharedDateRange -> TimeKind.DATES
    is SharedRecurrence -> TimeKind.REPEAT
    is SharedTimeSlot -> TimeKind.SLOT
}

internal fun SharedTime.linkedName(): String = name + if (archived) "（已归档）" else ""

@Composable
internal fun TimeSummary(time: SharedTime) {
    when (time) {
        is SharedDateRange -> Text(time.value.shortLabel())
        is SharedTimeSlot -> Text(time.value.slotLabel(), style = MaterialTheme.typography.bodyLarge)
        is SharedRecurrence -> RecurrenceSummary(time.value, true)
    }
}

internal data class TimeChoice(val id: Uuid?, val time: SharedTime)

internal fun List<TimeChoice>.matchingIndices(query: String): List<Int> {
    val search = query.trim()
    return indices.filter { this[it].time.name.contains(search, ignoreCase = true) }
}

internal fun IntArray.toggleChoice(index: Int, multiple: Boolean): IntArray = when {
    index in this -> filterNot { it == index }.toIntArray()
    multiple -> this + index
    else -> intArrayOf(index)
}

internal enum class TimeSource { LIBRARY, EVENTS, TEMPLATES }

internal fun Agenda.choices(kind: TimeKind, source: TimeSource): List<TimeChoice> = buildList {
    if (source == TimeSource.LIBRARY) {
        for ((id, time) in resolver.library) {
            if (!time.archived && time.kind == kind) add(TimeChoice(id, time))
        }
    } else if (source == TimeSource.TEMPLATES) {
        for (entry in templates) {
            val template = entry.item.current ?: continue
            template.rules.forEachIndexed { i, rule ->
                val name = "${template.title} · 发布规则 ${i + 1}"
                when (kind) {
                    TimeKind.DATES -> resolver.dates(rule.dateRange)?.takeUnless { it.isEmpty() }?.let { add(TimeChoice(null, SharedDateRange(name, it))) }
                    TimeKind.REPEAT -> resolver.recurrence(rule.recurrence)?.let { add(TimeChoice(null, SharedRecurrence(name, it))) }
                    TimeKind.SLOT -> Unit
                }
            }
        }
    } else {
        for (entry in eventDefinitions) entry.item.rules.forEachIndexed { i, rule ->
            val name = "${entry.item.title} · 事件规则 ${i + 1}"
            when (kind) {
                TimeKind.DATES -> if (rule is EventRule.Recurring) resolver.dates(rule.dateRange)?.takeUnless { it.isEmpty() }?.let { add(TimeChoice(null, SharedDateRange(name, it))) }
                TimeKind.REPEAT -> if (rule is EventRule.Recurring) resolver.recurrence(rule.recurrence)?.let { add(TimeChoice(null, SharedRecurrence(name, it))) }
                TimeKind.SLOT -> (rule.daySchedule as? EventDaySchedule.TimeSlots)?.slots?.forEach { field ->
                    resolver.slot(field)?.let { add(TimeChoice(null, SharedTimeSlot(name, it))) }
                }
            }
        }
    }
}.sortedBy { it.time.name }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SharedValuePicker(
    agenda: Agenda, kind: TimeKind, multiple: Boolean, close: () -> Unit,
    apply: (List<TimeChoice>) -> Unit,
) {
    var source by rememberSaveable { mutableStateOf(TimeSource.LIBRARY) }
    val library = source == TimeSource.LIBRARY
    var query by rememberSaveable { mutableStateOf("") }
    val choices = remember(agenda, source, kind) { agenda.choices(kind, source) }
    val visible = remember(choices, query) { choices.matchingIndices(query) }
    var selection by key(source, choices) { rememberSaveable { mutableStateOf(intArrayOf()) } }
    val selected = selection.map(choices::get)
    ModalBottomSheet(onDismissRequest = close, sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(.85f).padding(horizontal = 16.dp).imePadding()) {
            LazyColumn(Modifier.weight(1f)) {
                item(key = "search") {
                    val count = if (multiple && selected.isNotEmpty()) " · 已选 ${selected.size} 项" else ""
                    Text("选择${kind.label}$count", style = MaterialTheme.typography.titleLarge)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(library, { source = TimeSource.LIBRARY }, label = { Text(stringResource(R.string.shared_time_library)) })
                        FilterChip(source == TimeSource.EVENTS, { source = TimeSource.EVENTS }, label = { Text("已有事件") })
                        if (kind != TimeKind.SLOT) FilterChip(source == TimeSource.TEMPLATES,
                            { source = TimeSource.TEMPLATES }, label = { Text("已有模板") })
                    }
                    OutlinedTextField(query, {
                        query = it
                        if (!multiple && selected.singleOrNull()?.time?.name?.contains(it.trim(), ignoreCase = true) == false) {
                            selection = intArrayOf()
                        }
                    }, Modifier.fillMaxWidth(), singleLine = true,
                        label = { Text(if (library) stringResource(R.string.search_shared_time) else if (source == TimeSource.TEMPLATES) "搜索模板" else "搜索事件") })
                    Text(stringResource(R.string.copy_hint), style = MaterialTheme.typography.bodySmall)
                    if (library) Text(stringResource(R.string.link_hint), style = MaterialTheme.typography.bodySmall)
                }
                if (visible.isEmpty()) item {
                    Text(if (choices.isEmpty() && query.isBlank()) "暂无可用的${kind.label}" else "没有匹配的${kind.label}", Modifier.padding(16.dp))
                }
                items(visible, key = { it }) { i ->
                    val time = choices[i].time
                    ListItem(
                        modifier = Modifier.toggleable(
                            value = i in selection,
                            role = if (multiple) Role.Checkbox else Role.RadioButton,
                            onValueChange = { selection = selection.toggleChoice(i, multiple) },
                        ),
                        supportingContent = { TimeSummary(time) },
                        leadingContent = {
                            if (multiple) Checkbox(i in selection, null) else RadioButton(i in selection, null)
                        },
                    ) { Text(time.name) }
                }
            }
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton(close) { Text(stringResource(R.string.action_cancel)) }
                TextButton({ apply(selected.map { it.copy(id = null) }) }, enabled = selected.isNotEmpty()) { ActionLabel(R.drawable.ic_content_copy, "复制使用") }
                if (library) Button({ apply(selected) }, enabled = selected.isNotEmpty()) { ActionLabel(R.drawable.ic_link, "关联使用") }
            }
        }
    }
}

internal fun EventRule.copySelection(today: LocalDate, dates: Boolean, slots: Boolean, repeat: Boolean): EventRule? {
    if (!dates && !slots && !(this is EventRule.Recurring && repeat)) return null
    val schedule = if (slots) daySchedule else EventDaySchedule.AllDay
    return when (this) {
        is EventRule.Once -> copy(date = if (dates) date else today, daySchedule = schedule)
        is EventRule.Recurring -> copy(
            dateRange = if (dates) dateRange else FieldValue.Literal(today..today),
            daySchedule = schedule,
            recurrence = if (repeat) recurrence else FieldValue.Literal(Recurrence.Daily),
            intervalAnchor = intervalAnchor.takeIf { dates && repeat },
        )
    }
}

@Composable
internal fun CopyRulePicker(agenda: Agenda, close: () -> Unit, copy: (EventRule) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    val rule = selected?.let { Json.decodeFromString<EventRule>(it) }
    var dates by rememberSaveable { mutableStateOf(true) }
    var repeat by rememberSaveable { mutableStateOf(true) }
    var slots by rememberSaveable { mutableStateOf(true) }
    val selection = rule?.copySelection(agenda.today, dates, slots, repeat)
    EditorForm(stringResource(R.string.rule_copy_from), stringResource(R.string.rule_copy_edit), rememberScrollState(), close,
        enabled = selection != null, submit = { selection?.let(copy) }) {
        if (rule == null) {
            OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), label = { Text("搜索事件") }, singleLine = true)
            val matches = agenda.eventDefinitions.filter { it.item.title.contains(query.trim(), true) }
            if (matches.isEmpty()) Text("没有匹配的事件")
            for (entry in matches) {
                EditorBlock(entry.item.title) {
                    entry.item.rules.forEachIndexed { index, source ->
                        val value = agenda.resolver.resolve(source)?.takeUnless { it is ResolvedEventRule.Recurring && it.dateRange.isEmpty() }
                        OutlinedCard(onClick = { selected = Json.encodeToString<EventRule>(value!!.literal()) },
                            enabled = value != null, modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(12.dp)) {
                                Text("事件规则 ${index + 1}")
                                EventRuleSummary(source, agenda.resolver, true)
                            }
                        }
                    }
                }
            }
        } else {
            EditorBlock("选择要复制的规则内容") {
                CheckRow(if (rule is EventRule.Once) stringResource(R.string.rule_date) else TimeKind.DATES.label, dates) { dates = it }
                Text(rule.dateSummary(agenda.resolver))
                CheckRow(TimeKind.SLOT.label, slots) { slots = it }
                Text(rule.timeSummary(agenda.resolver))
                if (rule is EventRule.Recurring) {
                    CheckRow(TimeKind.REPEAT.label, repeat) { repeat = it }
                    RecurrenceSummary(agenda.resolver.recurrence(rule.recurrence)!!, true)
                }
                TextButton({
                    selected = null
                    dates = true
                    slots = true
                    repeat = true
                }) { Text("重新选择事件规则") }
            }
        }
    }
}

@Composable
internal fun CheckRow(label: String, checked: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().toggleable(checked, role = Role.Checkbox, onValueChange = change),
        verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked, null, Modifier.padding(12.dp))
        Text(label)
    }
}
