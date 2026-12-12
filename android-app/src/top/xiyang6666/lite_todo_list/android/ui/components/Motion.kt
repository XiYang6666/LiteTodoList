package top.xiyang6666.lite_todo_list.android.ui.components

import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

internal const val FADE_MS = 150
internal const val FIELD_MS = 180
internal const val CONTENT_MS = 220
internal const val PAGE_MS = 260

internal fun horizontalMotion(forward: Boolean, detail: Boolean = false): ContentTransform {
    val direction = if (forward) 1 else -1
    val duration = if (detail && forward) PAGE_MS else CONTENT_MS
    val distance = if (detail) 1 else 10
    val enter = slideInHorizontally(tween(duration)) { direction * it / distance } + fadeIn(tween(duration))
    val exit = slideOutHorizontally(tween(duration)) { -direction * it / distance } + fadeOut(tween(FADE_MS))
    return enter togetherWith exit
}

@Composable
internal fun FieldVisibility(visible: Boolean, content: @Composable () -> Unit) {
    AnimatedVisibility(
        visible,
        enter = expandVertically(tween(FIELD_MS)) + fadeIn(tween(FADE_MS)),
        exit = shrinkVertically(tween(FIELD_MS)) + fadeOut(tween(FADE_MS)),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { content() }
    }
}

@Composable
internal fun InputMode(keyboard: Boolean, content: @Composable (Boolean) -> Unit) {
    AnimatedContent(
        keyboard,
        transitionSpec = {
            (fadeIn(tween(CONTENT_MS)) togetherWith fadeOut(tween(FADE_MS)))
                .using(SizeTransform { _, _ -> tween(CONTENT_MS) })
        },
    ) { typing -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { content(typing) } }
}
