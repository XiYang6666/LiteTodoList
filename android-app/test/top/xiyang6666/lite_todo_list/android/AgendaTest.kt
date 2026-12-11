package top.xiyang6666.lite_todo_list.android

import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import top.xiyang6666.lite_todo_list.core.LiteTodoListCore
import top.xiyang6666.lite_todo_list.core.model.DeadlineRule
import top.xiyang6666.lite_todo_list.core.model.Recurrence
import top.xiyang6666.lite_todo_list.core.model.Todo
import top.xiyang6666.lite_todo_list.core.model.TodoPublicationRule
import top.xiyang6666.lite_todo_list.core.model.TodoStatus
import top.xiyang6666.lite_todo_list.core.sync.ClientState
import top.xiyang6666.lite_todo_list.core.sync.JsonStateStore
import top.xiyang6666.lite_todo_list.core.sync.OperationResult
import top.xiyang6666.lite_todo_list.core.sync.RecordValue
import top.xiyang6666.lite_todo_list.core.sync.SyncResponse
import top.xiyang6666.lite_todo_list.core.sync.TextStateStorage
import top.xiyang6666.lite_todo_list.core.sync.VersionedRecord
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant

class AgendaTest {
    @Test
    fun offlineCompletionSurvivesRestartAndIsVisibleOnAnotherClient() {
        val now = Instant.parse("2026-12-09T12:00:00Z")
        val clock = object : Clock { override fun now() = now }
        val zone = TimeZone.of("Asia/Shanghai")
        val disk = object : TextStateStorage {
            private var text: String? = null
            override fun read() = text
            override fun update(transform: (String?) -> String): String = transform(text).also { text = it }
        }
        fun open() = LiteTodoListCore(JsonStateStore(disk, ClientState.serializer(), ClientState()), clock)
        val first = open()
        val id = first.saveTodo(Todo("离线新建", "", Instant.parse("2026-12-09T15:00:00Z"), TodoStatus.INCOMPLETE))
        first.setTodoStatus(first.agenda(HomeFilters(), CalendarSelection(), now, zone).todos.single(), TodoStatus.COMPLETED)

        val restarted = open()
        assertEquals(TodoStatus.COMPLETED, restarted.agenda(HomeFilters(), CalendarSelection(), now, zone).todos.single().status)
        val changes = mutableListOf<VersionedRecord>()
        restarted.synchronize { request ->
            val operation = checkNotNull(request.operation)
            val version = changes.size.toLong() + 1
            assertEquals(id, operation.recordId)
            assertEquals(changes.lastOrNull()?.version, operation.baseVersion)
            changes += VersionedRecord(operation.recordId, version, now, operation.value)
            val records = request.cursor?.let { changes.drop(it.toInt()) } ?: listOf(changes.last())
            SyncResponse(version, records, OperationResult.Applied(version))
        }

        val other = LiteTodoListCore(clock = clock)
        assertEquals(1, changes.size)
        other.synchronize { SyncResponse(changes.size.toLong(), listOf(changes.last())) }
        assertEquals(TodoStatus.COMPLETED, other.agenda(HomeFilters(), CalendarSelection(), now, zone).todos.single().status)
        assertTrue((changes.last().value as RecordValue.Todo).todo.isPublishedAt(now))
    }

    @Test
    fun homeFiltersUseDeadlineAndUnlimitedIncludesOldPublishedRecurringTodos() {
        val start = Instant.parse("2026-10-01T00:00:00Z")
        var instant = start
        val core = LiteTodoListCore(clock = object : Clock { override fun now() = instant })
        val first = LocalDate(2026, 10, 1)
        val rule = TodoPublicationRule(first..first, Recurrence.Daily, setOf(LocalTime(9, 0)))
        core.createTodoTemplate("旧重复待办", "", listOf(rule), DeadlineRule.Elapsed(4.hours), TimeZone.UTC)
        instant = Instant.parse("2026-12-10T12:00:00Z")
        core.saveTodo(Todo("本周内", "", instant + 48.hours, TodoStatus.INCOMPLETE))
        core.saveTodo(Todo("已完成", "", instant + 48.hours, TodoStatus.COMPLETED))
        core.saveTodo(Todo("尚未发布", "", instant + 48.hours, TodoStatus.INCOMPLETE, instant + 4.hours))

        val limited = core.agenda(HomeFilters(), CalendarSelection(), instant, TimeZone.UTC)
        assertEquals(listOf("本周内"), limited.homeTodos.map { it.title })
        assertEquals(4, limited.todos.size)
        val allDates = HomeFilters(todos = HomeRange(RangeOption.ALL))
        val all = core.agenda(allDates, CalendarSelection(), instant, TimeZone.UTC)
        assertEquals(listOf("旧重复待办", "本周内"), all.homeTodos.map { it.title })

        val repeated = all.homeTodos.first()
        core.setTodoStatus(repeated, TodoStatus.SKIPPED)
        val skipped = core.agenda(allDates, CalendarSelection(), instant, TimeZone.UTC)
        assertEquals(TodoStatus.SKIPPED, skipped.todos.single { it.id == repeated.id }.status)
        assertEquals(listOf("本周内"), skipped.homeTodos.map { it.title })

        core.setTodoStatus(repeated, TodoStatus.INCOMPLETE)
        val restored = core.agenda(allDates, CalendarSelection(), instant, TimeZone.UTC)
        assertEquals(all.homeTodos, restored.homeTodos)
    }

    @Test
    fun calendarPeriodsAndHomeRangePersistAcrossMonthAndYearBoundaries() {
        val day = LocalDate(2026, 12, 31)
        assertEquals(LocalDate(2026, 12, 28)..LocalDate(2027, 1, 3), CalendarSelection().window(day))
        assertEquals(LocalDate(2026, 12, 1)..day, CalendarSelection(mode = CalendarMode.MONTH).window(day))
        val nextSevenDays = HomeRange(RangeOption.NEXT_7_DAYS)
        assertEquals(day..LocalDate(2027, 1, 6), nextSevenDays.window(day))
        assertEquals("NEXT_7_DAYS", nextSevenDays.encode())
        assertEquals(nextSevenDays, HomeRange.decode("NEXT_7_DAYS"))
        val nextThirtyDays = HomeRange(RangeOption.NEXT_30_DAYS)
        assertEquals(day..LocalDate(2027, 1, 29), nextThirtyDays.window(day))
        assertEquals("NEXT_30_DAYS", nextThirtyDays.encode())
        assertEquals(nextThirtyDays, HomeRange.decode("NEXT_30_DAYS"))
        val custom = HomeRange(RangeOption.CUSTOM, day..LocalDate(2027, 1, 9))
        assertEquals(custom, HomeRange.decode(custom.encode()))
    }

    @Test
    fun addressesKeepSyncPathAndPermitHttpAndHttps() {
        assertEquals("https://calendar.example/sync/v1",
            Connection.parse("https://calendar.example", "token").endpoint.toString())
        assertEquals("http://calendar.example/sync/v1",
            Connection.parse("http://calendar.example", "token").endpoint.toString())
        assertEquals("http://10.0.2.2:8080/sync/v1",
            Connection.parse("http://10.0.2.2:8080/sync/v1", "token").endpoint.toString())
        assertFailsWith<IllegalArgumentException> { Connection.parse("ftp://calendar.example", "token") }
        assertFailsWith<IllegalArgumentException> { Connection.parse("https://calendar.example", "bad token") }
    }

    @Test
    fun emulatorHostRequiresLocalNetworkAccessAndLoopbackDoesNot() {
        assertTrue(Connection.parse("http://10.0.2.2:8080", "token").usesLocalNetwork)
        assertTrue(Connection.parse("https://192.168.1.12", "token").usesLocalNetwork)
        assertTrue(!Connection.parse("http://127.0.0.1:8080", "token").usesLocalNetwork)
        assertTrue(!Connection.parse("https://calendar.example", "token").usesLocalNetwork)
    }
}
