package top.xiyang6666.lite_todo_list.core

import top.xiyang6666.lite_todo_list.core.sync.*
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateRange
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import top.xiyang6666.lite_todo_list.core.model.DeadlineResolution
import top.xiyang6666.lite_todo_list.core.model.DeadlineRule
import top.xiyang6666.lite_todo_list.core.model.Event
import top.xiyang6666.lite_todo_list.core.model.EventDaySchedule
import top.xiyang6666.lite_todo_list.core.model.EventRule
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
import top.xiyang6666.lite_todo_list.core.sync.DeletedTodo
import top.xiyang6666.lite_todo_list.core.sync.MemoryStateStore
import top.xiyang6666.lite_todo_list.core.sync.OperationResult
import top.xiyang6666.lite_todo_list.core.sync.PendingEdit
import top.xiyang6666.lite_todo_list.core.model.Category
import top.xiyang6666.lite_todo_list.core.model.orderedCategoryIds
import top.xiyang6666.lite_todo_list.core.sync.CATEGORY_ORDER_ID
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
import kotlin.time.Instant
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

    val categoryList: List<Item<Category>>
        get() = store.read().categories()

    private fun ClientState.categories(): List<Item<Category>> {
        val categories = items(this).mapNotNull { entry ->
            (entry.item as? RecordValue.Category)?.let { Item(it.category, entry.meta) }
        }.associateBy { it.meta.id }
        val order = value(CATEGORY_ORDER_ID.toString()) as? RecordValue.CategoryOrder
        return orderedCategoryIds(categories.mapValues { it.value.item }, order?.categoryIds.orEmpty())
            .map(categories::getValue)
    }

    /** Compare the rendered snapshot with the effective local value in the same write transaction. */
    fun saveEdited(id: Uuid?, expected: RecordValue?, edit: RecordEdit): EditResult {
        require((id == null) == (expected == null))
        val target = id ?: Uuid.random()
        val key = target.toString()
        var result: EditResult = EditResult.Saved(target)
        store.update { state ->
            val current = state.value(key)
            val baseline = if (edit is RecordEdit.Task && current is RecordValue.Todo && expected is RecordValue.Todo)
                RecordValue.Todo(expected.todo.copy(status = current.todo.status)) else expected
            when {
                state.pending.any { it.conflicted && it.operation.key == key } -> result = EditResult.Conflicted
                current == null && id != null -> result = EditResult.Deleted
                current != null && current != baseline -> result = EditResult.Changed(current)
                else -> return@update state.applyEdit(target, current, edit)
            }
            state
        }
        return result
    }

    private fun ClientState.applyEdit(id: Uuid, current: RecordValue?, edit: RecordEdit): ClientState {
        val category = when (edit) {
            is RecordEdit.Task -> edit.todo.categoryId
            is RecordEdit.Schedule -> edit.event.categoryId
            is RecordEdit.Template -> edit.template.categoryId
            else -> null
        }
        require(category == null || value(category.toString()) is RecordValue.Category) { "分类已被删除，请重新选择" }
        return when (edit) {
            is RecordEdit.Task -> {
                val status = (current as? RecordValue.Todo)?.todo?.status ?: TodoStatus.INCOMPLETE
                save(id, RecordValue.Todo(edit.todo.copy(status = status)))
            }
            is RecordEdit.Schedule -> {
                val resolver = EventResolver(sharedTimes())
                // Existing exceptions may be inactive while their shared slot is unavailable.
                val previous = (current as? RecordValue.Event)?.event?.additions.orEmpty()
                require(edit.event.rules.all { resolver.resolve(it) != null } &&
                    edit.event.additions.all { patch ->
                        patch in previous || patch.slot == null || resolver.slot(patch.slot) != null
                    }
                ) { "共享时间已失效，请重新选择" }
                save(id, RecordValue.Event(edit.event))
            }
            is RecordEdit.Template -> reviseTemplate(id, edit.template)
            is RecordEdit.Category -> {
                require(current == null || current is RecordValue.Category)
                val created = current?.category?.createdAt ?: clock.now()
                saveCategory(id, Category(edit.name.trim(), edit.hue, created))
            }
            is RecordEdit.Time -> save(id, edit.time)
        }
    }

    private fun ClientState.checkTarget(id: Uuid, expected: RecordValue?) {
        val key = id.toString()
        require(expected == null || value(key) == expected) { "记录已变化，请重新确认" }
        require(pending.none { it.conflicted && it.operation.key == key }) { "请先处理同步冲突" }
    }

    fun createCategory(name: String, hue: Int): Uuid {
        val id = Uuid.random()
        store.update { it.saveCategory(id, Category(name.trim(), hue, clock.now())) }
        return id
    }

    fun updateCategory(id: Uuid, name: String, hue: Int) {
        store.update { state ->
            val current = state.value(id.toString()) as? RecordValue.Category ?: error("Unknown category")
            state.saveCategory(id, current.category.copy(name = name.trim(), hue = hue))
        }
    }

    private fun ClientState.saveCategory(id: Uuid, category: Category): ClientState {
        val previous = value(id.toString()) as? RecordValue.Category
        if (previous?.category?.name != category.name) {
            require(categories().none { it.item.name == category.name }) { "分类名称已存在" }
        }
        return save(id, RecordValue.Category(category))
    }

    fun deleteCategory(id: Uuid, expected: RecordValue? = null) {
        store.update { state ->
            if (expected != null) state.checkTarget(id, expected)
            require(state.value(id.toString()) is RecordValue.Category)
            state.stageRecord(id, null)
        }
    }

    fun reorderCategories(categoryIds: List<Uuid>, expected: List<Uuid>? = null) {
        store.update { state ->
            state.checkTarget(CATEGORY_ORDER_ID, null)
            val current = state.categories().map { it.meta.id }
            require(expected == null || current == expected) { "分类已变化，请重新排序" }
            require(categoryIds.size == current.size && categoryIds.toSet() == current.toSet())
            if (categoryIds == current) state
            else state.stageRecord(CATEGORY_ORDER_ID, RecordValue.CategoryOrder(categoryIds.toList()))
        }
    }

    val todoList: List<Item<Todo>>
        get() = items().mapNotNull { (value, meta) ->
            (value as? RecordValue.Todo)?.let { Item(it.todo, meta) }
        }

    val sharedTimes: Map<Uuid, SharedTime>
        get() = store.read().sharedTimes()

    private fun ClientState.sharedTimes() = items(this).mapNotNull { entry ->
        (entry.item as? SharedTime)?.let { entry.meta.id to it }
    }.toMap()

    fun linkedEvents(id: Uuid) = eventList.filter { it.item.references(id) }

    fun saveSharedTime(time: SharedTime, id: Uuid = Uuid.random()): Uuid {
        store.update { it.save(id, time) }
        return id
    }

    fun archiveSharedTime(id: Uuid, archived: Boolean, expected: RecordValue? = null) {
        store.update { state ->
            if (expected != null) state.checkTarget(id, expected)
            val current = state.value(id.toString()) as? SharedTime ?: error("Unknown shared time")
            state.save(id, when (current) {
                is SharedDateRange -> current.copy(archived = archived)
                is SharedRecurrence -> current.copy(archived = archived)
                is SharedTimeSlot -> current.copy(archived = archived)
            })
        }
    }

    val eventList: List<Item<Event>>
        get() = items().mapNotNull { (value, meta) ->
            (value as? RecordValue.Event)?.let { Item(it.event, meta) }
        }

    val todoTemplates: List<Item<TodoTemplate>>
        get() = items().mapNotNull { (value, meta) ->
            (value as? RecordValue.TodoTemplateHistory)?.history?.current?.let { Item(it, meta) }
        }

    val todoTemplateHistories: List<Item<TodoTemplateHistory>>
        get() = items().mapNotNull { (value, meta) ->
            (value as? RecordValue.TodoTemplateHistory)?.let { Item(it.history, meta) }
        }

    /** Todo snapshots deleted on this device, newest first. */
    val deletedTodos: List<DeletedTodo>
        get() {
            val state = store.read()
            return state.deletedTodos.values.filter { state.value(it.id.toString()) == null }
                .sortedByDescending { it.deletedAt }
        }

    val configuredTimeZone: TimeZone?
        get() = (store.read().value(SETTINGS_ID.toString()) as? RecordValue.Settings)?.defaultZoneId?.let(TimeZone::of)

    val defaultTimeZone: TimeZone
        get() = configuredTimeZone ?: TimeZone.UTC

    val syncSummary: LocalSyncSummary get() = store.read().syncSummary()

    val conflicts: List<SyncConflict>
        get() {
            val state = store.read()
            return state.pending.filter { it.conflicted }.map { it.operation.key }.distinct().mapNotNull(state::conflict)
        }

    fun publishedManualTodos(): List<Item<Todo>> {
        val now = clock.now()
        return todoList.filter { it.item.isPublishedAt(now) }
    }

    fun scheduledManualTodos(): List<Item<Todo>> {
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

    /** Published occurrences across the full recorded template history. */
    @Suppress("DestructuringDeclaration")
    fun publishedTodoOccurrences(now: Instant = clock.now()): List<TodoOccurrence> {
        val items = items()
        var first: LocalDate? = null
        var last: LocalDate? = null
        for ((value, _) in items) {
            when (value) {
                is RecordValue.TodoTemplateHistory -> for (revision in value.history.revisions) {
                    val template = revision.template ?: continue
                    if (revision.effectiveAt > now) continue
                    val zone = TimeZone.of(template.zoneId)
                    val start = revision.effectiveAt.toLocalDateTime(zone).date
                    val end = now.toLocalDateTime(zone).date
                    first = first?.let { minOf(it, start) } ?: start
                    last = last?.let { maxOf(it, end) } ?: end
                }
                is RecordValue.TodoOccurrence -> if (value.occurrence.id.publishAt <= now) {
                    val date = value.occurrence.date
                    first = first?.let { minOf(it, date) } ?: date
                    last = last?.let { maxOf(it, date) } ?: date
                }
                else -> Unit
            }
        }
        val start = first ?: return emptyList()
        val end = checkNotNull(last)
        return todoOccurrences(start..end, items).filter { it.id.publishAt <= now }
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
        store.update { it.save(id, RecordValue.Todo(todo)) }
        return id
    }

    fun setTodoStatus(id: Uuid, status: TodoStatus) {
        store.update { state ->
            val todo = (state.value(id.toString()) as? RecordValue.Todo)?.todo ?: error("Unknown todo")
            require(todo.isPublishedAt(clock.now())) { "The todo has not been published" }
            state.stageRecord(id, RecordValue.Todo(todo.copy(status = status)))
        }
    }

    fun createTodoTemplate(
        title: String,
        description: String,
        rules: List<TodoPublicationRule>,
        deadlineRule: DeadlineRule,
        zone: TimeZone = defaultTimeZone,
    ): Uuid = saveTodoTemplate(TodoTemplate(title, description, rules, zone.id, deadlineRule))

    fun saveTodoTemplate(template: TodoTemplate, id: Uuid = Uuid.random()): Uuid {
        store.update { it.reviseTemplate(id, template) }
        return id
    }

    private fun ClientState.reviseTemplate(id: Uuid, input: TodoTemplate): ClientState {
        val resolver = SharedTimeResolver(sharedTimes())
        val template = requireNotNull(resolver.snapshot(input)) { "共享时间已失效，请重新选择" }
        val existing = value(id.toString()) as? RecordValue.TodoTemplateHistory
        val now = clock.now()
        val history = existing?.history?.revise(template, now) ?: TodoTemplateHistory(
            listOf(TodoTemplateRevision(now, template))
        )
        return save(id, RecordValue.TodoTemplateHistory(history))
    }

    /** Creates an independent todo without consuming or changing scheduled publications. */
    fun publishTodoNow(id: Uuid, expected: TodoTemplateHistory): DeadlineResolution {
        val template = requireNotNull(expected.current) { "待办模板已停用" }
        val now = clock.now()
        val due = template.deadlineAt(now)
        if (due is DeadlineResolution.Resolved) {
            val todo = template.publishedTodo(now, due)
            val todoId = Uuid.random()
            store.update { state ->
                state.checkTarget(id, RecordValue.TodoTemplateHistory(expected))
                state.applyEdit(todoId, null, RecordEdit.Task(todo))
            }
        }
        return due
    }

    fun stopTodoTemplate(id: Uuid, expected: RecordValue? = null) {
        store.update { state ->
            if (expected != null) state.checkTarget(id, expected)
            val template = state.value(id.toString()) as? RecordValue.TodoTemplateHistory ?: error("Unknown todo template")
            state.stopTemplate(id, template.history)
        }
    }

    fun setTodoStatus(id: TodoOccurrenceId, status: TodoStatus) {
        store.update { state ->
            require(id.publishAt <= clock.now()) { "The todo occurrence has not been published" }
            val existing = (state.value(id.recordKey()) as? RecordValue.TodoOccurrence)?.occurrence
            val template = state.value(id.templateId.toString()) as? RecordValue.TodoTemplateHistory
            val generated = template?.history?.occurrence(id)
            val occurrence = existing ?: generated ?: error("Unknown todo occurrence")
            state.enqueue(
                id.templateId,
                RecordValue.TodoOccurrence(occurrence.copy(todo = occurrence.todo.copy(status = status))),
                generated?.let { RecordValue.TodoOccurrence(it) },
            )
        }
    }

    fun createEvent(title: String, description: String, rules: List<EventRule>, zone: TimeZone? = null): Uuid {
        val eventZone = zone ?: defaultTimeZone.takeIf { rules.any { it.daySchedule is EventDaySchedule.TimeSlots } }
        return saveEvent(Event(title, description, rules, eventZone?.id))
    }

    fun saveEvent(event: Event, id: Uuid = Uuid.random()): Uuid {
        store.update { it.save(id, RecordValue.Event(event)) }
        return id
    }

    fun delete(id: Uuid, expected: RecordValue? = null) {
        require(id != SETTINGS_ID && id != CATEGORY_ORDER_ID)
        store.update { state ->
            if (expected != null) state.checkTarget(id, expected)
            when (val value = state.value(id.toString())) {
                null -> state
                is RecordValue.Todo -> {
                    val deleted = DeletedTodo(id, value.todo, clock.now())
                    state.copy(deletedTodos = state.deletedTodos + (id to deleted))
                        .stageRecord(id, null)
                }
                is SharedTime -> throw IllegalArgumentException("Archive shared times instead")
                is RecordValue.TodoTemplateHistory -> state.stopTemplate(id, value.history)
                else -> state.stageRecord(id, null)
            }
        }
    }

    fun restoreTodo(id: Uuid) {
        store.update { state ->
            val deleted = state.deletedTodos[id] ?: return@update state
            if (state.value(id.toString()) != null) return@update state
            state.stageRecord(id, RecordValue.Todo(deleted.todo)).removeRestoredTodos()
        }
    }

    /** Uploads pending edits and pulls changes. A failed exchange leaves the operation available for retry. */
    fun synchronize(workspaceId: Uuid, transport: SyncTransport) {
        @Suppress("DestructuringDeclaration")
        val initial = store.read()
        repeat((initial.pending.size + initial.recordDrafts.size).coerceAtLeast(1)) {
            val prepared = store.update {
                if (it.workspaceId != null && it.workspaceId != workspaceId) throw WorkspaceMismatch()
                it.copy(workspaceId = workspaceId).prepareUpload()
            }
            val operation = prepared.pending.getOrNull(prepared.nextUploadIndex())?.operation
            val response = transport.exchange(SyncRequest(workspaceId, prepared.cursor, operation))
            val state = store.update { it.applyResponse(operation, response) }
            if (operation == null || (state.nextUploadIndex() < 0 && state.nextRecordDraft() == null)) return
        }
    }

    private fun ClientState.nextUploadIndex(): Int {
        val blocked = pending.filter { it.conflicted }.mapTo(mutableSetOf()) { it.operation.key }
        return pending.indexOfFirst { it.operation.key !in blocked }
    }

    private fun ClientState.prepareUpload(): ClientState =
        migrateRecordDrafts().removeConfirmedRecordDrafts().markNextSubmitted()

    private fun ClientState.nextRecordDraft(): Map.Entry<String, PendingEdit>? {
        if (recordDrafts.isEmpty()) return null
        val blocked = pending.mapTo(mutableSetOf()) { it.operation.key }
        return recordDrafts.entries.firstOrNull { it.key !in blocked }
    }

    private fun ClientState.markNextSubmitted(): ClientState {
        val index = nextUploadIndex()
        if (index < 0) {
            val (key, draft) = nextRecordDraft() ?: return this
            // Persist the exact payload before sending it so a lost response can be retried verbatim.
            return copy(pending = pending + draft.copy(submitted = true), recordDrafts = recordDrafts - key)
        }
        val edit = pending[index]
        if (edit.submitted) return this
        val edits = pending.toMutableList()
        edits[index] = edit.copy(submitted = true)
        return copy(pending = edits)
    }

    @Suppress("DestructuringDeclaration")
    fun resolveConflict(expected: SyncConflict, resolution: ConflictResolution): ConflictResolutionResult {
        val key = expected.key
        var result = ConflictResolutionResult.AlreadyResolved
        store.update { state ->
            val migrated = state.migrateRecordDrafts()
            val conflict = migrated.conflict(key) ?: return@update state
            if (conflict != expected || conflict.queue.any { it.submitted && !it.conflicted }) {
                result = ConflictResolutionResult.Changed
                return@update state
            }
            result = ConflictResolutionResult.Resolved
            val cleared = migrated.copy(
                pending = migrated.pending.filterNot { it.operation.key == key },
                recordDrafts = migrated.recordDrafts - key,
            )
            if (resolution == ConflictResolution.ACCEPT_REMOTE) return@update cleared.removeRestoredTodos()
            val id = conflict.recordId
            val local = migrated.value(key)
            val remote = migrated.records[key]?.value
            val value = if (local is RecordValue.TodoTemplateHistory && remote is RecordValue.TodoTemplateHistory) {
                val now = clock.now()
                val rebased = local.history.rebaseOnto(remote.history, now)
                RecordValue.TodoTemplateHistory(SharedTimeResolver(cleared.sharedTimes()).refresh(rebased, now))
            } else local
            val resolved = if (key == id.toString() && id != SETTINGS_ID) cleared.stageRecord(id, value)
                else cleared.enqueue(id, value)
            resolved.removeRestoredTodos()
        }
        return result
    }

    private fun items(state: ClientState = store.read()): List<Item<RecordValue>> {
        val local = state.pending.associateBy { it.operation.key } + state.recordDrafts
        return (state.records.keys + local.keys).mapNotNull { key ->
            val edit = local[key]
            val record = state.records[key]
            val value = (if (edit == null) record?.value else edit.operation.value) ?: return@mapNotNull null
            val id = edit?.operation?.recordId ?: checkNotNull(record).id
            Item(state.projectSharedEdits(value, edit), Metadata(id, record?.version, edit?.updatedAt ?: checkNotNull(record).updatedAt))
        }
    }

    private fun todoOccurrences(dates: LocalDateRange, items: List<Item<RecordValue>> = items()): List<TodoOccurrence> {
        val occurrences = mutableMapOf<TodoOccurrenceId, TodoOccurrence>()
        for ((value, meta) in items) {
            if (value is RecordValue.TodoTemplateHistory) {
                for (occurrence in value.history.occurrences(meta.id, dates)) occurrences[occurrence.id] = occurrence
            }
        }
        // A saved occurrence survives even if another device had a different template revision when it acted.
        for ((value, _) in items) {
            if (value is RecordValue.TodoOccurrence && value.occurrence.date in dates) {
                occurrences[value.occurrence.id] = value.occurrence
            }
        }
        return occurrences.values.sortedWith(compareBy({ it.id.publishAt }, { it.id.templateId.toString() }))
    }

    private fun ClientState.stopTemplate(id: Uuid, history: TodoTemplateHistory): ClientState =
        if (history.current == null) this else stageRecord(id, RecordValue.TodoTemplateHistory(history.revise(null, clock.now())))

    private fun ClientState.value(key: String): RecordValue? {
        val edit = recordDrafts[key] ?: pending.lastOrNull { it.operation.key == key }
        val raw = (if (edit == null) records[key]?.value else edit.operation.value) ?: return null
        return projectSharedEdits(raw, edit)
    }

    // The server appends these same revisions atomically with the shared field. Until then,
    // replay only changes after the latest local template edit (which already includes its predecessors).
    private fun ClientState.projectSharedEdits(value: RecordValue, edit: PendingEdit?): RecordValue {
        if (value !is RecordValue.TodoTemplateHistory || pending.isEmpty()) return value
        val start = if (edit == null) 0 else pending.indexOf(edit).takeIf { it >= 0 }?.plus(1) ?: return value
        var history = value.history
        for (i in start until pending.size) {
            val op = pending[i].operation
            val at = op.sharedEditAt ?: continue
            history = history.withSharedTime(op.recordId, op.value as SharedTime, at)
        }
        return RecordValue.TodoTemplateHistory(history)
    }

    private fun ClientState.save(id: Uuid, value: RecordValue): ClientState {
        require(id != SETTINGS_ID && id != CATEGORY_ORDER_ID)
        val current = value(id.toString())
        require(current == null || current::class == value::class) { "A record cannot change its type" }
        return stageRecord(id, value)
    }

    private fun ClientState.enqueue(
        id: Uuid,
        value: RecordValue?,
        implicitValue: RecordValue.TodoOccurrence? = null,
    ): ClientState {
        val operation = SyncOperation(Uuid.random(), id, null, value)
        val record = records[operation.key]
        val edit = PendingEdit(operation.copy(baseVersion = record?.version), clock.now(),
            submitted = false)
        if (value is RecordValue.TodoOccurrence) {
            val index = pending.indexOfLast { it.operation.key == operation.key }
            val previous = pending.getOrNull(index)
            if (previous == null) {
                if (value == (record?.value ?: implicitValue)) return this
            } else {
                if (value == previous.operation.value) return this
                if (previous.operation.value is RecordValue.TodoOccurrence && !previous.submitted && !previous.conflicted) {
                    val predecessor = pending.subList(0, index).lastOrNull { it.operation.key == operation.key }
                    val reverted = if (predecessor != null) {
                        value == predecessor.operation.value
                    } else {
                        previous.operation.baseVersion == record?.version && value == (record?.value ?: implicitValue)
                    }
                    val edits = pending.toMutableList()
                    if (reverted) {
                        edits.removeAt(index)
                    } else {
                        edits[index] = edit.copy(operation = previous.operation.copy(value = value))
                    }
                    return copy(pending = edits)
                }
            }
        }
        return copy(pending = pending + edit)
    }

    private fun ClientState.stageRecord(id: Uuid, value: RecordValue?): ClientState {
        val state = migrateRecordDrafts()
        val key = id.toString()
        if (value is SharedTime && value !is SharedTimeSlot) {
            val now = clock.now()
            val linked = items(state).any { entry ->
                val history = (entry.item as? RecordValue.TodoTemplateHistory)?.history
                history != null && history.withSharedTime(id, value, now) != history
            }
            if (linked) {
                // Preserve ordering across offline edits, including a template created before this change.
                val dependencies = state.recordDrafts.filterValues { draft ->
                    when (val record = draft.operation.value) {
                        is SharedDateRange, is SharedRecurrence -> true
                        is RecordValue.TodoTemplateHistory -> record.history.revisions.any { it.template?.references(id) == true }
                        else -> false
                    }
                }
                val ordered = dependencies.values.map { it.copy(ordered = true) }
                val operation = SyncOperation(Uuid.random(), id, state.records[key]?.version, value, now)
                val edit = PendingEdit(operation, now, submitted = false, ordered = true)
                return state.copy(pending = state.pending + ordered + edit, recordDrafts = state.recordDrafts - dependencies.keys)
            }
        }
        val previous = state.recordDrafts[key]
        if (previous != null && previous.operation.value == value) return state
        val operation = previous?.operation?.copy(value = value)
            ?: SyncOperation(Uuid.random(), id, state.records[key]?.version, value)
        val draft = PendingEdit(operation, clock.now(), submitted = false)
        return state.copy(recordDrafts = state.recordDrafts + (key to draft)).removeConfirmedRecordDrafts()
    }

    private fun ClientState.migrateRecordDrafts(): ClientState {
        if (pending.none { it.isLegacyRecordDraft }) return this
        val lastUploadIndex = mutableMapOf<String, Int>()
        for ((index, edit) in pending.withIndex()) {
            if (!edit.isLegacyRecordDraft) lastUploadIndex[edit.operation.key] = index
        }
        val (legacyDrafts, uploads) = pending.withIndex().partition { (index, edit) ->
            edit.isLegacyRecordDraft && index > (lastUploadIndex[edit.operation.key] ?: -1)
        }
        if (legacyDrafts.isEmpty()) return this
        val drafts = legacyDrafts.map { it.value }.groupBy { it.operation.key }.mapValues { (_, edits) ->
            val latest = edits.last()
            latest.copy(operation = latest.operation.copy(baseVersion = edits.first().operation.baseVersion),
                todoDeletion = false)
        }
        return copy(pending = uploads.map { it.value }, recordDrafts = drafts + recordDrafts)
    }

    private val PendingEdit.isLegacyRecordDraft: Boolean
        get() = !ordered && !submitted && !conflicted && operation.recordId != SETTINGS_ID &&
            operation.key == operation.recordId.toString()

    private fun ClientState.removeConfirmedRecordDrafts(): ClientState {
        if (recordDrafts.isEmpty()) return this
        val uploading = pending.mapTo(mutableSetOf()) { it.operation.key }
        val drafts = recordDrafts.filter { (key, draft) ->
            key in uploading || draft.operation.value != records[key]?.value
        }
        return if (drafts.size == recordDrafts.size) this else copy(recordDrafts = drafts)
    }

    private fun ClientState.removeRestoredTodos(): ClientState {
        if (deletedTodos.isEmpty()) return this
        val pendingKeys = pending.mapTo(mutableSetOf()) { it.operation.key }
        // Preserve the snapshot until a live record is confirmed, so a rejected restore remains recoverable.
        val remaining = deletedTodos.filterKeys { id ->
            val key = id.toString()
            key in pendingKeys || key in recordDrafts || records[key]?.value !is RecordValue.Todo
        }
        return if (remaining.size == deletedTodos.size) this else copy(deletedTodos = remaining)
    }

    private fun ClientState.clearConvergedConflicts(): ClientState {
        val keys = pending.asSequence().filter { it.conflicted }.map { it.operation.key }.filter { key ->
            records.containsKey(key) && records[key]?.value == value(key) &&
                pending.none { it.operation.key == key && it.submitted && !it.conflicted }
        }.toSet()
        if (keys.isEmpty()) return this
        return copy(pending = pending.filterNot { it.operation.key in keys }, recordDrafts = recordDrafts - keys)
    }

    private fun ClientState.applyResponse(operation: SyncOperation?, response: SyncResponse): ClientState {
        if (response.workspaceId != workspaceId) throw WorkspaceMismatch()
        require(response.cursor >= (cursor ?: 0))
        val edits = pending.toMutableList()
        var drafts = recordDrafts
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
                        if (!next.submitted) {
                            edits[nextIndex] = next.copy(operation = next.operation.copy(baseVersion = result.version))
                        }
                    } else {
                        val draft = drafts[operation.key]
                        if (draft != null) {
                            drafts = drafts + (operation.key to draft.copy(
                                operation = draft.operation.copy(baseVersion = result.version),
                            ))
                        }
                    }
                }
            }
        }
        val remote = response.records.associateBy { it.key }
        // A subsequent local edit may already include a revision produced by this shared write.
        // Advance its base only for an exact server prefix, leaving divergent edits to conflict.
        if (operation?.sharedEditAt != null && response.result is OperationResult.Applied) {
            for ((key, record) in remote) {
                val confirmed = (record.value as? RecordValue.TodoTemplateHistory)?.history?.revisions ?: continue
                val index = edits.indexOfFirst { it.operation.key == key }
                val edit = edits.getOrNull(index) ?: drafts[key] ?: continue
                if (edit.submitted) continue
                val local = (edit.operation.value as? RecordValue.TodoTemplateHistory)?.history ?: continue
                if (local.revisions.take(confirmed.size) != confirmed) continue
                val advanced = edit.copy(operation = edit.operation.copy(baseVersion = record.version))
                if (index >= 0) edits[index] = advanced else drafts = drafts + (key to advanced)
            }
        }
        return copy(
            cursor = response.cursor, records = if (cursor == null) remote else records + remote,
            pending = edits, recordDrafts = drafts,
        ).clearConvergedConflicts().removeConfirmedRecordDrafts().removeRestoredTodos()
    }
}
