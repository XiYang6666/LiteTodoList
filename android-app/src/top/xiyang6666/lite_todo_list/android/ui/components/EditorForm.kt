package top.xiyang6666.lite_todo_list.android.ui.components

import androidx.compose.ui.res.stringResource
import top.xiyang6666.lite_todo_list.android.R
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat

@Composable
internal fun EditorForm(
    title: String,
    primaryLabel: String,
    scroll: ScrollState,
    close: () -> Unit,
    submit: () -> Unit,
    saveState: EditorSave = EditorSave(),
    enabled: Boolean = true,
    backLabel: String = stringResource(R.string.action_back),
    contentPadding: Dp = 16.dp,
    primaryIcon: Int? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val pickers = rememberPickerGroup()
    Dialog(onDismissRequest = {
        if (pickers.active != null) pickers.select(null) else if (!saveState.saving) close()
    },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        val view = LocalView.current
        val window = (view.parent as? DialogWindowProvider)?.window
        val dark = isSystemInDarkTheme()
        SideEffect {
            window?.let {
                val controller = WindowCompat.getInsetsController(it, view)
                controller.isAppearanceLightStatusBars = !dark
                controller.isAppearanceLightNavigationBars = !dark
            }
        }
        EditorPage(title, primaryLabel, scroll, close, submit, saveState, enabled, backLabel, contentPadding, primaryIcon, pickers, content)
    }
}

internal data class EditorSave(val saving: Boolean = false, val done: Boolean = false, val error: String? = null)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun EditorPage(
    title: String,
    primaryLabel: String,
    scroll: ScrollState,
    close: () -> Unit,
    submit: () -> Unit,
    saveState: EditorSave = EditorSave(),
    enabled: Boolean = true,
    backLabel: String = stringResource(R.string.action_back),
    contentPadding: Dp = 16.dp,
    primaryIcon: Int? = null,
    pickers: PickerGroup = rememberPickerGroup(),
    content: @Composable ColumnScope.() -> Unit,
) {
    val focus = LocalFocusManager.current
    val picking = pickers.active != null
    BackHandler(picking) { pickers.select(null) }
    ConfirmDiscard(pickers.pending != null, { pickers.pending = null }) { pickers.select(pickers.pending) }
    Scaffold(
        modifier = Modifier.fillMaxSize().imePadding(),
        topBar = {
            TopAppBar(title = { Text(title) }, navigationIcon = {
                TextButton(onClick = { if (picking) pickers.select(null) else close() }, enabled = !saveState.saving && !saveState.done) { Text(backLabel) }
            })
        },
        bottomBar = {
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainer,
                shadowElevation = 3.dp,
            ) {
                Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp)) {
                    saveState.error?.let {
                        Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                    Button(onClick = { focus.clearFocus(); submit() },
                        enabled = enabled && (!picking || pickers.liveValueReady) && !saveState.saving && !saveState.done,
                        modifier = Modifier.fillMaxWidth()) {
                        if (primaryIcon != null && !saveState.saving) ActionLabel(primaryIcon, primaryLabel)
                        else Text(if (saveState.saving) stringResource(R.string.saving) else primaryLabel)
                    }
                }
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding).onGloballyPositioned { pickers.resizeViewport(it, scroll) }) {
            Column(
                Modifier.fillMaxSize().verticalScroll(scroll).padding(contentPadding),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                content = { CompositionLocalProvider(LocalPickerGroup provides pickers) { content() } },
            )
            if (saveState.saving) Box(Modifier.matchParentSize()
                .clickable(interactionSource = null, indication = null) {}
                .clearAndSetSemantics {})
        }
    }
}

@Composable
internal fun EditorSection(title: String, divider: Boolean = false) {
    if (divider) HorizontalDivider(Modifier.padding(top = 8.dp))
    Text(title, style = MaterialTheme.typography.titleMedium)
}

@Composable
internal fun EditorBlock(title: String?, content: @Composable ColumnScope.() -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (title != null) EditorSection(title)
            content()
        }
    }
}

@Composable
internal fun EditorError(message: String?) {
    val lastError = remember { mutableStateOf(message) }
    if (message != null) SideEffect { lastError.value = message }
    FieldVisibility(message != null) {
        val requester = remember { BringIntoViewRequester() }
        LaunchedEffect(message) { if (message != null) requester.bringIntoView() }
        Text(message ?: lastError.value.orEmpty(), Modifier.bringIntoViewRequester(requester),
            color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
internal fun RuleCard(
    ruleLabel: String,
    edit: () -> Unit,
    remove: () -> Unit,
    duplicate: (() -> Unit)? = null,
    summary: @Composable ColumnScope.() -> Unit,
) {
    OutlinedCard(onClick = edit, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth()) {
            Column(Modifier.weight(1f).padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp), content = summary)
            MoreMenu { close ->
                MenuAction("编辑$ruleLabel", close, icon = R.drawable.ic_edit, action = edit)
                if (duplicate != null) MenuAction("复制$ruleLabel", close, icon = R.drawable.ic_content_copy, action = duplicate)
                MenuAction("移除$ruleLabel", close, destructive = true, icon = R.drawable.ic_delete_outline, action = remove)
            }
        }
    }
}

@Composable
internal fun ConfirmDiscard(show: Boolean, cancel: () -> Unit, close: () -> Unit) {
    if (show) AlertDialog(
        onDismissRequest = cancel,
        title = { Text("丢弃未保存的修改？") },
        confirmButton = {
            TextButton(onClick = close) {
                Text("丢弃修改", color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = { TextButton(onClick = cancel) { Text("继续编辑") } },
    )
}
