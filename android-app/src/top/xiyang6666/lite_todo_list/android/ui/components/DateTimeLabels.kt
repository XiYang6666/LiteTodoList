package top.xiyang6666.lite_todo_list.android.ui.components

import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import top.xiyang6666.lite_todo_list.core.sync.CalendarEvent

internal val weekdays = listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")

internal fun LocalDate.shortLabel(): String = "${year}年${month.ordinal + 1}月${day}日"

internal fun LocalTime.shortLabel(): String =
    "${hour.toString().padStart(2, '0')}:${minute.toString().padStart(2, '0')}"

internal fun CalendarEvent.timeLabel(zone: TimeZone, withDate: Boolean): String {
    val from = start?.toLocalDateTime(zone)
    val until = endExclusive?.toLocalDateTime(zone)
    if (from == null || until == null) return if (withDate) "${date.shortLabel()} · 全天" else "全天"
    val crossesDay = from.date != until.date
    val prefix = if (withDate || crossesDay) "${from.date.shortLabel()} · " else ""
    val endDate = if (crossesDay) "${until.date.shortLabel()} " else ""
    return "$prefix${from.time}–$endDate${until.time}"
}
