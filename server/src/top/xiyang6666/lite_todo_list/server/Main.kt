package top.xiyang6666.lite_todo_list.server

import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import java.nio.file.Path
import java.security.MessageDigest
import top.xiyang6666.lite_todo_list.core.storage.JsonStateStore

fun main() {
    val host = System.getenv("LITE_TODO_HOST") ?: "127.0.0.1"
    val port = environmentInt("LITE_TODO_PORT", 8080, 1..65535)
    val maxSnapshotDays = environmentInt("LITE_TODO_MAX_SNAPSHOT_DAYS", 366, 1..Int.MAX_VALUE)
    val stateFile = Path.of(System.getenv("LITE_TODO_STATE_FILE") ?: ".local/server-state.json")
    val accountId = System.getenv("LITE_TODO_ACCOUNT") ?: "local"
    require(accountId.isNotBlank()) { "LITE_TODO_ACCOUNT must not be blank" }
    val token = requireNotNull(System.getenv("LITE_TODO_TOKEN")?.takeIf(String::isNotBlank)) {
        "Set LITE_TODO_TOKEN before starting the server"
    }.encodeToByteArray()

    val store = JsonStateStore(AtomicFileStateStorage(stateFile), ServerState.serializer(), ServerState())
    val syncServer = SyncServer(store)
    embeddedServer(Netty, host = host, port = port) {
        calendarServer(syncServer, maxSnapshotDays) { supplied ->
            accountId.takeIf { MessageDigest.isEqual(token, supplied.encodeToByteArray()) }
        }
    }.start(wait = true)
}

private fun environmentInt(name: String, default: Int, range: IntRange): Int {
    val configured = System.getenv(name) ?: return default
    return requireNotNull(configured.toIntOrNull()?.takeIf { it in range }) {
        "$name must be an integer in $range"
    }
}
