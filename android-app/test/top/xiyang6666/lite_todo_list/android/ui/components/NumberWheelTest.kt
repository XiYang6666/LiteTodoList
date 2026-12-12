package top.xiyang6666.lite_todo_list.android.ui.components

import kotlin.test.Test
import kotlin.test.assertEquals

class NumberWheelTest {
    @Test
    fun emphasisChangesContinuouslyAcrossTheSelectionBoundary() {
        assertEquals(1f, wheelProgress(0f, 48))
        assertEquals(0.84375f, wheelProgress(12f, 48))
        assertEquals(0.15625f, wheelProgress(-36f, 48))
        assertEquals(0.5f, wheelProgress(-24f, 48))
        assertEquals(0.5f, wheelProgress(24f, 48))
        assertEquals(0f, wheelProgress(65f, 48))
        for (offset in 0..48) {
            val outgoing = wheelProgress(offset.toFloat(), 48)
            val incoming = wheelProgress(offset - 48f, 48)
            assertEquals(1f, outgoing + incoming, 0.0001f)
        }
    }

    @Test
    fun clockColumnsWrapInBothDirections() {
        for (count in listOf(24, 60)) {
            assertEquals(count - 1, wheelValue(0, count, -1, cyclic = true))
            assertEquals(0, wheelValue(0, count, count, cyclic = true))
            assertEquals(1, wheelValue(0, count, count + 1, cyclic = true))
        }
    }

    @Test
    fun boundedWheelsStopAtTheSupportedLimits() {
        assertEquals(1, wheelValue(1, 9999, -1, cyclic = false))
        assertEquals(9999, wheelValue(1, 9999, 9999, cyclic = false))
        assertEquals(1, wheelWindowStart(1..9999, 2086, 9999))
        val range = 0..Int.MAX_VALUE
        assertEquals(0, wheelWindowStart(range, 0, 10_001))
        assertEquals(1_995_000, wheelWindowStart(range, 2_000_000, 10_001))
        val lastWindow = wheelWindowStart(range, range.last, 10_001)
        assertEquals(range.last, wheelValue(lastWindow, 10_001, 10_000, cyclic = false))
    }
}
