package fr.suivifinances.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class CodecTest {
    @Test
    fun `aller-retour identique`() {
        val d = doc(
            categories = listOf(cat("c1", "Alimentation"), cat("c2", "Logement", deleted = true)),
            operations = listOf(op("o1", note = "ticket n°4"), op("o2", type = OpType.INCOME, category = null)),
        )
        assertEquals(d, DocumentCodec.decode(DocumentCodec.encode(d)))
    }

    @Test
    fun `l'encodage est trie par id`() {
        val d = Document(operations = listOf(op("o2"), op("o1")))
        val text = DocumentCodec.encode(d)
        assertTrue(text.indexOf("\"o1\"") < text.indexOf("\"o2\""))
    }

    @Test
    fun `le format contient version, devise et types lisibles`() {
        val text = DocumentCodec.encode(doc(operations = listOf(op("o1", type = OpType.INCOME))))
        assertTrue(text.contains("\"version\": 1"))
        assertTrue(text.contains("\"currency\": \"EUR\""))
        assertTrue(text.contains("\"type\": \"income\""))
        assertTrue(text.contains("\"date\": \"2026-12-01\""))
    }

    @Test
    fun `json casse lance InvalidDocumentException`() {
        assertFailsWith<InvalidDocumentException> { DocumentCodec.decode("{ pas du json") }
        assertFailsWith<InvalidDocumentException> { DocumentCodec.decode("") }
        assertFailsWith<InvalidDocumentException> { DocumentCodec.decode("[]") }
    }

    @Test
    fun `version inconnue lance UnsupportedVersionException`() {
        assertFailsWith<UnsupportedVersionException> {
            DocumentCodec.decode("""{"version": 2, "categories": [], "operations": [], "nouveau": true}""")
        }
    }

    @Test
    fun `version absente ou invalide lance InvalidDocumentException`() {
        assertFailsWith<InvalidDocumentException> { DocumentCodec.decode("""{"categories": [], "operations": []}""") }
        assertFailsWith<InvalidDocumentException> { DocumentCodec.decode("""{"version": "un"}""") }
        assertFailsWith<InvalidDocumentException> { DocumentCodec.decode("""{"version": 0}""") }
    }

    @Test
    fun `date impossible lance InvalidDocumentException`() {
        val bad = """{"version":1,"currency":"EUR","categories":[],"operations":[
            {"id":"o1","type":"expense","amountCents":100,"date":"2026-13-45","label":"x","categoryId":null,
             "note":"","updatedAt":"2026-12-01T10:00:00Z","deleted":false}]}"""
        assertFailsWith<InvalidDocumentException> { DocumentCodec.decode(bad) }
    }

    @Test
    fun `montant negatif lance InvalidDocumentException`() {
        val bad = """{"version":1,"currency":"EUR","categories":[],"operations":[
            {"id":"o1","type":"expense","amountCents":-5,"date":"2026-12-01","label":"x","categoryId":null,
             "note":"","updatedAt":"2026-12-01T10:00:00Z","deleted":false}]}"""
        assertFailsWith<InvalidDocumentException> { DocumentCodec.decode(bad) }
    }

    @Test
    fun `champs inconnus de la meme version sont ignores`() {
        val text = """{"version":1,"currency":"EUR","extra":1,"categories":[],"operations":[]}"""
        assertEquals(Document(), DocumentCodec.decode(text))
    }
}
