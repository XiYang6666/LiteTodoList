package top.xiyang6666.lite_todo_list.android.ui.agenda

import androidx.compose.ui.res.stringResource
import top.xiyang6666.lite_todo_list.android.R
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import top.xiyang6666.lite_todo_list.core.model.Category
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.uuid.Uuid
import top.xiyang6666.lite_todo_list.core.RecordEdit
import top.xiyang6666.lite_todo_list.core.record.RecordValue

internal val LocalCategories = compositionLocalOf<Map<Uuid, Category>>(referentialEqualityPolicy()) { emptyMap() }

@Composable
internal fun Category.tint(background: Boolean = false): Color {
    val dark = MaterialTheme.colorScheme.surface.luminance() < .5f
    return if (background) Color.hsl(hue.toFloat(), .48f, if (dark) .24f else .89f)
    else Color.hsl(hue.toFloat(), .72f, if (dark) .72f else .37f)
}

@Composable
internal fun CategoryLabel(id: Uuid?, maxLines: Int = 1) {
    val category = LocalCategories.current[id] ?: return
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        Dot(category.tint())
        Text(category.name, style = MaterialTheme.typography.labelMedium, maxLines = maxLines, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun Dot(color: Color) {
    Box(Modifier.size(10.dp).background(color, CircleShape).border(.5.dp, LocalContentColor.current.copy(alpha = .4f), CircleShape))
}

private val categoryChipHeight = 32.dp

@Composable
private fun CategoryChip(category: Category, checked: Boolean, edit: (() -> Unit)?, select: () -> Unit) {
    val shape = MaterialTheme.shapes.small
    val colors = MaterialTheme.colorScheme
    val bg = if (checked) category.tint(true) else Color.Transparent
    Surface(
        modifier = Modifier.heightIn(min = categoryChipHeight).widthIn(max = 180.dp).clip(shape)
            .combinedClickable(onClick = select, onLongClick = edit, onLongClickLabel = stringResource(R.string.edit_category))
            .semantics { selected = checked },
        shape = shape, color = bg,
        contentColor = if (!checked) colors.onSurface else if (bg.luminance() > .4f) Color.Black else Color.White,
        border = if (checked) null else BorderStroke(1.dp, colors.outlineVariant),
    ) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Dot(category.tint())
            Text(category.name, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

internal class CategoryPicker(
    val id: Uuid?, val dirty: Boolean, private val actions: AgendaViewModel, private val select: (Uuid?) -> Unit,
) {
    @Composable
    fun Field() {
        Text("分类", style = MaterialTheme.typography.labelLarge)
        CategoryBar(actions, setOf(id), single = true, select = select)
    }
}

@Composable
internal fun rememberCategoryPicker(initial: Uuid?, actions: AgendaViewModel): CategoryPicker {
    val categories = LocalCategories.current
    val original by rememberSaveable { mutableStateOf(initial?.takeIf { it in categories }?.toString()) }
    var value by rememberSaveable { mutableStateOf(original) }
    return CategoryPicker(value?.let(Uuid::parse), value != original, actions) { value = it?.toString() }
}

@Composable
internal fun CategoryBar(actions: AgendaViewModel, selection: Set<Uuid?>, single: Boolean, select: (Uuid?) -> Unit) {
    val categories = LocalCategories.current
    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    val scroll = rememberScrollState()
    var reveal by remember { mutableStateOf<Uuid?>(null) }
    LaunchedEffect(reveal, categories) {
        if (reveal != null && reveal in categories) {
            withFrameNanos { }
            scroll.animateScrollTo(scroll.maxValue)
            reveal = null
        }
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        if (single || categories.isNotEmpty()) Row(
            Modifier.weight(1f).horizontalScroll(scroll), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilterChip(null in selection || (single && selection.none { it in categories }),
                { select(null) }, label = { Text("未分类") })
            for ((id, category) in categories) key(id) {
                CategoryChip(category, id in selection, if (single) null else ({ editing = id.toString() })) { select(id) }
            }
        }
        IconButton(onClick = { editing = "" }) {
            Surface(
                modifier = Modifier.size(categoryChipHeight),
                shape = MaterialTheme.shapes.small,
                color = MaterialTheme.colorScheme.secondaryContainer,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    androidx.compose.material3.Icon(androidx.compose.ui.res.painterResource(R.drawable.ic_add), stringResource(R.string.create_category))
                }
            }
        }
    }
    editing?.let { key ->
        CategoryDialog(key.takeIf { it.isNotEmpty() }?.let(Uuid::parse), actions, { editing = null }) {
            if (key.isEmpty()) {
                reveal = it
                if (single) select(it)
            }
        }
    }
}

private fun suggestedHue(categories: Collection<Category>): Int =
    if (categories.isEmpty()) 210 else (0..359 step 15).maxBy { hue ->
        categories.minOf { val d = abs(it.hue - hue); minOf(d, 360 - d) }
    }

@Composable
internal fun CategoryDialog(
    id: Uuid?, actions: AgendaViewModel, close: () -> Unit, saved: (Uuid) -> Unit = {},
) {
    val categories = LocalCategories.current
    RecordEditor(actions, id, categories[id]?.let { RecordValue.Category(it) }, close, { key, _ -> saved(key) }) { original, save, submit ->
        CategoryForm(id, actions, close, (original as? RecordValue.Category)?.category, save.saving, save.error, submit)
    }
}

@Composable
private fun CategoryForm(
    id: Uuid?, actions: AgendaViewModel, close: () -> Unit, current: Category?, saving: Boolean,
    error: String?, submit: (RecordEdit) -> Unit,
) {
    val categories = LocalCategories.current
    var name by rememberSaveable { mutableStateOf(current?.name.orEmpty()) }
    val initialHue = remember { current?.hue ?: suggestedHue(categories.values) }
    val slider = rememberSliderState(initialHue.toFloat(), trackRange = 0f..359f)
    val hue = slider.value.roundToInt()
    var deleting by rememberSaveable { mutableStateOf(false) }
    val duplicate = categories.any { (key, category) -> key != id && category.name == name.trim() }
    if (deleting) {
        DeleteCategoryDialog(checkNotNull(id), actions, { deleting = false }, close)
        return
    }
    AlertDialog(onDismissRequest = { if (!saving) close() },
        title = { Text(if (id == null) stringResource(R.string.create_category) else stringResource(R.string.edit_category)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(name, { name = it }, label = { Text("分类名称") },
                    singleLine = true, isError = duplicate || error != null)
                if (duplicate || error != null) Text(if (duplicate) "分类名称已存在" else error.orEmpty(),
                    color = MaterialTheme.colorScheme.error)
                Text("色相 $hue°", Modifier.padding(top = 16.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    for (h in listOf(0, 30, 55, 125, 175, 210, 265, 325)) {
                        Box(Modifier.weight(1f).height(44.dp).clickable { slider.value = h.toFloat() }
                            .semantics { contentDescription = "色相 $h 度" }, contentAlignment = Alignment.Center) {
                            Box(Modifier.size(24.dp).background(Color.hsl(h.toFloat(), .72f, .5f), CircleShape))
                        }
                    }
                }
                Slider(slider, { slider.value = it },
                    modifier = Modifier.semantics { contentDescription = "色相" },
                    track = {
                        Box(Modifier.fillMaxWidth().height(10.dp).background(Brush.horizontalGradient(
                            (0..360 step 30).map { Color.hsl(it.toFloat(), .75f, .5f) }), CircleShape))
                    })
                val preview = Category(name.trim().ifEmpty { "分类预览" }, hue, kotlin.time.Instant.fromEpochMilliseconds(0))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    CategoryChip(preview, false, null) {}
                    CategoryChip(preview, true, null) {}
                }
                if (id != null) TextButton({ deleting = true }, enabled = !saving) {
                    Text("删除分类", color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = { TextButton(enabled = name.isNotBlank() && !duplicate && !saving, onClick = {
            submit(RecordEdit.Category(name, hue))
        }) { Text(stringResource(R.string.action_save)) } },
        dismissButton = { TextButton(close, enabled = !saving) { Text(stringResource(R.string.action_cancel)) } })
}

@Composable
internal fun DeleteCategoryDialog(id: Uuid, actions: AgendaViewModel, cancel: () -> Unit, close: () -> Unit) {
    val expected = frozenRecord(id, LocalCategories.current[id]?.let { RecordValue.Category(it) }) as? RecordValue.Category
    val category = expected?.category
    if (category == null) {
        LaunchedEffect(id) { close() }
        return
    }
    AlertDialog(onDismissRequest = cancel, title = { Text("删除分类「${category.name}」？") },
        text = { Text("关联的待办、事件和待办模板将变为未分类，已有内容会保留。") },
        confirmButton = { TextButton({ actions.removeCategory(id, expected); close() }) {
            Text(stringResource(R.string.action_delete), color = MaterialTheme.colorScheme.error)
        } }, dismissButton = { TextButton(cancel) { Text(stringResource(R.string.action_cancel)) } })
}
