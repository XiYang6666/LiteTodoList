package top.xiyang6666.lite_todo_list.android.ui.calendar

import top.xiyang6666.lite_todo_list.android.R
import androidx.compose.ui.res.stringResource
import top.xiyang6666.lite_todo_list.core.sync.CalendarEvent
import top.xiyang6666.lite_todo_list.android.ui.agenda.agendaItemMotion
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import top.xiyang6666.lite_todo_list.android.ui.components.FADE_MS
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.runtime.*
import kotlinx.coroutines.launch
import top.xiyang6666.lite_todo_list.android.calendar.*
import top.xiyang6666.lite_todo_list.android.ui.agenda.rowKey
import androidx.compose.foundation.background
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.FilterChip
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateRange
import top.xiyang6666.lite_todo_list.android.agenda.Agenda
import top.xiyang6666.lite_todo_list.android.agenda.eventsOn
import top.xiyang6666.lite_todo_list.android.ui.agenda.AgendaListBlock
import top.xiyang6666.lite_todo_list.android.ui.agenda.AgendaViewModel
import top.xiyang6666.lite_todo_list.android.ui.agenda.EmptyLine
import top.xiyang6666.lite_todo_list.android.ui.agenda.EventRow
import top.xiyang6666.lite_todo_list.android.ui.agenda.LocalCategories
import top.xiyang6666.lite_todo_list.android.ui.agenda.tint
import top.xiyang6666.lite_todo_list.android.ui.agenda.SectionHeader
import top.xiyang6666.lite_todo_list.android.ui.agenda.groupedAgendaRows
import top.xiyang6666.lite_todo_list.android.ui.components.CalendarJumpForm
import top.xiyang6666.lite_todo_list.android.ui.components.CalendarMonthGrid
import top.xiyang6666.lite_todo_list.android.ui.components.MonthTiles
import top.xiyang6666.lite_todo_list.android.ui.components.shortLabel
import top.xiyang6666.lite_todo_list.android.ui.components.weekdays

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
    val mode = selection.mode
    val day = selection.day ?: agenda.today
    var locateToday by rememberSaveable { mutableStateOf(false) }
    var choosing by rememberSaveable { mutableStateOf(false) }
    val firstDay = settings.firstDay
    fun index(date: LocalDate) = date.periodIndex(mode, firstDay)
    val selected = index(day)
    val scope = rememberCoroutineScope()
    Column(modifier) {
        FlowRow(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerLow)
            .padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (option in CalendarMode.entries) {
                FilterChip(mode == option, {
                    locateToday = false
                    actions.setCalendar(option, day)
                }, label = { Text(option.label) })
            }
            TextButton(onClick = {
                locateToday = mode == CalendarMode.WEEK
                actions.setCalendar(day = null)
            }) { Text("今天") }
        }
        key(mode, firstDay) {
            val last = remember(mode, firstDay) { index(LocalDate(9999, 12, 31)) }
            val pager = rememberPagerState(selected) { last + 1 }
            // Finish external jumps before observing gestures. Read motion and page in
            // the same snapshot so a fling ending cannot lose its final selection.
            LaunchedEffect(pager, day) {
                if (pager.settledPage != selected) pager.scrollToPage(selected)
                snapshotFlow { if (pager.isScrollInProgress) null else pager.currentPage }.collect { page ->
                    if (page != null && page != selected) {
                        locateToday = false
                        actions.setCalendar(day = day.shiftPeriod(mode, page - selected)
                            .coerceIn(LocalDate(1, 1, 1), LocalDate(9999, 12, 31)))
                    }
                }
            }
            // In week mode only the controls above the grid drive the pager.
            val weekSwipe = if (mode == CalendarMode.WEEK) Modifier.scrollable(
                state = pager,
                orientation = Orientation.Horizontal,
                reverseDirection = LocalLayoutDirection.current == LayoutDirection.Ltr,
                flingBehavior = PagerDefaults.flingBehavior(pager),
            ) else Modifier
            HorizontalPager(
                state = pager,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                userScrollEnabled = mode != CalendarMode.WEEK,
            ) { page ->
                // Keep the entry edge even if event data arrives after the pager settles.
                val entryDirection = remember(page) { page.compareTo(selected) }
                val date = day.shiftPeriod(mode, page - selected)
                    .coerceIn(LocalDate(1, 1, 1), LocalDate(9999, 12, 31))
                val dates = CalendarSelection(date, mode).window(agenda.today, firstDay)
                val events = when (dates) {
                    null -> emptyList()
                    agenda.calendarDates -> agenda.calendarEvents
                    else -> actions.cachedEvents(dates)
                }
                fun move(delta: Int) {
                    scope.launch { pager.animateScrollToPage((pager.targetPage + delta).coerceIn(0, last)) }
                }
                Column(Modifier.fillMaxSize()) {
                    Row(Modifier.fillMaxWidth().then(weekSwipe).background(MaterialTheme.colorScheme.surfaceContainerLow),
                        verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = { move(-1) }, enabled = page > 0) { Text("上${mode.label}") }
                        TextButton(onClick = { choosing = true }, modifier = Modifier.weight(1f)) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                val heading = when (mode) {
                                    CalendarMode.WEEK -> {
                                        val start = checkNotNull(dates).start
                                        val number = remember(start) { weekStarts(start.weekYear, firstDay).indexOf(start) + 1 }
                                        "${start.weekYear}年 第${number}周"
                                    }
                                    CalendarMode.MONTH -> "${date.year}年${date.month.ordinal + 1}月"
                                    CalendarMode.YEAR -> "${date.year}年"
                                }
                                Text("$heading ▾", style = MaterialTheme.typography.titleMedium)
                                if (mode == CalendarMode.WEEK) Text(checkNotNull(dates).weekLabel(),
                                    style = MaterialTheme.typography.labelMedium)
                            }
                        }
                        TextButton(onClick = { move(1) }, enabled = page < last) { Text("下${mode.label}") }
                    }
                    HorizontalDivider()
                    if (events == null) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                    } else if (mode == CalendarMode.WEEK) {
                        WeekTimeline(agenda.copy(calendarDates = dates, calendarEvents = events), checkNotNull(dates),
                            settings, Modifier.fillMaxSize(), openEvent, openSettings, entryDirection, weekSwipe,
                            locateToday && agenda.today in dates, { locateToday = false })
                    } else {
                        val shown = agenda.copy(calendarDates = dates, calendarEvents = events)
                        val byDay = remember(dates, events, agenda.zone) {
                            dates?.associateWith { shown.eventsOn(it) }.orEmpty()
                        }
                        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp)) {
                            if (mode == CalendarMode.YEAR) item {
                                MonthTiles(date.month.ordinal + 1,
                                    (agenda.today.month.ordinal + 1).takeIf { date.year == agenda.today.year }) {
                                    actions.setCalendar(CalendarMode.MONTH, LocalDate(date.year, it, 1))
                                }
                            } else {
                                item {
                                    Box(Modifier.padding(bottom = 12.dp)) {
                                        MonthGrid(date, agenda.today, byDay) { actions.setCalendar(day = it) }
                                    }
                                }
                                agendaDay(shown, date, byDay[date].orEmpty(), openEvent)
                            }
                        }
                    }
                }
            }
        }
    }
    if (choosing) {
        val close = { choosing = false }
        if (mode == CalendarMode.YEAR) CalendarJumpForm(day, false, close) { year, _ ->
            actions.setCalendar(day = day.inCalendarYear(year))
            close()
        } else PeriodSheet(mode, day, agenda.today, settings, close) {
            locateToday = it == null && mode == CalendarMode.WEEK
            actions.setCalendar(day = it)
            close()
        }
    }
}

private fun LocalDateRange.weekLabel(): String {
    fun LocalDate.label() = "${month.ordinal + 1}月${day}日"
    return "${start.label()} – ${endInclusive.label()}"
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun PeriodSheet(mode: CalendarMode, day: LocalDate, today: LocalDate, settings: CalendarSettings,
    close: () -> Unit, select: (LocalDate?) -> Unit,
) {
    val weekly = mode == CalendarMode.WEEK
    val selected = weekWindow(day, settings.firstDay).start
    val initialYear = if (weekly) selected.weekYear else day.year
    val years = rememberPagerState(initialYear.coerceIn(1, 9999) - 1) { 9999 }
    val scope = rememberCoroutineScope()
    fun moveYear(delta: Int) {
        scope.launch { years.animateScrollToPage((years.targetPage + delta).coerceIn(0, 9998)) }
    }
    ModalBottomSheet(onDismissRequest = close, sheetState = androidx.compose.material3.rememberBottomSheetState(
        initialValue = androidx.compose.material3.SheetValue.Hidden,
        enabledValues = setOf(androidx.compose.material3.SheetValue.Hidden, androidx.compose.material3.SheetValue.Expanded))) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
            Text(if (weekly) "选择周次" else "选择月份", style = MaterialTheme.typography.titleLarge)
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                TextButton({ moveYear(-1) }, enabled = years.currentPage > 0) { Text("上一年") }
                Text("${years.currentPage + 1}年", style = MaterialTheme.typography.titleMedium)
                TextButton({ moveYear(1) }, enabled = years.currentPage < 9998) { Text("下一年") }
            }
            HorizontalPager(years, Modifier.fillMaxWidth().weight(1f, fill = false)) { page ->
                val year = page + 1
                if (weekly) {
                    val weeks = remember(year, settings.firstDay) { weekStarts(year, settings.firstDay) }
                    val current = weekWindow(today, settings.firstDay).start
                    val list = rememberLazyListState((weeks.indexOf(selected) - 2).coerceAtLeast(0))
                    LazyColumn(
                        modifier = Modifier.heightIn(max = 340.dp),
                        state = list,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        items(weeks.size) { i ->
                            val start = weeks[i]
                            val dates = weekWindow(start, settings.firstDay)
                            Surface(selected = start == selected,
                                onClick = { select(start.coerceAtLeast(LocalDate(1, 1, 1))) },
                                color = when (start) {
                                    selected -> MaterialTheme.colorScheme.primaryContainer
                                    current -> MaterialTheme.colorScheme.secondaryContainer
                                    else -> androidx.compose.ui.graphics.Color.Transparent
                                }, shape = MaterialTheme.shapes.medium) {
                                Row(Modifier.fillMaxWidth().padding(14.dp), Arrangement.SpaceBetween) {
                                    Text("第${i + 1}周" + if (start == current) " · 本周" else "")
                                    Text(dates.weekLabel())
                                }
                            }
                        }
                    }
                } else LazyColumn(Modifier.fillMaxWidth()) {
                    item {
                        MonthTiles(if (year == day.year) day.month.ordinal + 1 else 0,
                            (today.month.ordinal + 1).takeIf { year == today.year }) {
                            select(day.inCalendarMonth(year, it))
                        }
                    }
                }
            }
            TextButton({ select(null) }, Modifier.align(Alignment.CenterHorizontally)) {
                Text(if (weekly) "回到本周" else "回到本月")
            }
        }
    }
}

private fun LazyListScope.agendaDay(
    agenda: Agenda, day: LocalDate, events: List<CalendarEvent>, openEvent: (String) -> Unit,
) {
    val heading = "${day.month.ordinal + 1}月${day.day}日 · ${weekdays[day.dayOfWeek.ordinal]}"
    if (events.isEmpty()) item(key = "empty") {
        AgendaListBlock(agendaItemMotion()) {
            SectionHeader(heading)
            EmptyLine(stringResource(R.string.empty_events))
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
        MonthDay(day, modifier, day == selected, day == today, events[day].orEmpty(), select)
    }
}

@Composable
private fun MonthDay(
    day: LocalDate, modifier: Modifier, selected: Boolean, today: Boolean, events: List<CalendarEvent>, select: (LocalDate) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = { select(day) },
        modifier = modifier.heightIn(min = 48.dp).semantics {
            contentDescription = day.shortLabel() + if (events.isNotEmpty()) "，有事件" else ""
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
            Row {
                val categories = LocalCategories.current
                for (category in events.map { categories[it.categoryId] }.distinct().take(3)) {
                    Text("•", color = category?.tint() ?: colors.primary, style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}
