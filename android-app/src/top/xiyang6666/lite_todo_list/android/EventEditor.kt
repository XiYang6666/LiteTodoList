package top.xiyang6666.lite_todo_list.android

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.serialization.json.Json
import top.xiyang6666.lite_todo_list.core.model.DayTimeSlot
import top.xiyang6666.lite_todo_list.core.model.Event
import top.xiyang6666.lite_todo_list.core.model.EventDaySchedule
import top.xiyang6666.lite_todo_list.core.model.EventRecord
import kotlin.time.Duration.Companion.nanoseconds

internal fun LazyListScope.eventsPage(agenda: Agenda, open: (String, String?) -> Unit) {
    val entries = agenda.eventDefinitions.sortedBy { it.item.title }
    if (entries.isEmpty()) item { EmptyLine("还没有事件") }
    items(entries, key = { it.meta.id.toString() }) { entry ->
        val id = entry.meta.id.toString()
        val event = entry.item
        ListItem(
            headlineContent = { Text(event.title) },
            supportingContent = {
                Column {
                    if (event.description.isNotBlank()) Text(event.description)
                    event.records.forEach { EventRuleSummary(it) }
                }
            },
            trailingContent = {
                Column {
                    TextButton(onClick = { open("event", id) }) { Text("编辑") }
                    TextButton(onClick = { open("deleteEvent", id) }) { Text("删除") }
                }
            },
        )
    }
}

@Composable
internal fun EventEditor(today: LocalDate, defaultZone: TimeZone, event: Event?, close: () -> Unit, save: (Event) -> Unit) {
    var title by rememberSaveable { mutableStateOf(event?.title.orEmpty()) }
    var description by rememberSaveable { mutableStateOf(event?.description.orEmpty()) }
    var zone by rememberSaveable { mutableStateOf(event?.zoneId ?: defaultZone.id) }
    var rulesJson by rememberSaveable { mutableStateOf(Json.encodeToString(event?.records.orEmpty())) }
    val rules = remember(rulesJson) { Json.decodeFromString<List<EventRecord>>(rulesJson) }
    var editing by rememberSaveable { mutableStateOf<Int?>(null) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    val scroll = rememberScrollState()
    val index = editing
    if (index != null) {
        EventRuleEditor(today, rules.getOrNull(index), { editing = null }) { rule ->
            val updated = rules.toMutableList()
            if (index == updated.size) updated.add(rule) else updated[index] = rule
            rulesJson = Json.encodeToString(updated)
            editing = null
        }
        return
    }

    val timed = rules.any { it.daySchedule is EventDaySchedule.TimeSlots }
    AlertDialog(
        onDismissRequest = close,
        title = {
            Column {
                Text(if (event == null) "新建事件" else "编辑事件")
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            }
        },
        text = {
            Column(Modifier.verticalScroll(scroll), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(title, { title = it }, Modifier.fillMaxWidth(), label = { Text("标题") }, singleLine = true)
                OutlinedTextField(description, { description = it }, Modifier.fillMaxWidth(), label = { Text("备注") })
                if (timed) OutlinedTextField(zone, { zone = it; error = null }, Modifier.fillMaxWidth(),
                    label = { Text("时区") }, singleLine = true)
                rules.forEachIndexed { ruleIndex, rule ->
                    EventRuleSummary(rule)
                    Row {
                        TextButton(onClick = { editing = ruleIndex }) { Text("编辑规则") }
                        TextButton(onClick = {
                            rulesJson = Json.encodeToString(rules.filterIndexed { i, _ -> i != ruleIndex })
                            error = null
                        }) { Text("移除") }
                    }
                }
                TextButton(onClick = { editing = rules.size }) { Text("添加事件规则") }
            }
        },
        confirmButton = {
            TextButton(enabled = title.isNotBlank() && rules.isNotEmpty(), onClick = {
                val zoneId = if (timed) runCatching { TimeZone.of(zone.trim()).id }.getOrNull() else event?.zoneId
                if (timed && zoneId == null) error = "请输入有效的时区，例如 Asia/Shanghai"
                else save(Event(title.trim(), description.trim(), rules, zoneId))
            }) { Text("保存事件") }
        },
        dismissButton = { TextButton(onClick = close) { Text("取消") } },
    )
}

@Composable
private fun EventRuleSummary(rule: EventRecord) {
    Text("${rule.dateRange.start} 至 ${rule.dateRange.endInclusive}")
    Text(when (val day = rule.daySchedule) {
        EventDaySchedule.AllDay -> "全天"
        is EventDaySchedule.TimeSlots -> day.ranges.joinToString("、") { "${it.start}–${it.endLabel()}" }
    })
}

@Composable
private fun EventRuleEditor(today: LocalDate, rule: EventRecord?, close: () -> Unit, save: (EventRecord) -> Unit) {
    val initial = rule?.daySchedule as? EventDaySchedule.TimeSlots
    var allDay by rememberSaveable { mutableStateOf(initial == null) }
    var slotsJson by rememberSaveable {
        mutableStateOf(Json.encodeToString(initial?.ranges?.map { it.start.toString() to it.endLabel() }
            ?: listOf("09:00" to "10:00")))
    }
    val slots = remember(slotsJson) { Json.decodeFromString<List<Pair<String, String>>>(slotsJson) }

    fun update(index: Int, slot: Pair<String, String>) {
        val updated = slots.toMutableList()
        updated[index] = slot
        slotsJson = Json.encodeToString(updated)
    }

    ScheduleRuleDialog("事件规则", rule?.dateRange ?: today..today, rule?.recurrence, close, fields = {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(allDay, { allDay = true }, label = { Text("全天") })
            FilterChip(!allDay, { allDay = false }, label = { Text("分时段") })
        }
        if (!allDay) {
            slots.forEachIndexed { index, (start, end) ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(start, { update(index, it to end) }, Modifier.weight(1f),
                        label = { Text("开始时间") }, singleLine = true)
                    OutlinedTextField(end, { update(index, start to it) }, Modifier.weight(1f),
                        label = { Text("结束时间") }, singleLine = true)
                }
                if (slots.size > 1) TextButton(onClick = {
                    slotsJson = Json.encodeToString(slots.filterIndexed { i, _ -> i != index })
                }) { Text("移除时段 ${index + 1}") }
            }
            Text("使用 24 小时制，结束时间可填 24:00。", style = MaterialTheme.typography.bodySmall)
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
        save(EventRecord(dates, schedule, recurrence))
    }
}

private const val DAY_NANOS = 86_400_000_000_000L

internal fun eventTimeSlot(start: String, end: String): DayTimeSlot {
    val first = parseTime(start)
    val last = if (end.trim() == "24:00") DAY_NANOS else parseTime(end).toNanosecondOfDay()
    val duration = last - first.toNanosecondOfDay()
    require(duration > 0) { "结束时间必须晚于开始时间" }
    return DayTimeSlot(first, duration.nanoseconds)
}

private fun parseTime(text: String): LocalTime = runCatching { LocalTime.parse(text.trim()) }.getOrElse {
    throw IllegalArgumentException("请输入有效的时间，例如 09:00")
}

internal fun DayTimeSlot.endLabel(): String {
    val end = start.toNanosecondOfDay() + duration.inWholeNanoseconds
    return if (end == DAY_NANOS) "24:00" else LocalTime.fromNanosecondOfDay(end).toString()
}
