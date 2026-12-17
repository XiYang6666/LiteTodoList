package top.xiyang6666.lite_todo_list.android.ui.calendar

import top.xiyang6666.lite_todo_list.android.R
import androidx.compose.ui.res.stringResource
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.PathEffect
import kotlinx.coroutines.launch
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
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.ui.res.painterResource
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
import top.xiyang6666.lite_todo_list.android.ui.agenda.LocalCategories
import top.xiyang6666.lite_todo_list.android.ui.agenda.tint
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
    entryDirection: Int,
    weekSwipe: Modifier,
    locateToday: Boolean,
    onTodayLocated: () -> Unit,
) {
    val week = remember(dates, agenda.calendarEvents, agenda.zone, settings) {
        weekSchedule(dates, agenda.calendarEvents, agenda.zone, settings)
    }
    val todayIndex = week.days.indexOfFirst { it.date == agenda.today }
    val now = agenda.now.toLocalDateTime(agenda.zone).time.toNanosecondOfDay()
    var allDayDate by rememberSaveable { mutableStateOf<String?>(null) }
    var showFullDay by remember(dates, settings) { mutableStateOf(false) }
    var revealNow by remember { mutableStateOf(false) }
    val axis = if (showFullDay) DayTimeRange(0, 24 * NANOS_PER_HOUR) else week.axis
    val colors = MaterialTheme.colorScheme
    val todayTint = colors.primary.copy(alpha = 0.09f)
    Column(modifier) {
        Column(Modifier.fillMaxWidth().then(weekSwipe)) {
            TextButton(onClick = openSettings, modifier = Modifier.padding(horizontal = 4.dp)) {
                val mode = if (showFullDay) "临时显示全天" else if (settings.automaticTimeRange) "自动时间范围" else "手动时间范围"
                Text("$mode ${dayTimeLabel(axis.start)}–${dayTimeLabel(axis.end)}")
            }
            val note = when {
                week.hasHiddenTime && !showFullDay -> "当前时间范围外还有事件"
                week.days.all { it.timed.isEmpty() } -> "本周没有分时段事件"
                else -> null
            }
            note?.let {
                Text(it, Modifier.padding(start = 12.dp, end = 12.dp, bottom = 8.dp),
                    style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
        }
        BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
            val axisWidth = 72.dp
            val viewport = (maxWidth - axisWidth).coerceAtLeast(0.dp)
            val dayWidth = (viewport / 7).coerceAtLeast(116.dp)
            val headerHeight = 74.dp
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
            // Seed both scroll states before the first layout. ScrollState clamps to measured bounds.
            val widthPx = with(density) { viewport.roundToPx() }
            val heightPx = with(density) { (maxHeight - headerHeight - allDayHeight).roundToPx().coerceAtLeast(0) }
            val visibleDays = (widthPx / dayWidthPx).coerceAtLeast(1)
            val firstDay = (todayIndex - (visibleDays - 1) / 2).coerceAtLeast(0)
            val todayX = firstDay * dayWidthPx
            val initialX = when {
                entryDirection < 0 -> (week.days.size * dayWidthPx - widthPx).coerceAtLeast(0)
                entryDirection > 0 -> 0
                else -> todayX
            }
            val initialY = if (todayIndex < 0) 0 else (nowY - heightPx / 3).coerceAtLeast(0)
            val horizontal = rememberScrollState(initialX)
            val vertical = rememberScrollState(initialY)
            val horizontalViewport = horizontal.viewportSize.takeIf { it > 0 } ?: widthPx
            val verticalViewport = vertical.viewportSize.takeIf { it > 0 } ?: heightPx
            suspend fun locate() = kotlinx.coroutines.coroutineScope {
                launch { horizontal.animateScrollTo(todayX) }
                vertical.animateScrollTo(initialY)
            }
            LaunchedEffect(locateToday, revealNow, todayIndex, showFullDay) {
                if ((locateToday || revealNow) && todayIndex >= 0) {
                    if (now !in axis.start..axis.end) showFullDay = true
                    else {
                        try {
                            if (locateToday) locate() else vertical.animateScrollTo(initialY)
                        } finally {
                            revealNow = false
                            onTodayLocated()
                        }
                    }
                }
            }
            val scope = rememberCoroutineScope()
            val indicators by remember(axis, now, todayIndex, dayWidthPx, nowY, horizontalViewport, verticalViewport) {
                derivedStateOf {
                    axis.nowIndicators(now, todayIndex, dayWidthPx, horizontal.value, horizontalViewport,
                        nowY, vertical.value, verticalViewport)
                }
            }
            val edge = remember(scope, horizontalViewport) { WeekScrollConnection(scope, horizontalViewport) }
            val days = Modifier.weekStretch(edge).horizontalScroll(horizontal, overscrollEffect = null)
            Column(Modifier.fillMaxSize().nestedScroll(edge)) {
                Row(Modifier.fillMaxWidth().height(headerHeight)) {
                    Box(Modifier.width(axisWidth))
                    Row(Modifier.weight(1f).then(days)) {
                        for (day in week.days) {
                            val today = day.date == agenda.today
                            Surface(
                                modifier = Modifier.width(dayWidth).height(headerHeight).semantics {
                                    contentDescription = day.date.shortLabel() + if (today) "，今天" else ""
                                },
                                color = if (today) colors.primaryContainer else colors.surface,
                            ) {
                                Column(Modifier.padding(top = 18.dp), horizontalAlignment = Alignment.CenterHorizontally,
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
                    Row(Modifier.weight(1f).then(days)) {
                        for (day in week.days) {
                            Column(Modifier.width(dayWidth).height(allDayHeight)
                                .then(if (day.date == agenda.today) Modifier.background(todayTint) else Modifier)) {
                                val visible = if (day.allDay.size <= slots) day.allDay.size else slots - 1
                                for (event in day.allDay.take(visible)) {
                                    AllDayTile(event.title, event.categoryId, event.description.isNotBlank()) { openEvent(event.eventId.toString()) }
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
                    val dash = remember(density) {
                        with(density) { PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx())) }
                    }
                    // Draw once in week coordinates so dashes keep their phase across column seams.
                    Row(Modifier.weight(1f).then(days).drawWithContent {
                        drawContent()
                        if (todayIndex >= 0 && now in axis.start..axis.end) {
                            val stroke = 1.dp.toPx()
                            val y = axis.position(now, chartHeight).toPx().coerceIn(stroke / 2, size.height - stroke / 2)
                            drawLine(colors.primary.copy(alpha = 0.65f), Offset(0f, y), Offset(size.width, y),
                                strokeWidth = stroke, pathEffect = dash)
                        }
                    }) {
                        for (day in week.days) {
                            val background = if (day.date == agenda.today) Modifier.background(todayTint) else Modifier
                            WeekDayColumn(day, axis, ticks, chartHeight, dayWidth, background, openEvent)
                        }
                    }
                }
            }
            Box(Modifier.fillMaxWidth().padding(start = axisWidth)) {
                for (arrow in listOf("←", "→")) {
                    AxisIndicator(indicators.date == arrow, Modifier.align(
                        if (arrow == "←") Alignment.TopStart else Alignment.TopEnd),
                        if (arrow == "←") "← 今天" else "今天 →", "定位到今天") {
                        scope.launch { horizontal.animateScrollTo(todayX) }
                    }
                }
            }
            Box(Modifier.fillMaxSize().padding(top = headerHeight + allDayHeight)) {
                for (arrow in listOf("↑", "↓")) {
                    androidx.compose.animation.AnimatedVisibility(
                        indicators.time == arrow,
                        modifier = Modifier.align(if (arrow == "↑") Alignment.TopStart else Alignment.BottomStart),
                        enter = fadeIn(), exit = fadeOut(),
                    ) {
                        Surface(
                            modifier = Modifier.width(axisWidth).semantics {
                                contentDescription = "定位到当前时间 ${shortTime(now)}"
                            }.clickable {
                                if (now !in axis.start..axis.end) revealNow = true
                                else scope.launch { vertical.animateScrollTo(initialY) }
                            },
                            shape = MaterialTheme.shapes.extraSmall,
                            color = colors.primary, contentColor = colors.onPrimary,
                        ) {
                            TimeLabel(now, arrow)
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
        confirmButton = { TextButton(onClick = { allDayDate = null }) { Text(stringResource(R.string.action_close)) } },
    )
}

@Composable
private fun AllDayTile(title: String, categoryId: kotlin.uuid.Uuid? = null, hasNote: Boolean = false, open: () -> Unit) {
    Surface(onClick = open, modifier = Modifier.fillMaxWidth().height(36.dp).padding(2.dp),
        shape = MaterialTheme.shapes.small, color = LocalCategories.current[categoryId]?.tint(true) ?: MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSurface) {
        Row(Modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (hasNote) NoteIcon()
        }
    }
}

@Composable
private fun NoteIcon() {
    Icon(painterResource(R.drawable.ic_note), "有备注", Modifier.size(14.dp))
}

internal fun weekNoteLines(available: Float, lineHeight: Float): Int =
    (available / lineHeight).toInt().coerceAtLeast(0)

private val timeLabelHeight = 26.dp

@Composable
private fun TimeLabel(time: Long, arrow: String? = null,
    color: androidx.compose.ui.graphics.Color = androidx.compose.material3.LocalContentColor.current,
) {
    Row(Modifier.fillMaxWidth().height(timeLabelHeight).padding(end = 5.dp),
        horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
        val style = MaterialTheme.typography.labelMedium
        if (arrow != null) Text(arrow, Modifier.padding(end = 3.dp), style = style)
        Text(shortTime(time), color = color, style = style.copy(fontFeatureSettings = "tnum"), maxLines = 1)
    }
}

@Composable
private fun WeekTimeAxis(axis: DayTimeRange, ticks: List<Long>, height: Dp, width: Dp, now: Long?) {
    val colors = MaterialTheme.colorScheme
    val labelHeight = timeLabelHeight
    Box(Modifier.width(width).height(height)) {
        for (tick in ticks) {
            val y = axis.position(tick, height)
            if (now == null || kotlin.math.abs((y - axis.position(now, height)).value) > labelHeight.value) {
                Box(Modifier.offset(y = (y - labelHeight / 2).coerceIn(0.dp, height - labelHeight))
                    .fillMaxWidth()) {
                    TimeLabel(tick, color = colors.onSurfaceVariant)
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
                TimeLabel(now)
            }
        }
    }
}

@Composable
@Suppress("DestructuringDeclaration")
private fun WeekDayColumn(
    day: WeekDay, axis: DayTimeRange, ticks: List<Long>, height: Dp, width: Dp, modifier: Modifier,
    openEvent: (String) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val lineColor = colors.outlineVariant
    val blocks = remember(day, axis) { day.timelineBlocks(axis) }
    Box(modifier.width(width).height(height).clipToBounds().drawBehind {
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
            val start = dayTimeLabel(block.segment.time.start)
            val end = dayTimeLabel(block.segment.time.end)
            val time = "$start–$end"
            val blockHeight = bottom - top
            val compact = laneWidth < 92.dp
            Surface(
                onClick = { openEvent(event.eventId.toString()) },
                modifier = Modifier.offset(x = laneWidth * block.lane + gap, y = top)
                    .width(laneWidth - gap * 2).height((bottom - top).coerceAtLeast(1.dp))
                    .semantics { contentDescription = "$title，$time" },
                shape = MaterialTheme.shapes.extraSmall,
                color = LocalCategories.current[event.categoryId]?.tint(true) ?: colors.secondaryContainer,
                contentColor = colors.onSurface,
                border = if (before || after) BorderStroke(1.dp, colors.primary) else null,
            ) {
                Column(Modifier.padding(horizontal = gap)) {
                    val titleLines = if (compact && blockHeight >= 80.dp) 2 else 1
                    val splitTime = compact && blockHeight >= 65.dp
                    val timeLines = if (splitTime) 2 else if (blockHeight >= 42.dp) 1 else 0
                    val typography = MaterialTheme.typography
                    val showNoteIcon = laneWidth >= 64.dp && with(LocalDensity.current) {
                        val remaining = blockHeight.toPx() - typography.labelMedium.lineHeight.toPx() * titleLines
                        val line = typography.labelSmall.lineHeight.toPx()
                        weekNoteLines(remaining - timeLines * line, line) == 0
                    }
                    val hasNote = event.description.isNotBlank()
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(displayedTitle, Modifier.weight(1f), style = typography.labelMedium,
                            maxLines = titleLines, overflow = TextOverflow.Ellipsis)
                        if (hasNote && showNoteIcon) NoteIcon()
                    }
                    if (timeLines > 0) {
                        Text(when {
                            splitTime -> "$start\n$end"
                            compact -> start
                            else -> time
                        }, style = MaterialTheme.typography.labelSmall, maxLines = if (splitTime) 2 else 1,
                            overflow = TextOverflow.Ellipsis)
                    }
                    if (hasNote) BoxWithConstraints {
                        // Use the actual space left when a two-line title fits on one line.
                        val lineHeight = with(LocalDensity.current) { typography.labelSmall.lineHeight.toPx() }
                        val lines = weekNoteLines(constraints.maxHeight.toFloat(), lineHeight)
                        if (lines > 0) Text(event.description.trim(), maxLines = lines,
                            overflow = TextOverflow.Ellipsis, style = typography.labelSmall, color = colors.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@Composable
private fun AxisIndicator(visible: Boolean, modifier: Modifier, label: String, description: String, click: () -> Unit) {
    androidx.compose.animation.AnimatedVisibility(visible, modifier, fadeIn(), fadeOut()) {
        val colors = MaterialTheme.colorScheme
        Surface(shape = MaterialTheme.shapes.small,
            modifier = Modifier.clickable(onClick = click).semantics { contentDescription = description },
            color = colors.primary, contentColor = colors.onPrimary) {
            Box(Modifier.padding(horizontal = 6.dp, vertical = 2.dp), contentAlignment = Alignment.Center) {
                Text(label,
                    style = MaterialTheme.typography.labelSmall, maxLines = 1)
            }
        }
    }
}

internal data class AxisIndicators(val date: String = "", val time: String = "")

internal fun DayTimeRange.nowIndicators(
    now: Long, todayIndex: Int, dayWidth: Int, scrollX: Int, viewportWidth: Int,
    nowY: Int, scrollY: Int, viewportHeight: Int,
): AxisIndicators {
    if (todayIndex < 0) return AxisIndicators()
    val left = todayIndex * dayWidth - scrollX
    val date = when {
        viewportWidth <= 0 -> ""
        left + dayWidth <= 0 -> "←"
        left >= viewportWidth -> "→"
        else -> ""
    }
    val time = when {
        viewportHeight <= 0 -> ""
        now < start || nowY < scrollY -> "↑"
        now > end || nowY >= scrollY + viewportHeight -> "↓"
        else -> ""
    }
    return AxisIndicators(date, time)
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
