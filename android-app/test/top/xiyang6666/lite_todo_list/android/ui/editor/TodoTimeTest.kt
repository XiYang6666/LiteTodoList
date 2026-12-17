package top.xiyang6666.lite_todo_list.android.ui.editor

import kotlin.test.Test
import kotlin.test.assertEquals
import top.xiyang6666.lite_todo_list.android.agenda.TemplateFilter

class TodoTimeTest {
    @Test
    fun templateFiltersIncludeOnlyMatchingStates() {
        val states = listOf(true, false)
        assertEquals(states, states.filter(TemplateFilter.ALL::matches))
        assertEquals(listOf(true), states.filter(TemplateFilter.ACTIVE::matches))
        assertEquals(listOf(false), states.filter(TemplateFilter.INACTIVE::matches))
    }
}
