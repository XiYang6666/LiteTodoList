package top.xiyang6666.lite_todo_list.server

import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.Parameters
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.Application
import io.ktor.server.application.install
import io.ktor.server.auth.Authentication
import io.ktor.server.auth.UserIdPrincipal
import io.ktor.server.auth.authenticate
import io.ktor.server.auth.bearer
import io.ktor.server.auth.principal
import io.ktor.server.plugins.bodylimit.RequestBodyLimit
import io.ktor.server.plugins.calllogging.CallLogging
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.request.httpMethod
import io.ktor.server.request.path
import io.ktor.server.request.receiveText
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.route
import io.ktor.server.routing.routing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.datetime.DateTimeArithmeticException
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import top.xiyang6666.lite_todo_list.core.sync.MAX_SYNC_BODY_BYTES
import top.xiyang6666.lite_todo_list.core.sync.SyncRequest
import top.xiyang6666.lite_todo_list.core.sync.WorkspaceMismatch

internal const val SYNC_PATH = "/sync/v1"
internal const val SNAPSHOT_PATH = "/calendar/v1/snapshot"

fun Application.calendarServer(
    server: SyncServer,
    maxSnapshotDays: Int = 366,
    resolveAccount: (token: String) -> String?,
) {
    require(maxSnapshotDays > 0) { "maxSnapshotDays must be positive" }
    install(CallLogging) {
        filter { call -> call.request.path() in setOf(SYNC_PATH, SNAPSHOT_PATH) }
        format { call -> "${call.request.httpMethod.value} ${call.request.path()} -> ${call.response.status()?.value}" }
    }
    install(ContentNegotiation) { json(Json) }
    install(Authentication) {
        bearer {
            authenticate { credential ->
                resolveAccount(credential.token)?.takeIf(String::isNotBlank)?.let(::UserIdPrincipal)
            }
        }
    }

    routing {
        authenticate {
            get("$SYNC_PATH/workspace") {
                val account = checkNotNull(call.principal<UserIdPrincipal>()).name
                call.response.header(HttpHeaders.CacheControl, "no-store")
                call.respond(withContext(Dispatchers.IO) { server.workspace(account) })
            }
            route(SYNC_PATH) {
                install(RequestBodyLimit) { bodyLimit { MAX_SYNC_BODY_BYTES.toLong() } }
                post {
                    val account = checkNotNull(call.principal<UserIdPrincipal>()).name
                    val response = try {
                        val request = Json.decodeFromString<SyncRequest>(call.receiveText())
                        withContext(Dispatchers.IO) { server.exchange(account, request) }
                    } catch (_: WorkspaceMismatch) {
                        return@post call.respond(HttpStatusCode.Conflict)
                    } catch (_: IllegalArgumentException) {
                        return@post call.respond(HttpStatusCode.BadRequest)
                    }
                    call.respond(response)
                }
            }
            get(SNAPSHOT_PATH) {
                val account = checkNotNull(call.principal<UserIdPrincipal>()).name
                val snapshot = try {
                    val query = call.request.queryParameters
                    val from = LocalDate.parse(requireNotNull(query.singleValue("from")) { "Missing from date" })
                    val to = LocalDate.parse(requireNotNull(query.singleValue("to")) { "Missing to date" })
                    require(from <= to) { "from must be on or before to" }
                    require(to.toEpochDays() - from.toEpochDays() < maxSnapshotDays) {
                        "The inclusive date range exceeds maxSnapshotDays"
                    }
                    val zone = query.singleValue("zone")?.let(TimeZone::of)
                    withContext(Dispatchers.IO) { server.calendarSnapshot(account, from..to, zone) }
                } catch (error: IllegalArgumentException) {
                    return@get call.respond(HttpStatusCode.BadRequest,
                        SnapshotError(error.message ?: "Invalid snapshot query", maxSnapshotDays))
                } catch (_: DateTimeArithmeticException) {
                    return@get call.respond(HttpStatusCode.BadRequest,
                        SnapshotError("The dates fall outside the supported calendar", maxSnapshotDays))
                }
                call.response.header(HttpHeaders.CacheControl, "no-store")
                call.respond(snapshot)
            }
        }
    }
}

private fun Parameters.singleValue(name: String): String? {
    val values = getAll(name) ?: return null
    require(values.size == 1) { "Duplicate query parameter: $name" }
    return values.single()
}

@Serializable
private data class SnapshotError(val error: String, val maxSnapshotDays: Int)
