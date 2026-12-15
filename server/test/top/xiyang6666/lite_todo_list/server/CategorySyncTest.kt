package top.xiyang6666.lite_todo_list.server

import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.serialization.json.Json
import top.xiyang6666.lite_todo_list.core.LiteTodoListCore
import top.xiyang6666.lite_todo_list.core.model.*
import top.xiyang6666.lite_todo_list.core.record.RecordValue
import top.xiyang6666.lite_todo_list.core.storage.MemoryStateStore
import top.xiyang6666.lite_todo_list.core.sync.*
import kotlin.test.*
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant
import kotlin.uuid.Uuid

class CategorySyncTest {
    private val server = SyncServer(MemoryStateStore(ServerState()))
    private val workspaceId = server.workspace("user").workspaceId
    private val sync = SyncTransport { server.exchange("user", it) }
    private val first = LiteTodoListCore()
    private val second = LiteTodoListCore()
    private fun LiteTodoListCore.ids() = categoryList.map { it.meta.id }

    @Test
    fun offlineChangesCoalesceAndSurviveRestartAndRetry() {
        val store = MemoryStateStore(ClientState())
        val client = LiteTodoListCore(store)
        val a = client.createCategory(" A ", 0)
        val b = client.createCategory("B", 100)
        val c = client.createCategory("C", 200)
        client.reorderCategories(listOf(c, a, b))
        client.reorderCategories(listOf(b, c, a))
        client.updateCategory(b, "Work", 210)
        assertEquals(4, store.read().recordDrafts.size)
        val restored = LiteTodoListCore(MemoryStateStore(Json.decodeFromString<ClientState>(Json.encodeToString(store.read()))))
        assertEquals(listOf(b, c, a), restored.ids())
        assertFailsWith<IllegalStateException> {
            restored.synchronize(workspaceId) {
                val response = sync.exchange(it)
                if (it.operation?.value is RecordValue.CategoryOrder) error("lost reply")
                response
            }
        }
        restored.synchronize(workspaceId, sync)
        second.synchronize(workspaceId, sync)
        assertEquals(listOf("Work", "C", "A"), second.categoryList.map { it.item.name })
        assertEquals(210, second.categoryList.first().item.hue)
        assertEquals(4L, sync.exchange(SyncRequest(workspaceId, null)).cursor)
        assertTrue(server.exchange("other", SyncRequest(server.workspace("other").workspaceId, null)).records.isEmpty())
    }

    @Test
    fun separateOrderAndContentEditsMergeAndConflictingOrdersCanBeResolved() {
        repeat(3) { first.createCategory("Group $it", it) }
        first.synchronize(workspaceId, sync)
        second.synchronize(workspaceId, sync)
        val ids = first.ids()
        first.reorderCategories(ids.reversed())
        second.updateCategory(ids.first(), "Changed", 359)
        first.synchronize(workspaceId, sync)
        second.synchronize(workspaceId, sync)
        first.synchronize(workspaceId, sync)
        assertEquals(first.categoryList, second.categoryList)
        assertEquals(ids.reversed(), second.ids())
        first.reorderCategories(ids)
        second.reorderCategories(ids.drop(1) + ids.first())
        first.synchronize(workspaceId, sync)
        second.synchronize(workspaceId, sync)
        val conflict = second.conflicts.single()
        assertTrue(conflict.local is RecordValue.CategoryOrder)
        second.resolveConflict(second.conflicts.single(), ConflictResolution.KEEP_LOCAL)
        second.synchronize(workspaceId, sync)
        first.synchronize(workspaceId, sync)
        assertEquals(ids.drop(1) + ids.first(), first.ids())
        first.reorderCategories(ids)
        second.reorderCategories(ids.reversed())
        first.synchronize(workspaceId, sync)
        second.synchronize(workspaceId, sync)
        second.resolveConflict(second.conflicts.single(), ConflictResolution.ACCEPT_REMOTE)
        assertEquals(ids, second.ids())
    }

    @Test
    fun concurrentNewCategoriesSurviveStaleOrderAndDeletion() {
        first.createCategory("A", 10)
        first.createCategory("B", 20)
        first.synchronize(workspaceId, sync)
        second.synchronize(workspaceId, sync)
        val order = first.ids().reversed()
        first.reorderCategories(order)
        val c = first.createCategory("Same", 30)
        val d = second.createCategory("Same", 40)
        second.deleteCategory(order.first())
        second.synchronize(workspaceId, sync)
        first.synchronize(workspaceId, sync)
        second.synchronize(workspaceId, sync)
        assertEquals(first.ids(), second.ids())
        assertEquals(order.last(), first.ids().first())
        assertEquals(setOf(c, d), first.ids().drop(1).toSet())
    }

    @Test
    fun snapshotResolvesManualEventsAndTemplateRevisionsAfterDeletion() {
        var now = Instant.parse("2026-12-01T00:00:00Z")
        val client = LiteTodoListCore(clock = object : Clock { override fun now() = now })
        val dates = LocalDate(2026, 12, 1)..LocalDate(2026, 12, 2)
        val a = client.createCategory("Work", 210)
        val b = client.createCategory("Home", 90)
        client.reorderCategories(listOf(b, a))
        val rule = TodoPublicationRule(dates, Recurrence.Daily, setOf(LocalTime(9, 0)))
        val template = TodoTemplate("Daily", "", listOf(rule), "UTC", DeadlineRule.Elapsed(1.hours), a)
        val id = client.saveTodoTemplate(template)
        client.saveEvent(Event("Meeting", "", listOf(EventRule.Recurring(dates, EventDaySchedule.AllDay, Recurrence.Daily)), categoryId = a))
        now += 1.days
        client.saveTodoTemplate(template.copy(categoryId = b), id)
        client.synchronize(workspaceId, sync)
        second.synchronize(workspaceId, sync)
        val before = server.calendarSnapshot("user", dates)
        assertEquals(listOf(b, a), before.categories.map { it.id })
        assertEquals(listOf(a, b), before.todos.map { it.categoryId })
        assertTrue(before.events.size == 2 && before.events.all { it.categoryId == a })
        client.deleteCategory(a)
        client.synchronize(workspaceId, sync)
        second.saveTodo(Todo("Offline", "", now + 2.hours, TodoStatus.INCOMPLETE, categoryId = a))
        second.synchronize(workspaceId, sync)
        val after = server.calendarSnapshot("user", dates)
        assertEquals(listOf(null, null, b), after.todos.map { it.categoryId })
        assertTrue(after.events.size == 2 && after.events.all { it.categoryId == null })
        assertEquals(a, second.todoList.single().item.categoryId)
        assertEquals(listOf(b), second.ids())
    }

    @Test
    fun validatesNamesColorsAndReservedOrderKey() {
        val id = first.createCategory("work", 130)
        assertFailsWith<IllegalArgumentException> { first.createCategory(" work ", 12) }
        assertFailsWith<IllegalArgumentException> { first.createCategory(" ", 12) }
        assertFailsWith<IllegalArgumentException> { first.updateCategory(id, "work", 360) }
        assertFailsWith<IllegalArgumentException> { first.reorderCategories(listOf(id, id)) }
        assertFailsWith<IllegalArgumentException> { SyncOperation(Uuid.random(), id, null, RecordValue.CategoryOrder(listOf(id))) }
        val other = first.createCategory("other", 12)
        first.reorderCategories(first.ids().reversed())
        first.synchronize(workspaceId, sync)
        val order = sync.exchange(SyncRequest(workspaceId, null)).records.single { it.value is RecordValue.CategoryOrder }
        assertFailsWith<IllegalArgumentException> { first.delete(order.id) }
        assertFailsWith<IllegalArgumentException> { SyncOperation(Uuid.random(), order.id, order.version, null) }
        assertFailsWith<IllegalArgumentException> { RecordValue.CategoryOrder(listOf(other, other)) }
    }
}
