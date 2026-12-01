package fr.suivifinances.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull

/** Le contenu n'est pas un document valide (JSON cassé, champ invalide…). */
class InvalidDocumentException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** Le document est d'une version que cette application ne sait pas lire. */
class UnsupportedVersionException(val version: Int) :
    Exception("Version de fichier $version non prise en charge (cette application gère la version $DOCUMENT_VERSION)")

object DocumentCodec {
    private val json = Json {
        prettyPrint = true
        prettyPrintIndent = "  "
        encodeDefaults = true
        ignoreUnknownKeys = true
    }

    fun encode(document: Document): String =
        json.encodeToString(Document.serializer(), document.normalized()) + "\n"

    fun decode(text: String): Document {
        val root: JsonElement = try {
            json.parseToJsonElement(text)
        } catch (e: Exception) {
            throw InvalidDocumentException("JSON illisible : ${e.message}", e)
        }
        val obj = root as? JsonObject ?: throw InvalidDocumentException("Le fichier n'est pas un objet JSON")
        val version = (obj["version"] as? JsonPrimitive)?.intOrNull
            ?: throw InvalidDocumentException("Numéro de version absent ou invalide")
        if (version > DOCUMENT_VERSION) throw UnsupportedVersionException(version)
        if (version < 1) throw InvalidDocumentException("Numéro de version invalide : $version")

        val document = try {
            json.decodeFromJsonElement(Document.serializer(), obj)
        } catch (e: Exception) {
            throw InvalidDocumentException("Contenu invalide : ${e.message}", e)
        }
        document.operations.firstOrNull { it.amountCents < 0 }?.let {
            throw InvalidDocumentException("Montant négatif pour l'opération ${it.id}")
        }
        if (document.categories.any { it.id.isBlank() } || document.operations.any { it.id.isBlank() }) {
            throw InvalidDocumentException("Identifiant vide")
        }
        return document.normalized()
    }
}
