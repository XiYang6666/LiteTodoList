package top.xiyang6666.lite_todo_list.android.ui.editor

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlin.uuid.Uuid
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateRange
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import top.xiyang6666.lite_todo_list.android.R
import top.xiyang6666.lite_todo_list.android.agenda.Agenda
import top.xiyang6666.lite_todo_list.android.ui.agenda.AgendaViewModel
import top.xiyang6666.lite_todo_list.android.ui.components.*
import top.xiyang6666.lite_todo_list.core.model.*
import top.xiyang6666.lite_todo_list.core.record.EventResolver
import top.xiyang6666.lite_todo_list.core.record.SharedDateRange
import top.xiyang6666.lite_todo_list.core.record.SharedRecurrence
import top.xiyang6666.lite_todo_list.core.record.SharedTime
import top.xiyang6666.lite_todo_list.core.record.SharedTimeResolver

private fun FieldValue<*>.link() = (this as? FieldValue.Reference)?.id?.toString()

@Serializable
internal data class RuleDatesDraft(
    val recurring: Boolean,
    val date: LocalDate?,
    val from: String?,
    val through: String?,
    val intervalAnchor: LocalDate? = null,
) {
    companion object {
        fun initial(rule: EventRule?, resolver: EventResolver, today: LocalDate): RuleDatesDraft = when (rule) {
            is EventRule.Recurring -> {
                val range = resolver.dates(rule.dateRange) ?: (today..today)
                RuleDatesDraft(true, null, range.start.toString(), range.endInclusive.toString(), rule.intervalAnchor)
            }
            else -> RuleDatesDraft(false, (rule as? EventRule.Once)?.date ?: today, null, null)
        }
    }

    fun withDates(dates: LocalDateRange, anchor: LocalDate? = null) = copy(
        from = dates.start.toString(), through = dates.endInclusive.toString(),
        intervalAnchor = anchor?.takeIf { it < dates.start },
    )

    fun withStart(value: String) = if (value == from) this else copy(from = value, intervalAnchor = null)

    fun selectOnce(start: LocalDate) = copy(recurring = false, date = date ?: start)

    fun selectRecurring(): RuleDatesDraft {
        if (from != null) return copy(recurring = true)
        val start = checkNotNull(date).toString()
        return copy(recurring = true, from = start, through = start)
    }
}

private val datesSaver = Saver<RuleDatesDraft, String>(
    save = { Json.encodeToString(it) }, restore = { Json.decodeFromString<RuleDatesDraft>(it) },
)

internal class TimeFieldsScope(
    val lookup: (String?) -> SharedTime?,
    val choose: (PickerTarget) -> Unit,
    val create: (PickerTarget, () -> SharedTime) -> Unit,
    val clearError: () -> Unit,
)

@Composable
internal fun ScheduleRuleForm(
    agenda: Agenda, actions: AgendaViewModel, title: String,
    initialDates: RuleDatesDraft, datesField: FieldValue<LocalDateRange>?, repeatField: FieldValue<Recurrence>?,
    close: () -> Unit,
    onOnce: ((LocalDate) -> Unit)? = null,
    onRecurring: (FieldValue<LocalDateRange>, FieldValue<Recurrence>, LocalDate?) -> Unit,
    onSlots: ((PickerTarget.Slots, List<TimeChoice>) -> Unit)? = null,
    timeFields: @Composable TimeFieldsScope.() -> Unit,
) {
    val resolver = agenda.resolver
    var draft by rememberSaveable(stateSaver = datesSaver) { mutableStateOf(initialDates) }
    var rangeId by rememberSaveable { mutableStateOf(datesField?.link()) }
    var repeatId by rememberSaveable { mutableStateOf(repeatField?.link()) }
    val limits = (datesField as? FieldValue.Reference)?.adjustment as? Adjustment.DateRange
    var start by rememberSaveable { mutableStateOf(limits?.startLimit?.toString()) }
    var end by rememberSaveable { mutableStateOf(limits?.endLimit?.toString()) }
    val bounds = if (start == null && end == null) null else
        Adjustment.DateRange(start?.let { LocalDate.parse(it) }, end?.let { LocalDate.parse(it) })
    var adjustmentJson by rememberSaveable {
        val initial = (repeatField as? FieldValue.Reference)?.adjustment as? Adjustment.Repeat
        mutableStateOf(initial?.let { Json.encodeToString(it.rule) })
    }
    val adjustment = remember(adjustmentJson) {
        adjustmentJson?.let { Adjustment.Repeat(Json.decodeFromString<Recurrence>(it)) }
    }
    var repeatSeed by rememberSaveable { mutableStateOf(repeatField?.let(resolver::recurrence)?.let { Json.encodeToString(it) }) }
    var revision by rememberSaveable { mutableIntStateOf(0) }
    val repeat = key(revision) { rememberRepeatDraft(repeatSeed?.let { Json.decodeFromString<Recurrence>(it) }) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    var targetJson by rememberSaveable { mutableStateOf<String?>(null) }
    val target = targetJson?.let { Json.decodeFromString<PickerTarget>(it) }
    var creating by rememberSaveable { mutableStateOf<String?>(null) }
    // An independent save can finish just before the refreshed agenda arrives.
    var created by rememberSaveable { mutableStateOf("{}") }
    val extra = remember(created) { Json.decodeFromString<Map<String, SharedTime>>(created) }
    fun lookup(id: String?): SharedTime? = id?.let { resolver.library[Uuid.parse(it)] ?: extra[it] }
    val range = lookup(rangeId) as? SharedDateRange
    val pattern = lookup(repeatId) as? SharedRecurrence
    val effectiveDates = range?.value?.let { bounds?.applyTo(it) ?: it }
    val effectiveRepeat = pattern?.value?.let { adjustment?.applyTo(it) ?: it }
    fun choose(destination: PickerTarget) {
        targetJson = Json.encodeToString(destination)
    }
    fun dismiss() {
        targetJson = null
        creating = null
    }
    fun apply(destination: PickerTarget, choices: List<TimeChoice>) {
        when (destination) {
            PickerTarget.DateRange -> {
                val choice = choices.single()
                val dates = (choice.time as SharedDateRange).value
                draft = draft.withDates(dates)
                rangeId = choice.id?.toString()
                if (rangeId == null) {
                    start = null
                    end = null
                }
            }
            PickerTarget.Recurrence -> {
                val choice = choices.single()
                repeatSeed = Json.encodeToString((choice.time as SharedRecurrence).value)
                revision++
                repeatId = choice.id?.toString()
                if (repeatId == null) adjustmentJson = null
            }
            is PickerTarget.Slots -> requireNotNull(onSlots)(destination, choices)
        }
        dismiss()
        error = null
    }
    fun create(destination: PickerTarget, value: () -> SharedTime) {
        try {
            creating = Json.encodeToString<SharedTime>(value())
            choose(destination)
        } catch (ex: IllegalArgumentException) {
            error = ex.message
        }
    }
    fun currentDates() = requireNotNull(dateRange(checkNotNull(draft.from), checkNotNull(draft.through))) { "日期范围无效" }
    fun currentRepeat() = requireNotNull(repeat.value) { "请至少选择一周中的一天" }
    CompositionLocalProvider(LocalPickerToday provides agenda.today) {
        EditorForm(
            title,
            stringResource(R.string.action_apply_rule), rememberScrollState(), close,
            backLabel = stringResource(R.string.action_cancel),
            saveState = EditorSave(error = error), submit = {
                try {
                    if (draft.recurring) {
                        val dates = rangeId?.let { FieldValue.Reference(Uuid.parse(it), bounds) } ?: FieldValue.Literal(currentDates())
                        val recurrence = repeatId?.let { FieldValue.Reference(Uuid.parse(it), adjustment) } ?: FieldValue.Literal(currentRepeat())
                        require(rangeId == null || range != null) { "日期范围不可用，请更换关联" }
                        require(repeatId == null || pattern != null) { "重复规则不可用，请更换关联" }
                        onRecurring(dates, recurrence, draft.intervalAnchor)
                    } else {
                        checkNotNull(onOnce)(checkNotNull(draft.date))
                    }
                } catch (ex: IllegalArgumentException) {
                    error = ex.message
                }
        }) {
            Text("时区 ${agenda.zone.id}", style = MaterialTheme.typography.bodySmall)
            if (onOnce != null) EditorBlock(stringResource(R.string.event_rule_type)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(!draft.recurring, {
                        val start = if (rangeId != null) effectiveDates?.start else draft.from?.let { LocalDate.parse(it) }
                        draft = draft.selectOnce(start ?: agenda.today)
                        error = null
                    }, label = { Text(stringResource(R.string.rule_once)) })
                    FilterChip(draft.recurring, {
                        draft = draft.selectRecurring()
                        error = null
                    }, label = { Text(stringResource(R.string.rule_recurring)) })
                }
            }
            if (!draft.recurring) {
                EditorBlock(null) {
                    DateField(stringResource(R.string.rule_date), checkNotNull(draft.date)) {
                        draft = draft.copy(date = it)
                        error = null
                    }
                }
            } else SharedFieldControls(rangeId, range, { choose(PickerTarget.DateRange) },
                { create(PickerTarget.DateRange) { SharedDateRange(TimeKind.DATES.label, currentDates()) } },
                {
                    if (effectiveDates?.isEmpty() == true) error = "当前范围为空，请先调整边界"
                    else {
                        draft = draft.withDates(effectiveDates ?: agenda.today..agenda.today, range?.value?.start)
                        rangeId = null
                        start = null
                        end = null
                        error = null
                    }
                },
                label = TimeKind.DATES.label, hint = {
                    if (effectiveDates != null) {
                        val fromPicker = rememberPicker()
                        val throughPicker = rememberPicker()
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            BoundaryChip("不早于", bounds?.startLimit, agenda.today, fromPicker) { start = it; error = null }
                            BoundaryChip("不晚于", bounds?.endLimit, agenda.today, throughPicker) { end = it; error = null }
                        }
                        DatePickerPanel(fromPicker, "不早于", bounds?.startLimit ?: agenda.today) {
                            start = it.toString()
                            error = null
                        }
                        DatePickerPanel(throughPicker, "不晚于", bounds?.endLimit ?: agenda.today) {
                            end = it.toString()
                            error = null
                        }
                        if (effectiveDates.isEmpty()) Text("无匹配日期")
                    }
                }) {
                DateRangeFields(checkNotNull(draft.from), { draft = draft.withStart(it); error = null },
                    checkNotNull(draft.through), { draft = draft.copy(through = it); error = null })
            }
            TimeFieldsScope(::lookup, ::choose, ::create) { error = null }.timeFields()
            if (draft.recurring) SharedFieldControls(repeatId, pattern, { choose(PickerTarget.Recurrence) },
                { create(PickerTarget.Recurrence) { SharedRecurrence(TimeKind.REPEAT.label, currentRepeat()) } },
                { apply(PickerTarget.Recurrence, listOf(TimeChoice(null, SharedRecurrence(TimeKind.REPEAT.label, effectiveRepeat ?: Recurrence.Daily)))) },
                label = TimeKind.REPEAT.label, hint = {
                    if (pattern != null) {
                        if (adjustment == null) {
                            TextButton({
                                val base = RecurrenceCondition.Include(DateSelector.Base)
                                adjustmentJson = Json.encodeToString(Recurrence(listOf(RecurrenceConditionGroup(listOf(base)))))
                            }) { Text("调整重复规则") }
                        } else {
                            AdvancedRecurrenceEditor(adjustment.rule) { adjustmentJson = Json.encodeToString(it) }
                            TextButton({ adjustmentJson = null }) { Text("清除调整") }
                        }
                    }
                    IntervalHint(if (repeatId != null) effectiveRepeat else repeat.value,
                        if (rangeId != null) range?.value?.start else draft.intervalAnchor ?: dateRange(checkNotNull(draft.from), checkNotNull(draft.through))?.start)
                }) {
                key(revision) { RecurrenceEditor(repeat) { error = null } }
            }
        }
    }
    if (target != null) {
        val json = creating
        if (json == null) {
            SharedValuePicker(agenda, target.kind, target == PickerTarget.AppendSlots, ::dismiss) { apply(target, it) }
        } else {
            val time = Json.decodeFromString<SharedTime>(json)
            SharedTimeEditor(agenda, actions, time.kind, null, time, ::dismiss) { id, saved, link ->
                created = Json.encodeToString(extra + (id.toString() to saved))
                if (link) apply(target, listOf(TimeChoice(id, saved)))
            }
        }
    }
}

internal fun LocalDate.boundaryLabel(today: LocalDate): String =
    if (year == today.year) "${month.ordinal + 1}/$day" else "$year/${month.ordinal + 1}/$day"

@Composable
private fun BoundaryChip(label: String, date: LocalDate?, today: LocalDate, picker: PickerHandle, update: (String?) -> Unit) {
    FilterChip(
        selected = date != null,
        onClick = picker::toggle,
        label = { Text(if (date == null) label else "$label ${date.boundaryLabel(today)}") },
        trailingIcon = if (date == null) null else ({
            IconButton(onClick = { picker.close(); update(null) }, modifier = Modifier.size(24.dp)) {
                Icon(painterResource(R.drawable.ic_add), "清除${label}限制", Modifier.size(18.dp).rotate(45f))
            }
        }),
    )
}

@Composable
internal fun SharedFieldControls(
    id: String?, time: SharedTime?, choose: () -> Unit, create: () -> Unit, detach: () -> Unit,
    remove: (() -> Unit)? = null, label: String, isSlot: Boolean = false,
    hint: @Composable () -> Unit = {}, content: @Composable ((@Composable () -> Unit)?) -> Unit,
) {
    val menu: @Composable () -> Unit = {
        MoreMenu("$label 的更多操作") { hide ->
            if (isSlot) MenuAction("替换当前时段", hide, icon = R.drawable.ic_swap_horiz, action = choose)
            if (id == null) {
                MenuAction("保存到共享时间库", hide, icon = R.drawable.ic_bookmark_add, action = create)
            } else {
                MenuAction(if (time != null) "解除关联并编辑" else "改为手动填写", hide,
                    icon = if (time != null) R.drawable.ic_link_off else R.drawable.ic_edit, action = detach)
            }
            if (remove != null) MenuAction("移除时段", hide, destructive = true, icon = R.drawable.ic_delete_outline, action = remove)
        }
    }
    if (isSlot) {
        TimeEntryCard {
            if (id == null) content(menu) else TimeEntryHeader(menu) { LinkedValueContent(time) }
        }
    } else {
        EditorBlock(null) {
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                itemVerticalAlignment = Alignment.CenterVertically) {
                EditorSection(label)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(choose, Modifier.weight(1f, fill = false)) {
                        if (id == null) ActionLabel(R.drawable.ic_library_books, "选择已有$label")
                        else ActionLabel(R.drawable.ic_swap_horiz, "更换关联")
                    }
                    menu()
                }
            }
            if (id == null) content(null) else LinkedValueCard(time)
            hint()
        }
    }
}

@Composable
internal fun TimeEntryCard(content: @Composable () -> Unit) {
    Surface(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surfaceContainer, shape = MaterialTheme.shapes.medium) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)) { content() }
    }
}

@Composable
internal fun TimeEntryHeader(menu: (@Composable () -> Unit)?, content: @Composable () -> Unit) {
    if (menu == null) {
        content()
        return
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Column(
            Modifier.weight(1f).heightIn(min = 64.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
        ) {
            content()
        }
        Box(Modifier.height(64.dp), contentAlignment = Alignment.Center) { menu() }
    }
}

@Composable
private fun LinkedValueCard(time: SharedTime?) {
    Surface(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surfaceContainer, shape = MaterialTheme.shapes.medium) {
        Column(Modifier.padding(12.dp)) { LinkedValueContent(time) }
    }
}

@Composable
private fun LinkedValueContent(time: SharedTime?) {
    if (time == null) {
        EditorError("共享时间不可用，请同步或更换关联")
        return
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Icon(painterResource(R.drawable.ic_link), "已关联", Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
        Text(time.linkedName(), color = MaterialTheme.colorScheme.primary)
    }
    TimeSummary(time)
}

internal fun linkedFieldName(field: FieldValue<*>, resolver: SharedTimeResolver?, kind: TimeKind): String? {
    val id = (field as? FieldValue.Reference)?.id ?: return null
    if (resolver == null) return id.toString()
    return resolver.library[id]?.takeIf { it.kind == kind }?.linkedName() ?: "原关联已删除"
}

@Composable
internal fun LinkedFieldLabel(field: FieldValue<*>, resolver: SharedTimeResolver?, kind: TimeKind) {
    val name = linkedFieldName(field, resolver, kind) ?: return
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Icon(painterResource(R.drawable.ic_link), null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
        Text("关联${kind.label} · $name", color = MaterialTheme.colorScheme.primary)
    }
}
