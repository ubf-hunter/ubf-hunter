package fr.suivifinances.core

import java.time.Instant
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList

/** Tout ce qui est conservé sur le téléphone : les données et l'état de synchro. */
data class StoredState(
    val document: Document = Document(),
    /** Des modifications locales n'ont pas encore été envoyées. */
    val dirty: Boolean = false,
    val lastSyncAt: Instant? = null,
    val lastError: String? = null,
)

interface LocalStore {
    fun load(): StoredState?
    fun save(state: StoredState)
}

enum class SyncStatus { SYNCED, PENDING, ERROR }

/** Erreur > en attente (modifications non envoyées, ou jamais synchronisé) > synchronisé. */
fun StoredState.syncStatus(): SyncStatus = when {
    lastError != null -> SyncStatus.ERROR
    dirty || lastSyncAt == null -> SyncStatus.PENDING
    else -> SyncStatus.SYNCED
}

/** Catégories proposées au premier lancement : identifiants fixes et date d'epoch pour ne jamais créer de doublons entre appareils. */
val DEFAULT_CATEGORIES: List<Category> = listOf(
    "alimentation" to "Alimentation",
    "logement" to "Logement",
    "transport" to "Transport",
    "loisirs" to "Loisirs",
    "sante" to "Santé",
    "vetements" to "Vêtements",
    "factures" to "Factures",
    "revenus" to "Revenus",
    "autre" to "Autre",
).map { (key, name) -> Category(id = "cat-$key", name = name, updatedAt = Instant.EPOCH) }

class FinanceRepository(
    private val store: LocalStore,
    private val clock: () -> Instant = { Instant.now() },
    private val newId: () -> String = { UUID.randomUUID().toString() },
) {
    private val lock = Any()
    private val listeners = CopyOnWriteArrayList<() -> Unit>()
    private var current: StoredState

    init {
        val loaded = store.load()
        current = loaded?.copy(document = loaded.document.normalized())
            ?: StoredState(document = Document(categories = DEFAULT_CATEGORIES).normalized())
        if (loaded == null) store.save(current)
    }

    fun state(): StoredState = synchronized(lock) { current }

    fun status(): SyncStatus = state().syncStatus()

    fun addListener(listener: () -> Unit) { listeners.add(listener) }
    fun removeListener(listener: () -> Unit) { listeners.remove(listener) }

    // --- Opérations ---------------------------------------------------------------------------

    fun addOperation(
        type: OpType, amountCents: Long, date: LocalDate, label: String, categoryId: String?, note: String,
    ): Operation {
        require(amountCents > 0) { "Le montant doit être positif" }
        val op = Operation(
            id = newId(), type = type, amountCents = amountCents, date = date,
            label = label.trim(), categoryId = categoryId, note = note.trim(), updatedAt = stampAfter(null),
        )
        mutate { it.copy(operations = it.operations + op) }
        return op
    }

    fun updateOperation(edited: Operation) {
        require(edited.amountCents > 0) { "Le montant doit être positif" }
        mutate { doc ->
            doc.copy(operations = doc.operations.map {
                if (it.id == edited.id) edited.copy(
                    label = edited.label.trim(), note = edited.note.trim(), deleted = false, updatedAt = stampAfter(it.updatedAt),
                ) else it
            })
        }
    }

    fun deleteOperation(id: String) {
        mutate { doc ->
            doc.copy(operations = doc.operations.map {
                if (it.id == id) it.copy(deleted = true, updatedAt = stampAfter(it.updatedAt)) else it
            })
        }
    }

    // --- Catégories ---------------------------------------------------------------------------

    fun addCategory(name: String): Category {
        val clean = name.trim()
        require(clean.isNotEmpty()) { "Le nom de la catégorie est vide" }
        val cat = Category(id = newId(), name = clean, updatedAt = stampAfter(null))
        mutate { it.copy(categories = it.categories + cat) }
        return cat
    }

    fun renameCategory(id: String, name: String) {
        val clean = name.trim()
        require(clean.isNotEmpty()) { "Le nom de la catégorie est vide" }
        mutate { doc ->
            doc.copy(categories = doc.categories.map {
                if (it.id == id) it.copy(name = clean, deleted = false, updatedAt = stampAfter(it.updatedAt)) else it
            })
        }
    }

    fun deleteCategory(id: String) {
        mutate { doc ->
            doc.copy(categories = doc.categories.map {
                if (it.id == id) it.copy(deleted = true, updatedAt = stampAfter(it.updatedAt)) else it
            })
        }
    }

    // --- Synchronisation ----------------------------------------------------------------------

    /** Fusionne le document distant dans l'état local (sans toucher à l'indicateur « en attente »). */
    fun mergeRemote(remote: Document): Document {
        val merged = synchronized(lock) {
            val m = merge(current.document, remote)
            current = current.copy(document = m)
            store.save(current)
            m
        }
        notifyListeners()
        return merged
    }

    /** [pushed] est le document qui vient d'être écrit côté distant. */
    fun markSynced(pushed: Document, at: Instant) {
        synchronized(lock) {
            val stillSame = current.document == pushed.normalized()
            current = current.copy(dirty = !stillSame, lastSyncAt = at, lastError = null)
            store.save(current)
        }
        notifyListeners()
    }

    fun recordError(message: String?) {
        synchronized(lock) {
            current = current.copy(lastError = message)
            store.save(current)
        }
        notifyListeners()
    }

    // --- Interne ------------------------------------------------------------------------------

    private fun mutate(change: (Document) -> Document) {
        synchronized(lock) {
            current = current.copy(document = change(current.document).normalized(), dirty = true)
            store.save(current)
        }
        notifyListeners()
    }

    /** Horodatage strictement postérieur à l'ancien, même si l'horloge n'a pas avancé. */
    private fun stampAfter(previous: Instant?): Instant {
        val now = clock().truncatedTo(ChronoUnit.MILLIS)
        return if (previous != null && now <= previous) previous.plusMillis(1) else now
    }

    private fun notifyListeners() = listeners.forEach { it() }
}
