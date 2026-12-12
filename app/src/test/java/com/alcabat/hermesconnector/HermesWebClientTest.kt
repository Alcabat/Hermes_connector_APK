package com.alcabat.hermesconnector

import com.alcabat.hermesconnector.net.GatewayEvent
import com.alcabat.hermesconnector.net.HermesWebBackend
import com.alcabat.hermesconnector.net.HermesWebClient
import com.alcabat.hermesconnector.net.HermesWebException
import com.alcabat.hermesconnector.net.ServerRequest
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.Collections

/** Faux serveur web Hermes : login cookie, ticket à usage unique, WebSocket JSON-RPC. */
class FakeHermes(private val canonical: Boolean, private val closeAfterOpen: Boolean = false) : Dispatcher() {
    val calls: MutableList<JsonObject> = Collections.synchronizedList(mutableListOf())
    val tickets = mutableSetOf<String>()
    var origins = mutableListOf<String?>()
    val clientAnswers = CompletableDeferred<JsonObject>()
    @Volatile var ws: WebSocket? = null
    @Volatile var restSessions = false
    val puts = java.util.concurrent.ConcurrentHashMap<String, JsonObject>()

    override fun dispatch(request: RecordedRequest): MockResponse {
        origins += request.getHeader("Origin")
        val path = request.path.orEmpty()
        val authed = request.getHeader("Cookie")?.contains("hermes_session=ok") == true
        return when {
            path == "/api/status" -> MockResponse().setBody("""{"auth_required":true}""")
            path == "/auth/password-login" -> {
                val b = Json.parseToJsonElement(request.body.readUtf8()).jsonObject
                if (b["provider"]?.jsonPrimitive?.content == "basic" && b["username"]?.jsonPrimitive?.content == "u" && b["password"]?.jsonPrimitive?.content == "p")
                    MockResponse().setHeader("Set-Cookie", "hermes_session=ok; Path=/").setBody("""{"ok":true,"next":"/"}""")
                else MockResponse().setResponseCode(401).setBody("""{"detail":"bad"}""")
            }
            path.startsWith("/api/fs/download") -> when {
                !authed -> MockResponse().setResponseCode(401)
                request.requestUrl?.queryParameter("path") == "/home/u/out/rapport.pdf" ->
                    MockResponse().setHeader("Content-Type", "application/pdf").setBody("%PDF-1.7 test")
                request.requestUrl?.queryParameter("path") == "/home/u/.env" -> MockResponse().setResponseCode(403)
                else -> MockResponse().setResponseCode(404)
            }
            path.startsWith("/api/files/download") -> MockResponse().setResponseCode(404)
            path.startsWith("/api/files/read") -> if (request.requestUrl?.queryParameter("path") == "/tmp/chart.png")
                MockResponse().setHeader("Content-Type", "application/json").setBody("{\"data_url\":\"data:image/png;base64,iVBORw==\"}")
                else MockResponse().setResponseCode(404)
            path == "/api/profiles" -> if (authed) MockResponse().setBody(
                """{"profiles":[{"name":"default","is_default":true,"display_name":"Hermes"},{"name":"compta","is_default":false,"display_name":null,"bot_title":"Comptable","description":"Factures","model":"gpt-6.2-sol","provider":"openai","skill_count":7}]}"""
            ) else MockResponse().setResponseCode(401)
            path.startsWith("/api/profiles/compta/") && !authed -> MockResponse().setResponseCode(401)
            path == "/api/profiles/compta/soul" && request.method == "GET" -> MockResponse().setBody("""{"content":"# Comptable\nSois précis.","exists":true}""")
            path.startsWith("/api/profiles/compta/") && request.method == "PUT" -> {
                puts[path.substringAfterLast('/')] = Json.parseToJsonElement(request.body.readUtf8()).jsonObject
                MockResponse().setBody("""{"ok":true}""")
            }
            path.startsWith("/api/skills/toggle") || path.startsWith("/api/tools/toolsets/") || path.startsWith("/api/mcp/servers/") -> {
                if (request.method != "PUT" || request.requestUrl?.queryParameter("profile") != "compta") MockResponse().setResponseCode(400)
                else {
                    puts[request.requestUrl!!.encodedPath] = Json.parseToJsonElement(request.body.readUtf8()).jsonObject
                    MockResponse().setBody("""{"ok":true}""")
                }
            }
            path.startsWith("/api/skills?") -> MockResponse().setBody(
                """[{"name":"pdf","description":"Lire des PDF","category":"documents","enabled":true},{"name":"arxiv","description":"Articles","category":"recherche","enabled":false}]"""
            )
            path.startsWith("/api/tools/toolsets?") -> MockResponse().setBody(
                """[{"name":"web","label":"Recherche web","description":"Chercher","enabled":true,"configured":false,"tools":["web_search"]}]"""
            )
            path.startsWith("/api/mcp/servers?") -> MockResponse().setBody(
                """{"servers":[{"name":"gmail","transport":"stdio","enabled":true,"env":{"TOKEN":"secret"},"tools":null}]}"""
            )
            path.startsWith("/api/analytics/usage") -> if (request.requestUrl?.queryParameter("profile") != "compta") MockResponse().setResponseCode(400)
                else MockResponse().setBody("""{"totals":{"total_input":40000000,"total_output":10400000,"total_estimated_cost":12.5,"total_sessions":31},"period_days":30}""")
            path.startsWith("/api/model/options") -> MockResponse().setBody(
                """{"providers":[{"slug":"openai","name":"OpenAI","models":["gpt-6.2-sol","gpt-6-mini"],"is_current":true,"authenticated":true},{"slug":"nokey","name":"Sans clé","models":["x"],"authenticated":false}],"model":"gpt-6.2-sol","provider":"openai"}"""
            )
            path.startsWith("/api/sessions?") && restSessions -> if (!authed) MockResponse().setResponseCode(401)
                else if (request.requestUrl?.queryParameter("order") != "recent" || request.requestUrl?.queryParameter("profile") != null) MockResponse().setResponseCode(400)
                else MockResponse().setBody("""{"sessions":[{"id":"n1","title":"Il y a 13 min","started_at":1700000000,"last_active":1700009999,"message_count":3}],"total":1}""")
            path.startsWith("/api/profiles/sessions") -> when {
                !authed -> MockResponse().setResponseCode(401)
                request.requestUrl?.queryParameter("profile") != "compta" -> MockResponse().setResponseCode(404)
                else -> MockResponse().setBody(
                    """{"sessions":[{"id":"r2","title":"Récente","started_at":1700000000,"last_active":1700009000,"message_count":4,"profile":"compta"},{"id":"r1","title":"","preview":"Ancienne question","started_at":1700005000,"last_active":1700006000,"message_count":2,"profile":"compta"}],"total":2}"""
                )
            }
            path == "/api/auth/me" -> if (authed) MockResponse().setBody("""{"user":"u"}""") else MockResponse().setResponseCode(401)
            path == "/api/auth/ws-ticket" -> if (authed) {
                val t = "t" + tickets.size
                tickets += t
                MockResponse().setBody("""{"ticket":"$t","ttl_seconds":30}""")
            } else MockResponse().setResponseCode(401)
            path.startsWith("/api/ws") -> {
                val t = request.requestUrl?.queryParameter("ticket")
                if (t == null || !tickets.remove(t)) MockResponse().setResponseCode(403)
                else MockResponse().withWebSocketUpgrade(listener)
            }
            else -> MockResponse().setResponseCode(404)
        }
    }

    private fun send(s: String) { ws!!.send(s) }
    private fun event(type: String, payload: String, extra: String = "") =
        """{"jsonrpc":"2.0","method":"event","params":{"type":"$type","session_id":"live1"$extra,"payload":$payload}}"""

    private val listener = object : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) {
            ws = webSocket
            if (closeAfterOpen) { webSocket.close(4401, "ticket invalide"); return }
            send(event("gateway.ready", """{"skin":{},"change_events":true,"replay_epoch":"e1","heartbeat":false,"session_authority":$canonical}"""))
        }

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) { webSocket.close(1000, null) }

        override fun onMessage(webSocket: WebSocket, text: String) {
            val f = Json.parseToJsonElement(text).jsonObject
            if (f["method"] == null) { clientAnswers.complete(f); return }
            calls += f
            val id = f["id"]!!.jsonPrimitive.content
            fun reply(result: String) = send("""{"jsonrpc":"2.0","id":"$id","result":$result}""")
            when (f["method"]!!.jsonPrimitive.content) {
                "client.capabilities" -> reply("""{"declines_not_shown":false}""")
                "session.create" -> reply(
                    if (canonical) """{"session_id":"live1","stored_session_id":"st1","messages":[],"message_count":0,"running":false,"authority_epoch":1,"replay_epoch":"e1","last_sequence":0,"subscription_id":"s","revision":0,"execution_generation":7,"pending":[],"prompts":[],"info":{}}"""
                    else """{"session_id":"live1","stored_session_id":"st1","message_count":0,"messages":[],"info":{}}"""
                )
                "image.attach_bytes" -> reply("""{"attached":true,"path":"/srv/img.png","mime":"image/png"}""")
                "file.attach" -> reply("""{"attached":true,"name":"doc.pdf","path":"/w/doc.pdf","ref_path":"doc.pdf","ref_text":"@file:doc.pdf","uploaded":true}""")
                "prompt.submit" -> {
                    reply(if (canonical) """{"admission_id":"ad1","ref":{"profile_id":"default","session_id":"live1"},"sequence":1,"status":"started","outcome":null,"authority_epoch":1,"execution_generation":7}""" else """{"status":"streaming"}""")
                    // Plusieurs frames dans un même message WebSocket, séparées par des sauts de ligne
                    send(event("message.start", "{}", ""","seq":1""") + "\n" + event("message.delta", """{"text":"Bon"}""", ""","seq":2"""))
                    send(event("tool.start", """{"tool_id":"x","name":"terminal","context":"ls"}"""))
                    if (!canonical) send("""{"jsonrpc":"2.0","id":"srv-1","method":"approval","params":{"session_id":"live1","request_id":"srv-1","command":"rm -rf /tmp/x","choices":["once","session","always","deny"]}}""")
                    else send(event("approval.request", """{"prompt_id":"pr1","command":"rm x","choices":["once","deny"]}""", ""","execution_generation":7"""))
                    send(event("message.delta", """{"text":"jour"}"""))
                    send(event("message.complete", """{"text":"Bonjour","status":"complete"}"""))
                }
                "approval.respond" -> reply("""{"ok":true}""")
                "inbox.list" -> if (!canonical) send("""{"jsonrpc":"2.0","id":"$id","error":{"code":-32601,"message":"unknown method"}}""")
                    else reply("""{"items":[{"session_id":"cron1","job_id":"j1","job_name":"Topo Courrier","delivered_at":1700000000.5,"preview":"3 mails importants","unread":true,"running":false},{"session_id":"cron2","job_id":"j1","job_name":"Topo Courrier","delivered_at":1699900000,"preview":"","unread":false,"running":true}],"unread_count":1}""")
                "inbox.read" -> reply("""{"session_id":"cron1","unread":false}""")
                "session.list" -> reply(
                    if (canonical) """{"scope":"stored","sessions":[{"session_id":"st1","id":"st1","title":"Test","source":"gui","started_at":1700000000,"message_count":2,"running":false}]}"""
                    else """{"sessions":[{"id":"st1","title":"Test","preview":"Bonjour","started_at":1700000000,"message_count":2}]}"""
                )
                "session.resume" -> reply("""{"session_id":"live1","stored_session_id":"st1","message_count":2,"messages":[{"role":"user","text":"Salut"},{"role":"tool","text":"x"},{"role":"assistant","content":[{"type":"text","text":"Bonjour"}]}],"info":{},"execution_generation":7,"running":false,"prompts":[]}""")
                else -> send("""{"jsonrpc":"2.0","id":"$id","error":{"code":-32601,"message":"unknown"}}""")
            }
        }
    }
}

class HermesWebClientTest {
    private lateinit var server: MockWebServer
    private lateinit var fake: FakeHermes

    private fun start(canonical: Boolean, closeAfterOpen: Boolean = false) {
        fake = FakeHermes(canonical, closeAfterOpen)
        server = MockWebServer().apply { dispatcher = fake; start() }
    }

    @After fun tearDown() { runCatching { server.shutdown() } }

    private fun call(m: String) = fake.calls.first { it["method"]!!.jsonPrimitive.content == m }["params"]!!.jsonObject

    private fun runFlow(canonical: Boolean) = runBlocking {
        start(canonical)
        val client = HermesWebClient(server.url("/").toString(), "u", "p")
        val backend = HermesWebBackend(client)
        val events = Collections.synchronizedList(mutableListOf<GatewayEvent>())
        val req = CompletableDeferred<ServerRequest>()
        val done = CompletableDeferred<Unit>()
        val j1 = launch { client.events.collect { events += it; if (it.type == "message.complete") done.complete(Unit) } }
        val j2 = launch { client.serverRequests.collect { req.complete(it) } }

        val s = backend.create()
        assertEquals(canonical, client.isCanonical)
        assertEquals("live1", s.sessionId)
        val img = backend.attach(s.sessionId, "a.png", "image/png", byteArrayOf(1, 2, 3))
        val staged = if (canonical) listOf(img) else listOf(img, backend.attach(s.sessionId, "doc.pdf", "application/pdf", byteArrayOf(4)))
        backend.submit(s.sessionId, "Salut", "sub-1", staged)
        withTimeout(5000) { done.await() }

        val text = events.filter { it.type == "message.delta" }.joinToString("") { it.payload["text"]!!.jsonPrimitive.content }
        assertEquals("Bonjour", text)
        assertTrue(events.any { it.type == "tool.start" })

        val submit = call("prompt.submit")
        if (canonical) {
            assertEquals("gui", call("session.create")["source"]!!.jsonPrimitive.content)
            assertEquals("sub-1", submit["submission_id"]!!.jsonPrimitive.content)
            assertEquals("/srv/img.png", submit["attachments"].toString().let { Json.parseToJsonElement(it) }.let { (it as kotlinx.serialization.json.JsonArray)[0].jsonObject["path"]!!.jsonPrimitive.content })
            val ev = events.first { it.type == "approval.request" }
            val prompt = backend.canonicalPrompt(ev.type, "live1", ev.payload, ev.executionGeneration)!!
            backend.answer(prompt, "once", emptyMap())
            val ap = call("approval.respond")
            assertEquals(7L, ap["execution_generation"]!!.jsonPrimitive.content.toLong())
            assertEquals("pr1", ap["prompt_id"]!!.jsonPrimitive.content)
        } else {
            assertFalse("legacy create sans champ source", call("session.create").containsKey("source"))
            assertFalse(submit.containsKey("submission_id"))
            assertTrue(submit["text"]!!.jsonPrimitive.content.contains("@file:doc.pdf"))
            val r = withTimeout(5000) { req.await() }
            val prompt = backend.legacyPrompt(r)!!
            assertEquals("rm -rf /tmp/x", prompt.command)
            backend.answer(prompt, "once", emptyMap())
            val answer = withTimeout(5000) { fake.clientAnswers.await() }
            assertEquals("srv-1", answer["id"]!!.jsonPrimitive.content)
            assertEquals("once", answer["result"]!!.jsonObject["choice"]!!.jsonPrimitive.content)
        }
        assertTrue(fake.calls.any { it["method"]!!.jsonPrimitive.content == "client.capabilities" })

        val sessions = backend.listSessions()
        assertEquals("st1", sessions.single().id)
        assertEquals(1_700_000_000_000L, sessions.single().startedAt)
        val resumed = backend.resume("st1")
        assertEquals(listOf("Salut", "Bonjour"), resumed.messages.map { it.content })

        assertTrue(fake.origins.all { it == client.origin })
        j1.cancel(); j2.cancel()
        client.close(logout = true)
    }

    @Test fun agentsAndProfileRouting() = runBlocking {
        start(canonical = true)
        val client = HermesWebClient(server.url("/").toString(), "u", "p")
        val agents = HermesWebBackend(client).listAgents()!!
        assertEquals(listOf("default", "compta"), agents.map { it.name })
        assertEquals("Comptable", agents[1].displayName)
        assertTrue(agents[0].isDefault)

        val backend = HermesWebBackend(client, "compta")
        // Liste REST : ordre serveur (dernière activité), titre de repli = aperçu.
        val list = backend.listSessions()
        assertEquals(listOf("r2", "r1"), list.map { it.id })
        assertEquals(1_700_009_000_000L, list[0].lastActive)
        assertEquals("Ancienne question", list[1].title)
        // Les méthodes de session portent l'agent visé.
        backend.create()
        assertEquals("compta", call("session.create")["profile"]!!.jsonPrimitive.content)
        // Agent par défaut : aucun champ profile, liste RPC avec picker.
        HermesWebBackend(client).listSessions()
        val rpcList = call("session.list")
        assertFalse(rpcList.containsKey("profile"))
        assertEquals("true", rpcList["picker"]!!.jsonPrimitive.content)
        // Serveur récent : l'agent par défaut passe aussi par la liste REST (comme Hermes Desktop).
        fake.restSessions = true
        val rest = HermesWebBackend(client).listSessions()
        assertEquals(listOf("n1"), rest.map { it.id })
        assertEquals(1_700_009_999_000L, rest[0].lastActive)
        client.close(logout = true)
    }

    @Test fun agentSettings() = runBlocking {
        start(canonical = true)
        val client = HermesWebClient(server.url("/").toString(), "u", "p")
        val backend = HermesWebBackend(client, "compta")
        val agent = backend.currentAgent()!!
        assertEquals("compta", agent.name)
        assertEquals("gpt-6.2-sol", agent.model)
        assertEquals(7, agent.skillCount)
        assertEquals("Hermes", HermesWebBackend(client).currentAgent()!!.displayName)
        assertTrue(backend.soul("compta")!!.content.startsWith("# Comptable"))
        val usage = backend.usage()!!
        assertEquals(50_400_000L, usage.tokens)
        assertEquals(31, usage.sessions)
        assertEquals(listOf("openai"), backend.modelOptions()!!.map { it.slug })
        backend.saveSoul("compta", "Nouveau")
        backend.saveDescription("compta", "  Compta  ")
        backend.saveModel("compta", "openai", "gpt-6-mini")
        assertEquals("Nouveau", fake.puts["soul"]!!["content"]!!.jsonPrimitive.content)
        assertEquals("Compta", fake.puts["description"]!!["description"]!!.jsonPrimitive.content)
        assertEquals("gpt-6-mini", fake.puts["model"]!!["model"]!!.jsonPrimitive.content)
        // Compétences (triées par catégorie), outils et applis connectées, puis bascules.
        val skills = backend.skills()!!
        assertEquals(listOf("pdf", "arxiv"), skills.map { it.name })
        assertFalse(skills[1].enabled)
        val web = backend.toolsets()!!.single()
        assertEquals("Recherche web", web.label)
        assertEquals("Clés à configurer sur le serveur", web.detail)
        val gmail = backend.apps()!!.single()
        assertEquals("gmail", gmail.name)
        assertFalse(gmail.toString().contains("secret"))
        backend.setEnabled(skills[1], true)
        backend.setEnabled(web, false)
        backend.setEnabled(gmail, false)
        assertEquals("arxiv", fake.puts["/api/skills/toggle"]!!["name"]!!.jsonPrimitive.content)
        assertEquals("false", fake.puts["/api/tools/toolsets/web"]!!["enabled"]!!.jsonPrimitive.content)
        assertEquals("false", fake.puts["/api/mcp/servers/gmail/enabled"]!!["enabled"]!!.jsonPrimitive.content)
        assertThrows(HermesWebException::class.java) { runBlocking { backend.setEnabled(gmail.copy(name = "../x"), true) } }
        // Un nom d'agent ne peut pas sortir de /api/profiles/<nom>/.
        assertThrows(HermesWebException::class.java) { runBlocking { backend.soul("../etc") } }
        client.close(logout = true)
    }

    @Test fun inbox() = runBlocking {
        start(canonical = true)
        val client = HermesWebClient(server.url("/").toString(), "u", "p")
        val backend = HermesWebBackend(client, "mail-local")
        val page = backend.listInbox()!!
        assertEquals(1, page.unreadCount)
        assertEquals(listOf("cron1", "cron2"), page.items.map { it.sessionId })
        assertEquals("Topo Courrier", page.items[0].jobName)
        assertEquals(1_700_000_000_500L, page.items[0].deliveredAt)
        assertTrue(page.items[0].unread); assertTrue(page.items[1].running)
        val list = call("inbox.list")
        assertEquals("mail-local", list["profile"]!!.jsonPrimitive.content)
        assertEquals(200, list["limit"]!!.jsonPrimitive.content.toInt())
        backend.markInboxRead("cron1")
        val read = call("inbox.read")
        assertEquals("cron1", read["session_id"]!!.jsonPrimitive.content)
        assertEquals("true", read["read"]!!.jsonPrimitive.content)
        assertEquals(setOf("session_id", "read", "profile"), read.keys)
        client.close(logout = true)
    }

    @Test fun inboxUnavailableOnOlderServer() = runBlocking {
        start(canonical = false)
        val client = HermesWebClient(server.url("/").toString(), "u", "p")
        assertEquals(null, HermesWebBackend(client).listInbox())
        client.close(logout = true)
    }

    @Test fun reconnectChangesConnectionGeneration() = runBlocking {
        start(canonical = true)
        val client = HermesWebClient(server.url("/").toString(), "u", "p")
        client.ensureConnected()
        val first = client.connectionGeneration
        // Le serveur ferme la connexion (veille du téléphone, coupure réseau…).
        fake.ws!!.close(1001, "bye")
        withTimeout(5000) { client.state.first { it !is com.alcabat.hermesconnector.net.WebState.Connected } }
        client.ensureConnected()
        assertTrue("nouvelle connexion → sessions live à rouvrir", client.connectionGeneration != first)
        client.close(logout = true)
    }

    @Test fun legacyFlow() = runFlow(canonical = false)
    @Test fun canonicalFlow() = runFlow(canonical = true)

    @Test fun serverClosesRightAfterOpen() = runBlocking {
        start(false, closeAfterOpen = true)
        val client = HermesWebClient(server.url("/").toString(), "u", "p")
        val e = runCatching { client.ensureConnected() }.exceptionOrNull()
        assertTrue("doit échouer au lieu de se dire connecté", e is HermesWebException)
        assertTrue(e!!.message, e.message!!.contains("4401") && e.message!!.contains("ticket invalide"))
        assertFalse(client.state.value is com.alcabat.hermesconnector.net.WebState.Connected)
    }

    @Test fun downloadsServerFiles() = runBlocking {
        start(false)
        val client = HermesWebClient(server.url("/").toString(), "u", "p")
        val (mime, bytes) = client.download("/home/u/out/rapport.pdf", "st1")
        assertEquals("application/pdf", mime)
        assertEquals("%PDF-1.7 test", String(bytes))
        // Repli sur /api/files/read (data URL)
        val (m2, b2) = client.download("/tmp/chart.png", null)
        assertEquals("image/png", m2)
        assertEquals(4, b2.size)
        val denied = runCatching { client.download("/home/u/.env", null) }.exceptionOrNull() as HermesWebException
        assertEquals(403, denied.code)
        val missing = runCatching { client.download("/nope.txt", null) }.exceptionOrNull() as HermesWebException
        assertEquals(404, missing.code)
    }

    @Test fun badPassword() = runBlocking {
        start(false)
        val client = HermesWebClient(server.url("/").toString(), "u", "wrong")
        val e = runCatching { client.ensureConnected() }.exceptionOrNull()
        assertTrue(e is HermesWebException)
        assertEquals(401, (e as HermesWebException).code)
    }

    @Test fun reconnectUsesFreshTicket() = runBlocking {
        start(false)
        val client = HermesWebClient(server.url("/").toString(), "u", "p")
        client.ensureConnected()
        fake.ws!!.close(1001, "restart")
        withTimeout(5000) { client.state.first { it !is com.alcabat.hermesconnector.net.WebState.Connected } }
        // Le ticket précédent a été consommé : une reconnexion doit en demander un nouveau.
        client.ensureConnected()
        assertTrue(client.state.value is com.alcabat.hermesconnector.net.WebState.Connected)
        client.close()
    }
}
