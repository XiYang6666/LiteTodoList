package top.xiyang6666.lite_todo_list.android.ui.conflict

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import top.xiyang6666.lite_todo_list.android.R
import androidx.compose.ui.unit.dp
import kotlinx.datetime.LocalDateRange
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import top.xiyang6666.lite_todo_list.android.ui.agenda.LocalCategories
import top.xiyang6666.lite_todo_list.android.ui.agenda.label
import top.xiyang6666.lite_todo_list.android.ui.components.shortLabel
import top.xiyang6666.lite_todo_list.android.ui.editor.*
import top.xiyang6666.lite_todo_list.core.model.*
import top.xiyang6666.lite_todo_list.core.record.RecordValue
import top.xiyang6666.lite_todo_list.core.record.SharedTime
import top.xiyang6666.lite_todo_list.core.sync.*
import kotlin.time.Instant
import kotlin.uuid.Uuid

@Composable
internal fun ConflictDialog(
    conflicts: List<SyncConflict>, zone: TimeZone, close: () -> Unit, resolve: (SyncConflict, Boolean) -> Unit,
) {
    var operation by rememberSaveable { mutableStateOf(conflicts.firstOrNull()?.operationId?.toString().orEmpty()) }
    val index = conflicts.indexOfFirst { it.operationId.toString() == operation }
    val current = conflicts.getOrNull(index)
    val shown = remember(operation) { current }
    if (shown == null || current != shown) {
        AlertDialog(onDismissRequest = close, title = { Text("冲突已变化") },
            text = { Text("当前版本已更新或冲突已解决，请重新查看。") },
            confirmButton = { TextButton(close) { Text("关闭") } })
        return
    }
    var confirming by remember(operation) { mutableStateOf<Boolean?>(null) }
    val local = shown.local
    val remote = shown.remote?.value
    val kind = when (local ?: remote) {
        is RecordValue.Todo -> "待办"
        is RecordValue.TodoOccurrence -> "模板生成的待办"
        is RecordValue.TodoTemplateHistory -> "待办模板"
        is RecordValue.Event -> "事件"
        is RecordValue.Category -> "分类"
        is RecordValue.CategoryOrder -> "分类顺序"
        is RecordValue.Settings -> "设置"
        is SharedTime -> "共享时间"
        null -> "记录"
    }
    val name = when (val record = local ?: remote) {
        is RecordValue.Todo -> record.todo.title
        is RecordValue.Event -> record.event.title
        is RecordValue.TodoOccurrence -> "${record.occurrence.todo.title} · ${record.occurrence.id.publishAt}"
        is RecordValue.TodoTemplateHistory -> record.history.revisions.last { it.template != null }.template?.title
        is RecordValue.Category -> record.category.name
        is SharedTime -> record.name
        else -> null
    }
    fun choose(keep: Boolean) {
        if (local == null || remote == null) confirming = keep
        else { resolve(shown, keep); close() }
    }
    key(operation) {
        AlertDialog(onDismissRequest = close, title = { Text("同步冲突 · ${index + 1} / ${conflicts.size}") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(listOfNotNull(kind, name).joinToString(" · "), style = MaterialTheme.typography.titleMedium)
                    if (conflicts.size > 1) Row {
                        TextButton({ operation = conflicts[index - 1].operationId.toString() }, enabled = index > 0) { Text("上一条") }
                        TextButton({ operation = conflicts[index + 1].operationId.toString() }, enabled = index < conflicts.lastIndex) { Text("下一条") }
                    }
                    Text("将采用所选版本的全部内容，另一版本的修改将被放弃。")
                    DifferenceList(local, remote, zone)
                }
            }, confirmButton = {
                Column {
                    TextButton({ choose(true) }) { Text("保留本地版本") }
                    TextButton({ choose(false) }) { Text("采用服务器版本") }
                }
            }, dismissButton = { TextButton(close) { Text("稍后处理") } })
    }
    confirming?.let { keep ->
        val message = when {
            keep && local == null -> "删除服务器上已修改的$kind？"
            keep -> "使用本地版本恢复服务器上已删除的$kind？"
            local == null -> "撤销本地删除，恢复服务器版本？"
            else -> "放弃本地修改并接受服务器上的删除？"
        }
        AlertDialog(onDismissRequest = { confirming = null }, title = { Text(message) },
            confirmButton = { TextButton({ resolve(shown, keep); close() }) { Text("确认") } },
            dismissButton = { TextButton({ confirming = null }) { Text("取消") } })
    }
}

@Composable
internal fun DifferenceList(
    left: RecordValue?, right: RecordValue?, zone: TimeZone,
    leftLabel: String = "本地版本", rightLabel: String = "服务器版本",
) {
    val fields = remember(left, right) { differences(left, right) }
    var all by remember { mutableStateOf(false) }
    TextButton({ all = !all }) { Text(if (all) "仅显示差异" else "查看全部字段（${fields.count { it.changed }} 项差异）") }
    for (field in fields) {
        if (!all && !field.changed) continue
        HorizontalDivider()
        Text(field.label, style = MaterialTheme.typography.titleSmall)
        Text(leftLabel, color = MaterialTheme.colorScheme.primary)
        FieldValueText(field.local, zone)
        Text(rightLabel, color = MaterialTheme.colorScheme.primary)
        FieldValueText(field.remote, zone)
    }
}

@Composable
private fun FieldValueText(value: Any?, zone: TimeZone) {
    val categories = LocalCategories.current
    fun category(id: Uuid) = "${categories[id]?.name ?: "未知分类"}（$id）"
    when (value) {
        null -> Text("无")
        is Boolean -> Text(if (value) "是" else "否")
        is String -> Text(value.ifEmpty { "（空）" })
        is Instant -> Text("${value.toLocalDateTime(zone)} · ${zone.id}（$value）")
        is TodoStatus -> Text(value.label())
        is Uuid -> Text(category(value))
        is List<*> -> Text(value.filterIsInstance<Uuid>().joinToString(" → ", transform = ::category).ifEmpty { "无" })
        is LocalDateRange -> Text(value.shortLabel())
        is DayTimeSlot -> Text("${value.start}–${value.endLabel()}")
        is Recurrence -> RecurrenceSummary(value, true)
        is DeadlineRule -> Text(DeadlineDraft.from(value).summary())
        is TodoPublicationRule -> PublicationRuleSummary(value, true)
        is EventRule -> {
            // A local resolver cannot supply the remote version of a shared field.
            Text(stringResource(value.typeLabel))
            when (value) {
                is EventRule.Once -> Text(value.date.shortLabel())
                is EventRule.Recurring -> {
                    FieldValueText(value.dateRange, zone)
                    value.intervalAnchor?.let { Text("间隔起算日期 ${it.shortLabel()}") }
                }
            }
            when (val schedule = value.daySchedule) {
                EventDaySchedule.AllDay -> Text(stringResource(R.string.rule_all_day))
                is EventDaySchedule.TimeSlots -> schedule.slots.forEach { FieldValueText(it, zone) }
            }
            if (value is EventRule.Recurring) FieldValueText(value.recurrence, zone)
        }
        is FieldValue.Reference<*> -> {
            Text("共享时间引用 · ${value.id}")
            when (val adjustment = value.adjustment) {
                is Adjustment.DateRange -> {
                    adjustment.startLimit?.let { Text("不早于 ${it.shortLabel()}") }
                    adjustment.endLimit?.let { Text("不晚于 ${it.shortLabel()}") }
                }
                is Adjustment.Repeat -> RecurrenceSummary(adjustment.rule, true)
                null -> Unit
            }
        }
        is FieldValue.Literal<*> -> FieldValueText(value.value, zone)
        else -> Text(value.toString())
    }
}
