package top.xiyang6666.lite_todo_list.android.ui.components

import androidx.compose.runtime.remember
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
import top.xiyang6666.lite_todo_list.android.calendar.monthWindow

@Composable
internal fun CalendarMonthGrid(month: LocalDate, dayContent: @Composable (LocalDate, Modifier) -> Unit) {
    val weeks = remember(month.year, month.month) {
        val range = monthWindow(month)
        val days = List(range.start.dayOfWeek.ordinal) { null } + range.map { it }
        val cells = days + List((7 - days.size % 7) % 7) { null }
        cells.chunked(7)
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth()) {
            for (weekday in weekdays) Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                Text(weekday, style = MaterialTheme.typography.labelSmall)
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
