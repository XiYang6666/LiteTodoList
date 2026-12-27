package top.xiyang6666.lite_todo_list.server

import top.xiyang6666.lite_todo_list.core.model.TodoTemplateHistory
import top.xiyang6666.lite_todo_list.core.record.SharedTime
import top.xiyang6666.lite_todo_list.core.record.withSharedTime
import top.xiyang6666.lite_todo_list.core.record.SharedTimeResolver
import kotlinx.datetime.LocalDateRange
import kotlinx.datetime.TimeZone
import kotlinx.serialization.Serializable
import top.xiyang6666.lite_todo_list.core.sync.CalendarSnapshot
import top.xiyang6666.lite_todo_list.core.sync.OperationResult
import top.xiyang6666.lite_todo_list.core.record.RecordValue
import top.xiyang6666.lite_todo_list.core.storage.StateStore
import top.xiyang6666.lite_todo_list.core.sync.SyncOperation
import top.xiyang6666.lite_todo_list.core.sync.SyncRequest
import top.xiyang6666.lite_todo_list.core.sync.SyncResponse
import top.xiyang6666.lite_todo_list.core.sync.VersionedRecord
import top.xiyang6666.lite_todo_list.core.sync.buildCalendarSnapshot
import kotlin.time.Clock
import kotlin.uuid.Uuid
import top.xiyang6666.lite_todo_list.core.sync.WorkspaceInfo
import top.xiyang6666.lite_todo_list.core.sync.WorkspaceMismatch

@Serializable
data class ServerState(val accounts: Map<String, AccountState> = emptyMap())

@Serializable
data class AccountState(
    val workspaceId: Uuid,
    val records: Map<String, VersionedRecord> = emptyMap(),
    val changes: List<VersionedRecord> = emptyList(),
    val receipts: Map<Uuid, OperationReceipt> = emptyMap(),
)

@Serializable
data class OperationReceipt(val operation: SyncOperation, val result: OperationResult)

class SyncServer(
    private val store: StateStore<ServerState>,
    private val clock: Clock = Clock.System,
) {
    fun calendarSnapshot(accountId: String, dates: LocalDateRange, zone: TimeZone? = null): CalendarSnapshot {
        require(accountId.isNotBlank())
        val records = store.read().accounts[accountId]?.records.orEmpty()
        return buildCalendarSnapshot(records.values, dates, zone, clock.now())
    }

    fun workspace(accountId: String): WorkspaceInfo {
        require(accountId.isNotBlank())
        val state = store.update { current ->
            if (accountId in current.accounts) current else current.copy(
                accounts = current.accounts + (accountId to AccountState(Uuid.random()))
            )
        }
        return WorkspaceInfo(state.accounts.getValue(accountId).workspaceId)
    }

    private fun ServerState.account(accountId: String, request: SyncRequest): AccountState =
        accounts[accountId]?.takeIf { it.workspaceId == request.workspaceId } ?: throw WorkspaceMismatch()

    fun exchange(accountId: String, request: SyncRequest): SyncResponse {
        require(accountId.isNotBlank())
        val cursor = request.cursor
        val operation = request.operation
        val account = if (operation == null) {
            store.read().account(accountId, request)
        } else {
            store.update { state ->
                val current = state.account(accountId, request)
                validateCursor(cursor, current)
                state.copy(accounts = state.accounts + (accountId to apply(current, operation)))
            }.accounts.getValue(accountId)
        }

        validateCursor(cursor, account)
        val records = if (cursor == null) account.records.values.toList()
                      else account.changes.drop(cursor.toInt())
        return SyncResponse(account.workspaceId, account.changes.size.toLong(), records, operation?.let {
            account.receipts.getValue(it.operationId).result
        })
    }

    private fun validateCursor(cursor: Long?, account: AccountState) {
        require(cursor == null || cursor in 0L..account.changes.size.toLong()) { "Invalid sync cursor" }
    }

    private fun apply(account: AccountState, operation: SyncOperation): AccountState {
        val receipt = account.receipts[operation.operationId]
        if (receipt != null) {
            require(receipt.operation == operation) { "An operation ID cannot be reused for a different operation" }
            return account
        }

        val current = account.records[operation.key]
        // Independent clients can reach the same value (including a tombstone).
        // Acknowledge that version without appending a change or replacing a receipt.
        if (operation.append == null && current != null && current.value == operation.value) {
            return account.withReceipt(operation, OperationResult.Applied(current.version))
        }
        if (operation.baseVersion != current?.version) {
            return account.withReceipt(operation, OperationResult.Conflict)
        }
        val previous = current?.value
        val append = operation.append
        val next = if (append == null) {
            require(operation.value !is RecordValue.TodoTemplateHistory) { "Use template revisions" }
            operation.value
        } else {
            require(previous == null || previous is RecordValue.TodoTemplateHistory)
            val prefix = (previous as? RecordValue.TodoTemplateHistory)?.history?.revisions.orEmpty()
            require(prefix.size == append.offset) { "Template revision count changed" }
            RecordValue.TodoTemplateHistory(TodoTemplateHistory(prefix + append.revisions))
        }
        if (previous != null && next != null && (previous is RecordValue.Category || next is RecordValue.Category)) {
            require(previous is RecordValue.Category && next is RecordValue.Category)
            require(previous.category.createdAt == next.category.createdAt)
        }
        if (previous is SharedTime ||
            next is SharedTime) {
            require(previous == null || (next != null && previous::class == next::class)) {
                "Shared times cannot be deleted or change type"
            }
        }
        require(previous !is RecordValue.TodoTemplateHistory || append != null) { "Template history is append-only" }
        val now = clock.now()
        // An intermediate prefix may refer to an old library. Refresh only the final revision.
        val accepted = if (next is RecordValue.TodoTemplateHistory && append?.more != true) {
            val library = account.records.values.mapNotNull { entry ->
                (entry.value as? SharedTime)?.let { entry.id to it }
            }.toMap()
            RecordValue.TodoTemplateHistory(SharedTimeResolver(library).refresh(next.history, now))
        } else next
        val record = VersionedRecord(operation.recordId, (current?.version ?: 0) + 1, now, accepted)
        val changes = mutableListOf(record)
        if (next is SharedTime) {
            for (entry in account.records.values) {
                val old = (entry.value as? RecordValue.TodoTemplateHistory)?.history ?: continue
                val updated = old.withSharedTime(record.id, next, operation.sharedEditAt ?: now)
                if (updated != old) changes += VersionedRecord(entry.id, entry.version + 1, now,
                    RecordValue.TodoTemplateHistory(updated))
            }
        }
        return account.copy(
            records = account.records + changes.associateBy { it.key },
            changes = account.changes + changes,
        ).withReceipt(operation, OperationResult.Applied(record.version))
    }

    private fun AccountState.withReceipt(operation: SyncOperation, result: OperationResult): AccountState =
        copy(receipts = receipts + (operation.operationId to OperationReceipt(operation, result)))
}
