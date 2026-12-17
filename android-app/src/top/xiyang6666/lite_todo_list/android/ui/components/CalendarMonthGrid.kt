package top.xiyang6666.lite_todo_list.android.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.ui.graphics.Color
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Surface
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.runtime.remember
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.datetime.LocalDate
import kotlinx.datetime.DayOfWeek
import top.xiyang6666.lite_todo_list.android.calendar.monthWindow

internal val LocalFirstDayOfWeek = compositionLocalOf { DayOfWeek.MONDAY }

internal fun monthRows(month: LocalDate, firstDay: DayOfWeek, sixWeeks: Boolean = false): List<List<LocalDate?>> {
    val range = monthWindow(month)
    val offset = (range.start.dayOfWeek.ordinal - firstDay.ordinal + 7) % 7
    val days = List(offset) { null } + range.toList()
    val padding = if (sixWeeks) 6 * 7 - days.size else (7 - days.size % 7) % 7
    return (days + List(padding) { null }).chunked(7)
}

@Composable
internal fun CalendarMonthGrid(
    month: LocalDate,
    pickerRowHeight: Dp? = null,
    dayContent: @Composable (LocalDate, Modifier) -> Unit,
) {
    val firstDay = LocalFirstDayOfWeek.current
    val weeks = remember(month.year, month.month, firstDay, pickerRowHeight) {
        monthRows(month, firstDay, sixWeeks = pickerRowHeight != null)
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth()) {
            for (column in weekdays.indices) Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                Text(weekdays[(firstDay.ordinal + column) % 7], style = MaterialTheme.typography.labelSmall)
            }
        }
        for (week in weeks) {
            Row(Modifier.fillMaxWidth().heightIn(min = pickerRowHeight ?: 0.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                for (day in week) {
                    if (day == null) Spacer(Modifier.weight(1f))
                    else dayContent(day, Modifier.weight(1f))
                }
            }
        }
    }
}

internal fun ColorScheme.calendarDayColor(selected: Boolean, today: Boolean) = when {
    selected -> primaryContainer
    today -> secondaryContainer
    else -> surface
}

@Composable
internal fun CalendarDaySurface(
    day: LocalDate, modifier: Modifier, selected: Boolean, today: Boolean,
    markerLabel: String?, select: (LocalDate) -> Unit, muted: Boolean = false,
    markers: @Composable () -> Unit,
) {
    Surface(
        selected = selected,
        onClick = { select(day) },
        modifier = modifier.heightIn(min = 48.dp).semantics {
            contentDescription = day.shortLabel() + (if (today) "，今天" else "") +
                markerLabel?.let { "，$it" }.orEmpty()
        },
        shape = MaterialTheme.shapes.medium,
        color = animateColorAsState(MaterialTheme.colorScheme.calendarDayColor(selected, today),
            animationSpec = tween(FADE_MS)).value,
    ) {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Text(day.day.toString(), Modifier.padding(vertical = 12.dp),
                color = if (muted) MaterialTheme.colorScheme.outline else LocalContentColor.current)
            Row(Modifier.align(Alignment.BottomCenter).padding(bottom = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp)) { markers() }
        }
    }
}

@Composable
internal fun CalendarDayMarker(color: Color, mark: DayMark = DayMark.AVAILABLE) {
    val bounds = Modifier.size(5.dp)
    Spacer(when (mark) {
        DayMark.AVAILABLE -> bounds.background(color, CircleShape)
        DayMark.CANCELLED -> bounds.border(1.dp, color, CircleShape)
        DayMark.CHANGED -> bounds.background(color)
    })
}
