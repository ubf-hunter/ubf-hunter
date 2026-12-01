package fr.suivifinances.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Base64

/**
 * Fichier stocké dans un dépôt GitHub, lu et écrit via l'API « Contents ».
 * [repo] est de la forme `proprietaire/nom`. Le jeton n'apparaît dans aucun message d'erreur.
 */
class GitHubRemoteStore(
    private val baseUrl: String,
    private val repo: String,
    private val path: String,
    private val token: String,
    private val commitMessage: String = "Synchronisation Suivi finances",
    private val connectTimeoutMs: Int = 15_000,
    private val readTimeoutMs: Int = 20_000,
) : RemoteStore {

    init {
        require(Regex("^[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+$").matches(repo)) { "Le dépôt doit être de la forme proprietaire/nom" }
        require(path.isNotBlank()) { "Le nom du fichier est vide" }
        require(token.isNotBlank()) { "Le jeton est vide" }
    }

    private val json = Json { ignoreUnknownKeys = true }
    private val repoUrl get() = "${baseUrl.trimEnd('/')}/repos/$repo"
    private val fileUrl get() = "$repoUrl/contents/" + path.trim('/').split('/').joinToString("/") { encode(it) }

    override fun read(): RemoteFile? {
        val res = request("GET", fileUrl, ACCEPT_JSON, null)
        when (res.code) {
            200 -> {}
            404 -> return if (repositoryExists()) null else throw notFound()
            else -> throw mapError(res)
        }
        val element = try { json.parseToJsonElement(res.body) } catch (e: Exception) {
            throw RemoteProtocolException("Réponse de GitHub illisible")
        }
        if (element is JsonArray) throw RemoteProtocolException("Le chemin « $path » est un dossier, pas un fichier")
        val obj = element as? JsonObject ?: throw RemoteProtocolException("Réponse de GitHub inattendue")
        val sha = obj["sha"]?.jsonPrimitive?.content ?: throw RemoteProtocolException("Réponse de GitHub sans identifiant de version")
        val encoding = obj["encoding"]?.jsonPrimitive?.content
        val content = if (encoding == "base64") {
            val raw = obj["content"]?.jsonPrimitive?.content.orEmpty().replace("\n", "").replace("\r", "")
            try { String(Base64.getDecoder().decode(raw), Charsets.UTF_8) } catch (e: IllegalArgumentException) {
                throw RemoteProtocolException("Contenu base64 invalide")
            }
        } else {
            // Fichier de plus de 1 Mo : GitHub n'envoie pas le contenu dans le JSON, on le relit en brut.
            val raw = request("GET", fileUrl, ACCEPT_RAW, null)
            if (raw.code != 200) throw mapError(raw)
            raw.body
        }
        return RemoteFile(content, sha)
    }

    override fun write(content: String, sha: String?): String {
        val body = buildJsonObject {
            put("message", commitMessage)
            put("content", Base64.getEncoder().encodeToString(content.toByteArray(Charsets.UTF_8)))
            if (sha != null) put("sha", sha)
        }.toString()
        val res = request("PUT", fileUrl, ACCEPT_JSON, body)
        if (res.code != 200 && res.code != 201) throw mapError(res, writing = true)
        return try {
            json.parseToJsonElement(res.body).jsonObject["content"]!!.jsonObject["sha"]!!.jsonPrimitive.content
        } catch (e: Exception) {
            throw RemoteProtocolException("Réponse de GitHub inattendue après l'écriture")
        }
    }

    private fun repositoryExists(): Boolean {
        val res = request("GET", repoUrl, ACCEPT_JSON, null)
        return when (res.code) {
            200 -> true
            404 -> false
            else -> throw mapError(res)
        }
    }

    private fun notFound() = RemoteNotFoundException("Dépôt « $repo » introuvable, ou le jeton n'y a pas accès")

    private fun mapError(res: Response, writing: Boolean = false): RemoteException = when {
        res.code == 401 -> RemoteAuthException("Jeton refusé ou expiré")
        res.code == 403 && isRateLimited(res) -> RemoteNetworkException("Limite de requêtes GitHub atteinte, nouvel essai plus tard")
        res.code == 403 -> RemoteAuthException("Accès refusé : vérifie les permissions du jeton (Contents : lecture et écriture)")
        res.code == 404 -> notFound()
        res.code == 429 -> RemoteNetworkException("Trop de requêtes, nouvel essai plus tard")
        res.code in listOf(409, 422) && writing -> RemoteConflictException("Le fichier a été modifié entre-temps")
        res.code >= 500 -> RemoteNetworkException("GitHub est momentanément indisponible (HTTP ${res.code})")
        else -> RemoteProtocolException("Réponse inattendue de GitHub (HTTP ${res.code})")
    }

    private fun isRateLimited(res: Response) =
        res.headers["x-ratelimit-remaining"] == "0" || res.body.contains("rate limit", ignoreCase = true)

    private class Response(val code: Int, val body: String, val headers: Map<String, String>)

    private fun request(method: String, url: String, accept: String, body: String?): Response {
        var conn: HttpURLConnection? = null
        try {
            conn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = method
                connectTimeout = connectTimeoutMs
                readTimeout = readTimeoutMs
                setRequestProperty("Authorization", "Bearer $token")
                setRequestProperty("Accept", accept)
                setRequestProperty("X-GitHub-Api-Version", API_VERSION)
                setRequestProperty("User-Agent", USER_AGENT)
                if (body != null) {
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json; charset=utf-8")
                    outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                }
            }
            val code = conn.responseCode
            val stream = if (code >= 400) conn.errorStream else conn.inputStream
            val text = stream?.use { it.readBytes().toString(Charsets.UTF_8) }.orEmpty()
            val headers = conn.headerFields.filterKeys { it != null }.mapKeys { it.key.lowercase() }.mapValues { it.value.firstOrNull().orEmpty() }
            return Response(code, text, headers)
        } catch (e: IOException) {
            throw RemoteNetworkException("Réseau indisponible : ${e.javaClass.simpleName}", e)
        } finally {
            conn?.disconnect()
        }
    }

    private fun encode(segment: String) = URLEncoder.encode(segment, "UTF-8").replace("+", "%20")

    private companion object {
        const val ACCEPT_JSON = "application/vnd.github+json"
        const val ACCEPT_RAW = "application/vnd.github.raw+json"
        const val API_VERSION = "2022-11-28"
        const val USER_AGENT = "suivi-finances"
    }
}
