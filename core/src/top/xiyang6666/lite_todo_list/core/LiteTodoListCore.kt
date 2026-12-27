package top.xiyang6666.lite_todo_list.core

import kotlin.time.Clock
import kotlin.time.Instant
import kotlin.uuid.Uuid
import kotlinx.datetime.LocalDateRange
import kotlinx.datetime.TimeZone
import top.xiyang6666.lite_todo_list.core.editing.*
import top.xiyang6666.lite_todo_list.core.model.Category
import top.xiyang6666.lite_todo_list.core.model.DeadlineResolution
import top.xiyang6666.lite_todo_list.core.model.DeadlineRule
import top.xiyang6666.lite_todo_list.core.model.Event
import top.xiyang6666.lite_todo_list.core.model.EventDaySchedule
import top.xiyang6666.lite_todo_list.core.model.EventRule
import top.xiyang6666.lite_todo_list.core.model.Metadata
import top.xiyang6666.lite_todo_list.core.model.Todo
import top.xiyang6666.lite_todo_list.core.model.TodoOccurrenceId
import top.xiyang6666.lite_todo_list.core.model.TodoPublicationRule
import top.xiyang6666.lite_todo_list.core.model.TodoStatus
import top.xiyang6666.lite_todo_list.core.model.TodoTemplate
import top.xiyang6666.lite_todo_list.core.model.TodoTemplateHistory
import top.xiyang6666.lite_todo_list.core.query.*
import top.xiyang6666.lite_todo_list.core.record.*
import top.xiyang6666.lite_todo_list.core.storage.MemoryStateStore
import top.xiyang6666.lite_todo_list.core.storage.StateStore
import top.xiyang6666.lite_todo_list.core.sync.*

/** Use one store per device and authenticated account. Serialize calls to synchronize. */
class LiteTodoListCore(
    private val store: StateStore<ClientState> = MemoryStateStore(ClientState()),
    private val clock: Clock = Clock.System,
) {
    private val syncEngine = SyncEngine(store)

    data class Item<T>(
        val item: T,
        val meta: Metadata,
    )

    val categoryList: List<Item<Category>>
        get() = store.read().categories()

    /** Compare the rendered snapshot with the effective local value in the same write transaction. */
    fun saveEdited(id: Uuid?, expected: RecordValue?, edit: RecordEdit): EditResult {
        require((id == null) == (expected == null))
        val target = id ?: Uuid.random()
        var result: EditResult = EditResult.Saved(target)
        store.update { state ->
            val current = state.visibleValue(target.toString())
            val failure = state.checkEdit(target, current, expected, edit)
            result = failure ?: EditResult.Saved(target)
            if (failure == null) state.applyEdit(target, current, edit, clock) else state
        }
        return result
    }

    fun createCategory(name: String, hue: Int): Uuid {
        val id = Uuid.random()
        store.update { it.saveCategory(id, Category(name.trim(), hue, clock.now()), clock) }
        return id
    }

    fun updateCategory(id: Uuid, name: String, hue: Int) {
        store.update { it.updateCategory(id, name, hue, clock) }
    }

    fun deleteCategory(id: Uuid, expected: RecordValue? = null) {
        store.update { it.deleteCategory(id, expected, clock) }
    }

    fun reorderCategories(categoryIds: List<Uuid>, expected: List<Uuid>? = null) {
        store.update { it.reorderCategories(categoryIds, expected, clock) }
    }

    val todoList: List<Item<Todo>>
        get() = store.read().todos()

    val sharedTimes: Map<Uuid, SharedTime>
        get() = store.read().sharedTimes()

    fun linkedEvents(id: Uuid) = eventList.filter { it.item.references(id) }

    fun saveSharedTime(time: SharedTime, id: Uuid = Uuid.random()): Uuid {
        store.update { it.save(id, time, clock) }
        return id
    }

    fun archiveSharedTime(id: Uuid, archived: Boolean, expected: RecordValue? = null) {
        store.update { it.archiveSharedTime(id, archived, expected, clock) }
    }

    val eventList: List<Item<Event>>
        get() = store.read().visibleItems().mapNotNull { (value, meta) ->
            (value as? RecordValue.Event)?.let { Item(it.event, meta) }
        }

    val todoTemplates: List<Item<TodoTemplate>>
        get() = store.read().visibleItems().mapNotNull { (value, meta) ->
            (value as? RecordValue.TodoTemplateHistory)?.history?.current?.let { Item(it, meta) }
        }

    val todoTemplateHistories: List<Item<TodoTemplateHistory>>
        get() = store.read().visibleItems().mapNotNull { (value, meta) ->
            (value as? RecordValue.TodoTemplateHistory)?.let { Item(it.history, meta) }
        }

    /** Todo snapshots deleted on this device, newest first. */
    val deletedTodos: List<DeletedTodo>
        get() {
            val state = store.read()
            return state.deletedTodos.values.filter { state.visibleValue(it.id.toString()) == null }
                .sortedByDescending { it.deletedAt }
        }

    val configuredTimeZone: TimeZone?
        get() = (store.read().visibleValue(SETTINGS_ID.toString()) as? RecordValue.Settings)?.defaultZoneId?.let(TimeZone::of)

    val defaultTimeZone: TimeZone
        get() = configuredTimeZone ?: TimeZone.UTC

    val syncSummary: LocalSyncSummary get() = store.read().syncSummary()

    val conflicts: List<SyncConflict>
        get() {
            val state = store.read()
            return state.pending.filter { it.conflicted }.map { it.operation.key }.distinct().mapNotNull(state::conflict)
        }

    fun publishedManualTodos() = store.read().publishedManualTodos(clock.now())

    fun scheduledManualTodos() = store.read().scheduledManualTodos(clock.now())

    /** Projects the local calendar, including unsynced edits and deletions. */
    fun calendarSnapshot(dates: LocalDateRange, zone: TimeZone? = null): CalendarSnapshot =
        projectCalendarSnapshot(store.read().visibleItems().map { (value, meta) -> meta.id to value }, dates, zone, clock.now())

    /** Dates are inclusive in each template revision's own time zone. */
    fun publishedTodoOccurrences(dates: LocalDateRange) =
        store.read().publishedTodoOccurrences(dates, clock.now())

    fun publishedTodoOccurrences(now: Instant = clock.now()) = store.read().publishedTodoOccurrences(now)

    fun scheduledTodoOccurrences(dates: LocalDateRange) =
        store.read().scheduledTodoOccurrences(dates, clock.now())

    fun setDefaultTimeZone(zone: TimeZone) {
        store.update { it.enqueue(SETTINGS_ID, RecordValue.Settings(zone.id), clock) }
    }

    fun saveTodo(todo: Todo, id: Uuid = Uuid.random()): Uuid {
        store.update { it.save(id, RecordValue.Todo(todo), clock) }
        return id
    }

    fun setTodoStatus(id: Uuid, status: TodoStatus) {
        store.update { it.setTodoStatus(id, status, clock) }
    }

    fun createTodoTemplate(
        title: String,
        description: String,
        rules: List<TodoPublicationRule>,
        deadlineRule: DeadlineRule,
        zone: TimeZone = defaultTimeZone,
    ): Uuid = saveTodoTemplate(TodoTemplate(title, description, rules, zone.id, deadlineRule))

    fun saveTodoTemplate(template: TodoTemplate, id: Uuid = Uuid.random()): Uuid {
        store.update { it.reviseTemplate(id, template, clock) }
        return id
    }

    /** Creates an independent todo without consuming or changing scheduled publications. */
    fun publishTodoNow(id: Uuid, expected: TodoTemplateHistory): DeadlineResolution =
        expected.publishNow(id, clock.now()) { todo ->
            val todoId = Uuid.random()
            store.update { state ->
                state.checkTarget(id, RecordValue.TodoTemplateHistory(expected))
                val published = todo.copy(categoryId = state.activeCategory(todo.categoryId))
                state.save(todoId, RecordValue.Todo(published), clock)
            }
        }

    fun stopTodoTemplate(id: Uuid, expected: RecordValue? = null) {
        store.update { it.stopTodoTemplate(id, expected, clock) }
    }

    fun setTodoStatus(id: TodoOccurrenceId, status: TodoStatus) {
        store.update { it.setTodoStatus(id, status, clock) }
    }

    fun createEvent(title: String, description: String, rules: List<EventRule>, zone: TimeZone? = null): Uuid {
        val eventZone = zone ?: defaultTimeZone.takeIf { rules.any { it.daySchedule is EventDaySchedule.TimeSlots } }
        return saveEvent(Event(title, description, rules, eventZone?.id))
    }

    fun saveEvent(event: Event, id: Uuid = Uuid.random()): Uuid {
        store.update { it.save(id, RecordValue.Event(event), clock) }
        return id
    }

    fun delete(id: Uuid, expected: RecordValue? = null) {
        store.update { it.deleteRecord(id, expected, clock) }
    }

    fun restoreTodo(id: Uuid) {
        store.update { it.restoreTodo(id, clock) }
    }

    /** Uploads pending edits and pulls changes. A failed exchange leaves the operation available for retry. */
    fun synchronize(workspaceId: Uuid, transport: SyncTransport) =
        syncEngine.synchronize(workspaceId, transport)

    fun retryOversizedUploads() {
        store.update { state ->
            state.copy(pending = state.pending.map { if (it.tooLarge) it.copy(tooLarge = false) else it })
        }
    }

    fun resolveConflict(expected: SyncConflict, resolution: ConflictResolution): ConflictResolutionResult {
        var result = ConflictResolutionResult.AlreadyResolved
        store.update { state ->
            val change = state.resolveConflict(expected, resolution, clock)
            result = change.result
            change.state
        }
        return result
    }
}
