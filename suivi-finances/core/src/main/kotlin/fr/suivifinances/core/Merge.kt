package fr.suivifinances.core

import java.time.Instant

/**
 * Fusion sans perte de deux documents.
 *
 * Pour chaque identifiant, on garde la version la plus forte selon un ordre total :
 * 1. `updatedAt` le plus récent ;
 * 2. à égalité, la suppression (`deleted = true`) l'emporte ;
 * 3. à égalité encore, un départage déterministe sur le contenu.
 *
 * Choisir le maximum d'un ordre total rend l'opération idempotente, commutative et associative :
 * le résultat est le même quel que soit l'appareil qui fusionne en premier.
 */
fun merge(a: Document, b: Document): Document = Document(
    version = DOCUMENT_VERSION,
    currency = minOf(a.currency, b.currency),
    categories = mergeById(a.categories + b.categories, { it.id }, { it.updatedAt }, { it.deleted }),
    operations = mergeById(a.operations + b.operations, { it.id }, { it.updatedAt }, { it.deleted }),
).normalized()

private data class Rank(val updatedAt: Instant, val deleted: Boolean, val content: String) : Comparable<Rank> {
    override fun compareTo(other: Rank): Int {
        updatedAt.compareTo(other.updatedAt).let { if (it != 0) return it }
        deleted.compareTo(other.deleted).let { if (it != 0) return it }
        return content.compareTo(other.content)
    }
}

private fun <T> mergeById(
    items: List<T>,
    id: (T) -> String,
    updatedAt: (T) -> Instant,
    deleted: (T) -> Boolean,
): List<T> {
    fun rank(item: T) = Rank(updatedAt(item), deleted(item), item.toString())
    val best = HashMap<String, T>()
    for (item in items) {
        val current = best[id(item)]
        if (current == null || rank(item) > rank(current)) best[id(item)] = item
    }
    return best.values.toList()
}
