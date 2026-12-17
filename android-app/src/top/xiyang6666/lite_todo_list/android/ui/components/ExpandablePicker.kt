package top.xiyang6666.lite_todo_list.android.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.datetime.LocalDate
import kotlin.uuid.Uuid
import top.xiyang6666.lite_todo_list.android.R

// Each editor owns its expanded field. Compact dialogs use a modal sheet instead.
internal val LocalPickerGroup = compositionLocalOf<PickerGroup?> { null }

internal fun pickerScrollDelta(previousHeight: Int, height: Int, top: Float, panelHeight: Int): Float {
    if (height >= previousHeight || height <= 0) return 0f
    // Keep the input at the top accessible even on a short landscape screen.
    return (top + minOf(panelHeight, height) - height).coerceAtLeast(0f)
}

internal class PickerGroup(initial: String? = null) {
    var active by mutableStateOf(initial)
        private set
    var dirty by mutableStateOf(false)
    var liveValueReady by mutableStateOf(false)
    var pending by mutableStateOf<String?>(null)
    var focusedPanel: LayoutCoordinates? = null
    private var viewportHeight = 0

    fun resizeViewport(viewport: LayoutCoordinates, scroll: ScrollState) {
        val previous = viewportHeight
        viewportHeight = viewport.size.height
        val panel = focusedPanel?.takeIf { it.isAttached } ?: return
        if (viewportHeight >= previous) return
        val top = viewport.localPositionOf(panel, Offset.Zero).y
        val delta = pickerScrollDelta(previous, viewportHeight, top, panel.size.height)
        // Apply only this frame's overlap, without starting a second scroll animation.
        if (delta > 0f) scroll.dispatchRawDelta(delta)
    }

    fun toggle(id: String, pairedId: String? = null) {
        if (pairedId != null && active == pairedId && !dirty) {
            active = id
            focusedPanel = null
            return
        }
        if (active != id && dirty) pending = id
        else select(id.takeUnless { it == active })
    }

    fun select(id: String?) {
        focusedPanel = null
        active = id
        dirty = false
        liveValueReady = false
        pending = null
    }
}

@Composable
internal fun rememberPickerGroup() = rememberSaveable(
    saver = Saver<PickerGroup, String>(save = { it.active }, restore = { PickerGroup(it) }),
) { PickerGroup() }

internal class PickerHandle(
    private val group: PickerGroup,
    private val id: String,
    val sheet: Boolean,
    private val clearFocus: () -> Unit,
) {
    val expanded get() = group.active == id
    fun toggle(paired: PickerHandle? = null) {
        clearFocus()
        group.toggle(id, paired?.id)
    }
    fun close() {
        if (expanded) group.select(null)
    }
    fun changed(value: Boolean) {
        if (expanded) group.dirty = value
    }
    fun trackFocus(panel: LayoutCoordinates?) {
        if (expanded) group.focusedPanel = panel
    }
    fun liveEdit(ready: Boolean, invalid: Boolean) {
        if (!expanded) return
        group.liveValueReady = ready
        group.dirty = invalid
    }
}

@Composable
internal fun rememberPicker(): PickerHandle {
    val owner = LocalPickerGroup.current
    val group = owner ?: rememberPickerGroup()
    val id = rememberSaveable { Uuid.random().toString() }
    val focus = LocalFocusManager.current
    val picker = remember(group, id, focus) { PickerHandle(group, id, owner == null) { focus.clearFocus() } }
    DisposableEffect(picker) { onDispose { picker.close() } }
    return picker
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PickerPanel(picker: PickerHandle, content: @Composable () -> Unit) {
    if (picker.sheet) {
        if (picker.expanded) ModalBottomSheet(
            onDismissRequest = picker::close,
            sheetState = rememberBottomSheetState(initialValue = SheetValue.Hidden,
                enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded)),
        ) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) { content() }
        }
    } else {
        AnimatedVisibility(
            visible = picker.expanded,
            enter = expandVertically(tween(CONTENT_MS), expandFrom = Alignment.Top) + fadeIn(tween(ENTER_MS)),
            exit = shrinkVertically(tween(FIELD_MS), shrinkTowards = Alignment.Top) + fadeOut(tween(EXIT_MS)),
        ) {
            val requester = remember { BringIntoViewRequester() }
            var editing by remember { mutableStateOf(false) }
            val imeVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
            val visible = transition.currentState == EnterExitState.Visible
            LaunchedEffect(picker.expanded, visible, imeVisible, editing) {
                if (picker.expanded && !imeVisible && !editing) {
                    // Start scrolling as the panel grows, then account for its final bounds.
                    if (!visible) delay(CONTENT_MS / 2L)
                    requester.bringIntoView()
                }
            }
            Column(Modifier.fillMaxWidth().bringIntoViewRequester(requester)
                .onFocusChanged { editing = it.hasFocus }.focusGroup()
                .onGloballyPositioned { picker.trackFocus(if (editing) it else null) }
                .padding(vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) { content() }
        }
    }
}

@Composable
internal fun DateCapsule(
    label: String,
    date: LocalDate,
    enabled: Boolean,
    expanded: Boolean,
    keyboard: Boolean,
    toggle: () -> Unit,
    switchMode: () -> Unit,
) {
    val angle by animateFloatAsState(if (expanded) 180f else 0f, tween(FIELD_MS))
    OutlinedButton(
        onClick = toggle,
        enabled = enabled,
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(start = 24.dp, end = 16.dp, top = 4.dp, bottom = 4.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(label, style = MaterialTheme.typography.labelMedium)
            Text(date.shortLabel(), style = MaterialTheme.typography.bodyLarge)
        }
        IconButton(onClick = switchMode, enabled = enabled) {
            Icon(painterResource(if (keyboard) R.drawable.nav_calendar else R.drawable.ic_keyboard),
                if (keyboard) "使用日历" else stringResource(R.string.use_keyboard))
        }
        Icon(painterResource(R.drawable.ic_expand), if (expanded) "收起$label" else "展开$label",
            Modifier.rotate(angle))
    }
}

@Composable
internal fun PickerButton(label: String, value: String, picker: PickerHandle,
    modifier: Modifier = Modifier, enabled: Boolean = true, paired: PickerHandle? = null) {
    val angle by animateFloatAsState(if (picker.expanded) 180f else 0f, tween(FIELD_MS))
    OutlinedButton(onClick = { picker.toggle(paired) }, modifier = modifier.fillMaxWidth(), enabled = enabled,
        contentPadding = PaddingValues(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
        colors = if (picker.expanded) ButtonDefaults.filledTonalButtonColors() else ButtonDefaults.outlinedButtonColors()) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(label, style = MaterialTheme.typography.labelMedium)
            Text(value, style = MaterialTheme.typography.bodyLarge)
        }
        Icon(painterResource(R.drawable.ic_expand), if (picker.expanded) "收起$label" else "展开$label",
            Modifier.rotate(angle))
    }
}

@Composable
internal fun PickerHeader(label: String, value: String, keyboard: Boolean, alternateIcon: Int,
    alternateLabel: String, picker: PickerHandle, enabled: Boolean = true, toggle: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.labelMedium)
            Text(value, style = MaterialTheme.typography.titleLarge)
        }
        IconButton(onClick = toggle, enabled = enabled) {
            Icon(painterResource(if (keyboard) alternateIcon else R.drawable.ic_keyboard),
                if (keyboard) alternateLabel else stringResource(R.string.use_keyboard))
        }
        IconButton(onClick = picker::close) {
            Icon(painterResource(R.drawable.ic_expand), "收起$label", Modifier.rotate(180f))
        }
    }
}

@Composable
internal fun PickerInput(input: String, change: (String) -> Unit, label: String, hint: String,
    error: String?, submit: () -> Unit) {
    val focus = remember { FocusRequester() }
    OutlinedTextField(input, change, Modifier.fillMaxWidth().focusRequester(focus),
        label = { Text(label) }, placeholder = { Text(hint) }, singleLine = true, isError = error != null,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { submit() }))
    LaunchedEffect(Unit) { focus.requestFocus() }
    EditorError(error)
}

@Composable
internal fun PickerActions(picker: PickerHandle, enabled: Boolean = true, submit: () -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
        TextButton(onClick = picker::close) { Text(stringResource(R.string.action_cancel)) }
        Button(onClick = submit, enabled = enabled) { Text(stringResource(R.string.action_confirm)) }
    }
}
