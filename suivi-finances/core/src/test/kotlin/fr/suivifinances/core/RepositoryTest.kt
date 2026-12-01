package fr.suivifinances.core

import java.time.Instant
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MemoryStore(var saved: StoredState? = null) : LocalStore {
    var saves = 0
    override fun load() = saved
    override fun save(state: StoredState) { saved = state; saves++ }
}

class TestClock(var now: Instant = t("12:00")) : () -> Instant {
    override fun invoke() = now
}

fun newRepo(
    store: MemoryStore = MemoryStore(),
    clock: TestClock = TestClock(),
    prefix: String = "id",
): FinanceRepository {
    var n = 0
    return FinanceRepository(store, clock) { "$prefix-${++n}" }
}

class RepositoryTest {
    private val day = LocalDate.parse("2026-12-01")

    @Test
    fun `premier lancement cree les categories par defaut avec des identifiants fixes`() {
        val repo = newRepo()
        val names = repo.state().document.categories.map { it.name }
        assertTrue(names.containsAll(listOf("Alimentation", "Logement", "Transport", "Loisirs", "Santé")))
        assertTrue(repo.state().document.categories.all { it.id.startsWith("cat-") && it.updatedAt == Instant.EPOCH })
        // deux installations produisent les mêmes identifiants
        assertEquals(repo.state().document.categories, newRepo(prefix = "autre").state().document.categories)
    }

    @Test
    fun `les categories par defaut ne sont creees qu'une seule fois`() {
        val store = MemoryStore()
        val first = newRepo(store)
        first.addCategory("Animaux")
        val second = newRepo(store)
        assertEquals(first.state().document.categories, second.state().document.categories)
    }

    @Test
    fun `ajout d'une operation la marque en attente et la persiste`() {
        val store = MemoryStore()
        val repo = newRepo(store)
        val created = repo.addOperation(OpType.EXPENSE, 1250, day, "Courses", "cat-alimentation", "")
        assertEquals("id-1", created.id)
        assertEquals(t("12:00"), created.updatedAt)
        assertFalse(created.deleted)
        assertEquals(SyncStatus.PENDING, repo.status())
        assertTrue(store.saved!!.dirty)
        assertEquals(created, newRepo(store).state().document.operations.single())
    }

    @Test
    fun `les horodatages sont tronques a la milliseconde comme dans le fichier`() {
        val clock = TestClock(Instant.parse("2026-12-01T12:00:00.123456789Z"))
        val repo = newRepo(clock = clock)
        val created = repo.addOperation(OpType.EXPENSE, 1000, day, "A", null, "")
        assertEquals(Instant.parse("2026-12-01T12:00:00.123Z"), created.updatedAt)
        val roundTrip = DocumentCodec.decode(DocumentCodec.encode(repo.state().document))
        assertEquals(repo.state().document, roundTrip)
    }

    @Test
    fun `modification met a jour la date de modification`() {
        val clock = TestClock()
        val repo = newRepo(clock = clock)
        val created = repo.addOperation(OpType.EXPENSE, 1000, day, "A", null, "")
        clock.now = t("12:05")
        repo.updateOperation(created.copy(label = "B", amountCents = 2000))
        val op = repo.state().document.operations.single()
        assertEquals("B", op.label)
        assertEquals(2000, op.amountCents)
        assertEquals(t("12:05"), op.updatedAt)
    }

    @Test
    fun `deux modifications dans la meme milliseconde restent strictement ordonnees`() {
        val repo = newRepo()
        val created = repo.addOperation(OpType.EXPENSE, 1000, day, "A", null, "")
        repo.updateOperation(created.copy(label = "B"))
        val op = repo.state().document.operations.single()
        assertTrue(op.updatedAt > created.updatedAt)
    }

    @Test
    fun `suppression laisse une ligne tombstone`() {
        val repo = newRepo()
        val created = repo.addOperation(OpType.EXPENSE, 1000, day, "A", null, "")
        repo.deleteOperation(created.id)
        val op = repo.state().document.operations.single()
        assertTrue(op.deleted)
        assertTrue(op.updatedAt > created.updatedAt)
    }

    @Test
    fun `montant nul ou negatif refuse`() {
        val repo = newRepo()
        assertFailsWith<IllegalArgumentException> { repo.addOperation(OpType.EXPENSE, 0, day, "A", null, "") }
        assertFailsWith<IllegalArgumentException> { repo.addOperation(OpType.EXPENSE, -5, day, "A", null, "") }
    }

    @Test
    fun `categories ajout renommage suppression`() {
        val repo = newRepo()
        val c = repo.addCategory("  Animaux  ")
        assertEquals("Animaux", c.name)
        repo.renameCategory(c.id, "Compagnons")
        assertEquals("Compagnons", repo.state().document.categories.first { it.id == c.id }.name)
        repo.deleteCategory(c.id)
        assertTrue(repo.state().document.categories.first { it.id == c.id }.deleted)
        assertFailsWith<IllegalArgumentException> { repo.addCategory("   ") }
    }

    @Test
    fun `supprimer une categorie utilisee garde les operations visibles`() {
        val repo = newRepo()
        repo.addOperation(OpType.EXPENSE, 1000, day, "Pizza", "cat-alimentation", "")
        repo.deleteCategory("cat-alimentation")
        val s = summarize(repo.state().document, java.time.YearMonth.of(2026, 12))
        assertEquals(1000, s.expenseCents)
        assertEquals("Alimentation (supprimée)", s.byCategory.single().name)
    }

    @Test
    fun `markSynced efface l'attente quand rien n'a change depuis`() {
        val repo = newRepo()
        repo.addOperation(OpType.EXPENSE, 1000, day, "A", null, "")
        repo.markSynced(repo.state().document, t("12:30"))
        assertEquals(SyncStatus.SYNCED, repo.status())
        assertEquals(t("12:30"), repo.state().lastSyncAt)
    }

    @Test
    fun `une modification faite pendant la synchro reste en attente`() {
        val repo = newRepo()
        repo.addOperation(OpType.EXPENSE, 1000, day, "A", null, "")
        val pushed = repo.state().document
        repo.addOperation(OpType.EXPENSE, 500, day, "B", null, "") // pendant le réseau
        repo.markSynced(pushed, t("12:30"))
        assertEquals(SyncStatus.PENDING, repo.status())
    }

    @Test
    fun `erreur de synchro puis succes`() {
        val repo = newRepo()
        repo.markSynced(repo.state().document, t("12:00"))
        repo.recordError("Jeton refusé")
        assertEquals(SyncStatus.ERROR, repo.status())
        assertEquals("Jeton refusé", repo.state().lastError)
        repo.markSynced(repo.state().document, t("12:10"))
        assertEquals(SyncStatus.SYNCED, repo.status())
        assertNull(repo.state().lastError)
    }

    @Test
    fun `jamais synchronise donne le statut en attente`() {
        assertEquals(SyncStatus.PENDING, newRepo().status())
    }

    @Test
    fun `mergeRemote fusionne dans l'etat local sans effacer l'attente`() {
        val repo = newRepo()
        repo.addOperation(OpType.EXPENSE, 1000, day, "locale", null, "")
        val remote = doc(operations = listOf(op("distante")))
        val merged = repo.mergeRemote(remote)
        assertEquals(setOf("id-1", "distante"), merged.operations.map { it.id }.toSet())
        assertEquals(merged, repo.state().document)
        assertTrue(repo.state().dirty)
    }

    @Test
    fun `les observateurs sont prevenus`() {
        val repo = newRepo()
        var calls = 0
        repo.addListener { calls++ }
        repo.addOperation(OpType.EXPENSE, 1000, day, "A", null, "")
        repo.recordError("x")
        assertEquals(2, calls)
        assertNotNull(repo.state())
    }
}
