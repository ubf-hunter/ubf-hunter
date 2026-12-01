package fr.suivifinances.core

import java.time.YearMonth

data class CategoryTotal(val categoryId: String?, val name: String, val totalCents: Long, val percent: Int)

data class MonthSummary(
    val month: YearMonth,
    val expenseCents: Long,
    val incomeCents: Long,
    val operations: List<Operation>,
    val byCategory: List<CategoryTotal>,
) {
    val balanceCents: Long get() = incomeCents - expenseCents
}

const val NO_CATEGORY_NAME = "Sans catégorie"

/** Nom à afficher pour une catégorie ; une catégorie supprimée reste lisible sur les anciennes opérations. */
fun categoryDisplayName(categories: List<Category>, categoryId: String?): String {
    val cat = categories.firstOrNull { it.id == categoryId } ?: return NO_CATEGORY_NAME
    return if (cat.deleted) "${cat.name} (supprimée)" else cat.name
}

fun summarize(document: Document, month: YearMonth): MonthSummary {
    val ops = document.operations
        .filter { !it.deleted && YearMonth.from(it.date) == month }
        .sortedWith(compareByDescending<Operation> { it.date }.thenByDescending { it.updatedAt })
    val expense = ops.filter { it.type == OpType.EXPENSE }
    val expenseTotal = expense.sumOf { it.amountCents }
    val income = ops.filter { it.type == OpType.INCOME }.sumOf { it.amountCents }

    // Une catégorie inconnue ou absente est regroupée sous « Sans catégorie ».
    val known = document.categories.map { it.id }.toSet()
    val byCategory = expense
        .groupBy { if (it.categoryId in known) it.categoryId else null }
        .map { (id, list) ->
            val total = list.sumOf { it.amountCents }
            CategoryTotal(
                categoryId = id,
                name = categoryDisplayName(document.categories, id),
                totalCents = total,
                percent = if (expenseTotal == 0L) 0 else Math.round(total * 100.0 / expenseTotal).toInt(),
            )
        }
        .sortedWith(compareByDescending<CategoryTotal> { it.totalCents }.thenBy { it.name })

    return MonthSummary(month, expenseTotal, income, ops, byCategory)
}
