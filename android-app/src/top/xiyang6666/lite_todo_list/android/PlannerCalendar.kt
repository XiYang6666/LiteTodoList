package top.xiyang6666.lite_todo_list.android

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.plus
import top.xiyang6666.lite_todo_list.core.sync.CalendarEvent

private val weekdays = listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")

internal fun LazyListScope.calendarPage(agenda: Agenda, selection: CalendarSelection, actions: AgendaViewModel) {
    val day = selection.day ?: agenda.today
    val dates = selection.window(agenda.today)
    item {
        Column {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (mode in CalendarMode.entries) {
                    FilterChip(selection.mode == mode, { actions.setCalendar(mode, day) }, label = { Text(mode.label) })
                }
                TextButton(onClick = { actions.setCalendar(day = null) }) { Text("今天") }
            }
            val heading = when (selection.mode) {
                CalendarMode.WEEK -> "${dates?.start?.shortLabel()} 至 ${dates?.endInclusive?.shortLabel()}"
                CalendarMode.MONTH -> "${day.year}年${day.month.ordinal + 1}月"
                CalendarMode.YEAR -> "${day.year}年"
            }
            val period = selection.mode.label
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { actions.moveCalendar(-1) }) { Text("上$period") }
                Text(heading, style = MaterialTheme.typography.titleSmall)
                TextButton(onClick = { actions.moveCalendar(1) }) { Text("下$period") }
            }
        }
    }
    when (selection.mode) {
        CalendarMode.WEEK -> for (date in checkNotNull(dates)) agendaDay(agenda, date)
        CalendarMode.MONTH -> {
            item {
                MonthGrid(day, agenda) { actions.setCalendar(day = it) }
            }
            agendaDay(agenda, day)
        }
        CalendarMode.YEAR -> item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for (months in (1..12).chunked(3)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (month in months) OutlinedButton(
                            onClick = { actions.setCalendar(CalendarMode.MONTH, LocalDate(day.year, month, 1)) },
                            modifier = Modifier.weight(1f),
                        ) { Text("${month}月") }
                    }
                }
            }
        }
    }
}

private fun LazyListScope.agendaDay(agenda: Agenda, day: LocalDate) {
    val events = agenda.eventsOn(day)
    item { SectionHeader("${day.month.ordinal + 1}月${day.day}日 · ${weekdays[day.dayOfWeek.ordinal]}") }
    if (events.isEmpty()) item { EmptyLine("没有活动") }
    items(events) { EventRow(it, agenda) }
}

@Composable
private fun MonthGrid(selected: LocalDate, agenda: Agenda, select: (LocalDate) -> Unit) {
    val range = monthWindow(selected)
    val leading = range.start.dayOfWeek.ordinal
    val days = List(leading) { null } + range.map { it }
    val cells = days + List((7 - days.size % 7) % 7) { null }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth()) {
            for (weekday in weekdays) Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                Text(weekday, style = MaterialTheme.typography.labelSmall)
            }
        }
        for (week in cells.chunked(7)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                for (day in week) {
                    if (day == null) Spacer(Modifier.weight(1f))
                    else {
                        val hasEvents = agenda.eventsOn(day).isNotEmpty()
                        val colors = MaterialTheme.colorScheme
                        Surface(
                            onClick = { select(day) },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp).semantics {
                                contentDescription = day.shortLabel() + if (hasEvents) "，有活动" else ""
                            },
                            shape = MaterialTheme.shapes.medium,
                            color = when (day) {
                                selected -> colors.primaryContainer
                                agenda.today -> colors.secondaryContainer
                                else -> colors.surface
                            },
                        ) {
                            Column(Modifier.padding(vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(day.day.toString())
                                if (hasEvents) Text("•", color = colors.primary, style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
            }
        }
    }
}

internal fun Agenda.eventsOn(day: LocalDate): List<CalendarEvent> {
    val start = day.atStartOfDayIn(zone)
    val end = day.plus(1, DateTimeUnit.DAY).atStartOfDayIn(zone)
    return calendarEvents.filter { event ->
        val starts = event.start
        val ends = event.endExclusive
        if (starts == null || ends == null) event.date == day
        else starts < end && ends > start
    }
}
