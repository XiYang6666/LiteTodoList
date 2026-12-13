package top.xiyang6666.lite_todo_list.android.ui.editor

import androidx.compose.ui.res.stringResource
import top.xiyang6666.lite_todo_list.android.R
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.Json
import top.xiyang6666.lite_todo_list.android.agenda.Agenda
import top.xiyang6666.lite_todo_list.android.ui.agenda.AgendaViewModel
import top.xiyang6666.lite_todo_list.android.ui.components.*
import top.xiyang6666.lite_todo_list.core.model.*
import top.xiyang6666.lite_todo_list.core.sync.*
import kotlin.uuid.Uuid
import top.xiyang6666.lite_todo_list.android.ui.agenda.RecordEditor
import top.xiyang6666.lite_todo_list.core.RecordEdit

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun SharedTimeManager(agenda: Agenda, actions: AgendaViewModel, close: () -> Unit) {
    var kind by rememberSaveable { mutableStateOf(TimeKind.DATES) }
    var query by rememberSaveable { mutableStateOf("") }
    var archived by rememberSaveable { mutableStateOf(false) }
    var editing by rememberSaveable { mutableStateOf(false) }
    var original by rememberSaveable { mutableStateOf<String?>(null) }
    var target by rememberSaveable { mutableStateOf<String?>(null) }
    var viewing by rememberSaveable { mutableStateOf<String?>(null) }
    fun edit(id: Uuid?, time: SharedTime?) {
        original = time?.let { Json.encodeToString<SharedTime>(it) }
        target = id?.toString()
        editing = true
    }
    if (editing) {
        SharedTimeEditor(agenda, actions, kind, target?.let(Uuid::parse),
            original?.let { Json.decodeFromString<SharedTime>(it) }, { editing = false })
        return
    }
    val records = agenda.resolver.library.entries.filter {
        it.value.kind == kind && it.value.name.contains(query.trim(), true)
    }.sortedBy { it.value.name }
    EditorForm(stringResource(R.string.shared_time_library), "新建${kind.label}", rememberScrollState(), close, primaryIcon = R.drawable.ic_add, submit = { edit(null, null) }) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            TimeKind.entries.forEach { type ->
                FilterChip(kind == type, { kind = type; archived = false }, label = { Text(type.label) })
            }
        }
        OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(stringResource(R.string.search_shared_time)) })
        val count = records.count { it.value.archived }
        for (group in listOf(false, true)) {
            if (group) {
                if (count == 0) break
                TextButton({ archived = !archived }) { Text("${if (archived) "收起" else "展开"}已归档（$count）") }
                if (!archived) break
            } else if (records.size == count) {
                Text(if (query.isBlank() || count > 0) "暂无可用的${kind.label}" else "没有匹配的${kind.label}")
            }
            for ((id, time) in records.filter { it.value.archived == group }) {
                val links = agenda.eventDefinitions.count { it.item.references(id) }
                OutlinedCard(Modifier.fillMaxWidth()) {
                    Row(Modifier.fillMaxWidth().padding(12.dp)) {
                        Column(Modifier.weight(1f)) {
                            Text(time.name, style = MaterialTheme.typography.titleMedium)
                            TimeSummary(time)
                            TextButton({ viewing = id.toString() }, enabled = links > 0) {
                                Text(if (links == 0) "未关联" else "已关联 $links 个事件")
                            }
                        }
                        MoreMenu { hide ->
                            MenuAction(stringResource(R.string.action_edit), hide, icon = R.drawable.ic_edit) { edit(id, time) }
                            MenuAction("复制", hide, icon = R.drawable.ic_content_copy) { edit(null, time) }
                            MenuAction(if (group) "取消归档" else "归档", hide) { actions.archiveTime(id, time) }
                        }
                    }
                }
            }
        }
    }
    viewing?.let { LinkedEvents(agenda, Uuid.parse(it)) { viewing = null } }
}

@Composable
private fun LinkedEvents(agenda: Agenda, id: Uuid, close: () -> Unit) {
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    val events = agenda.eventDefinitions.filter { it.item.references(id) }
    val event = events.find { it.meta.id.toString() == selected }?.item
    AlertDialog(onDismissRequest = close, title = { Text(event?.title ?: "关联事件") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (event == null) events.forEach { entry ->
                    TextButton({ selected = entry.meta.id.toString() }) { Text(entry.item.title) }
                } else {
                    if (event.description.isNotBlank()) Text(event.description)
                    event.zoneId?.let { Text("时区 $it") }
                    event.rules.forEach { EventRuleSummary(it, agenda.resolver, true) }
                }
            }
        }, confirmButton = {
            TextButton({ if (event == null) close() else selected = null }) {
                Text(stringResource(if (event == null) R.string.action_close else R.string.action_back))
            }
        })
}

@Composable
internal fun SharedTimeEditor(
    agenda: Agenda, actions: AgendaViewModel, kind: TimeKind, id: Uuid?, initial: SharedTime?,
    close: () -> Unit, onCreated: ((Uuid, SharedTime, Boolean) -> Unit)? = null,
) {
    var link by rememberSaveable { mutableStateOf(true) }
    RecordEditor(actions, id, initial, close, { key, edit -> onCreated?.invoke(key, (edit as RecordEdit.Time).time, link) }) { original, saveState, submit ->
        SharedTimeForm(agenda, kind, id, original as? SharedTime, close, onCreated != null, link, { link = it }, saveState, submit)
    }
}

@Composable
private fun SharedTimeForm(
    agenda: Agenda, kind: TimeKind, id: Uuid?, initial: SharedTime?, close: () -> Unit,
    creatingLink: Boolean, link: Boolean, setLink: (Boolean) -> Unit, saveState: EditorSave, submit: (RecordEdit) -> Unit,
) {
    var name by rememberSaveable { mutableStateOf(if (!creatingLink) initial?.name.orEmpty() else "") }
    val range = (initial as? SharedDateRange)?.value ?: (agenda.today..agenda.today)
    var from by rememberSaveable { mutableStateOf(range.start.toString()) }
    var through by rememberSaveable { mutableStateOf(range.endInclusive.toString()) }
    val slot = (initial as? SharedTimeSlot)?.value
    var start by rememberSaveable { mutableStateOf(slot?.start?.toString() ?: "09:00") }
    var end by rememberSaveable { mutableStateOf(slot?.endLabel() ?: "10:00") }
    val repeat = rememberRepeatDraft((initial as? SharedRecurrence)?.value)
    val saving = saveState.saving
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    var confirming by rememberSaveable { mutableStateOf(false) }
    var viewing by rememberSaveable { mutableStateOf(false) }
    val links = if (id == null) 0 else agenda.eventDefinitions.count { it.item.references(id) }
    fun value(title: String): SharedTime {
        val archived = id != null && initial?.archived == true
        return when (kind) {
            TimeKind.DATES -> SharedDateRange(title, requireNotNull(dateRange(from, through)) { "日期范围无效" }, archived)
            TimeKind.REPEAT -> SharedRecurrence(title, requireNotNull(repeat.value) { "请至少选择一周中的一天" }, archived)
            TimeKind.SLOT -> SharedTimeSlot(title, eventTimeSlot(start, end), archived)
        }
    }
    fun save(confirmed: Boolean) {
        if (saving) return
        val time = try {
            require(name.isNotBlank()) { "请输入名称" }
            if (!confirmed && links > 0 && initial != null && value(initial.name) != initial) {
                confirming = true
                return
            }
            value(name.trim())
        } catch (ex: IllegalArgumentException) {
            error = ex.message
            return
        }
        submit(RecordEdit.Time(time))
    }
    val title = when {
        creatingLink -> "新建共享${kind.label}"
        id == null -> "新建${kind.label}"
        else -> "编辑${kind.label}"
    }
    @Composable fun fields() {
        OutlinedTextField(name, { name = it; error = null }, Modifier.fillMaxWidth(), label = { Text("名称") }, singleLine = true)
        if (creatingLink) {
            TimeSummary(checkNotNull(initial))
            CheckRow("保存后关联当前${kind.label}", link) { setLink(it) }
            Text("共享时间将独立保存，取消事件编辑也会保留。")
        } else when (kind) {
            TimeKind.DATES -> DateRangeFields(from, { from = it }, through, { through = it })
            TimeKind.REPEAT -> RecurrenceEditor(repeat)
            TimeKind.SLOT -> TimeSlotEditor(start, end) { a, b -> start = a; end = b }
        }
        EditorError(error ?: saveState.error)
    }
    if (creatingLink) {
        AlertDialog(onDismissRequest = { if (!saving) close() }, title = { Text(title) },
            text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) { fields() } },
            confirmButton = { TextButton({ save(false) }, enabled = !saving) { Text(stringResource(R.string.action_save)) } },
            dismissButton = { TextButton(close, enabled = !saving) { Text(stringResource(R.string.action_cancel)) } })
    } else {
        EditorForm(title, stringResource(R.string.action_save), rememberScrollState(), close, submit = { save(false) }, saveState = EditorSave(saving)) {
            EditorBlock(kind.label) { fields() }
        }
    }
    if (confirming && initial != null && id != null) {
        AlertDialog(onDismissRequest = { confirming = false }, title = { Text("修改「${initial.name}」？") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text("修改前")
                    TimeSummary(initial)
                    Text("修改后")
                    TimeSummary(value(name.trim()))
                    Text("将影响 $links 个事件，包括过去和未来的日历记录。")
                    TextButton({ viewing = true }) { Text("查看关联事件") }
                }
            },
            confirmButton = { TextButton({ confirming = false; save(true) }) { Text("确认修改") } },
            dismissButton = { TextButton({ confirming = false }) { Text(stringResource(R.string.action_cancel)) } })
        if (viewing) LinkedEvents(agenda, id) { viewing = false }
    }
}
