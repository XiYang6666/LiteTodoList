package top.xiyang6666.lite_todo_list.android.ui.components

import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Alignment
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

internal const val FADE_MS = 120
internal const val EXIT_MS = 100
internal const val ENTER_MS = 180
internal const val TAB_MS = 200
internal const val FIELD_MS = 180
internal const val CONTENT_MS = 220
internal const val PAGE_MS = 260

internal fun horizontalMotion(forward: Boolean, distancePx: Int, detail: Boolean = false): ContentTransform {
    val direction = if (forward) 1 else -1
    val duration = when {
        !detail -> TAB_MS
        forward -> PAGE_MS
        else -> CONTENT_MS
    }
    val enter = slideInHorizontally(tween(duration)) { direction * if (detail) it else distancePx }
    val exit = if (detail) slideOutHorizontally(tween(duration)) { -direction * it } else fadeOut(tween(EXIT_MS, easing = FastOutLinearInEasing))
    return (enter + fadeIn(tween(ENTER_MS, easing = LinearOutSlowInEasing))) togetherWith exit
}

@Composable
internal fun FieldVisibility(visible: Boolean, content: @Composable () -> Unit) {
    AnimatedVisibility(
        visible,
        enter = expandVertically(tween(200), expandFrom = Alignment.Top) +
            fadeIn(tween(ENTER_MS, easing = LinearOutSlowInEasing)),
        exit = shrinkVertically(tween(160), shrinkTowards = Alignment.Top) +
            fadeOut(tween(EXIT_MS, easing = FastOutLinearInEasing)),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { content() }
    }
}

@Composable
internal fun InputMode(
    keyboard: Boolean,
    wheel: NumberWheelState? = null,
    content: @Composable (Boolean) -> Unit,
) {
    val modifier = if (wheel == null) Modifier else {
        val labelHeight = with(LocalDensity.current) { MaterialTheme.typography.labelLarge.lineHeight.toDp() }
        Modifier.heightIn(min = wheel.rowHeight * 3 + labelHeight)
    }
    AnimatedContent(
        keyboard,
        modifier = modifier,
        contentAlignment = Alignment.TopCenter,
        transitionSpec = {
            val enter = fadeIn(tween(ENTER_MS, easing = LinearOutSlowInEasing))
            val exit = fadeOut(tween(EXIT_MS, easing = FastOutLinearInEasing))
            val resize = if (wheel == null) SizeTransform { _, _ -> tween(CONTENT_MS) } else null
            (enter togetherWith exit).using(resize)
        },
    ) { typing -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { content(typing) } }
}
