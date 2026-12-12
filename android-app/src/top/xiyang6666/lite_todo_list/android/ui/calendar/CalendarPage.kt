package top.xiyang6666.lite_todo_list.android.ui.calendar

import top.xiyang6666.lite_todo_list.core.sync.CalendarEvent
import top.xiyang6666.lite_todo_list.android.ui.agenda.agendaItemMotion
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.foundation.layout.fillMaxSize
import top.xiyang6666.lite_todo_list.android.ui.components.CONTENT_MS
import top.xiyang6666.lite_todo_list.android.ui.components.FADE_MS
import top.xiyang6666.lite_todo_list.android.ui.components.horizontalMotion
import top.xiyang6666.lite_todo_list.android.ui.agenda.rowKey
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.FilterChip
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateRange
import top.xiyang6666.lite_todo_list.android.agenda.Agenda
import top.xiyang6666.lite_todo_list.android.agenda.eventsOn
import top.xiyang6666.lite_todo_list.android.calendar.CalendarMode
import top.xiyang6666.lite_todo_list.android.calendar.CalendarSelection
import top.xiyang6666.lite_todo_list.android.calendar.CalendarSettings
import top.xiyang6666.lite_todo_list.android.calendar.inCalendarYear
import top.xiyang6666.lite_todo_list.android.ui.agenda.AgendaListBlock
import top.xiyang6666.lite_todo_list.android.ui.agenda.AgendaViewModel
import top.xiyang6666.lite_todo_list.android.ui.agenda.EmptyLine
import top.xiyang6666.lite_todo_list.android.ui.agenda.EventRow
import top.xiyang6666.lite_todo_list.android.ui.agenda.SectionHeader
import top.xiyang6666.lite_todo_list.android.ui.agenda.groupedAgendaRows
import top.xiyang6666.lite_todo_list.android.ui.components.CalendarJumpForm
import top.xiyang6666.lite_todo_list.android.ui.components.CalendarMonthGrid
import top.xiyang6666.lite_todo_list.android.ui.components.MonthTiles
import top.xiyang6666.lite_todo_list.android.ui.components.shortLabel
import top.xiyang6666.lite_todo_list.android.ui.components.weekdays

private data class CalendarFrame(
    val mode: CalendarMode,
    val day: LocalDate,
    val agenda: Agenda,
    val settings: CalendarSettings,
) {
    val start = if (mode == CalendarMode.YEAR) LocalDate(day.year, 1, 1)
        else checkNotNull(agenda.calendarDates).start
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CalendarPage(
    agenda: Agenda,
    selection: CalendarSelection,
    settings: CalendarSettings,
    actions: AgendaViewModel,
    modifier: Modifier,
    openEvent: (String) -> Unit,
    openSettings: () -> Unit,
) {
    val slidePx = with(LocalDensity.current) { 16.dp.roundToPx() }
    val day = selection.day ?: agenda.today
    val dates = selection.window(agenda.today, settings.firstDay)
    var jumpYear by rememberSaveable { mutableStateOf(false) }
    var locateToday by rememberSaveable { mutableStateOf(false) }
    // Keep the heading and the grid on the same period while the next query runs.
    var previous by remember { mutableStateOf<CalendarFrame?>(null) }
    val ready = selection.mode == CalendarMode.YEAR || agenda.calendarDates == dates
    val frame = if (ready) CalendarFrame(selection.mode, day, agenda, settings) else previous
    if (ready) SideEffect { previous = frame }
    Column(modifier) {
        Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerLow).padding(horizontal = 12.dp)) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (mode in CalendarMode.entries) {
                    FilterChip(selection.mode == mode, {
                        locateToday = false
                        actions.setCalendar(mode, day)
                    }, label = { Text(mode.label) })
                }
                TextButton(onClick = {
                    locateToday = selection.mode == CalendarMode.WEEK
                    actions.setCalendar(day = null)
                }) { Text("今天") }
            }
            val displayedDay = frame?.day ?: day
            val heading = when (frame?.mode ?: selection.mode) {
                CalendarMode.WEEK -> checkNotNull(frame?.agenda?.calendarDates ?: dates).weekLabel(agenda.today.year)
                CalendarMode.MONTH -> "${displayedDay.year}年${displayedDay.month.ordinal + 1}月"
                CalendarMode.YEAR -> "${displayedDay.year}年"
            }
            val period = selection.mode.label
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = {
                    locateToday = false
                    actions.moveCalendar(-1)
                }) { Text("上$period") }
                if (selection.mode == CalendarMode.YEAR) {
                    TextButton(onClick = { jumpYear = true }, modifier = Modifier.weight(1f)) {
                        Text(heading, style = MaterialTheme.typography.titleLarge)
                    }
                } else {
                    Text(heading, modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleMedium,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                }
                TextButton(onClick = {
                    locateToday = false
                    actions.moveCalendar(1)
                }) { Text("下$period") }
            }
        }
        HorizontalDivider()
        if (frame == null) {
            Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        } else AnimatedContent(
            targetState = frame,
            modifier = Modifier.fillMaxWidth().weight(1f),
            contentKey = { it.mode to it.start },
            transitionSpec = {
                if (targetState.mode == initialState.mode) {
                    horizontalMotion(targetState.start > initialState.start, slidePx).using(null)
                } else {
                    (fadeIn(tween(CONTENT_MS)) + scaleIn(tween(CONTENT_MS), initialScale = 0.96f)) togetherWith
                        fadeOut(tween(FADE_MS))
                }
            },
        ) { shown ->
            val active = ready && shown.mode == frame.mode && shown.start == frame.start
            if (shown.mode == CalendarMode.WEEK) {
                WeekTimeline(
                    shown.agenda, checkNotNull(shown.agenda.calendarDates), shown.settings,
                    Modifier.fillMaxSize(), openEvent, openSettings,
                    locateToday = active && locateToday, onTodayLocated = { locateToday = false },
                )
            } else {
                val eventsByDay = remember(shown.mode, shown.start, shown.agenda.zone, shown.agenda.calendarEvents) {
                    if (shown.mode == CalendarMode.YEAR || shown.agenda.calendarEvents.isEmpty()) emptyMap()
                    else checkNotNull(shown.agenda.calendarDates).associateWith { shown.agenda.eventsOn(it) }
                }
                val selectDay = remember(actions, active) {
                    { date: LocalDate -> if (active) actions.setCalendar(day = date) }
                }
                LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp)) {
                    if (shown.mode == CalendarMode.YEAR) {
                        item {
                            val today = shown.agenda.today
                            MonthTiles(shown.day.month.ordinal + 1,
                                (today.month.ordinal + 1).takeIf { today.year == shown.day.year }) { month ->
                                if (active) actions.setCalendar(CalendarMode.MONTH, LocalDate(shown.day.year, month, 1))
                            }
                        }
                    } else {
                        item {
                            Box(Modifier.padding(bottom = 12.dp)) {
                                MonthGrid(shown.day, shown.agenda.today, eventsByDay, selectDay)
                            }
                        }
                        agendaDay(shown.agenda, shown.day, eventsByDay[shown.day].orEmpty(), openEvent)
                    }
                }
            }
        }
    }
    if (jumpYear) CalendarJumpForm(day, chooseMonth = false, close = { jumpYear = false }) { year, _ ->
        actions.setCalendar(day = day.inCalendarYear(year))
        jumpYear = false
    }
}

private fun LocalDateRange.weekLabel(currentYear: Int): String {
    val from = start
    val to = endInclusive
    fun LocalDate.monthDay() = "${month.ordinal + 1}月${day}日"
    return when {
        from.year != to.year -> "${from.shortLabel()}–${to.shortLabel()}"
        from.year != currentYear -> "${from.year}年 ${from.monthDay()}–${to.monthDay()}"
        from.month == to.month -> "${from.month.ordinal + 1}月${from.day}–${to.day}日"
        else -> "${from.monthDay()}–${to.monthDay()}"
    }
}

private fun LazyListScope.agendaDay(
    agenda: Agenda, day: LocalDate, events: List<CalendarEvent>, openEvent: (String) -> Unit,
) {
    val heading = "${day.month.ordinal + 1}月${day.day}日 · ${weekdays[day.dayOfWeek.ordinal]}"
    if (events.isEmpty()) item(key = "empty") {
        AgendaListBlock(agendaItemMotion()) {
            SectionHeader(heading)
            EmptyLine("没有事件")
        }
    } else {
        groupedAgendaRows(events, { it.rowKey() }, header = { SectionHeader(heading) }) { event ->
            EventRow(event, agenda, onOpen = { openEvent(event.eventId.toString()) })
        }
    }
}

@Composable
private fun MonthGrid(
    selected: LocalDate,
    today: LocalDate,
    events: Map<LocalDate, List<CalendarEvent>>,
    select: (LocalDate) -> Unit,
) {
    CalendarMonthGrid(selected) { day, modifier ->
        MonthDay(day, modifier, day == selected, day == today, !events[day].isNullOrEmpty(), select)
    }
}

@Composable
private fun MonthDay(
    day: LocalDate, modifier: Modifier, selected: Boolean, today: Boolean, hasEvents: Boolean, select: (LocalDate) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = { select(day) },
        modifier = modifier.heightIn(min = 48.dp).semantics {
            contentDescription = day.shortLabel() + if (hasEvents) "，有事件" else ""
        },
        shape = MaterialTheme.shapes.medium,
        color = animateColorAsState(when {
            selected -> colors.primaryContainer
            today -> colors.secondaryContainer
            else -> colors.surface
        }, animationSpec = tween(FADE_MS)).value,
    ) {
        Column(Modifier.padding(vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(day.day.toString())
            if (hasEvents) Text("•", color = colors.primary, style = MaterialTheme.typography.labelSmall)
        }
    }
}
