package top.xiyang6666.lite_todo_list.android.ui.agenda

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AgendaNavigationTest {
    @Test
    fun selectsDestinationBeforeMultiPageAnimationFinishes() {
        val navigation = AgendaNavigationState(Page.EVENTS.ordinal, Page.HOME.ordinal)
        assertEquals(Page.EVENTS, navigation.selected)
        assertTrue(navigation.showCreateButton)
    }

    @Test
    fun draggingTowardCalendarAndBackKeepsGestureActive() {
        val entering = AgendaNavigationState(Page.CALENDAR.ordinal, Page.EVENTS.ordinal)
        assertEquals(Page.CALENDAR, entering.selected)
        assertFalse(entering.showCreateButton)
        assertTrue(entering.canSwipe)

        val reversed = AgendaNavigationState(Page.EVENTS.ordinal, Page.EVENTS.ordinal)
        assertEquals(Page.EVENTS, reversed.selected)
        assertTrue(reversed.showCreateButton)
        assertTrue(reversed.canSwipe)
    }

    @Test
    fun leavingCalendarShowsButtonWhileCalendarStillOwnsGestures() {
        val leaving = AgendaNavigationState(Page.TODOS.ordinal, Page.CALENDAR.ordinal)
        assertEquals(Page.TODOS, leaving.selected)
        assertTrue(leaving.showCreateButton)
        assertFalse(leaving.canSwipe)
    }
}
