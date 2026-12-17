package top.xiyang6666.lite_todo_list.android.ui.agenda

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import top.xiyang6666.lite_todo_list.android.agenda.Agenda
import top.xiyang6666.lite_todo_list.android.agenda.isTemplateOccurrence
import top.xiyang6666.lite_todo_list.android.agenda.lastTemplate
import top.xiyang6666.lite_todo_list.core.sync.CalendarTodo
import kotlin.uuid.Uuid

internal fun CalendarTodo.sourceLabel(): String = when {
    isTemplateOccurrence -> "模板自动发布"
    immediateSource != null -> "模板立即发布"
    else -> "普通新建"
}

internal data class TemplateDetails(
    val id: Uuid,
    val publishedTitle: String,
    val currentTitle: String?,
    val stopped: Boolean,
)

internal fun CalendarTodo.templateDetails(agenda: Agenda): TemplateDetails? {
    // An automatic occurrence keeps the title from the revision that published it.
    val id = if (isTemplateOccurrence) Uuid.parse(this.id.substringBefore('/')) else immediateSource?.templateId ?: return null
    val history = agenda.templates.firstOrNull { it.meta.id == id }?.item
    return TemplateDetails(id, immediateSource?.titleAtPublication ?: title, history?.lastTemplate?.title,
        stopped = history != null && history.current == null)
}

@Composable
internal fun TodoSourceDetails(todo: CalendarTodo, agenda: Agenda, open: (Uuid) -> Unit) {
    Text("来源  ${todo.sourceLabel()}")
    val source = todo.templateDetails(agenda) ?: return
    if (source.currentTitle == null) {
        Text("来源模板  ${source.publishedTitle}（暂不可用）")
    } else {
        TextButton(onClick = { open(source.id) }) {
            val state = if (source.stopped) "（已停用）" else ""
            Text("查看来源模板「${source.currentTitle}」$state")
        }
        if (source.publishedTitle != source.currentTitle) {
            Text("发布时名称  ${source.publishedTitle}", style = MaterialTheme.typography.bodySmall)
        }
    }
    if (todo.isTemplateOccurrence) {
        Text("本次待办不能单独编辑或删除，可复制为独立待办。",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
