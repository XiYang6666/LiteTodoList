package top.xiyang6666.lite_todo_list.android.ui.conflict

import top.xiyang6666.lite_todo_list.android.ui.editor.slotLabel
import top.xiyang6666.lite_todo_list.core.model.FieldValue
import top.xiyang6666.lite_todo_list.core.model.Todo
import top.xiyang6666.lite_todo_list.core.record.RecordValue
import top.xiyang6666.lite_todo_list.core.record.SharedDateRange
import top.xiyang6666.lite_todo_list.core.record.SharedRecurrence
import top.xiyang6666.lite_todo_list.core.record.SharedTime
import top.xiyang6666.lite_todo_list.core.record.SharedTimeSlot

internal data class Difference(val label: String, val local: Any?, val remote: Any?) {
    val changed get() = local != remote
}

internal fun differences(local: RecordValue?, remote: RecordValue?): List<Difference> {
    val left = local.fields()
    val right = remote.fields()
    return (left.keys + right.keys).map { Difference(it, left[it], right[it]) }
}

// Compare model values before formatting, including reference IDs, precision and revision order.
private fun RecordValue?.fields(): Map<String, Any?> = buildMap {
    fun task(todo: Todo) {
        put("标题", todo.title)
        put("描述", todo.description)
        put("发布时间", todo.publishAt)
        put("截止时间", todo.deadline)
        put("按当天结束计算", todo.deadlineAtEndOfDay)
        put("来源模板", todo.immediateSource?.titleAtPublication)
        put("来源模板 ID", todo.immediateSource?.templateId?.toString())
        put("分类", todo.categoryId)
        put("状态", todo.status)
    }
    put("记录", if (this@fields == null) "已删除" else "存在")
    when (val record = this@fields) {
        null -> Unit
        is RecordValue.Todo -> task(record.todo)
        is RecordValue.TodoOccurrence -> with(record.occurrence) {
            task(todo)
            put("待办模板 ID", id.templateId.toString())
            put("发布日期", date)
        }
        is RecordValue.Category -> with(record.category) {
            put("名称", name)
            put("色相", "$hue°")
            put("创建时间", createdAt)
        }
        is RecordValue.CategoryOrder -> put("分类顺序", record.categoryIds)
        is RecordValue.Settings -> put("默认时区", record.defaultZoneId)
        is RecordValue.Event -> with(record.event) {
            put("标题", title)
            put("描述", description)
            put("分类", categoryId)
            put("时区", zoneId)
            rules.forEachIndexed { i, rule -> put("事件规则 ${i + 1}", rule) }
            for (patch in exclusions + additions) {
                val time = when (val slot = patch.slot) {
                    null -> "全天"
                    is FieldValue.Reference -> "关联时段 ${slot.id}"
                    is FieldValue.Literal -> slot.value.slotLabel()
                }
                put("例外 ${patch.date} $time", if (patch in exclusions) "取消" else "额外添加")
            }
        }
        is RecordValue.TodoTemplateHistory -> record.history.revisions.forEachIndexed { i, revision ->
            val prefix = "修订 ${i + 1} · "
            put(prefix + "生效时间", revision.effectiveAt)
            put(prefix + "状态", if (revision.template == null) "已停用" else "已启用")
            revision.template?.let { template ->
                put(prefix + "标题", template.title)
                put(prefix + "描述", template.description)
                put(prefix + "分类", template.categoryId)
                put(prefix + "时区", template.zoneId)
                put(prefix + "截止规则", template.deadlineRule)
                template.rules.forEachIndexed { index, rule -> put(prefix + "发布规则 ${index + 1}", rule) }
            }
        }
        is SharedTime -> {
            put("名称", record.name)
            put("已归档", record.archived)
            when (record) {
                is SharedTimeSlot -> put("时间段", record.value)
                is SharedDateRange -> put("日期范围", record.value)
                is SharedRecurrence -> put("重复规则", record.value)
            }
        }
    }
}
