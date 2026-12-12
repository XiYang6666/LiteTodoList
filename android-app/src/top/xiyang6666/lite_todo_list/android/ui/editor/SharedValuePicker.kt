package top.xiyang6666.lite_todo_list.android.ui.editor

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
import kotlinx.serialization.json.Json
import top.xiyang6666.lite_todo_list.android.agenda.Agenda
import top.xiyang6666.lite_todo_list.android.ui.components.*
import top.xiyang6666.lite_todo_list.core.model.*
import top.xiyang6666.lite_todo_list.core.sync.*
import kotlin.uuid.Uuid


internal enum class TimeKind(val label: String) { DATES("日期范围"), REPEAT("重复规则"), SLOT("时段") }

internal val SharedTime.kind get() = when (this) {
    is SharedDateRange -> TimeKind.DATES
    is SharedRecurrence -> TimeKind.REPEAT
    is SharedTimeSlot -> TimeKind.SLOT
}

@Composable
internal fun TimeSummary(time: SharedTime) {
    when (time) {
        is SharedDateRange -> Text("${time.value.start} 至 ${time.value.endInclusive}")
        is SharedTimeSlot -> Text("${time.value.start} – ${time.value.endLabel()}")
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

internal fun Agenda.choices(kind: TimeKind, library: Boolean): List<TimeChoice> = buildList {
    if (library) {
        for ((id, time) in resolver.library) {
            if (!time.archived && time.kind == kind) add(TimeChoice(id, time))
        }
    } else {
        for (entry in eventDefinitions) entry.item.rules.forEachIndexed { i, rule ->
            val name = "${entry.item.title} · 规则 ${i + 1}"
            when (kind) {
                TimeKind.DATES -> resolver.dates(rule.dateRange)?.let { add(TimeChoice(null, SharedDateRange(name, it))) }
                TimeKind.REPEAT -> resolver.recurrence(rule.recurrence)?.let { add(TimeChoice(null, SharedRecurrence(name, it))) }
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
    var library by rememberSaveable { mutableStateOf(true) }
    var query by rememberSaveable { mutableStateOf("") }
    val choices = remember(agenda, library, kind) { agenda.choices(kind, library) }
    val visible = remember(choices, query) { choices.matchingIndices(query) }
    var selection by key(library, choices) { rememberSaveable { mutableStateOf(intArrayOf()) } }
    val selected = selection.map(choices::get)
    ModalBottomSheet(onDismissRequest = close, sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(.85f).padding(horizontal = 16.dp).imePadding()) {
            val count = if (multiple && selected.isNotEmpty()) " · 已选 ${selected.size} 项" else ""
            Text("选择${kind.label}$count", style = MaterialTheme.typography.titleLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(library, { library = true }, label = { Text("共享库") })
                FilterChip(!library, { library = false }, label = { Text("已有事件") })
            }
            OutlinedTextField(query, {
                query = it
                if (!multiple && selected.singleOrNull()?.time?.name?.contains(it.trim(), ignoreCase = true) == false) {
                    selection = intArrayOf()
                }
            }, Modifier.fillMaxWidth(), singleLine = true,
                label = { Text(if (library) "搜索名称" else "搜索事件") })
            LazyColumn(Modifier.weight(1f)) {
                if (visible.isEmpty()) item {
                    Text(if (choices.isEmpty()) "暂无可用的${kind.label}" else "没有匹配的${kind.label}", Modifier.padding(16.dp))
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
                TextButton(close) { Text("取消") }
                TextButton({ apply(selected.map { it.copy(id = null) }) }, enabled = selected.isNotEmpty()) { ActionLabel(R.drawable.ic_content_copy, "复制填入") }
                if (library) Button({ apply(selected) }, enabled = selected.isNotEmpty()) { ActionLabel(R.drawable.ic_link, "关联使用") }
            }
        }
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
    EditorForm("从已有事件复制", "复制并编辑", rememberScrollState(), close,
        enabled = rule != null && (dates || repeat || slots), submit = {
            if (rule != null) copy(rule.copy(
                dateRange = if (dates) rule.dateRange else FieldValue.Literal(agenda.today..agenda.today),
                recurrence = if (repeat) rule.recurrence else FieldValue.Literal(Recurrence.Daily),
                daySchedule = if (slots) rule.daySchedule else EventDaySchedule.AllDay,
            ))
        }) {
        if (rule == null) {
            OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), label = { Text("搜索事件") }, singleLine = true)
            for (entry in agenda.eventDefinitions.filter { it.item.title.contains(query.trim(), true) }) {
                EditorBlock(entry.item.title) {
                    entry.item.rules.forEachIndexed { index, source ->
                        val value = agenda.resolver.resolve(source)
                        OutlinedCard(onClick = { selected = Json.encodeToString(value!!.literal()) },
                            enabled = value != null, modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(12.dp)) {
                                Text("规则 ${index + 1}")
                                EventRuleSummary(source, agenda.resolver, true)
                            }
                        }
                    }
                }
            }
        } else {
            EditorBlock("选择要复制的内容") {
                CheckRow("日期范围", dates) { dates = it }
                Text(rule.dateSummary(agenda.resolver))
                CheckRow("重复设置", repeat) { repeat = it }
                RecurrenceSummary(agenda.resolver.recurrence(rule.recurrence)!!, true)
                CheckRow("时段", slots) { slots = it }
                Text(rule.timeSummary(agenda.resolver))
                TextButton({ selected = null }) { Text("重新选择规则") }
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
