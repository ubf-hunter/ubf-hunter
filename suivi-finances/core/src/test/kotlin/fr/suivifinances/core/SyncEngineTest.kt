package fr.suivifinances.core

import java.time.LocalDate
import java.time.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Faux dépôt distant en mémoire, avec sha comme GitHub. */
class FakeRemote : RemoteStore {
    var file: RemoteFile? = null
    var reads = 0
    var writes = 0
    var failRead: Exception? = null
    var failWrite: Exception? = null
    var beforeWrite: (() -> Unit)? = null
    private var counter = 0

    override fun read(): RemoteFile? {
        reads++
        failRead?.let { throw it }
        return file
    }

    override fun write(content: String, sha: String?): String {
        beforeWrite?.let { hook -> beforeWrite = null; hook() }
        failWrite?.let { throw it }
        if (sha != file?.sha) throw RemoteConflictException("sha périmé")
        file = RemoteFile(content, "sha-${++counter}")
        writes++
        return file!!.sha
    }

    fun document(): Document = DocumentCodec.decode(file!!.content)
}

class SyncEngineTest {
    private val day = LocalDate.parse("2026-12-01")
    private val december = YearMonth.of(2026, 12)

    private class Device(val remote: FakeRemote, prefix: String, val clock: TestClock = TestClock()) {
        val store = MemoryStore()
        val repo = newRepo(store, clock, prefix)
        val engine = SyncEngine(repo, remote) { clock.now }
        fun add(label: String, amount: Long = 1000) =
            repo.addOperation(OpType.EXPENSE, amount, LocalDate.parse("2026-12-01"), label, null, "")
        fun labels() = repo.state().document.operations.filter { !it.deleted }.map { it.label }.sorted()
    }

    @Test
    fun `premiere synchro quand le fichier n'existe pas`() {
        val remote = FakeRemote()
        val a = Device(remote, "a")
        a.add("Courses")
        val r = a.engine.sync()
        assertEquals(SyncResult.Success(pushed = true), r)
        assertEquals(a.repo.state().document, remote.document())
        assertEquals(SyncStatus.SYNCED, a.repo.status())
        assertEquals(1, remote.writes)
    }

    @Test
    fun `lecture fusion ecriture avec des donnees des deux cotes`() {
        val remote = FakeRemote()
        val a = Device(remote, "a")
        val b = Device(remote, "b")
        a.add("de A"); a.engine.sync()
        b.add("de B")
        b.engine.sync()
        assertEquals(listOf("de A", "de B"), b.labels())
        assertEquals(listOf("de A", "de B"), remote.document().operations.map { it.label }.sorted())
        a.engine.sync()
        assertEquals(listOf("de A", "de B"), a.labels())
    }

    @Test
    fun `rien a pousser n'ecrit rien`() {
        val remote = FakeRemote()
        val a = Device(remote, "a")
        a.add("x"); a.engine.sync()
        val r = a.engine.sync()
        assertEquals(SyncResult.Success(pushed = false), r)
        assertEquals(1, remote.writes)
    }

    @Test
    fun `conflit d'ecriture puis reussite au nouvel essai`() {
        val remote = FakeRemote()
        val a = Device(remote, "a")
        val b = Device(remote, "b")
        a.add("de A")
        // pendant que A va écrire, B publie une opération
        remote.beforeWrite = { b.add("de B"); b.engine.sync() }
        val r = a.engine.sync()
        assertEquals(SyncResult.Success(pushed = true), r)
        assertEquals(listOf("de A", "de B"), remote.document().operations.map { it.label }.sorted())
        assertEquals(listOf("de A", "de B"), a.labels())
    }

    @Test
    fun `trois conflits de suite donnent un echec CONFLICT sans perte ni erreur affichee`() {
        val remote = FakeRemote()
        val a = Device(remote, "a")
        a.add("de A")
        remote.failWrite = RemoteConflictException("toujours périmé")
        val r = a.engine.sync()
        assertIs<SyncResult.Failure>(r)
        assertEquals(ErrorKind.CONFLICT, r.kind)
        assertEquals(SyncStatus.PENDING, a.repo.status())
        assertEquals(listOf("de A"), a.labels())
        assertEquals(3, remote.reads)
    }

    @Test
    fun `hors ligne reste en attente et ne perd rien`() {
        val remote = FakeRemote()
        val a = Device(remote, "a")
        a.add("hors ligne")
        remote.failRead = RemoteNetworkException("pas de réseau")
        val r = a.engine.sync()
        assertEquals(ErrorKind.NETWORK, (r as SyncResult.Failure).kind)
        assertEquals(SyncStatus.PENDING, a.repo.status())
        assertNull(a.repo.state().lastError)
        assertEquals(listOf("hors ligne"), a.labels())
        assertNull(remote.file)
        // le réseau revient
        remote.failRead = null
        assertEquals(SyncResult.Success(pushed = true), a.engine.sync())
        assertEquals(SyncStatus.SYNCED, a.repo.status())
    }

    @Test
    fun `jeton refuse donne le statut erreur puis se retablit`() {
        val remote = FakeRemote()
        val a = Device(remote, "a")
        a.add("x")
        remote.failRead = RemoteAuthException("Jeton refusé ou expiré")
        val r = a.engine.sync() as SyncResult.Failure
        assertEquals(ErrorKind.AUTH, r.kind)
        assertEquals(SyncStatus.ERROR, a.repo.status())
        assertEquals("Jeton refusé ou expiré", a.repo.state().lastError)
        remote.failRead = null
        a.engine.sync()
        assertEquals(SyncStatus.SYNCED, a.repo.status())
        assertNull(a.repo.state().lastError)
    }

    @Test
    fun `depot introuvable donne NOT_FOUND`() {
        val remote = FakeRemote().apply { failRead = RemoteNotFoundException("Dépôt introuvable") }
        val a = Device(remote, "a")
        assertEquals(ErrorKind.NOT_FOUND, (a.engine.sync() as SyncResult.Failure).kind)
        assertEquals(SyncStatus.ERROR, a.repo.status())
    }

    @Test
    fun `fichier distant corrompu n'est jamais ecrase`() {
        val remote = FakeRemote().apply { file = RemoteFile("{ ceci n'est pas du json", "sha-x") }
        val a = Device(remote, "a")
        a.add("précieux")
        val r = a.engine.sync() as SyncResult.Failure
        assertEquals(ErrorKind.INVALID_REMOTE, r.kind)
        assertEquals("{ ceci n'est pas du json", remote.file!!.content)
        assertEquals(0, remote.writes)
        assertEquals(SyncStatus.ERROR, a.repo.status())
        assertEquals(listOf("précieux"), a.labels())
    }

    @Test
    fun `version de fichier inconnue n'est jamais ecrasee`() {
        val future = """{"version": 2, "categories": [], "operations": [], "autre": "format futur"}"""
        val remote = FakeRemote().apply { file = RemoteFile(future, "sha-x") }
        val a = Device(remote, "a")
        a.add("x")
        val r = a.engine.sync() as SyncResult.Failure
        assertEquals(ErrorKind.INVALID_REMOTE, r.kind)
        assertTrue(r.message.contains("2"))
        assertEquals(future, remote.file!!.content)
        assertEquals(0, remote.writes)
    }

    @Test
    fun `modification locale pendant la synchro reste en attente puis part au tour suivant`() {
        val remote = FakeRemote()
        val a = Device(remote, "a")
        a.add("avant")
        remote.beforeWrite = { a.add("pendant") }
        a.engine.sync()
        assertEquals(SyncStatus.PENDING, a.repo.status())
        assertEquals(listOf("avant"), remote.document().operations.map { it.label })
        a.engine.sync()
        assertEquals(SyncStatus.SYNCED, a.repo.status())
        assertEquals(listOf("avant", "pendant"), remote.document().operations.map { it.label }.sorted())
    }

    @Test
    fun `deux appareils avec les categories par defaut ne creent pas de doublons`() {
        val remote = FakeRemote()
        val a = Device(remote, "a")
        val b = Device(remote, "b")
        a.engine.sync()
        b.engine.sync()
        a.engine.sync()
        val expected = DEFAULT_CATEGORIES.size
        assertEquals(expected, a.repo.state().document.categories.size)
        assertEquals(expected, b.repo.state().document.categories.size)
        assertEquals(expected, remote.document().categories.size)
    }

    @Test
    fun `une categorie supprimee sur un appareil n'est pas ressuscitee par les valeurs par defaut d'un autre`() {
        val remote = FakeRemote()
        val a = Device(remote, "a")
        a.clock.now = t("13:00")
        a.repo.deleteCategory("cat-autre")
        a.engine.sync()
        val b = Device(remote, "b") // nouvelle installation avec les valeurs par défaut
        b.engine.sync()
        assertTrue(b.repo.state().document.categories.first { it.id == "cat-autre" }.deleted)
    }

    @Test
    fun `une suppression se propage aux autres appareils`() {
        val remote = FakeRemote()
        val a = Device(remote, "a")
        val b = Device(remote, "b")
        val op = a.add("à supprimer")
        a.engine.sync(); b.engine.sync()
        assertEquals(listOf("à supprimer"), b.labels())
        a.clock.now = t("13:00")
        a.repo.deleteOperation(op.id)
        a.engine.sync(); b.engine.sync()
        assertEquals(emptyList(), b.labels())
        assertEquals(0, summarize(b.repo.state().document, december).expenseCents)
    }

    @Test
    fun `modifie sur deux appareils la version la plus recente gagne`() {
        val remote = FakeRemote()
        val a = Device(remote, "a")
        val b = Device(remote, "b")
        val op = a.add("original")
        a.engine.sync(); b.engine.sync()
        a.clock.now = t("13:00")
        a.repo.updateOperation(op.copy(label = "version A"))
        b.clock.now = t("13:05")
        b.repo.updateOperation(op.copy(label = "version B"))
        a.engine.sync(); b.engine.sync(); a.engine.sync()
        assertEquals(listOf("version B"), a.labels())
        assertEquals(listOf("version B"), b.labels())
    }

    @Test
    fun `erreur inattendue donne OTHER et garde les donnees`() {
        val remote = FakeRemote().apply { failRead = IllegalStateException("bug") }
        val a = Device(remote, "a")
        a.add("x")
        val r = a.engine.sync() as SyncResult.Failure
        assertEquals(ErrorKind.OTHER, r.kind)
        assertEquals(SyncStatus.ERROR, a.repo.status())
        assertEquals(listOf("x"), a.labels())
        assertNotNull(a.repo.state().lastError)
        assertFalse(a.repo.state().lastError!!.isBlank())
    }
}
