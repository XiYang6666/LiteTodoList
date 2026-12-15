package top.xiyang6666.lite_todo_list.android.ui.editor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import kotlinx.datetime.DayOfWeek
import kotlinx.serialization.json.Json
import top.xiyang6666.lite_todo_list.android.ui.components.weekdays
import top.xiyang6666.lite_todo_list.core.model.DateSelector
import top.xiyang6666.lite_todo_list.core.model.Recurrence
import top.xiyang6666.lite_todo_list.core.model.RecurrenceCondition
import top.xiyang6666.lite_todo_list.core.model.RecurrenceConditionGroup

internal enum class RulePattern(val label: String) { DAILY("每天"), WEEKDAYS("每周"), ADVANCED("高级重复") }

internal fun Recurrence.summaryLabel(showConditions: Boolean): String? {
    val weekly = (conditionGroups.singleOrNull()?.conditions?.singleOrNull()
        as? RecurrenceCondition.Include)?.selector as? DateSelector.DaysOfWeek
    return when {
        this == Recurrence.Daily -> RulePattern.DAILY.label
        weekly != null -> weekly.days.sorted().joinToString("、") { weekdays[it.ordinal] }
        !showConditions -> "${RulePattern.ADVANCED.label} · ${conditionGroups.size} 个条件组"
        else -> null
    }
}

@Composable
internal fun RecurrenceSummary(recurrence: Recurrence, showConditions: Boolean) {
    val label = recurrence.summaryLabel(showConditions)
    if (label != null) Text(label, style = MaterialTheme.typography.bodySmall)
    else recurrence.conditionGroups.forEachIndexed { index, group ->
        Text("条件组 ${index + 1}", style = MaterialTheme.typography.titleSmall)
        group.conditions.forEach { ConditionSummary(it) }
    }
}

private fun weeklyRecurrence(days: Set<DayOfWeek>): Recurrence =
    Recurrence(listOf(RecurrenceConditionGroup(listOf(RecurrenceCondition.Include(DateSelector.DaysOfWeek(days))))))

internal class RepeatDraft(
    patternState: androidx.compose.runtime.MutableState<RulePattern>,
    daysState: androidx.compose.runtime.MutableState<String>,
    advancedState: androidx.compose.runtime.MutableState<String?>,
) {
    var pattern by patternState
    var days by daysState
    var advancedJson by advancedState
    val advanced get() = advancedJson?.let { Json.decodeFromString<Recurrence>(it) }
    val value: Recurrence? get() = when (pattern) {
        RulePattern.DAILY -> Recurrence.Daily
        RulePattern.WEEKDAYS -> days.decodeWeekdays().takeIf { it.isNotEmpty() }?.let(::weeklyRecurrence)
        RulePattern.ADVANCED -> advanced
    }
}

@Composable
internal fun rememberRepeatDraft(existing: Recurrence?): RepeatDraft {
    val simple = (existing?.conditionGroups?.singleOrNull()?.conditions?.singleOrNull()
        as? RecurrenceCondition.Include)?.selector as? DateSelector.DaysOfWeek
    val pattern = rememberSaveable { mutableStateOf(when {
        existing == null || existing == Recurrence.Daily -> RulePattern.DAILY
        simple != null -> RulePattern.WEEKDAYS
        else -> RulePattern.ADVANCED
    }) }
    val days = rememberSaveable { mutableStateOf(simple?.days.orEmpty().encodeWeekdays()) }
    val advancedJson = rememberSaveable {
        mutableStateOf(existing?.takeIf { it != Recurrence.Daily && simple == null }?.let { Json.encodeToString(it) })
    }
    return RepeatDraft(pattern, days, advancedJson)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun RecurrenceEditor(draft: RepeatDraft, changed: () -> Unit = {}) = with(draft) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for (option in RulePattern.entries) {
            FilterChip(pattern == option, {
                if (option == RulePattern.ADVANCED && advancedJson == null) {
                    val weekdays = days.decodeWeekdays()
                    advancedJson = Json.encodeToString(
                        if (pattern == RulePattern.WEEKDAYS && weekdays.isNotEmpty()) weeklyRecurrence(weekdays)
                        else Recurrence.Daily,
                    )
                }
                pattern = option
                changed()
            }, label = { Text(option.label) })
        }
    }
    when (pattern) {
        RulePattern.DAILY -> Unit
        RulePattern.WEEKDAYS -> WeekdayPicker(days.decodeWeekdays()) {
            days = it.encodeWeekdays()
            changed()
        }
        RulePattern.ADVANCED -> AdvancedRecurrenceEditor(checkNotNull(advanced)) {
            advancedJson = Json.encodeToString(it)
            changed()
        }
    }
}
