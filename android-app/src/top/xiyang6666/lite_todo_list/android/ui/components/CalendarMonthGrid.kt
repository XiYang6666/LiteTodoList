package top.xiyang6666.lite_todo_list.android.ui.components

import androidx.compose.runtime.remember
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.datetime.LocalDate
import kotlinx.datetime.DayOfWeek
import top.xiyang6666.lite_todo_list.android.calendar.monthWindow

internal val LocalFirstDayOfWeek = compositionLocalOf { DayOfWeek.MONDAY }

internal fun monthRows(month: LocalDate, firstDay: DayOfWeek): List<List<LocalDate?>> {
    val range = monthWindow(month)
    val offset = (range.start.dayOfWeek.ordinal - firstDay.ordinal + 7) % 7
    val days = List(offset) { null } + range.toList()
    return (days + List((7 - days.size % 7) % 7) { null }).chunked(7)
}

@Composable
internal fun CalendarMonthGrid(month: LocalDate, dayContent: @Composable (LocalDate, Modifier) -> Unit) {
    val firstDay = LocalFirstDayOfWeek.current
    val weeks = remember(month.year, month.month, firstDay) { monthRows(month, firstDay) }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth()) {
            for (column in weekdays.indices) Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                Text(weekdays[(firstDay.ordinal + column) % 7], style = MaterialTheme.typography.labelSmall)
            }
        }
        for (week in weeks) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                for (day in week) {
                    if (day == null) Spacer(Modifier.weight(1f))
                    else dayContent(day, Modifier.weight(1f))
                }
            }
        }
    }
}
