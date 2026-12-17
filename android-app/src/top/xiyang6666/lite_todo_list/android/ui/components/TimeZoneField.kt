package top.xiyang6666.lite_todo_list.android.ui.components

import android.icu.text.TimeZoneNames
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.datetime.TimeZone
import kotlinx.datetime.offsetAt
import java.util.Locale
import kotlin.time.Instant

internal fun zoneOffset(id: String, at: Instant): String {
    val offset = TimeZone.of(id).offsetAt(at).toString()
    return if (offset == "Z") "UTC" else "UTC$offset"
}

private val commonZones = listOf("Asia/Shanghai", "Asia/Tokyo", "Europe/London", "America/New_York", "UTC")

private data class ZoneChoice(val id: String, val city: String)

@Composable
internal fun TimeZoneField(
    id: String, default: TimeZone, at: Instant, enabled: Boolean = true, select: (String) -> Unit,
) {
    var open by rememberSaveable { mutableStateOf(false) }
    OutlinedButton({ open = true }, Modifier.fillMaxWidth(), enabled = enabled) {
        Text("时区  $id · ${zoneOffset(id, at)}")
    }
    if (!open) return
    var query by rememberSaveable { mutableStateOf("") }
    val device = remember { TimeZone.currentSystemDefault() }
    val zones by produceState<List<ZoneChoice>>(emptyList()) {
        value = withContext(Dispatchers.Default) {
            val names = TimeZoneNames.getInstance(Locale.SIMPLIFIED_CHINESE)
            val regions = TimeZone.availableZoneIds.filter { '/' in it }.sorted()
            (commonZones + regions).distinct().map {
                ZoneChoice(it, names.getExemplarLocationName(it).orEmpty())
            }
        }
    }
    val results = remember(zones, query) {
        val text = query.trim()
        val matches = zones.filter {
            it.id.replace('_', ' ').contains(text.replace('_', ' '), true) || it.city.contains(text, true)
        }
        val exact = runCatching { TimeZone.of(text).id }.getOrNull()?.takeIf {
            '/' in it || it == "UTC" || it == "GMT" || it == "Z" || it.any(Char::isDigit)
        }
        if (exact != null && matches.none { it.id == exact }) listOf(ZoneChoice(exact, "")) + matches else matches
    }
    fun choose(value: String) {
        select(value)
        open = false
    }
    AlertDialog(onDismissRequest = { open = false }, title = { Text("选择时区") },
        text = {
            Column {
                OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text("搜索城市、时区或 UTC 偏移") })
                Text("切换后保留已填的日期和时间，按新时区计算。", Modifier.padding(vertical = 8.dp),
                    style = MaterialTheme.typography.bodySmall)
                key(query) {
                    LazyColumn(Modifier.heightIn(max = 360.dp)) {
                        if (query.isBlank()) {
                            item { TextButton({ choose(default.id) }) { Text("日程默认 · ${default.id}") } }
                            if (device != default) item { TextButton({ choose(device.id) }) { Text("设备时区 · ${device.id}") } }
                        }
                        if (zones.isNotEmpty() && results.isEmpty()) item { Text("没有匹配的时区") }
                        items(results, key = { it.id }) { zone ->
                            ListItem(modifier = Modifier.clickable { choose(zone.id) },
                                supportingContent = { Text(listOf(zone.city, zoneOffset(zone.id, at))
                                    .filter { it.isNotBlank() }.joinToString(" · ")) }) { Text(zone.id) }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton({ open = false }) { Text("取消") } })
}
