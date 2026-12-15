package top.xiyang6666.lite_todo_list.android.ui.agenda

import androidx.compose.ui.res.stringResource
import top.xiyang6666.lite_todo_list.android.R
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import top.xiyang6666.lite_todo_list.android.ui.components.MenuAction
import top.xiyang6666.lite_todo_list.android.ui.components.MoreMenu
import top.xiyang6666.lite_todo_list.android.ui.components.ActionLabel
import kotlin.math.roundToInt
import kotlin.uuid.Uuid

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CategoryManager(actions: AgendaViewModel, close: () -> Unit) {
    BackHandler(onBack = close)
    val dragLabel = stringResource(R.string.drag_category)
    val ids = LocalCategories.current.keys.toList()
    var order by remember(ids) { mutableStateOf(ids) }
    var dragging by remember(ids) { mutableStateOf<Uuid?>(null) }
    var offset by remember { mutableFloatStateOf(0f) }
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    var deleting by rememberSaveable { mutableStateOf<String?>(null) }
    val scroll = rememberScrollState()
    val height = with(LocalDensity.current) { 60.dp.roundToPx() }

    fun move(from: Int, to: Int) {
        order = order.toMutableList().apply { add(to, removeAt(from)) }
        if (dragging == null) actions.sortCategories(order, ids)
    }

    fun drag(delta: Float) {
        val index = order.indexOf(dragging ?: return)
        offset += delta
        val target = (index + (offset / height).roundToInt()).coerceIn(order.indices)
        if (target != index) {
            offset -= (target - index) * height
            move(index, target)
        }
    }

    LaunchedEffect(dragging) {
        val id = dragging ?: return@LaunchedEffect
        while (dragging == id) {
            withFrameNanos { }
            val center = order.indexOf(id) * height + offset + height / 2 - scroll.value
            val step = when {
                center < height -> -height / 9f
                center > scroll.viewportSize - height -> height / 9f
                else -> 0f
            }
            if (step != 0f) drag(scroll.scrollBy(step))
        }
    }
    Scaffold(topBar = {
        TopAppBar(title = { Text(stringResource(R.string.manage_categories)) },
            navigationIcon = { TextButton(close) { Text(stringResource(R.string.action_back)) } },
            actions = { TextButton({ editing = "" }) { ActionLabel(R.drawable.ic_add, stringResource(R.string.create_category)) } })
    }) { padding ->
        Column(Modifier.padding(padding).fillMaxSize().verticalScroll(scroll)) {
            if (ids.isEmpty()) EmptyLine("暂无分类，点击右上角新建分类")
            order.forEachIndexed { index, id ->
                key(id) {
                    val active = dragging == id
                    Surface(
                        Modifier.fillMaxWidth().height(60.dp).zIndex(if (active) 1f else 0f)
                            .offset { IntOffset(0, if (active) offset.roundToInt() else 0) },
                        color = if (active) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.surface,
                        shadowElevation = if (active) 4.dp else 0.dp,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(48.dp).semantics { contentDescription = dragLabel }
                                .pointerInput(ids, height) {
                                    var before = order
                                    detectDragGestures(
                                        onDragStart = { before = order; dragging = id; offset = 0f },
                                        onDragCancel = { order = before; dragging = null },
                                        onDragEnd = {
                                            dragging = null
                                            if (order != before) actions.sortCategories(order, ids)
                                        },
                                    ) { change, amount -> change.consume(); drag(amount.y) }
                                }, contentAlignment = Alignment.Center) {
                                Text("☰", style = MaterialTheme.typography.titleLarge)
                            }
                            Box(Modifier.weight(1f).fillMaxHeight().clickable { editing = id.toString() },
                                contentAlignment = Alignment.CenterStart) { CategoryLabel(id) }
                            MoreMenu { dismiss ->
                                MenuAction(stringResource(R.string.action_edit), dismiss, icon = R.drawable.ic_edit) { editing = id.toString() }
                                if (index > 0) MenuAction("上移", dismiss, icon = R.drawable.ic_up) { move(index, index - 1) }
                                if (index < order.lastIndex) MenuAction("下移", dismiss, icon = R.drawable.ic_down) { move(index, index + 1) }
                                MenuAction(stringResource(R.string.action_delete), dismiss, destructive = true, icon = R.drawable.ic_delete_outline) { deleting = id.toString() }
                            }
                        }
                    }
                }
            }
        }
    }
    editing?.let { CategoryDialog(it.takeIf(String::isNotEmpty)?.let(Uuid::parse), actions, { editing = null }) }
    deleting?.let { DeleteCategoryDialog(Uuid.parse(it), actions, { deleting = null }, { deleting = null }) }
}
