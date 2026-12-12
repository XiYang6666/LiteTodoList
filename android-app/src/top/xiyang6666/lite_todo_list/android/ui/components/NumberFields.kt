package top.xiyang6666.lite_todo_list.android.ui.components

import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.animation.core.tween
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.snapping.SnapPosition
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableIntState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import kotlin.math.abs

@Composable
internal fun IntegerStepper(label: String, value: String, range: LongRange, update: (String) -> Unit) {
    val number = value.toLongOrNull()
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        TextButton(
            onClick = { if (number != null) update((number - 1).toString()) },
            enabled = number != null && number in range && number > range.first,
            modifier = Modifier.semantics { contentDescription = "减少$label" },
        ) { Text("−") }
        OutlinedTextField(
            value, { input -> if (input.all { it in '0'..'9' }) update(input) },
            modifier = Modifier.weight(1f),
            label = { Text(label) }, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        )
        TextButton(
            onClick = { update((number?.takeIf { it in range }?.plus(1) ?: range.first).toString()) },
            enabled = number == null || number < range.last,
            modifier = Modifier.semantics { contentDescription = "增加$label" },
        ) { Text("+") }
    }
}

private const val WHEEL_WINDOW = 10_001
private const val WHEEL_CYCLES = 101

internal fun wheelValue(first: Int, count: Int, index: Int, cyclic: Boolean): Int =
    first + if (cyclic) Math.floorMod(index, count) else index.coerceIn(0, count - 1)

internal fun wheelWindowStart(range: IntRange, value: Int, count: Int): Int =
    (value.toLong() - count / 2).coerceIn(range.first.toLong(), range.last.toLong() - count + 1).toInt()

internal fun wheelProgress(offset: Float, rowSize: Int): Float {
    val t = (1f - abs(offset) / rowSize).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

internal class NumberWheelState(
    val range: IntRange,
    val cyclic: Boolean,
    internal val list: LazyListState,
    val rowHeight: Dp,
    private val rowPixels: Int,
    private val windowStart: MutableIntState,
) {
    val valueCount = minOf(range.last.toLong() - range.first + 1, WHEEL_WINDOW.toLong()).toInt()
    val itemCount = if (cyclic) valueCount * WHEEL_CYCLES else valueCount
    val moving get() = list.isScrollInProgress
    val selectedIndex: Int by derivedStateOf {
        // One row of content padding puts the first non-padding item at the center.
        val nearest = list.firstVisibleItemIndex + if (list.firstVisibleItemScrollOffset > rowPixels / 2) 1 else 0
        nearest.coerceAtMost(itemCount - 1)
    }
    val value get() = valueAt(selectedIndex)

    fun progress(index: Int): Float {
        val rows = index - list.firstVisibleItemIndex
        return wheelProgress(rows * rowPixels.toFloat() - list.firstVisibleItemScrollOffset, rowPixels)
    }

    fun valueAt(index: Int): Int = wheelValue(windowStart.intValue, valueCount, index, cyclic)

    suspend fun center(index: Int) {
        val rows = index - list.firstVisibleItemIndex
        val delta = rows * rowPixels.toFloat() - list.firstVisibleItemScrollOffset
        list.animateScrollBy(delta, tween(FIELD_MS))
    }

    fun jumpTo(value: Int) {
        val target = value.coerceIn(range)
        val start = wheelWindowStart(range, target, valueCount)
        windowStart.intValue = start
        list.requestScrollToItem(if (cyclic) cycleMiddle(valueCount) + target - start else target - start)
    }

    fun keepScrollable(index: Int) {
        if (cyclic) {
            if (index < valueCount || index >= itemCount - valueCount) jumpTo(valueAt(index))
            return
        }
        val nearStart = index < 20 && windowStart.intValue > range.first
        val nearEnd = index >= valueCount - 20 && windowStart.intValue.toLong() + valueCount - 1 < range.last
        if (nearStart || nearEnd) jumpTo(valueAt(index))
    }
}

private fun cycleMiddle(count: Int): Int = (WHEEL_CYCLES / 2) * count

@Composable
internal fun rememberNumberWheelState(range: IntRange, initial: Int, cyclic: Boolean = false): NumberWheelState {
    val count = minOf(range.last.toLong() - range.first + 1, WHEEL_WINDOW.toLong()).toInt()
    val value = initial.coerceIn(range)
    val start = rememberSaveable(range.first, range.last) { mutableIntStateOf(wheelWindowStart(range, value, count)) }
    val firstIndex = if (cyclic) cycleMiddle(count) + value - start.intValue else value - start.intValue
    val list = rememberLazyListState(firstIndex)
    val density = LocalDensity.current
    val height = maxOf(48.dp, with(density) { 32.sp.toDp() })
    val pixels = with(density) { height.roundToPx() }
    return remember(range, cyclic, list, start, height, pixels) {
        NumberWheelState(range, cyclic, list, height, pixels, start)
    }
}

@Composable
internal fun NumberWheel(
    title: String,
    state: NumberWheelState,
    modifier: Modifier = Modifier,
    label: (Int) -> String = Int::toString,
) {
    val scope = rememberCoroutineScope()
    val rowHeight = state.rowHeight
    LaunchedEffect(state) {
        snapshotFlow { if (state.moving) null else state.selectedIndex }.collect { index ->
            if (index != null) state.keepScrollable(index)
        }
    }
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(title, style = MaterialTheme.typography.labelLarge)
        Box(Modifier.fillMaxWidth().height(rowHeight * 3), contentAlignment = Alignment.Center) {
            Surface(
                modifier = Modifier.fillMaxWidth().height(rowHeight),
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.secondaryContainer,
            ) {}
            val actions = remember(state, title, scope) {
                listOf(-1 to "减少", 1 to "增加").map { (direction, name) ->
                    CustomAccessibilityAction("$name$title") {
                        val next = state.selectedIndex + direction
                        if (next !in 0 until state.itemCount) false else {
                            scope.launch { state.center(next) }
                            true
                        }
                    }
                }
            }
            LazyColumn(
                modifier = Modifier.fillMaxWidth().height(rowHeight * 3).semantics {
                    contentDescription = title
                    stateDescription = label(state.value)
                    customActions = when {
                        state.itemCount == 1 -> emptyList()
                        state.selectedIndex == 0 -> actions.takeLast(1)
                        state.selectedIndex == state.itemCount - 1 -> actions.take(1)
                        else -> actions
                    }
                },
                state = state.list,
                contentPadding = PaddingValues(vertical = rowHeight),
                flingBehavior = rememberSnapFlingBehavior(state.list, SnapPosition.Center),
            ) {
                items(state.itemCount) { index ->
                    Box(
                        Modifier.fillMaxWidth().height(rowHeight)
                            .semantics { selected = index == state.selectedIndex }
                            .clickable { scope.launch { state.center(index) } },
                        contentAlignment = Alignment.Center,
                    ) {
                        val colors = MaterialTheme.colorScheme
                        val muted = colors.onSurfaceVariant.copy(alpha = 0.6f)
                        BasicText(
                            label(state.valueAt(index)),
                            style = MaterialTheme.typography.titleLarge,
                            modifier = Modifier.graphicsLayer {
                                val progress = state.progress(index)
                                scaleX = 0.76f + 0.24f * progress
                                scaleY = scaleX
                            },
                            color = {
                                lerp(muted, colors.onSecondaryContainer, state.progress(index))
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun BoundedNumberDialog(
    title: String,
    range: IntRange,
    selected: Int,
    label: (Int) -> String,
    close: () -> Unit,
    cyclic: Boolean = false,
    allowDirectEntry: Boolean = false,
    choose: (Int) -> Unit,
) {
    val wheel = rememberNumberWheelState(range, selected, cyclic)
    var keyboard by rememberSaveable { mutableStateOf(false) }
    var input by rememberSaveable { mutableStateOf("") }
    val typed = input.toIntOrNull()?.takeIf { it in range }
    AlertDialog(
        onDismissRequest = close,
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                InputMode(keyboard, wheel) { typing ->
                    if (!typing) {
                        NumberWheel("数值", wheel, label = label)
                    } else {
                        NumberInput("输入数值", input, typed == null) { input = it }
                    }
                }
                if (allowDirectEntry) TextButton(onClick = {
                    if (keyboard) typed?.let(wheel::jumpTo) else input = wheel.value.toString()
                    keyboard = !keyboard
                }) { Text(if (!keyboard) "直接输入" else "使用滚轮") }
            }
        },
        confirmButton = {
            TextButton(
                enabled = if (!keyboard) !wheel.moving else typed != null,
                onClick = {
                    if (!keyboard) choose(wheel.value) else typed?.let(choose)
                },
            ) { Text("确定") }
        },
        dismissButton = { TextButton(onClick = close) { Text("取消") } },
    )
}

@Composable
internal fun NumberInput(label: String, value: String, invalid: Boolean = false, update: (String) -> Unit) {
    OutlinedTextField(
        value, { input -> if (input.all { it in '0'..'9' }) update(input) },
        modifier = Modifier.fillMaxWidth(), label = { Text(label) },
        singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), isError = invalid,
    )
}

@Composable
internal fun IntegerWheelField(label: String, value: String, range: IntRange, update: (String) -> Unit) {
    var picking by rememberSaveable { mutableStateOf(false) }
    OutlinedButton(onClick = { picking = true }, Modifier.fillMaxWidth()) {
        Text(if (value.isBlank()) label else "$label · $value")
    }
    if (picking) BoundedNumberDialog(
        label, range, value.toIntOrNull()?.coerceIn(range) ?: range.first, Int::toString,
        close = { picking = false }, allowDirectEntry = true,
    ) {
        update(it.toString())
        picking = false
    }
}

@Composable
internal fun NumberPickerField(
    title: String,
    value: Int,
    range: IntRange,
    cyclic: Boolean = false,
    label: (Int) -> String = Int::toString,
    update: (Int) -> Unit,
) {
    var picking by rememberSaveable { mutableStateOf(false) }
    OutlinedButton(onClick = { picking = true }, Modifier.fillMaxWidth()) { Text("$title · ${label(value)}") }
    if (picking) BoundedNumberDialog(title, range, value, label, close = { picking = false }, cyclic = cyclic) {
        update(it)
        picking = false
    }
}
