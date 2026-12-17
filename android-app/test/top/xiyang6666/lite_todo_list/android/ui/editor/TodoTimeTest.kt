package top.xiyang6666.lite_todo_list.android.ui.editor

import top.xiyang6666.lite_todo_list.android.ui.components.zoneOffset
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Instant
import top.xiyang6666.lite_todo_list.android.agenda.TemplateFilter

class TodoTimeTest {
    @Test
    fun endOfDayUsesNextLocalMidnight() {
        val zone = TimeZone.of("Asia/Shanghai")
        val day = LocalDate(2026, 12, 31)
        assertEquals(Instant.parse("2026-12-31T16:00:00Z"), todoDeadline(day, "24:00", zone))
        assertEquals(Instant.parse("2026-12-30T16:00:00Z"), todoDeadline(day, "00:00", zone))
        val ny = TimeZone.of("America/New_York")
        assertNull(todoDeadline(LocalDate(2026, 3, 8), "02:30", ny))
        assertEquals(Instant.parse("2026-03-09T04:00:00Z"), todoDeadline(LocalDate(2026, 3, 8), "24:00", ny))
    }

    @Test
    fun offsetsFollowTheInstantAndSupportFractionalHours() {
        val before = Instant.parse("2026-03-08T06:59:59Z")
        val after = Instant.parse("2026-03-08T07:00:00Z")
        assertEquals("UTC-05:00", zoneOffset("America/New_York", before))
        assertEquals("UTC-04:00", zoneOffset("America/New_York", after))
        assertEquals("UTC+05:45", zoneOffset("Asia/Kathmandu", after))
        assertEquals("UTC", zoneOffset("UTC", after))
    }

    @Test
    fun templateFiltersIncludeOnlyMatchingStates() {
        val states = listOf(true, false)
        assertEquals(states, states.filter(TemplateFilter.ALL::matches))
        assertEquals(listOf(true), states.filter(TemplateFilter.ACTIVE::matches))
        assertEquals(listOf(false), states.filter(TemplateFilter.INACTIVE::matches))
    }
}
