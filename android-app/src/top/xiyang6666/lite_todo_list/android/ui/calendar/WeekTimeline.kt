package top.xiyang6666.lite_todo_list.android.ui.calendar

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.datetime.LocalDateRange
import kotlinx.datetime.toLocalDateTime
import top.xiyang6666.lite_todo_list.android.agenda.Agenda
import top.xiyang6666.lite_todo_list.android.calendar.CalendarSettings
import top.xiyang6666.lite_todo_list.android.calendar.DayTimeRange
import top.xiyang6666.lite_todo_list.android.calendar.NANOS_PER_HOUR
import top.xiyang6666.lite_todo_list.android.calendar.NANOS_PER_MINUTE
import top.xiyang6666.lite_todo_list.android.calendar.WeekDay
import top.xiyang6666.lite_todo_list.android.calendar.dayTimeLabel
import top.xiyang6666.lite_todo_list.android.calendar.timelineBlocks
import top.xiyang6666.lite_todo_list.android.calendar.weekSchedule
import top.xiyang6666.lite_todo_list.android.ui.agenda.EventRow
import top.xiyang6666.lite_todo_list.android.ui.components.shortLabel
import top.xiyang6666.lite_todo_list.android.ui.components.weekdays

@Composable
@Suppress("DestructuringDeclaration")
internal fun WeekTimeline(
    agenda: Agenda,
    dates: LocalDateRange,
    settings: CalendarSettings,
    modifier: Modifier,
    openEvent: (String) -> Unit,
    openSettings: () -> Unit,
    locateToday: Boolean,
    onTodayLocated: () -> Unit,
) {
    val week = remember(dates, agenda.calendarEvents, agenda.zone, settings) {
        weekSchedule(dates, agenda.calendarEvents, agenda.zone, settings)
    }
    val horizontal = rememberScrollState()
    val vertical = rememberScrollState()
    val todayIndex = week.days.indexOfFirst { it.date == agenda.today }
    val now = agenda.now.toLocalDateTime(agenda.zone).time.toNanosecondOfDay()
    var positioned by rememberSaveable { mutableStateOf(false) }
    var allDayDate by rememberSaveable { mutableStateOf<String?>(null) }
    val axis = week.axis
    val colors = MaterialTheme.colorScheme
    Column(modifier) {
        TextButton(onClick = openSettings, modifier = Modifier.padding(horizontal = 4.dp)) {
            val mode = if (settings.automaticTimeRange) "自动时段" else "手动时段"
            Text("$mode ${dayTimeLabel(axis.start)}–${dayTimeLabel(axis.end)}")
        }
        val note = when {
            week.hasHiddenTime -> "当前时间范围外有事件"
            week.days.all { it.timed.isEmpty() } -> "本周没有分时事件"
            else -> null
        }
        note?.let {
            Text(it, Modifier.padding(start = 12.dp, end = 12.dp, bottom = 8.dp),
                style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
        BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
            val axisWidth = 72.dp
            val viewport = (maxWidth - axisWidth).coerceAtLeast(0.dp)
            val dayWidth = (viewport / 7).coerceAtLeast(116.dp)
            val headerHeight = 64.dp
            val slots = week.days.maxOf { it.allDay.size }.coerceAtMost(if (maxHeight < 300.dp) 1 else 2)
            val allDayHeight = 36.dp * slots
            val chartHeight = (62.dp * ((axis.end - axis.start).toDouble() / NANOS_PER_HOUR).toFloat())
                .coerceAtLeast(280.dp)
            val ticks = remember(axis, chartHeight) { axis.ticks(chartHeight) }
            val density = LocalDensity.current
            val dayWidthPx = with(density) { dayWidth.roundToPx() }
            val nowY = with(density) {
                axis.position(now, chartHeight).roundToPx().coerceAtMost(chartHeight.roundToPx() - 1)
            }
            val horizontalMax = horizontal.maxValue
            val verticalMax = vertical.maxValue
            val horizontalViewport = horizontal.viewportSize
            val verticalViewport = vertical.viewportSize
            LaunchedEffect(locateToday, horizontalMax, verticalMax, todayIndex, dayWidthPx, horizontalViewport, verticalViewport) {
                val measured = horizontalMax != Int.MAX_VALUE && verticalMax != Int.MAX_VALUE &&
                    horizontalViewport > 0 && verticalViewport > 0
                if (measured && (!positioned || locateToday)) {
                    if (todayIndex >= 0) {
                        val visibleDays = (horizontalViewport / dayWidthPx).coerceAtLeast(1)
                        val firstVisibleDay = (todayIndex - (visibleDays - 1) / 2).coerceAtLeast(0)
                        horizontal.scrollTo((dayWidthPx * firstVisibleDay).coerceIn(0, horizontalMax))
                        val timeOffset = (nowY - verticalViewport / 3).coerceIn(0, verticalMax)
                        vertical.scrollTo(timeOffset)
                        if (locateToday) onTodayLocated()
                    }
                    positioned = true
                }
            }

            val nowHint by remember(axis, now, todayIndex, dayWidthPx, nowY, horizontalViewport, verticalViewport) {
                derivedStateOf {
                    val todayLeft = todayIndex * dayWidthPx
                    val todayVisible = todayLeft < horizontal.value + horizontalViewport &&
                        todayLeft + dayWidthPx > horizontal.value
                    axis.nowHint(now, todayIndex >= 0, todayVisible, nowY, vertical.value, verticalViewport)
                }
            }
            Column(Modifier.fillMaxSize()) {
                nowHint?.let { hint ->
                    Text(
                        hint,
                        modifier = Modifier.padding(start = 12.dp, end = 12.dp, bottom = 8.dp),
                        style = MaterialTheme.typography.labelLarge,
                        color = colors.primary,
                    )
                }
                Row(Modifier.fillMaxWidth().height(headerHeight)) {
                    Box(Modifier.width(axisWidth))
                    Row(Modifier.weight(1f).horizontalScroll(horizontal)) {
                        for (day in week.days) {
                            val today = day.date == agenda.today
                            Surface(
                                modifier = Modifier.width(dayWidth).height(headerHeight).semantics {
                                    contentDescription = day.date.shortLabel() + if (today) "，今天" else ""
                                },
                                color = if (today) colors.primaryContainer else colors.surface,
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.Center) {
                                    Text(weekdays[day.date.dayOfWeek.ordinal], style = MaterialTheme.typography.labelLarge)
                                    Text("${day.date.month.ordinal + 1}/${day.date.day}",
                                        style = MaterialTheme.typography.titleMedium)
                                }
                            }
                        }
                    }
                }

                if (slots > 0) Row(Modifier.fillMaxWidth().height(allDayHeight).background(colors.surfaceContainer)) {
                    Box(Modifier.width(axisWidth).height(allDayHeight), contentAlignment = Alignment.Center) {
                        Text("全天", style = MaterialTheme.typography.labelMedium)
                    }
                    Row(Modifier.weight(1f).horizontalScroll(horizontal)) {
                        for (day in week.days) {
                            Column(Modifier.width(dayWidth).height(allDayHeight)) {
                                val visible = if (day.allDay.size <= slots) day.allDay.size else slots - 1
                                for (event in day.allDay.take(visible)) {
                                    AllDayTile(event.title) { openEvent(event.eventId.toString()) }
                                }
                                if (day.allDay.size > slots) {
                                    val remaining = day.allDay.size - visible
                                    AllDayTile(if (visible == 0) "全天 $remaining 项" else "另有 $remaining 项") {
                                        allDayDate = day.date.toString()
                                    }
                                }
                            }
                        }
                    }
                }

                Row(Modifier.weight(1f).fillMaxWidth().verticalScroll(vertical)) {
                    WeekTimeAxis(
                        axis, ticks, chartHeight, axisWidth,
                        now.takeIf { todayIndex >= 0 && it in axis.start..axis.end },
                    )
                    Row(Modifier.weight(1f).horizontalScroll(horizontal)) {
                        for (day in week.days) {
                            val today = day.date == agenda.today
                            WeekDayColumn(day, axis, ticks, chartHeight, dayWidth, now.takeIf { today }, openEvent)
                        }
                    }
                }
            }
        }
    }
    val expandedDay = week.days.firstOrNull { it.date.toString() == allDayDate }
    if (expandedDay != null) AlertDialog(
        onDismissRequest = { allDayDate = null },
        title = { Text("${expandedDay.date.shortLabel()} · 全天") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                for (event in expandedDay.allDay) {
                    EventRow(event, agenda, onOpen = {
                        allDayDate = null
                        openEvent(event.eventId.toString())
                    })
                }
            }
        },
        confirmButton = { TextButton(onClick = { allDayDate = null }) { Text("关闭") } },
    )
}

@Composable
private fun AllDayTile(title: String, open: () -> Unit) {
    Surface(onClick = open, modifier = Modifier.fillMaxWidth().height(36.dp).padding(2.dp),
        shape = MaterialTheme.shapes.small, color = MaterialTheme.colorScheme.secondaryContainer) {
        Box(Modifier.padding(horizontal = 4.dp), contentAlignment = Alignment.CenterStart) {
            Text(title, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun WeekTimeAxis(axis: DayTimeRange, ticks: List<Long>, height: Dp, width: Dp, now: Long?) {
    val colors = MaterialTheme.colorScheme
    val labelHeight = 26.dp
    Box(Modifier.width(width).height(height)) {
        for (tick in ticks) {
            val y = axis.position(tick, height)
            if (now == null || kotlin.math.abs((y - axis.position(now, height)).value) > labelHeight.value) {
                Box(Modifier.offset(y = (y - labelHeight / 2).coerceIn(0.dp, height - labelHeight))
                    .fillMaxWidth().height(labelHeight).padding(end = 5.dp), contentAlignment = Alignment.CenterEnd) {
                    Text(shortTime(tick), style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                }
            }
        }
        if (now != null) {
            val y = axis.position(now, height)
            Surface(
                modifier = Modifier.offset(y = (y - labelHeight / 2).coerceIn(0.dp, height - labelHeight))
                    .align(Alignment.TopEnd).semantics { contentDescription = "现在 ${shortTime(now)}" },
                shape = MaterialTheme.shapes.extraSmall,
                color = colors.primary,
                contentColor = colors.onPrimary,
            ) {
                Box(Modifier.height(labelHeight).padding(horizontal = 4.dp), contentAlignment = Alignment.Center) {
                    Text(shortTime(now), style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}

@Composable
@Suppress("DestructuringDeclaration")
private fun WeekDayColumn(
    day: WeekDay, axis: DayTimeRange, ticks: List<Long>, height: Dp, width: Dp, now: Long?,
    openEvent: (String) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val lineColor = colors.outlineVariant
    val nowLine = now?.takeIf { it in axis.start..axis.end }
    val blocks = remember(day, axis) { day.timelineBlocks(axis) }
    Box(Modifier.width(width).height(height).clipToBounds().drawBehind {
        drawLine(lineColor, Offset.Zero, Offset(0f, size.height))
        for (tick in ticks) {
            val y = axis.position(tick, height).toPx().coerceAtMost(size.height - 1f)
            drawLine(lineColor, Offset(0f, y), Offset(size.width, y))
        }
    }) {
        for (block in blocks) {
            val laneWidth = width / block.laneCount
            val gap = minOf(2.dp, laneWidth / 4)
            val top = axis.position(block.visibleTime.start, height)
            val bottom = axis.position(block.visibleTime.end, height)
            val before = block.visibleTime.start > block.segment.time.start
            val after = block.visibleTime.end < block.segment.time.end
            val event = block.segment.event
            val title = (if (before) "↑ " else "") + event.title + if (after) " ↓" else ""
            val displayedTitle = when {
                before && after -> "↕ ${event.title}"
                before -> "↑ ${event.title}"
                after -> "↓ ${event.title}"
                else -> event.title
            }
            val start = shortTime(block.segment.time.start)
            val end = shortTime(block.segment.time.end)
            val time = "$start–$end"
            val blockHeight = bottom - top
            val compact = laneWidth < 92.dp
            Surface(
                onClick = { openEvent(event.eventId.toString()) },
                modifier = Modifier.offset(x = laneWidth * block.lane + gap, y = top)
                    .width(laneWidth - gap * 2).height((bottom - top).coerceAtLeast(1.dp))
                    .semantics { contentDescription = "$title，$time" },
                shape = MaterialTheme.shapes.extraSmall,
                color = colors.secondaryContainer,
                border = if (before || after) BorderStroke(1.dp, colors.primary) else null,
            ) {
                Column(Modifier.padding(horizontal = gap)) {
                    Text(displayedTitle, style = MaterialTheme.typography.labelMedium,
                        maxLines = if (compact && blockHeight >= 80.dp) 2 else 1, overflow = TextOverflow.Ellipsis)
                    if (blockHeight >= 42.dp) {
                        val splitTime = compact && blockHeight >= 65.dp
                        Text(when {
                            splitTime -> "$start\n$end"
                            compact -> start
                            else -> time
                        }, style = MaterialTheme.typography.labelSmall, maxLines = if (splitTime) 2 else 1,
                            overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        if (nowLine != null) Box(Modifier.fillMaxSize().drawBehind {
            val y = axis.position(nowLine, height).toPx().coerceIn(1f, size.height - 1f)
            drawLine(colors.primary, Offset(0f, y), Offset(size.width, y), strokeWidth = 2.dp.toPx())
        })
    }
}

internal fun DayTimeRange.nowHint(
    now: Long, hasToday: Boolean, todayVisible: Boolean, nowY: Int, scrollY: Int, viewportHeight: Int,
): String? {
    if (!hasToday) return null
    val label = "现在 ${shortTime(now)}"
    return when {
        now < start -> "$label · 早于显示时段"
        now > end -> "$label · 晚于显示时段"
        viewportHeight <= 0 -> null
        nowY < scrollY -> "↑ $label"
        nowY >= scrollY + viewportHeight -> "↓ $label"
        !todayVisible -> "$label · 今天列未显示"
        else -> null
    }
}

private fun DayTimeRange.position(time: Long, height: Dp): Dp =
    height * ((time.coerceIn(start, end) - start).toDouble() / (end - start)).toFloat()

private fun DayTimeRange.ticks(height: Dp): List<Long> = buildList {
    val options = listOf(NANOS_PER_MINUTE, 5 * NANOS_PER_MINUTE, 15 * NANOS_PER_MINUTE, 30 * NANOS_PER_MINUTE, NANOS_PER_HOUR)
    val step = options.firstOrNull { height.value * it / (end - start) >= 34 } ?: NANOS_PER_HOUR
    add(start)
    var tick = (start / step + 1) * step
    while (tick < end) {
        val y = position(tick, height)
        if (y >= 28.dp && height - y >= 28.dp) add(tick)
        tick += step
    }
    add(end)
}

private fun shortTime(nanos: Long): String = dayTimeLabel(nanos).take(5)
