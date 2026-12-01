package fr.suivifinances.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class MoneyTest {
    @Test
    fun `saisie avec virgule, point, espaces et symbole`() {
        assertEquals(1200L, Money.parseCents("12"))
        assertEquals(1250L, Money.parseCents("12,5"))
        assertEquals(1250L, Money.parseCents("12.50"))
        assertEquals(125050L, Money.parseCents("1 250,50"))
        assertEquals(125050L, Money.parseCents("1 250,50 €"))
        assertEquals(1200L, Money.parseCents("12,"))
        assertEquals(1L, Money.parseCents("0,01"))
        assertEquals(0L, Money.parseCents("0"))
    }

    @Test
    fun `saisies invalides`() {
        for (bad in listOf("", "  ", "abc", "-5", "12,345", ",5", "1,2,3", "12e3", "99999999999")) {
            assertNull(Money.parseCents(bad), "« $bad » devrait être refusé")
        }
    }

    @Test
    fun `affichage a la francaise`() {
        assertEquals("1 250,50 €", Money.format(125050))
        assertEquals("0,05 €", Money.format(5))
        assertEquals("12,00 €", Money.format(1200))
        assertEquals("-12,50 €", Money.format(-1250))
        assertEquals("1 000 000,00 €", Money.format(100_000_000))
    }

    @Test
    fun `valeur pre-remplie du champ de saisie`() {
        assertEquals("12,50", Money.toInput(1250))
        assertEquals("12,00", Money.toInput(1200))
        assertEquals("0,05", Money.toInput(5))
    }
}
