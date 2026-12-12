package top.xiyang6666.lite_todo_list.android.ui.calendar

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.unit.Velocity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs

// All three viewports share one pull, leaving the time axis and navigation controls fixed.
internal fun Modifier.weekStretch(edge: WeekScrollConnection) = clipToBounds().graphicsLayer {
    val stretch = edge.stretch
    transformOrigin = TransformOrigin(if (stretch > 0f) 0f else 1f, 0.5f)
    scaleX = 1f + abs(stretch)
}

internal class WeekScrollConnection(
    private val scope: CoroutineScope,
    viewport: Int,
) : NestedScrollConnection {
    private val width = viewport.coerceAtLeast(1).toFloat()
    private var pull by mutableFloatStateOf(0f)
    private var release: Job? = null

    // Gradually increase resistance, limiting distortion to 6% of the visible width.
    val stretch get() = 0.06f * pull / (width * 0.3f + abs(pull))

    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
        if (source != NestedScrollSource.UserInput || available.x == 0f) return Offset.Zero
        release?.cancel()
        // Undo the stretch before scrolling back into the week.
        if (pull * available.x >= 0f) return Offset.Zero
        val delta = -stretch * width
        if (abs(available.x) < abs(delta)) {
            val remaining = stretch + available.x / width
            pull = width * 0.3f * remaining / (0.06f - abs(remaining))
            return Offset(available.x, 0f)
        }
        pull = 0f
        return Offset(delta, 0f)
    }

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        // A fling needs to see the unconsumed distance to stop at the edge.
        if (source != NestedScrollSource.UserInput) return Offset.Zero
        if (available.x != 0f) {
            pull = (pull + available.x).coerceIn(-width, width)
        }
        return Offset(available.x, 0f)
    }

    override suspend fun onPreFling(available: Velocity): Velocity {
        if (pull == 0f || release?.isActive == true) return Velocity.Zero
        // Release immediately, without feeding outward velocity back into a stretched grid.
        val outward = pull * available.x > 0f
        rebound(0f)
        return if (outward) Velocity(available.x, 0f) else Velocity.Zero
    }

    override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
        // Only a fling that reached the edge after lift-off needs an impact animation.
        if (available.x != 0f && release?.isActive != true) {
            rebound(available.x.coerceIn(-4f * width, 4f * width))
        }
        return Velocity(available.x, 0f)
    }

    private fun rebound(velocity: Float) {
        release = scope.launch {
            animate(pull, 0f, initialVelocity = velocity, animationSpec = spring(stiffness = 650f)) { value, _ ->
                pull = value
            }
        }
    }
}
