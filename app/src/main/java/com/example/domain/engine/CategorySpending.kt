package com.example.domain.engine

data class CategorySpend(
    val category: String,
    val totalMinor: Long,
    val billCount: Int,
    /** 0f..1f share of the group's total spend. */
    val fraction: Float
)

/** Simple per-category spending breakdown used by the group "Spending" card. */
object CategorySpending {

    data class Input(val category: String, val totalMinor: Long, val isDeleted: Boolean)

    fun breakdown(expenses: List<Input>): List<CategorySpend> {
        val active = expenses.filter { !it.isDeleted && it.totalMinor > 0 }
        val total = active.sumOf { it.totalMinor }
        if (total <= 0L) return emptyList()
        return active.groupBy { it.category }
            .map { (category, items) ->
                val sum = items.sumOf { it.totalMinor }
                CategorySpend(category, sum, items.size, sum.toFloat() / total.toFloat())
            }
            .sortedWith(compareByDescending<CategorySpend> { it.totalMinor }.thenBy { it.category })
    }
}
