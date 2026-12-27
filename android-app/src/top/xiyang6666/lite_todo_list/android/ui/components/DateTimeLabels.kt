package top.xiyang6666.lite_todo_list.android.ui.components

import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateRange
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import top.xiyang6666.lite_todo_list.core.sync.CalendarEvent

internal const val NO_DEADLINE_LABEL = "无截止时间"
internal val weekdays = listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")

internal fun LocalDate.shortLabel(): String = "${year}年${month.ordinal + 1}月${day}日"

internal fun LocalDateRange.shortLabel(): String =
    if (isEmpty()) "无匹配日期" else if (start == endInclusive) start.shortLabel() else "${start.shortLabel()} 至 ${endInclusive.shortLabel()}"

internal fun LocalTime.shortLabel(minutePrecision: Boolean = false): String =
    if (minutePrecision) LocalTime(hour, minute).toString() else toString()

internal fun CalendarEvent.timeLabel(zone: TimeZone, withDate: Boolean): String {
    val from = start?.toLocalDateTime(zone)
    val until = endExclusive?.toLocalDateTime(zone)
    if (from == null || until == null) return if (withDate) "${date.shortLabel()} · 全天" else "全天"
    val crossesDay = from.date != until.date
    val prefix = if (withDate || crossesDay) "${from.date.shortLabel()} · " else ""
    val endDate = if (crossesDay) "${until.date.shortLabel()} " else ""
    return "$prefix${from.time.shortLabel()}–$endDate${until.time.shortLabel()}"
}
