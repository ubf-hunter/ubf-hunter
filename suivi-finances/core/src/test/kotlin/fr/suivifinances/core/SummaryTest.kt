package fr.suivifinances.core

import java.time.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals

class SummaryTest {
    private val dec = YearMonth.of(2026, 12)
    private val cats = listOf(cat("c1", "Alimentation"), cat("c2", "Transport"), cat("c3", "Salaire"))

    @Test
    fun `totaux depenses revenus et solde`() {
        val d = doc(cats, listOf(
            op("o1", amount = 1000, category = "c1"),
            op("o2", amount = 2500, category = "c2"),
            op("o3", amount = 100000, type = OpType.INCOME, category = "c3"),
        ))
        val s = summarize(d, dec)
        assertEquals(3500, s.expenseCents)
        assertEquals(100000, s.incomeCents)
        assertEquals(96500, s.balanceCents)
    }

    @Test
    fun `seules les operations du mois comptent`() {
        val d = doc(cats, listOf(
            op("o1", amount = 1000, date = "2026-12-01"),
            op("o2", amount = 2000, date = "2026-12-31"),
            op("o3", amount = 4000, date = "2026-11-30"),
            op("o4", amount = 8000, date = "2027-01-01"),
        ))
        assertEquals(3000, summarize(d, dec).expenseCents)
        assertEquals(4000, summarize(d, YearMonth.of(2026, 11)).expenseCents)
    }

    @Test
    fun `les operations supprimees sont exclues`() {
        val d = doc(cats, listOf(op("o1", amount = 1000), op("o2", amount = 5000, deleted = true)))
        val s = summarize(d, dec)
        assertEquals(1000, s.expenseCents)
        assertEquals(listOf("o1"), s.operations.map { it.id })
    }

    @Test
    fun `liste triee de la plus recente a la plus ancienne`() {
        val d = doc(cats, listOf(
            op("o1", date = "2026-12-03", at = "10:00"),
            op("o2", date = "2026-12-10", at = "10:00"),
            op("o3", date = "2026-12-10", at = "10:30"),
        ))
        assertEquals(listOf("o3", "o2", "o1"), summarize(d, dec).operations.map { it.id })
    }

    @Test
    fun `repartition par categorie triee par montant decroissant avec pourcentage`() {
        val d = doc(cats, listOf(
            op("o1", amount = 1000, category = "c1"),
            op("o2", amount = 3000, category = "c2"),
            op("o3", amount = 1000, category = "c1"),
            op("o4", amount = 50000, type = OpType.INCOME, category = "c3"),
        ))
        val by = summarize(d, dec).byCategory
        assertEquals(listOf("Transport", "Alimentation"), by.map { it.name })
        assertEquals(listOf(3000L, 2000L), by.map { it.totalCents })
        assertEquals(listOf(60, 40), by.map { it.percent })
    }

    @Test
    fun `categorie supprimee affichee avec son nom marque supprimee`() {
        val d = doc(listOf(cat("c1", "Sport", deleted = true)), listOf(op("o1", amount = 1000, category = "c1")))
        val by = summarize(d, dec).byCategory.single()
        assertEquals("Sport (supprimée)", by.name)
        assertEquals(1000, by.totalCents)
    }

    @Test
    fun `categorie inconnue ou absente devient Sans categorie`() {
        val d = doc(cats, listOf(
            op("o1", amount = 1000, category = null),
            op("o2", amount = 500, category = "fantome"),
        ))
        val by = summarize(d, dec).byCategory.single()
        assertEquals("Sans catégorie", by.name)
        assertEquals(1500, by.totalCents)
    }

    @Test
    fun `mois sans operation`() {
        val s = summarize(doc(cats), dec)
        assertEquals(0, s.expenseCents)
        assertEquals(0, s.incomeCents)
        assertEquals(0, s.balanceCents)
        assertEquals(emptyList(), s.byCategory)
        assertEquals(emptyList(), s.operations)
    }

    @Test
    fun `solde negatif quand les depenses depassent les revenus`() {
        val d = doc(cats, listOf(op("o1", amount = 3000), op("o2", amount = 1000, type = OpType.INCOME, category = "c3")))
        assertEquals(-2000, summarize(d, dec).balanceCents)
    }
}
