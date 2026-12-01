package fr.suivifinances.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class StateCodecTest {
    @Test
    fun `aller-retour avec toutes les valeurs`() {
        val s = StoredState(
            document = doc(listOf(cat("c1")), listOf(op("o1", note = "é"))),
            dirty = true, lastSyncAt = t("12:00"), lastError = "Jeton refusé",
        )
        assertEquals(s, StateCodec.decode(StateCodec.encode(s)))
    }

    @Test
    fun `aller-retour avec valeurs absentes`() {
        val s = StoredState()
        assertEquals(s, StateCodec.decode(StateCodec.encode(s)))
    }

    @Test
    fun `contenu invalide`() {
        assertFailsWith<InvalidDocumentException> { StateCodec.decode("pas du json") }
        assertFailsWith<InvalidDocumentException> { StateCodec.decode("{}") }
        assertFailsWith<InvalidDocumentException> { StateCodec.decode("""{"document": 3}""") }
    }
}
