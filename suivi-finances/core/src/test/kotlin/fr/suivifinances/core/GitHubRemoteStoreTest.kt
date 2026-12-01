package fr.suivifinances.core

import com.sun.net.httpserver.HttpServer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.InetSocketAddress
import java.util.Base64
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class Req(val method: String, val path: String, val headers: Map<String, String>, val body: String)
class Res(val code: Int, val body: String = "", val headers: Map<String, String> = emptyMap())

class FakeGitHubServer {
    val requests = mutableListOf<Req>()
    var handler: (Req) -> Res = { Res(500) }
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        createContext("/") { ex ->
            val req = Req(
                ex.requestMethod, ex.requestURI.rawPath,
                ex.requestHeaders.entries.associate { it.key.lowercase() to it.value.first() },
                ex.requestBody.readBytes().toString(Charsets.UTF_8),
            )
            requests += req
            val res = handler(req)
            val bytes = res.body.toByteArray(Charsets.UTF_8)
            res.headers.forEach { (k, v) -> ex.responseHeaders.add(k, v) }
            ex.sendResponseHeaders(res.code, if (bytes.isEmpty()) -1 else bytes.size.toLong())
            if (bytes.isNotEmpty()) ex.responseBody.use { it.write(bytes) } else ex.close()
        }
        start()
    }
    val baseUrl get() = "http://127.0.0.1:${server.address.port}"
    fun stop() = server.stop(0)
}

private fun b64(text: String) = Base64.getEncoder().encodeToString(text.toByteArray(Charsets.UTF_8))
private fun fileJson(content: String, sha: String = "sha1", encoding: String = "base64") =
    """{"type":"file","sha":"$sha","encoding":"$encoding","content":"$content"}"""

class GitHubRemoteStoreTest {
    private val server = FakeGitHubServer()
    private val token = "ghp_SECRET_TOKEN_123"

    @AfterTest fun tearDown() = server.stop()

    private fun store(baseUrl: String = server.baseUrl, path: String = "finances.json") =
        GitHubRemoteStore(baseUrl, "moi/finances-data", path, token)

    @Test
    fun `lecture d'un fichier existant avec les bons en-tetes`() {
        server.handler = { Res(200, fileJson(b64("{\"a\":1}"), "abc123")) }
        val file = store().read()!!
        assertEquals("{\"a\":1}", file.content)
        assertEquals("abc123", file.sha)
        val req = server.requests.single()
        assertEquals("GET", req.method)
        assertEquals("/repos/moi/finances-data/contents/finances.json", req.path)
        assertEquals("Bearer $token", req.headers["authorization"])
        assertEquals("application/vnd.github+json", req.headers["accept"])
        assertEquals("2022-11-28", req.headers["x-github-api-version"])
        assertTrue(req.headers["user-agent"]!!.isNotBlank())
    }

    @Test
    fun `le contenu base64 coupe en lignes est decode et l'utf8 est preserve`() {
        val text = "Café à 3,50 € — été"
        val wrapped = b64(text).chunked(10).joinToString("\\n")
        server.handler = { Res(200, fileJson(wrapped)) }
        assertEquals(text, store().read()!!.content)
    }

    @Test
    fun `fichier absent dans un depot accessible renvoie null`() {
        server.handler = { req -> if (req.path.endsWith("finances.json")) Res(404, """{"message":"Not Found"}""") else Res(200, "{}") }
        assertNull(store().read())
        assertEquals("/repos/moi/finances-data", server.requests.last().path)
    }

    @Test
    fun `depot introuvable ou inaccessible`() {
        server.handler = { Res(404, """{"message":"Not Found"}""") }
        assertFailsWith<RemoteNotFoundException> { store().read() }
    }

    @Test
    fun `401 donne une erreur d'authentification sans reveler le jeton`() {
        server.handler = { Res(401, """{"message":"Bad credentials"}""") }
        val e = assertFailsWith<RemoteAuthException> { store().read() }
        assertFalse(e.message!!.contains(token))
    }

    @Test
    fun `403 limite de debit est une erreur reseau, 403 simple une erreur d'acces`() {
        server.handler = { Res(403, """{"message":"API rate limit exceeded"}""", mapOf("X-RateLimit-Remaining" to "0")) }
        assertFailsWith<RemoteNetworkException> { store().read() }
        server.handler = { Res(403, """{"message":"Resource not accessible by personal access token"}""") }
        assertFailsWith<RemoteAuthException> { store().read() }
    }

    @Test
    fun `erreur serveur 500 est une erreur reseau`() {
        server.handler = { Res(503, "oups") }
        assertFailsWith<RemoteNetworkException> { store().read() }
    }

    @Test
    fun `serveur injoignable est une erreur reseau`() {
        val dead = FakeGitHubServer().also { it.stop() }.baseUrl
        assertFailsWith<RemoteNetworkException> { store(baseUrl = dead).read() }
    }

    @Test
    fun `gros fichier sans contenu en json est relu en mode brut`() {
        server.handler = { req ->
            if (req.headers["accept"] == "application/vnd.github.raw+json") Res(200, "gros contenu é")
            else Res(200, fileJson("", "big-sha", encoding = "none"))
        }
        val file = store().read()!!
        assertEquals("gros contenu é", file.content)
        assertEquals("big-sha", file.sha)
        assertEquals(2, server.requests.size)
    }

    @Test
    fun `un chemin qui est un dossier est une reponse inattendue`() {
        server.handler = { Res(200, """[{"name":"a"}]""") }
        assertFailsWith<RemoteProtocolException> { store().read() }
    }

    @Test
    fun `ecriture avec sha envoie le contenu en base64 et renvoie le nouveau sha`() {
        server.handler = { Res(200, """{"content":{"sha":"new-sha"},"commit":{}}""") }
        val newSha = store().write("été\n", "old-sha")
        assertEquals("new-sha", newSha)
        val req = server.requests.single()
        assertEquals("PUT", req.method)
        assertEquals("/repos/moi/finances-data/contents/finances.json", req.path)
        assertEquals("Bearer $token", req.headers["authorization"])
        val body = Json.parseToJsonElement(req.body).jsonObject
        assertEquals("old-sha", body["sha"]!!.jsonPrimitive.content)
        assertEquals("été\n", String(Base64.getDecoder().decode(body["content"]!!.jsonPrimitive.content), Charsets.UTF_8))
        assertTrue(body["message"]!!.jsonPrimitive.content.isNotBlank())
    }

    @Test
    fun `creation sans sha n'envoie pas de champ sha`() {
        server.handler = { Res(201, """{"content":{"sha":"first"}}""") }
        assertEquals("first", store().write("x", null))
        assertFalse(Json.parseToJsonElement(server.requests.single().body).jsonObject.containsKey("sha"))
    }

    @Test
    fun `409 et 422 a l'ecriture sont des conflits`() {
        server.handler = { Res(409, """{"message":"is at abc but expected def"}""") }
        assertFailsWith<RemoteConflictException> { store().write("x", "old") }
        server.handler = { Res(422, """{"message":"\"sha\" wasn't supplied."}""") }
        assertFailsWith<RemoteConflictException> { store().write("x", null) }
    }

    @Test
    fun `ecriture 404 est un depot introuvable`() {
        server.handler = { Res(404, """{"message":"Not Found"}""") }
        assertFailsWith<RemoteNotFoundException> { store().write("x", null) }
    }

    @Test
    fun `chemin avec espaces et sous-dossier est encode`() {
        server.handler = { Res(200, fileJson(b64("x"))) }
        store(path = "mes données/finances 2026.json").read()
        assertContains(server.requests.single().path, "/contents/mes%20donn%C3%A9es/finances%202026.json")
    }

    @Test
    fun `parametres invalides refuses des la construction`() {
        assertFailsWith<IllegalArgumentException> { GitHubRemoteStore(server.baseUrl, "pas-un-depot", "f.json", token) }
        assertFailsWith<IllegalArgumentException> { GitHubRemoteStore(server.baseUrl, "a/b", "  ", token) }
        assertFailsWith<IllegalArgumentException> { GitHubRemoteStore(server.baseUrl, "a/b", "f.json", "") }
    }
}
