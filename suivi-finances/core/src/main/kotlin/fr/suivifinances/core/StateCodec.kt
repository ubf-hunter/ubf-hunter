package fr.suivifinances.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.Instant

/** Format du fichier d'état conservé sur le téléphone : le document + l'état de synchro. */
object StateCodec {
    private val json = Json { prettyPrint = true; prettyPrintIndent = "  " }

    fun encode(state: StoredState): String = json.encodeToString(
        JsonObject.serializer(),
        buildJsonObject {
            put("dirty", state.dirty)
            put("lastSyncAt", state.lastSyncAt?.toString())
            put("lastError", state.lastError)
            put("document", json.parseToJsonElement(DocumentCodec.encode(state.document)))
        },
    )

    fun decode(text: String): StoredState {
        val obj = try {
            json.parseToJsonElement(text) as? JsonObject
        } catch (e: Exception) {
            throw InvalidDocumentException("État local illisible : ${e.message}", e)
        } ?: throw InvalidDocumentException("État local invalide")
        val documentElement = obj["document"] as? JsonObject ?: throw InvalidDocumentException("État local sans document")
        return try {
            StoredState(
                document = DocumentCodec.decode(documentElement.toString()),
                dirty = (obj["dirty"] as? JsonPrimitive)?.booleanOrNull ?: false,
                lastSyncAt = (obj["lastSyncAt"] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content?.let(Instant::parse),
                lastError = (obj["lastError"] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content,
            )
        } catch (e: InvalidDocumentException) {
            throw e
        } catch (e: UnsupportedVersionException) {
            throw e
        } catch (e: Exception) {
            throw InvalidDocumentException("État local invalide : ${e.message}", e)
        }
    }
}
