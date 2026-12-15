import kotlinx.datetime.LocalDate
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import top.xiyang6666.lite_todo_list.core.model.Todo
import top.xiyang6666.lite_todo_list.core.model.TodoStatus
import top.xiyang6666.lite_todo_list.core.record.RecordValue
import top.xiyang6666.lite_todo_list.core.record.SharedDateRange
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Instant

class RecordSerializationTest {
    @Test
    fun recordDiscriminatorsMatchTheSyncProtocol() {
        val date = LocalDate(2026, 12, 10)
        val todo = Todo("task", "", Instant.parse("2026-12-10T10:00:00Z"), TodoStatus.INCOMPLETE)
        checkRecord(RecordValue.Todo(todo), "RecordValue.Todo")
        checkRecord(SharedDateRange("dates", date..date), "SharedDateRange")
    }

    private fun checkRecord(value: RecordValue, name: String) {
        val encoded = Json.encodeToString(RecordValue.serializer(), value)
        val type = Json.parseToJsonElement(encoded).jsonObject.getValue("type").jsonPrimitive.content
        assertEquals("top.xiyang6666.lite_todo_list.core.sync.$name", type)
        assertEquals(value, Json.decodeFromString(RecordValue.serializer(), encoded))
    }
}
