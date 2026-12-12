package top.xiyang6666.lite_todo_list.android.ui.components

import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime

internal val weekdays = listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")

internal fun LocalDate.shortLabel(): String = "${year}年${month.ordinal + 1}月${day}日"

internal fun LocalTime.shortLabel(): String =
    "${hour.toString().padStart(2, '0')}:${minute.toString().padStart(2, '0')}"
