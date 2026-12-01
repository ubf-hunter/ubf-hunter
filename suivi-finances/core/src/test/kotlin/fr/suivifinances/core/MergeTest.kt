package fr.suivifinances.core

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class MergeTest {
    @Test
    fun `element present d'un seul cote est conserve`() {
        val a = doc(operations = listOf(op("o1")), categories = listOf(cat("c1")))
        val b = doc(operations = listOf(op("o2")), categories = listOf(cat("c2")))
        val m = merge(a, b)
        assertEquals(listOf("o1", "o2"), m.operations.map { it.id })
        assertEquals(listOf("c1", "c2"), m.categories.map { it.id })
    }

    @Test
    fun `la version la plus recente gagne dans les deux sens`() {
        val old = doc(operations = listOf(op("o1", at = "10:00", label = "ancien")))
        val new = doc(operations = listOf(op("o1", at = "10:05", label = "nouveau")))
        assertEquals("nouveau", merge(old, new).operations.single().label)
        assertEquals("nouveau", merge(new, old).operations.single().label)
    }

    @Test
    fun `une suppression plus recente que la modification est propagee`() {
        val edited = doc(operations = listOf(op("o1", at = "10:00", label = "modifié")))
        val deleted = doc(operations = listOf(op("o1", at = "10:05", deleted = true)))
        assertTrue(merge(edited, deleted).operations.single().deleted)
        assertTrue(merge(deleted, edited).operations.single().deleted)
    }

    @Test
    fun `une modification plus recente que la suppression ressuscite l'element`() {
        val deleted = doc(operations = listOf(op("o1", at = "10:00", deleted = true)))
        val edited = doc(operations = listOf(op("o1", at = "10:05", label = "revenu")))
        val m = merge(deleted, edited).operations.single()
        assertEquals(false, m.deleted)
        assertEquals("revenu", m.label)
    }

    @Test
    fun `a dates egales la suppression gagne`() {
        val edited = doc(operations = listOf(op("o1", at = "10:00", label = "modifié")))
        val deleted = doc(operations = listOf(op("o1", at = "10:00", deleted = true)))
        assertTrue(merge(edited, deleted).operations.single().deleted)
        assertTrue(merge(deleted, edited).operations.single().deleted)
    }

    @Test
    fun `a dates egales sans suppression le resultat ne depend pas de l'ordre`() {
        val a = doc(operations = listOf(op("o1", at = "10:00", label = "A")))
        val b = doc(operations = listOf(op("o1", at = "10:00", label = "B")))
        assertEquals(merge(a, b), merge(b, a))
    }

    @Test
    fun `les categories suivent les memes regles`() {
        val a = doc(categories = listOf(cat("c1", "Ancien", at = "10:00")))
        val b = doc(categories = listOf(cat("c1", "Renommée", at = "10:01")))
        assertEquals("Renommée", merge(a, b).categories.single().name)
        val d = doc(categories = listOf(cat("c1", "Ancien", at = "10:02", deleted = true)))
        assertTrue(merge(b, d).categories.single().deleted)
    }

    @Test
    fun `fusionner avec un document vide ne change rien`() {
        val a = doc(operations = listOf(op("o1")), categories = listOf(cat("c1")))
        assertEquals(a, merge(a, Document()))
        assertEquals(a, merge(Document(), a))
    }

    @Test
    fun `doublons d'identifiant dans un meme document sont resolus`() {
        val dup = Document(operations = listOf(op("o1", at = "10:00", label = "A"), op("o1", at = "10:03", label = "B")))
        val m = merge(dup, Document())
        assertEquals(listOf("B"), m.operations.map { it.label })
    }

    @Test
    fun `idempotence, commutativite et associativite sur des donnees aleatoires, sans perte`() {
        val rnd = Random(42)
        repeat(200) { round ->
            val a = randomDoc(rnd)
            val b = randomDoc(rnd)
            val c = randomDoc(rnd)
            assertEquals(a, merge(a, a), "idempotence (tour $round)")
            assertEquals(merge(a, b), merge(b, a), "commutativité (tour $round)")
            assertEquals(merge(merge(a, b), c), merge(a, merge(b, c)), "associativité (tour $round)")

            val m = merge(a, b)
            val expectedIds = (a.operations + b.operations).map { it.id }.toSet()
            assertEquals(expectedIds, m.operations.map { it.id }.toSet(), "aucun id perdu (tour $round)")
            assertEquals(m.operations.size, m.operations.map { it.id }.toSet().size, "aucun doublon (tour $round)")
            val expectedCats = (a.categories + b.categories).map { it.id }.toSet()
            assertEquals(expectedCats, m.categories.map { it.id }.toSet())
        }
    }

    private fun randomDoc(rnd: Random): Document {
        val ops = (0 until rnd.nextInt(0, 6)).map {
            op(
                id = "o${rnd.nextInt(0, 6)}",
                at = "10:0${rnd.nextInt(0, 4)}",
                label = "l${rnd.nextInt(0, 3)}",
                amount = rnd.nextLong(0, 3) * 100,
                deleted = rnd.nextBoolean(),
            )
        }.distinctBy { it.id }
        val cats = (0 until rnd.nextInt(0, 4)).map {
            cat("c${rnd.nextInt(0, 4)}", name = "n${rnd.nextInt(0, 3)}", at = "10:0${rnd.nextInt(0, 4)}", deleted = rnd.nextBoolean())
        }.distinctBy { it.id }
        return doc(categories = cats, operations = ops)
    }
}
