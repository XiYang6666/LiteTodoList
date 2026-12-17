package top.xiyang6666.lite_todo_list.android.ui.agenda

import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import top.xiyang6666.lite_todo_list.android.R
import top.xiyang6666.lite_todo_list.android.ui.components.shortLabel
import top.xiyang6666.lite_todo_list.android.ui.editor.DeadlineDraft
import top.xiyang6666.lite_todo_list.android.ui.editor.PublicationRuleSummary
import top.xiyang6666.lite_todo_list.core.model.TodoTemplate
import top.xiyang6666.lite_todo_list.core.model.TodoTemplateHistory
import top.xiyang6666.lite_todo_list.core.record.SharedTimeResolver

internal fun TodoTemplateHistory.changeLabel(index: Int): String {
    val template = revisions[index].template ?: return "停用"
    if (index == 0) return "创建"
    val previous = revisions[index - 1].template ?: return "重新启用"
    val fields = buildList {
        if (previous.title != template.title) add("标题")
        if (previous.description != template.description) add("描述")
        if (previous.categoryId != template.categoryId) add("分类")
        if (previous.zoneId != template.zoneId) add("时区")
        if (previous.rules != template.rules) add("发布规则")
        if (previous.deadlineRule != template.deadlineRule) add("截止规则")
    }
    return if (fields.isEmpty()) "保存" else "修改${fields.joinToString("、")}"
}

internal fun TodoTemplateHistory.visibleVersions(counts: List<Int>, showAll: Boolean): List<Int> =
    revisions.indices.reversed().filter { index ->
        showAll || index == 0 || index == revisions.lastIndex || revisions[index].template == null || counts[index] > 0
    }

@Composable
internal fun TemplateHistoryDialog(
    history: TodoTemplateHistory,
    counts: List<Int>,
    zone: TimeZone,
    resolver: SharedTimeResolver,
    close: () -> Unit,
) {
    val revisions = history.revisions
    var showAll by rememberSaveable { mutableStateOf(false) }
    val visible = remember(history, counts, showAll) { history.visibleVersions(counts, showAll) }
    AlertDialog(
        onDismissRequest = close,
        title = {
            Column {
                Text("历史版本（${visible.size}/${revisions.size}）")
                Row(
                    Modifier.fillMaxWidth().toggleable(showAll, role = Role.Switch) { showAll = it },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("显示全部版本", Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                    Switch(checked = showAll, onCheckedChange = null)
                }
            }
        },
        text = {
            LazyColumn(Modifier.fillMaxWidth()) {
                item {
                    if (visible.size < revisions.size) {
                        Text("已隐藏 ${revisions.size - visible.size} 个未自动发布待办的中间版本",
                            style = MaterialTheme.typography.bodySmall)
                    }
                    Text("生效时间按 $zone 显示", style = MaterialTheme.typography.bodySmall)
                }
                items(visible.size, key = { revisions[visible[it]].effectiveAt.toString() }) { offset ->
                    val index = visible[offset]
                    val revision = revisions[index]
                    val template = revision.template
                    val local = revision.effectiveAt.toLocalDateTime(zone)
                    var expanded by rememberSaveable { mutableStateOf(false) }
                    val action = if (expanded) "收起" else "展开"
                    if (offset > 0) HorizontalDivider()
                    Row(
                        Modifier.fillMaxWidth().clickable(enabled = template != null, onClickLabel = action) {
                            expanded = !expanded
                        }.padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            val current = if (offset == 0) "当前 · " else ""
                            Text("${current}版本 ${index + 1} · ${history.changeLabel(index)}",
                                style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                            Text("${local.date.shortLabel()} ${local.time.toString().substringBefore('.')}",
                                style = MaterialTheme.typography.bodySmall)
                            if (template != null) Text(template.title)
                            Text("已自动发布 ${counts[index]} 条待办", style = MaterialTheme.typography.bodySmall)
                        }
                        if (template != null) Icon(
                            painterResource(R.drawable.ic_expand), contentDescription = null,
                            modifier = Modifier.rotate(if (expanded) 180f else 0f),
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                    if (expanded && template != null) {
                        Column(Modifier.padding(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            when (val id = template.categoryId) {
                                null -> Text("未分类")
                                in LocalCategories.current -> CategoryLabel(id)
                                else -> Text("原分类已删除")
                            }
                            if (template.description.isNotBlank()) Text(template.description)
                            TemplateRules(template, resolver, useSnapshot = true)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = close) { Text(stringResource(R.string.action_close)) } },
    )
}

@Composable
internal fun TemplateRules(template: TodoTemplate, resolver: SharedTimeResolver, useSnapshot: Boolean) {
    Text("时区 ${template.zoneId}")
    template.rules.forEachIndexed { index, rule ->
        val number = if (template.rules.size > 1) " ${index + 1}" else ""
        Text(stringResource(R.string.publication_rule) + number, style = MaterialTheme.typography.titleMedium)
        PublicationRuleSummary(rule, showConditions = true, resolver = resolver, useSnapshot = useSnapshot)
    }
    Text(stringResource(R.string.deadline_rule), style = MaterialTheme.typography.titleMedium)
    Text(DeadlineDraft.from(template.deadlineRule).summary())
}
