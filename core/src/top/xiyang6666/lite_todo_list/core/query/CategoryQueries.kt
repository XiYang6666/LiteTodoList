package top.xiyang6666.lite_todo_list.core.query

import top.xiyang6666.lite_todo_list.core.LiteTodoListCore.Item
import top.xiyang6666.lite_todo_list.core.model.Category
import top.xiyang6666.lite_todo_list.core.model.orderedCategoryIds
import top.xiyang6666.lite_todo_list.core.record.*
import top.xiyang6666.lite_todo_list.core.sync.*

internal fun ClientState.categories(): List<Item<Category>> {
    val categories = visibleItems().mapNotNull { entry ->
        (entry.item as? RecordValue.Category)?.let { Item(it.category, entry.meta) }
    }.associateBy { it.meta.id }
    val order = visibleValue(CATEGORY_ORDER_ID.toString()) as? RecordValue.CategoryOrder
    return orderedCategoryIds(categories.mapValues { it.value.item }, order?.categoryIds.orEmpty())
        .map(categories::getValue)
}
