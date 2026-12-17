package top.xiyang6666.lite_todo_list.android.ui.calendar

import androidx.compose.runtime.MonotonicFrameClock
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.unit.Velocity
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class WeekScrollTest {
    @Test
    fun notesOnlyUseWholeRemainingLines() {
        assertEquals(0, weekNoteLines(-1f, 16f))
        assertEquals(0, weekNoteLines(15f, 16f))
        assertEquals(1, weekNoteLines(16f, 16f))
        assertEquals(2, weekNoteLines(32f, 16f))
        assertEquals(7, weekNoteLines(120f, 16f))
    }

    private class FrameClock : MonotonicFrameClock {
        private var time = 0L
        override suspend fun <R> withFrameNanos(onFrame: (Long) -> R): R {
            yield()
            time += 16_000_000L
            return onFrame(time)
        }
    }

    @Test
    fun dragStaysInGridWhetherItStartsAtOrReachesEitherEdge() = runBlocking {
        for (x in listOf(-24f, 24f)) {
            val edge = WeekScrollConnection(this, 400)
            val drag = NestedScrollSource.UserInput
            assertEquals(Offset(x, 0f), edge.onPostScroll(Offset.Zero, Offset(x, 5f), drag))
            val first = edge.stretch
            assertTrue(first * x > 0)
            assertEquals(Offset(x, 0f), edge.onPostScroll(Offset(x, 0f), Offset(x, 5f), drag))
            assertTrue(edge.stretch / first in 1f..1.99f)
            edge.onPostScroll(Offset.Zero, Offset(1000 * x, 0f), drag)
            assertTrue(kotlin.math.abs(edge.stretch) < 0.06f)
            val reverse = edge.onPreScroll(Offset(-x, 2f), drag)
            assertTrue(kotlin.math.abs(reverse.x) < kotlin.math.abs(x))
            assertEquals(0f, reverse.y)
            assertEquals(0f, edge.stretch)
        }
    }

    @Test
    fun horizontalInertiaStopsAtEdgeWithoutBlockingVerticalScroll() = runBlocking(FrameClock()) {
        val edge = WeekScrollConnection(this, 400)
        val consumed = edge.onPostScroll(
            Offset.Zero, Offset(-20f, 5f), NestedScrollSource.SideEffect,
        )
        assertEquals(Offset.Zero, consumed)
        assertEquals(0f, edge.stretch)
        assertEquals(Velocity(120f, 0f), edge.onPostFling(Velocity.Zero, Velocity(120f, 50f)))
        repeat(4) { yield() }
        assertTrue(edge.stretch > 0f)
        repeat(80) { yield() }
        assertEquals(0f, edge.stretch)
    }

    @Test
    fun stretchedGridReboundsBeforeFlingFinishesEvenOnRepeatedFastSwipes() = runBlocking(FrameClock()) {
        val edge = WeekScrollConnection(this, 400)
        val drag = NestedScrollSource.UserInput
        for (speed in listOf(-9000f, -8000f, 9000f, 0f)) {
            val delta = Offset(if (speed < 0) -300f else 300f, 0f)
            val consumed = edge.onPreScroll(delta, drag)
            edge.onPostScroll(Offset.Zero, delta - consumed, drag)
            val before = kotlin.math.abs(edge.stretch)
            assertEquals(Velocity(speed, 0f), edge.onPreFling(Velocity(speed, 40f)))
            repeat(5) { yield() }
            assertTrue(kotlin.math.abs(edge.stretch) < before)
            edge.onPostFling(Velocity(speed, 0f), Velocity.Zero)
        }
        repeat(60) { yield() }
        assertEquals(0f, edge.stretch)
    }
}
