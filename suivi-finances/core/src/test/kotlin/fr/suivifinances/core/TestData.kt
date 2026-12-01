package fr.suivifinances.core

import java.time.Instant
import java.time.LocalDate

/** Aides de construction partagées par les tests. */
fun t(hhmm: String): Instant = Instant.parse("2026-12-01T$hhmm:00Z")

fun op(
    id: String,
    at: String = "10:00",
    amount: Long = 1000,
    type: OpType = OpType.EXPENSE,
    date: String = "2026-12-01",
    label: String = "libellé $id",
    category: String? = "c1",
    note: String = "",
    deleted: Boolean = false,
) = Operation(
    id = id, type = type, amountCents = amount, date = LocalDate.parse(date),
    label = label, categoryId = category, note = note, updatedAt = t(at), deleted = deleted,
)

fun cat(id: String, name: String = "cat $id", at: String = "10:00", deleted: Boolean = false) =
    Category(id = id, name = name, updatedAt = t(at), deleted = deleted)

fun doc(categories: List<Category> = emptyList(), operations: List<Operation> = emptyList()) =
    Document(categories = categories, operations = operations).normalized()
