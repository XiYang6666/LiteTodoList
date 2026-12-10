package top.xiyang6666.lite_todo_list.core

import kotlinx.datetime.LocalDateRange
import kotlinx.datetime.TimeZone
import top.xiyang6666.lite_todo_list.core.model.Event
import top.xiyang6666.lite_todo_list.core.model.EventDaySchedule
import top.xiyang6666.lite_todo_list.core.model.EventRecord
import top.xiyang6666.lite_todo_list.core.model.Metadata
import top.xiyang6666.lite_todo_list.core.model.Todo
import top.xiyang6666.lite_todo_list.core.model.TodoOccurrence
import top.xiyang6666.lite_todo_list.core.model.TodoOccurrenceId
import top.xiyang6666.lite_todo_list.core.model.TodoPublicationRule
import top.xiyang6666.lite_todo_list.core.model.TodoStatus
import top.xiyang6666.lite_todo_list.core.model.TodoTemplate
import top.xiyang6666.lite_todo_list.core.model.TodoTemplateHistory
import top.xiyang6666.lite_todo_list.core.model.TodoTemplateRevision
import top.xiyang6666.lite_todo_list.core.sync.CalendarSnapshot
import top.xiyang6666.lite_todo_list.core.sync.ClientState
import top.xiyang6666.lite_todo_list.core.sync.MemoryStateStore
import top.xiyang6666.lite_todo_list.core.sync.OperationResult
import top.xiyang6666.lite_todo_list.core.sync.PendingEdit
import top.xiyang6666.lite_todo_list.core.sync.RecordValue
import top.xiyang6666.lite_todo_list.core.sync.SETTINGS_ID
import top.xiyang6666.lite_todo_list.core.sync.StateStore
import top.xiyang6666.lite_todo_list.core.sync.SyncConflict
import top.xiyang6666.lite_todo_list.core.sync.SyncOperation
import top.xiyang6666.lite_todo_list.core.sync.SyncRequest
import top.xiyang6666.lite_todo_list.core.sync.SyncResponse
import top.xiyang6666.lite_todo_list.core.sync.SyncTransport
import top.xiyang6666.lite_todo_list.core.sync.projectCalendarSnapshot
import top.xiyang6666.lite_todo_list.core.sync.recordKey
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.uuid.Uuid

/** Use one store per device and authenticated account. Serialize calls to synchronize. */
class LiteTodoListCore(
    private val store: StateStore<ClientState> = MemoryStateStore(ClientState()),
    private val clock: Clock = Clock.System,
) {
    data class Item<T>(
        val item: T,
        val meta: Metadata,
    )

    val todoList: List<Item<Todo>>
        get() = items().mapNotNull { (value, meta) ->
            (value as? RecordValue.Task)?.let { Item(it.todo, meta) }
        }

    val eventList: List<Item<Event>>
        get() = items().mapNotNull { (value, meta) ->
            (value as? RecordValue.Activity)?.let { Item(it.event, meta) }
        }

    val todoTemplates: List<Item<TodoTemplate>>
        get() = items().mapNotNull { (value, meta) ->
            (value as? RecordValue.Template)?.history?.current?.let { Item(it, meta) }
        }

    val configuredTimeZone: TimeZone?
        get() = (store.read().value(SETTINGS_ID.toString()) as? RecordValue.Settings)?.defaultZoneId?.let(TimeZone::of)

    val defaultTimeZone: TimeZone
        get() = configuredTimeZone ?: TimeZone.UTC

    val conflicts: List<SyncConflict>
        get() {
            val state = store.read()
            return state.pending.filter { it.conflicted }.map { edit ->
                val operation = edit.operation
                val local = state.value(operation.key)
                SyncConflict(
                    operation.recordId,
                    local,
                    state.records[operation.key],
                    (local as? RecordValue.Occurrence)?.occurrence?.id
                )
            }
        }

    fun publishedTodos(): List<Item<Todo>> {
        val now = clock.now()
        return todoList.filter { it.item.isPublishedAt(now) }
    }

    fun scheduledTodos(): List<Item<Todo>> {
        val now = clock.now()
        return todoList.filterNot { it.item.isPublishedAt(now) }
    }

    /** Projects the local calendar, including unsynced edits and deletions. */
    fun calendarSnapshot(dates: LocalDateRange, zone: TimeZone? = null): CalendarSnapshot =
        projectCalendarSnapshot(items().map { (value, meta) -> meta.id to value }, dates, zone, clock.now())

    /** Dates are inclusive in each template revision's own time zone. */
    fun publishedTodoOccurrences(dates: LocalDateRange): List<TodoOccurrence> {
        val now = clock.now()
        return todoOccurrences(dates).filter { it.id.publishAt <= now }
    }

    /** Dates are inclusive in each template revision's own time zone. */
    fun scheduledTodoOccurrences(dates: LocalDateRange): List<TodoOccurrence> {
        val now = clock.now()
        return todoOccurrences(dates).filter { it.id.publishAt > now }
    }

    fun setDefaultTimeZone(zone: TimeZone) {
        store.update { it.enqueue(SETTINGS_ID, RecordValue.Settings(zone.id)) }
    }

    fun saveTodo(todo: Todo, id: Uuid = Uuid.random()): Uuid {
        store.update { it.save(id, RecordValue.Task(todo)) }
        return id
    }

    fun setTodoStatus(id: Uuid, status: TodoStatus) {
        store.update { state ->
            val task = state.value(id.toString()) as? RecordValue.Task ?: error("Unknown todo")
            require(task.todo.isPublishedAt(clock.now())) { "The todo has not been published" }
            state.enqueue(id, RecordValue.Task(task.todo.copy(status = status)))
        }
    }

    fun createTodoTemplate(
        title: String,
        description: String,
        rules: List<TodoPublicationRule>,
        deadlineAfter: Duration,
        zone: TimeZone = defaultTimeZone,
    ): Uuid = saveTodoTemplate(TodoTemplate(title, description, rules, zone.id, deadlineAfter))

    fun saveTodoTemplate(template: TodoTemplate, id: Uuid = Uuid.random()): Uuid {
        store.update { state ->
            val existing = state.value(id.toString()) as? RecordValue.Template
            val now = clock.now()
            val history = existing?.history?.revise(template, now) ?: TodoTemplateHistory(
                listOf(
                    TodoTemplateRevision(
                        now,
                        template
                    )
                )
            )
            state.save(id, RecordValue.Template(history))
        }
        return id
    }

    fun stopTodoTemplate(id: Uuid) {
        store.update { state ->
            val template = state.value(id.toString()) as? RecordValue.Template ?: error("Unknown todo template")
            state.stopTemplate(id, template.history)
        }
    }

    fun setTodoOccurrenceStatus(id: TodoOccurrenceId, status: TodoStatus) {
        store.update { state ->
            require(id.publishAt <= clock.now()) { "The todo occurrence has not been published" }
            val existing = (state.value(id.recordKey()) as? RecordValue.Occurrence)?.occurrence
            val template = state.value(id.templateId.toString()) as? RecordValue.Template
            val occurrence = existing ?: template?.history?.occurrence(id) ?: error("Unknown todo occurrence")
            state.enqueue(
                id.templateId, RecordValue.Occurrence(occurrence.copy(todo = occurrence.todo.copy(status = status)))
            )
        }
    }

    fun createEvent(title: String, description: String, rules: List<EventRecord>, zone: TimeZone? = null): Uuid {
        val eventZone = zone ?: defaultTimeZone.takeIf { rules.any { it.daySchedule is EventDaySchedule.TimeSlots } }
        return saveEvent(Event(title, description, rules, eventZone?.id))
    }

    fun saveEvent(event: Event, id: Uuid = Uuid.random()): Uuid {
        store.update { it.save(id, RecordValue.Activity(event)) }
        return id
    }

    fun delete(id: Uuid) {
        require(id != SETTINGS_ID)
        store.update { state ->
            when (val value = state.value(id.toString())) {
                null -> state
                is RecordValue.Template -> state.stopTemplate(id, value.history)
                else -> state.enqueue(id, null)
            }
        }
    }

    fun acceptRemote(recordId: Uuid) = resolve(recordId.toString(), keepLocal = false)

    fun acceptRemote(id: TodoOccurrenceId) = resolve(id.recordKey(), keepLocal = false)

    fun keepLocal(recordId: Uuid) = resolve(recordId.toString(), keepLocal = true)

    fun keepLocal(id: TodoOccurrenceId) = resolve(id.recordKey(), keepLocal = true)

    /** Uploads pending edits and pulls changes. A failed exchange leaves the operation available for retry. */
    fun synchronize(transport: SyncTransport) {
        val initial = store.read()
        var state = initial
        repeat(initial.pending.size.coerceAtLeast(1)) {
            val blocked = state.pending.filter { it.conflicted }.mapTo(mutableSetOf()) { it.operation.key }
            val operation = state.pending.firstOrNull { it.operation.key !in blocked }?.operation
            val response = transport.exchange(SyncRequest(state.cursor, operation))
            state = store.update { it.applyResponse(operation, response) }
            if (operation == null || state.pending.all { it.conflicted }) return
        }
    }

    private fun resolve(key: String, keepLocal: Boolean) {
        store.update { state ->
            val conflict = state.pending.firstOrNull { it.conflicted && it.operation.key == key }
                ?: error("There is no conflict for this record")
            val cleared = state.copy(pending = state.pending.filterNot { it.operation.key == key })
            if (!keepLocal) return@update cleared
            val local = state.value(key)
            val remote = state.records[key]?.value
            val value = if (local is RecordValue.Template && remote is RecordValue.Template) {
                RecordValue.Template(remote.history.revise(local.history.current, clock.now()))
            } else local
            cleared.enqueue(conflict.operation.recordId, value)
        }
    }

    private fun items(): List<Item<RecordValue>> {
        val state = store.read()
        val local = state.pending.associateBy { it.operation.key }
        return (state.records.keys + local.keys).mapNotNull { key ->
            val edit = local[key]
            val record = state.records[key]
            val value = (if (edit == null) record?.value else edit.operation.value) ?: return@mapNotNull null
            val id = edit?.operation?.recordId ?: checkNotNull(record).id
            Item(value, Metadata(id, record?.version, edit?.updatedAt ?: checkNotNull(record).updatedAt))
        }
    }

    private fun todoOccurrences(dates: LocalDateRange): List<TodoOccurrence> {
        val occurrences = mutableMapOf<TodoOccurrenceId, TodoOccurrence>()
        val items = items()
        for ((value, meta) in items) {
            if (value is RecordValue.Template) {
                for (occurrence in value.history.occurrences(meta.id, dates)) occurrences[occurrence.id] = occurrence
            }
        }
        // A saved occurrence survives even if another device had a different template revision when it acted.
        for ((value, _) in items) {
            if (value is RecordValue.Occurrence && value.occurrence.date in dates) {
                occurrences[value.occurrence.id] = value.occurrence
            }
        }
        return occurrences.values.sortedWith(compareBy({ it.id.publishAt }, { it.id.templateId.toString() }))
    }

    private fun ClientState.stopTemplate(id: Uuid, history: TodoTemplateHistory): ClientState =
        if (history.current == null) this else enqueue(id, RecordValue.Template(history.revise(null, clock.now())))

    private fun ClientState.value(key: String): RecordValue? {
        val edit = pending.lastOrNull { it.operation.key == key }
        return if (edit == null) records[key]?.value else edit.operation.value
    }

    private fun ClientState.save(id: Uuid, value: RecordValue): ClientState {
        require(id != SETTINGS_ID)
        val current = value(id.toString())
        require(current == null || current::class == value::class) { "A record cannot change its type" }
        return enqueue(id, value)
    }

    private fun ClientState.enqueue(id: Uuid, value: RecordValue?): ClientState {
        val operation = SyncOperation(Uuid.random(), id, null, value)
        return copy(
            pending = pending + PendingEdit(
                operation.copy(baseVersion = records[operation.key]?.version), clock.now()
            )
        )
    }

    private fun ClientState.applyResponse(operation: SyncOperation?, response: SyncResponse): ClientState {
        require(response.cursor >= (cursor ?: 0))
        val edits = pending.toMutableList()
        if (operation != null) {
            val index = edits.indexOfFirst { it.operation == operation }
            check(index >= 0) { "The in-flight operation is missing" }
            when (val result = checkNotNull(response.result)) {
                OperationResult.Conflict -> edits[index] = edits[index].copy(conflicted = true)
                is OperationResult.Applied -> {
                    edits.removeAt(index)
                    val nextIndex = edits.indexOfFirst { it.operation.key == operation.key }
                    if (nextIndex >= 0) {
                        val next = edits[nextIndex]
                        edits[nextIndex] = next.copy(operation = next.operation.copy(baseVersion = result.version))
                    }
                }
            }
        }
        val remote = response.records.associateBy { it.key }
        return copy(
            cursor = response.cursor, records = if (cursor == null) remote else records + remote, pending = edits
        )
    }
}
