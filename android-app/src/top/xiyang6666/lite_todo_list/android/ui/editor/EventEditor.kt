package top.xiyang6666.lite_todo_list.android.ui.editor

import top.xiyang6666.lite_todo_list.android.ui.agenda.agendaItemMotion
import top.xiyang6666.lite_todo_list.android.ui.components.FieldVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Column
import top.xiyang6666.lite_todo_list.android.ui.agenda.CategoryLabel
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.foundation.lazy.LazyListScope
import top.xiyang6666.lite_todo_list.android.ui.agenda.CategoryPicker
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.serialization.json.Json
import top.xiyang6666.lite_todo_list.android.agenda.Agenda
import top.xiyang6666.lite_todo_list.android.calendar.END_OF_DAY_TIME
import top.xiyang6666.lite_todo_list.android.ui.agenda.AgendaListBlock
import top.xiyang6666.lite_todo_list.android.ui.agenda.EmptyLine
import top.xiyang6666.lite_todo_list.android.ui.agenda.groupedAgendaRows
import top.xiyang6666.lite_todo_list.android.ui.components.ConfirmDiscard
import top.xiyang6666.lite_todo_list.android.ui.components.EditorBlock
import top.xiyang6666.lite_todo_list.android.ui.components.EditorError
import top.xiyang6666.lite_todo_list.android.ui.components.EditorForm
import top.xiyang6666.lite_todo_list.android.ui.components.EditorSave
import top.xiyang6666.lite_todo_list.android.ui.components.MenuAction
import top.xiyang6666.lite_todo_list.android.ui.components.MoreMenu
import top.xiyang6666.lite_todo_list.android.ui.components.RuleCard
import top.xiyang6666.lite_todo_list.android.ui.components.TimeField
import top.xiyang6666.lite_todo_list.android.ui.components.shortLabel
import top.xiyang6666.lite_todo_list.core.model.DayTimeSlot
import top.xiyang6666.lite_todo_list.core.model.Event
import top.xiyang6666.lite_todo_list.core.model.EventDaySchedule
import top.xiyang6666.lite_todo_list.core.model.EventRule
import kotlin.time.Duration.Companion.nanoseconds

internal fun LazyListScope.eventsPage(agenda: Agenda, open: (String, String?) -> Unit) {
    val entries = agenda.eventDefinitions.sortedBy { it.item.title }
    if (entries.isEmpty()) item(key = "empty") { AgendaListBlock(agendaItemMotion()) { EmptyLine("还没有事件") } }
    groupedAgendaRows(entries, key = { it.meta.id.toString() }) { (event, meta) ->
        val id = meta.id.toString()
        ListItem(
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            modifier = Modifier.clickable { open("eventDetail", id) },
            supportingContent = {
                val rule = event.rules.singleOrNull()
                Text(when {
                    rule == null -> "共 ${event.rules.size} 条规则"
                    rule.daySchedule is EventDaySchedule.TimeSlots -> rule.timeSummary()
                    else -> rule.dateSummary() + " · 全天"
                }, maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            },
            trailingContent = { EventMenu(id, open) },
        ) { Column { Text(event.title); CategoryLabel(event.categoryId) } }
    }
}

@Composable
internal fun EventMenu(id: String, open: (String, String?) -> Unit) {
    MoreMenu { close ->
        MenuAction("编辑", close) { open("event", id) }
        MenuAction("删除", close, destructive = true) { open("deleteEvent", id) }
    }
}

@Composable
internal fun EventEditor(
    today: LocalDate,
    defaultZone: TimeZone,
    event: Event?,
    saveState: EditorSave,
    category: CategoryPicker,
    close: () -> Unit,
    save: (Event) -> Unit,
) {
    var title by rememberSaveable { mutableStateOf(event?.title.orEmpty()) }
    var description by rememberSaveable { mutableStateOf(event?.description.orEmpty()) }
    var zone by rememberSaveable { mutableStateOf(event?.zoneId ?: defaultZone.id) }
    var rulesJson by rememberSaveable { mutableStateOf(Json.encodeToString(event?.rules.orEmpty())) }
    val rules = remember(rulesJson) { Json.decodeFromString<List<EventRule>>(rulesJson) }
    var editing by rememberSaveable { mutableStateOf<Int?>(null) }
    var errorField by rememberSaveable { mutableStateOf<String?>(null) }
    var discard by rememberSaveable { mutableStateOf(false) }
    val scroll = rememberScrollState()
    val index = editing
    if (index != null) {
        EventRuleEditor(today, rules.getOrNull(index), { editing = null }) { rule ->
            val updated = rules.toMutableList()
            if (index == updated.size) updated.add(rule) else updated[index] = rule
            rulesJson = Json.encodeToString(updated)
            errorField = null
            editing = null
        }
        return
    }

    val timed = rules.any { it.daySchedule is EventDaySchedule.TimeSlots }
    val dirty = category.dirty || title != event?.title.orEmpty() || description != event?.description.orEmpty() ||
        zone != (event?.zoneId ?: defaultZone.id) || rules != event?.rules.orEmpty()
    EditorForm(
        title = if (event == null) "新建事件" else "编辑事件",
        primaryLabel = "保存事件",
        scroll = scroll,
        close = { if (dirty) discard = true else close() },
        saveState = saveState,
        submit = {
            val zoneId = if (timed) runCatching { TimeZone.of(zone.trim()).id }.getOrNull() else event?.zoneId
            errorField = when {
                title.isBlank() -> "title"
                rules.isEmpty() -> "rules"
                timed && zoneId == null -> "zone"
                else -> null
            }
            if (errorField == null) save(Event(title.trim(), description.trim(), rules, zoneId, category.id))
        },
    ) {
        EditorBlock("基本信息") {
            OutlinedTextField(title, { title = it; if (errorField == "title") errorField = null },
                Modifier.fillMaxWidth(), label = { Text("标题") }, singleLine = true, isError = errorField == "title")
            EditorError("请输入标题".takeIf { errorField == "title" })
            OutlinedTextField(description, { description = it }, Modifier.fillMaxWidth(), label = { Text("备注") })
            category.Field()
        }
        EditorBlock("事件规则") {
            FieldVisibility(timed) {
                OutlinedTextField(zone, { zone = it; if (errorField == "zone") errorField = null },
                    Modifier.fillMaxWidth(), label = { Text("时区") }, singleLine = true, isError = errorField == "zone")
                EditorError("请输入有效的时区，例如 Asia/Shanghai".takeIf { errorField == "zone" })
            }
            rules.forEachIndexed { ruleIndex, rule ->
                RuleCard(edit = { editing = ruleIndex }, remove = {
                    rulesJson = Json.encodeToString(rules.filterIndexed { i, _ -> i != ruleIndex })
                    errorField = null
                }) { EventRuleSummary(rule) }
            }
            TextButton(onClick = { editing = rules.size }) { Text("添加事件规则") }
            EditorError("请至少添加一条事件规则".takeIf { errorField == "rules" })
        }
    }
    ConfirmDiscard(discard, { discard = false }, close)
}

@Composable
internal fun EventRuleSummary(rule: EventRule, showConditions: Boolean = false) {
    Text(rule.dateSummary())
    Text(rule.timeSummary(), style = MaterialTheme.typography.bodyMedium)
    RecurrenceSummary(rule.recurrence, showConditions)
}

private fun EventRule.dateSummary(): String =
    if (dateRange.start == dateRange.endInclusive) dateRange.start.shortLabel()
    else "${dateRange.start} 至 ${dateRange.endInclusive}"

private fun EventRule.timeSummary(): String = when (val schedule = daySchedule) {
    EventDaySchedule.AllDay -> "全天"
    is EventDaySchedule.TimeSlots -> schedule.slots.joinToString("、") { "${it.start}–${it.endLabel()}" }
}

@Composable
private fun EventRuleEditor(today: LocalDate, rule: EventRule?, close: () -> Unit, save: (EventRule) -> Unit) {
    val initial = rule?.daySchedule as? EventDaySchedule.TimeSlots
    var allDay by rememberSaveable { mutableStateOf(initial == null) }
    var slotsJson by rememberSaveable {
        mutableStateOf(Json.encodeToString(initial?.slots?.map { it.start.toString() to it.endLabel() }
            ?: listOf("09:00" to "10:00")))
    }
    val slots = remember(slotsJson) { Json.decodeFromString<List<Pair<String, String>>>(slotsJson) }

    fun update(index: Int, slot: Pair<String, String>) {
        val updated = slots.toMutableList()
        updated[index] = slot
        slotsJson = Json.encodeToString(updated)
    }

    ScheduleRuleForm("事件规则", rule?.dateRange ?: today..today, rule?.recurrence, close, fields = {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(allDay, { allDay = true }, label = { Text("全天") })
            FilterChip(!allDay, { allDay = false }, label = { Text("分时段") })
        }
        FieldVisibility(!allDay) {
            slots.forEachIndexed { index, (start, end) ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TimeField("开始时间", start, Modifier.weight(1f)) { update(index, it to end) }
                    TimeField("结束时间", end, Modifier.weight(1f), allowEndOfDay = true) { update(index, start to it) }
                }
                if (slots.size > 1) TextButton(onClick = {
                    slotsJson = Json.encodeToString(slots.filterIndexed { i, _ -> i != index })
                }) { Text("移除时段 ${index + 1}") }
            }
            TextButton(onClick = { slotsJson = Json.encodeToString(slots + ("09:00" to "10:00")) }) { Text("添加时段") }
        }
    }) { dates, recurrence ->
        val schedule = if (allDay) EventDaySchedule.AllDay else EventDaySchedule.TimeSlots(
            slots.mapIndexed { index, (start, end) ->
                try {
                    eventTimeSlot(start, end)
                } catch (invalid: IllegalArgumentException) {
                    throw IllegalArgumentException("时段 ${index + 1} · ${invalid.message}")
                }
            },
        )
        save(EventRule(dates, schedule, recurrence))
    }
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
