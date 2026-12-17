package top.xiyang6666.lite_todo_list.android.ui.components

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ExpandablePickerTest {
    @Test
    fun pairedTimesKeepApplyEnabledAndProtectInvalidInput() {
        val group = PickerGroup()
        val start = PickerHandle(group, "start", false) {}
        val end = PickerHandle(group, "end", false) {}
        start.toggle()
        start.liveEdit(true, false)
        end.toggle(start)
        assertTrue(group.liveValueReady)
        assertTrue(end.expanded)
        end.liveEdit(false, true)
        start.toggle(end)
        assertEquals("start", group.pending)
        assertTrue(end.expanded)
    }

    @Test
    fun keyboardFramesScrollOnlyTheCoveredPartOfThePicker() {
        var top = 500f
        assertEquals(0f, pickerScrollDelta(900, 800, top, 280))
        top -= pickerScrollDelta(800, 750, top, 280)
        assertEquals(470f, top)
        top -= pickerScrollDelta(750, 680, top, 280)
        assertEquals(400f, top)
        assertEquals(0f, pickerScrollDelta(680, 680, top, 280))
        assertEquals(0f, pickerScrollDelta(680, 900, top, 280))
        assertEquals(400f, pickerScrollDelta(680, 200, top, 280))
        assertEquals(0f, pickerScrollDelta(200, 0, top, 280))
    }

    @Test
    fun disposingAnEditedSlotClearsItsSaveStateAndIgnoresLateWheelUpdates() {
        val group = PickerGroup()
        val removed = PickerHandle(group, "old", false) {}
        removed.toggle()
        removed.liveEdit(ready = true, invalid = false)
        removed.close()
        assertNull(group.active)
        assertFalse(group.liveValueReady)

        val replacement = PickerHandle(group, "new", false) {}
        replacement.toggle()
        removed.liveEdit(ready = false, invalid = true)
        assertTrue(replacement.expanded)
        assertFalse(group.dirty)
        assertFalse(group.liveValueReady)
    }

    @Test
    fun liveTimeEditsSwitchDirectlyUnlessTheInputIsInvalid() {
        val group = PickerGroup()
        val start = PickerHandle(group, "start", false) {}
        val end = PickerHandle(group, "end", false) {}
        start.toggle()
        start.liveEdit(ready = true, invalid = false)
        assertTrue(group.liveValueReady)
        end.toggle()
        assertTrue(end.expanded)
        assertNull(group.pending)
        assertFalse(group.liveValueReady)
        start.liveEdit(ready = true, invalid = false)
        assertFalse(group.liveValueReady)
        end.liveEdit(ready = false, invalid = true)
        start.toggle()
        assertEquals("start", group.pending)
        assertTrue(end.expanded)
    }

    @Test
    fun switchingFieldsKeepsAnEditedDraftUntilDiscardIsConfirmed() {
        val group = PickerGroup()
        val start = PickerHandle(group, "start", false) {}
        val end = PickerHandle(group, "end", false) {}
        start.toggle()
        start.changed(true)
        end.toggle()
        assertEquals("end", group.pending)
        assertTrue(start.expanded)
        assertFalse(end.expanded)
        group.pending = null
        assertTrue(group.dirty)
        end.toggle()
        group.select(group.pending)
        assertFalse(start.expanded)
        assertTrue(end.expanded)
        assertFalse(group.dirty)
        assertNull(group.pending)
        start.close()
        start.changed(true)
        assertTrue(end.expanded)
        assertFalse(group.dirty)
        end.close()
        assertNull(group.active)
    }

    @Test
    fun cleanFieldsSwitchImmediatelyAndEditorsAreIndependent() {
        val parent = PickerGroup()
        val child = PickerGroup()
        parent.toggle("date")
        child.toggle("date")
        child.toggle("time")
        assertEquals("date", parent.active)
        assertEquals("time", child.active)
        child.toggle("time")
        assertNull(child.active)
    }

    @Test
    fun typedClockPreservesPrecisionAndRestrictsMidnightBoundary() {
        assertEquals("09:30:15.125", parseTimeInput(" 09:30:15.125 ", false))
        assertEquals("00:00", parseTimeInput("00:00", true))
        assertEquals("24:00", parseTimeInput("24:00", true))
        assertNull(parseTimeInput("24:00", false))
        assertNull(parseTimeInput("24:01", true))
        assertNull(parseTimeInput("12:60", false))
    }
}
