package top.xiyang6666.lite_todo_list.core.model

import kotlin.time.Instant
import kotlin.uuid.Uuid

data class Metadata(
    val id: Uuid,
    val version: Long?,
    val updateTime: Instant,
)
