package top.xiyang6666.lite_todo_list.core.editing

import kotlin.time.Clock
import kotlin.uuid.Uuid
import top.xiyang6666.lite_todo_list.core.model.Category
import top.xiyang6666.lite_todo_list.core.query.categories
import top.xiyang6666.lite_todo_list.core.record.*
import top.xiyang6666.lite_todo_list.core.sync.*

internal fun ClientState.updateCategory(id: Uuid, name: String, hue: Int, clock: Clock): ClientState {
    val current = visibleValue(id.toString()) as? RecordValue.Category ?: error("Unknown category")
    return saveCategory(id, current.category.copy(name = name.trim(), hue = hue), clock)
}

internal fun ClientState.saveCategory(id: Uuid, category: Category, clock: Clock): ClientState {
    val previous = visibleValue(id.toString()) as? RecordValue.Category
    if (previous?.category?.name != category.name) {
        require(categories().none { it.item.name == category.name }) { "分类名称已存在" }
    }
    return save(id, RecordValue.Category(category), clock)
}

internal fun ClientState.deleteCategory(id: Uuid, expected: RecordValue?, clock: Clock): ClientState {
    if (expected != null) checkTarget(id, expected)
    require(visibleValue(id.toString()) is RecordValue.Category)
    return stageRecord(id, null, clock)
}

internal fun ClientState.reorderCategories(categoryIds: List<Uuid>, expected: List<Uuid>?, clock: Clock): ClientState {
    checkTarget(CATEGORY_ORDER_ID, null)
    val current = categories().map { it.meta.id }
    require(expected == null || current == expected) { "分类已变化，请重新排序" }
    require(categoryIds.size == current.size && categoryIds.toSet() == current.toSet())
    return if (categoryIds == current) this
    else stageRecord(CATEGORY_ORDER_ID, RecordValue.CategoryOrder(categoryIds.toList()), clock)
}
