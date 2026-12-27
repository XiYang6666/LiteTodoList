package top.xiyang6666.lite_todo_list.android.agenda

import kotlinx.coroutines.runBlocking
import kotlin.test.assertSame
import top.xiyang6666.lite_todo_list.core.model.Event
import top.xiyang6666.lite_todo_list.core.model.EventRule
import top.xiyang6666.lite_todo_list.core.model.EventDaySchedule
import top.xiyang6666.lite_todo_list.android.calendar.monthWindow
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import top.xiyang6666.lite_todo_list.android.calendar.CalendarMode
import top.xiyang6666.lite_todo_list.android.calendar.CalendarSelection
import top.xiyang6666.lite_todo_list.android.data.Connection
import top.xiyang6666.lite_todo_list.core.LiteTodoListCore
import top.xiyang6666.lite_todo_list.core.model.DeadlineRule
import top.xiyang6666.lite_todo_list.core.model.Recurrence
import top.xiyang6666.lite_todo_list.core.model.Todo
import top.xiyang6666.lite_todo_list.core.model.TodoPublicationRule
import top.xiyang6666.lite_todo_list.core.model.TodoStatus
import top.xiyang6666.lite_todo_list.core.sync.ClientState
import top.xiyang6666.lite_todo_list.core.storage.JsonStateStore
import top.xiyang6666.lite_todo_list.core.sync.OperationResult
import top.xiyang6666.lite_todo_list.core.record.RecordValue
import top.xiyang6666.lite_todo_list.core.sync.SyncResponse
import top.xiyang6666.lite_todo_list.core.storage.TextStateStorage
import top.xiyang6666.lite_todo_list.core.sync.VersionedRecord
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant

class AgendaTest {
    private val workspaceId = kotlin.uuid.Uuid.random()

    @Test
    fun undatedTodosAppearAfterDatedTodosOnlyOncePublishedAndStillIncomplete() {
        var now = Instant.parse("2026-12-31T15:00:00Z")
        val core = LiteTodoListCore(clock = object : Clock { override fun now() = now })
        val zone = TimeZone.of("Asia/Shanghai")
        val work = core.createCategory("工作", 210)
        val undated = Todo("整理", "", null, TodoStatus.INCOMPLETE, categoryId = work)
        val id = core.saveTodo(undated)
        core.saveTodo(undated.copy(title = "定时", publishAt = now + 1.hours, categoryId = null))
        core.saveTodo(undated.copy(title = "已取消", status = TodoStatus.SKIPPED))
        core.saveTodo(undated.copy(title = "有期限", deadline = now + 2.hours))
        fun agenda(range: RangeOption) = core.agenda(HomeFilters(todos = HomeRange(range)), CalendarSelection(), now, zone)

        val all = agenda(RangeOption.ALL)
        assertEquals("有期限", all.todos.first().title)
        assertEquals(listOf("有期限"), all.upcomingTodos.map { it.title })
        assertTrue(all.todayTodos.isEmpty())
        assertTrue(all.overdueTodos.isEmpty())
        val active = all.undatedTodos.single()
        assertEquals(id.toString(), active.id)
        assertTrue(active.deadlineDate(zone) == null)
        assertTrue(!active.endsDisplayDay(zone))
        assertEquals(all.undatedTodos, agenda(RangeOption.TODAY).undatedTodos)

        now += 1.hours
        val nextDay = agenda(RangeOption.TODAY)
        assertEquals(listOf("整理", "定时"), nextDay.undatedTodos.map { it.title })
        assertEquals(listOf(active), nextDay.filteredByCategory(setOf(work)).undatedTodos)
        assertEquals(listOf("有期限"), nextDay.todayTodos.map { it.title })
        core.setTodoStatus(id, TodoStatus.COMPLETED)
        assertEquals(listOf("定时"), agenda(RangeOption.ALL).undatedTodos.map { it.title })
    }

    @Test
    fun restoreMenuCoversUnpublishedStandaloneTodosWithoutUnlockingScheduledOccurrences() {
        val now = Instant.parse("2026-12-09T09:00:00Z")
        val task = Todo("报告", "", now + 2.hours, TodoStatus.COMPLETED, now + 1.hours).asCalendarTodo("task")
        assertTrue(task.showRestoreAction(now))
        assertTrue(!task.showRestoreAction(now + 1.hours))
        assertTrue(!task.copy(status = TodoStatus.INCOMPLETE).showRestoreAction(now))
        val skipped = task.copy(status = TodoStatus.SKIPPED)
        assertTrue(skipped.showRestoreAction(now))
        val occurrence = skipped.copy(id = "template/publication")
        assertTrue(!occurrence.showRestoreAction(now))
        assertTrue(occurrence.showRestoreAction(now + 1.hours))
    }

    @Test
    fun immediateAndAutomaticPublicationsAtTheSameTimeRemainDistinct() {
        val now = Instant.parse("2026-12-09T09:00:00Z")
        val core = LiteTodoListCore(clock = object : Clock { override fun now() = now })
        val day = LocalDate(2026, 12, 9)
        val rule = TodoPublicationRule(day..day, Recurrence.Daily, setOf(LocalTime(9, 0)))
        val note = "核对数据\n整理图表\n附上原始记录"
        val id = core.createTodoTemplate("报告", note, listOf(rule), DeadlineRule.Elapsed(2.hours), TimeZone.UTC)
        core.publishTodoNow(id, core.todoTemplateHistories.single().item)
        fun todos() = core.agenda(HomeFilters(), CalendarSelection(), now, TimeZone.UTC).todos
        val published = todos()
        assertEquals(note, core.todoTemplateHistories.single().item.lastTemplate.description)
        val automatic = published.single { it.isTemplateOccurrence }
        val independent = published.single { !it.isTemplateOccurrence }
        assertEquals(note, automatic.description)
        assertEquals(note, independent.description)
        assertEquals(automatic.publishAt, independent.publishAt)
        assertEquals(core.todoList.single().meta.id.toString(), independent.id)
        core.setTodoStatus(independent, TodoStatus.COMPLETED)
        core.setTodoStatus(automatic, TodoStatus.SKIPPED)
        val updated = todos()
        assertEquals(TodoStatus.COMPLETED, updated.single { !it.isTemplateOccurrence }.status)
        assertEquals(TodoStatus.SKIPPED, updated.single { it.isTemplateOccurrence }.status)
    }

    @Test
    fun manualPublicationOutsideRuleDatesKeepsCategoryAndEndOfDay() {
        val now = Instant.parse("2026-12-09T15:55:00Z")
        val zone = TimeZone.of("Asia/Shanghai")
        val day = LocalDate(2026, 12, 9)
        val past = LocalDate(2026, 12, 8)
        val core = LiteTodoListCore(clock = object : Clock { override fun now() = now })
        val category = core.createCategory("工作", 210)
        val rule = TodoPublicationRule(past..past, Recurrence.Daily, setOf(LocalTime(9, 0)))
        val template = top.xiyang6666.lite_todo_list.core.model.TodoTemplate(
            "报告", "日报", listOf(rule), zone.id, DeadlineRule.AfterDays(0), category)
        val id = core.saveTodoTemplate(template)
        core.publishTodoNow(id, core.todoTemplateHistories.single().item)
        val agenda = core.agenda(HomeFilters(), CalendarSelection(), now, zone)
        val todo = agenda.todayTodos.single()
        assertEquals("报告", todo.title)
        assertEquals("日报", todo.description)
        assertEquals(category, todo.categoryId)
        assertEquals(TodoStatus.INCOMPLETE, todo.status)
        assertEquals(now, todo.publishAt)
        assertTrue(todo.endsDisplayDay(zone))
        assertEquals(todo, core.calendarSnapshot(day..day, zone).todos.single())
        val tomorrow = LocalDate(2026, 12, 10)
        assertTrue(core.calendarSnapshot(tomorrow..tomorrow, zone).todos.isEmpty())
    }

    @Test
    fun endOfDayDependsOnTheDisplayZoneAndCalendarBoundary() {
        val ny = TimeZone.of("America/New_York")
        val shanghai = TimeZone.of("Asia/Shanghai")
        val todo = top.xiyang6666.lite_todo_list.core.sync.CalendarTodo(
            "id", "报告", Instant.parse("2026-12-13T05:00:00Z"), TodoStatus.INCOMPLETE, deadlineAtEndOfDay = true)
        assertTrue(todo.endsDisplayDay(ny))
        assertTrue(todo.endsDisplayDay(TimeZone.of("America/Toronto")))
        assertEquals(LocalDate(2026, 12, 12), todo.deadlineDate(ny))
        assertEquals(LocalDate(2026, 12, 13), todo.deadlineDate(shanghai))
        assertTrue(!todo.endsDisplayDay(shanghai))
        assertTrue(!todo.copy(deadlineAtEndOfDay = false).endsDisplayDay(ny))
        for (end in listOf("2026-03-09T04:00:00Z", "2026-11-02T05:00:00Z", "2027-01-01T05:00:00Z")) {
            val instant = Instant.parse(end)
            val boundary = todo.copy(deadline = instant)
            assertTrue(boundary.endsDisplayDay(ny))
            assertTrue(boundary.isOverdueAt(instant))
        }
    }

    @Test
    fun categoryFilterCoversOverdueEventsTemplatesAndMissingReferences() {
        val now = Instant.parse("2026-12-09T12:00:00Z")
        val core = LiteTodoListCore(clock = object : Clock { override fun now() = now })
        val day = LocalDate(2026, 12, 9)
        val a = core.createCategory("工作", 210)
        val b = core.createCategory("学习", 90)
        val todo = Todo("过期", "", now - 1.hours, TodoStatus.INCOMPLETE, categoryId = a)
        core.saveTodo(todo)
        core.saveTodo(todo.copy(title = "未分类", categoryId = null))
        core.saveTodo(todo.copy(title = "完成", categoryId = b, status = TodoStatus.COMPLETED))
        core.saveEvent(Event("事件", "", listOf(EventRule.Once(day, EventDaySchedule.AllDay)), categoryId = a))
        val publication = TodoPublicationRule(day..day, Recurrence.Daily, setOf(LocalTime(9, 0)))
        core.saveTodoTemplate(top.xiyang6666.lite_todo_list.core.model.TodoTemplate(
            "模板", "", listOf(publication), "UTC", DeadlineRule.Elapsed(1.hours), b))
        fun agenda() = core.agenda(HomeFilters(), CalendarSelection(), now, TimeZone.UTC)
        val before = agenda()
        core.reorderCategories(before.categories.keys.toList().reversed())
        val all = agenda()
        assertTrue(before != all)
        assertEquals(before.categories.keys.toList().reversed(), all.categories.keys.toList())
        assertSame(all, all.filteredByCategory(emptySet()))
        val work = all.filteredByCategory(setOf(a))
        assertEquals("过期", work.overdueTodos.single().title)
        assertEquals("事件", work.eventDefinitions.single().item.title)
        assertTrue(work.templates.isEmpty())
        val other = all.filteredByCategory(setOf(null, b))
        assertEquals("未分类", other.overdueTodos.single().title)
        assertEquals(1, other.templates.size)
        assertTrue(other.eventDefinitions.isEmpty())
        core.deleteCategory(a)
        val unassigned = agenda().filteredByCategory(setOf(null))
        assertEquals(2, unassigned.overdueTodos.size)
        assertEquals(1, unassigned.eventDefinitions.size)
    }

    @Test
    fun calendarPeriodsReuseNeighborsAndRefreshAfterDeletion() = runBlocking {
        val core = LiteTodoListCore()
        val now = Instant.parse("2026-12-12T12:00:00Z")
        val day = LocalDate(2027, 1, 1)
        val rule = EventRule.Once(day, EventDaySchedule.AllDay)
        val id = core.saveEvent(Event("元旦", "", listOf(rule)))
        fun snapshot() = core.agenda(HomeFilters(), CalendarSelection(mode = CalendarMode.MONTH), now, TimeZone.UTC)
        val december = snapshot()
        val cache = CalendarPeriods(december)
        val current = checkNotNull(december.calendarDates)
        cache.warmNeighbors(current, CalendarMode.MONTH)
        val january = monthWindow(day)
        val events = cache.load(january)
        assertEquals(core.calendarSnapshot(january, TimeZone.UTC).events, events)
        assertEquals(id, events.single().eventId)
        assertSame(events, cache.load(january))
        assertSame(december.calendarEvents, cache.load(current))
        core.delete(id)
        assertTrue(CalendarPeriods(snapshot()).load(january).isEmpty())
    }

    @Test
    @Suppress("DestructuringDeclaration")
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
        restarted.synchronize(workspaceId) { request ->
            val operation = checkNotNull(request.operation)
            val version = changes.size.toLong() + 1
            assertEquals(id, operation.recordId)
            assertEquals(changes.lastOrNull()?.version, operation.baseVersion)
            changes += VersionedRecord(operation.recordId, version, now, operation.value)
            val records = request.cursor?.let { changes.drop(it.toInt()) } ?: listOf(changes.last())
            SyncResponse(workspaceId, version, records, OperationResult.Applied(version))
        }

        val other = LiteTodoListCore(clock = clock)
        assertEquals(1, changes.size)
        other.synchronize(workspaceId) { SyncResponse(workspaceId, changes.size.toLong(), listOf(changes.last())) }
        assertEquals(TodoStatus.COMPLETED, other.agenda(HomeFilters(), CalendarSelection(), now, zone).todos.single().status)
        assertTrue((changes.last().value as RecordValue.Todo).todo.isPublishedAt(now))
    }

    @Test
    fun overdueRecurringTodosIgnoreHomeRangeAndLeaveAfterSkipping() {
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
        assertEquals(listOf("本周内"), limited.upcomingTodos.map { it.title })
        assertEquals(listOf("旧重复待办"), limited.overdueTodos.map { it.title })
        assertEquals(4, limited.todos.size)
        val allDates = HomeFilters(todos = HomeRange(RangeOption.ALL))
        val all = core.agenda(allDates, CalendarSelection(), instant, TimeZone.UTC)
        assertEquals(limited.overdueTodos, all.overdueTodos)

        val repeated = all.overdueTodos.single()
        core.setTodoStatus(repeated, TodoStatus.SKIPPED)
        val skipped = core.agenda(allDates, CalendarSelection(), instant, TimeZone.UTC)
        assertEquals(TodoStatus.SKIPPED, skipped.todos.single { it.id == repeated.id }.status)
        assertTrue(skipped.overdueTodos.isEmpty())

        core.setTodoStatus(repeated, TodoStatus.INCOMPLETE)
        val restored = core.agenda(allDates, CalendarSelection(), instant, TimeZone.UTC)
        assertEquals(all.overdueTodos, restored.overdueTodos)
    }

    @Test
    fun homeKeepsTodayAndEndOfDayInTheAgendaZoneRegardlessOfRange() {
        val whenCreated = Instant.parse("2026-12-09T16:00:00Z")
        var now = whenCreated
        val zone = TimeZone.of("Asia/Shanghai")
        val core = LiteTodoListCore(clock = object : Clock { override fun now() = now })
        val today = LocalDate(2026, 12, 10)
        val rule = TodoPublicationRule(today..today, Recurrence.Daily, setOf(LocalTime(9, 0)))
        core.createTodoTemplate("当天结束", "", listOf(rule), DeadlineRule.AfterDays(0), zone)
        now = Instant.parse("2026-12-10T04:00:00Z")
        val overdue = core.saveTodo(Todo("今天已逾期", "", now - 1.hours, TodoStatus.INCOMPLETE))
        core.saveTodo(Todo("明天", "", now + 24.hours, TodoStatus.INCOMPLETE))
        val future = LocalDate(2026, 12, 20)
        val filters = HomeFilters(todos = HomeRange(RangeOption.CUSTOM, future..future))
        fun agenda() = core.agenda(filters, CalendarSelection(), now, zone)
        val state = agenda()
        assertEquals(today, state.today)
        assertEquals(listOf("当天结束"), state.todayTodos.map { it.title })
        assertEquals(listOf("今天已逾期"), state.overdueTodos.map { it.title })
        assertTrue(state.upcomingTodos.isEmpty())
        core.setTodoStatus(overdue, TodoStatus.COMPLETED)
        assertTrue(agenda().overdueTodos.isEmpty())
        now = Instant.parse("2026-12-10T16:00:00Z")
        assertEquals(listOf("当天结束"), agenda().overdueTodos.map { it.title })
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
