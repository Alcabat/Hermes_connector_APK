package com.alcabat.hermesconnector

import com.alcabat.hermesconnector.data.Attachment
import com.alcabat.hermesconnector.data.ChatMessage
import com.alcabat.hermesconnector.data.Profile
import com.alcabat.hermesconnector.data.Role
import com.alcabat.hermesconnector.net.HermesClient
import com.alcabat.hermesconnector.net.StreamEvent
import com.alcabat.hermesconnector.ui.Block
import com.alcabat.hermesconnector.ui.parseBlocks
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class HermesClientTest {
    private lateinit var server: MockWebServer
    private val client = HermesClient()

    @Before fun setUp() { server = MockWebServer(); server.start() }
    @After fun tearDown() { server.shutdown() }

    private fun profile(hermesProfile: String = "") = Profile(
        name = "test", baseUrl = server.url("/").toString(), apiKey = "secret", hermesProfile = hermesProfile,
    )

    private val sse = """
        data: {"object":"chat.completion.chunk","choices":[{"index":0,"delta":{"role":"assistant"}}]}

        : keepalive

        event: hermes.tool.progress
        data: {"tool":"terminal","emoji":"💻","label":"ls -la","status":"running"}

        data: {"object":"chat.completion.chunk","choices":[{"index":0,"delta":{"reasoning_content":"je réfléchis"}}]}

        data: {"object":"chat.completion.chunk","choices":[{"index":0,"delta":{"content":"Bonjour"}}]}

        data: {"object":"chat.completion.chunk","choices":[{"index":0,"delta":{"content":" Alice"}}]}

        data: [DONE]

    """.trimIndent()

    @Test fun streamsAndSendsExpectedRequest() = runBlocking {
        server.enqueue(
            MockResponse().setHeader("Content-Type", "text/event-stream").setHeader("X-Hermes-Session-Id", "sess-42").setBody(sse)
        )
        val history = listOf(
            ChatMessage(role = Role.USER, content = "Salut", attachments = listOf(
                Attachment("a.png", "image/png", 3, "data:image/png;base64,AAAA", true),
                Attachment("notes.txt", "text/plain", 5, "hello", false),
            )),
        )
        val events = client.streamChat(profile("travail"), history, null).toList()

        val req = server.takeRequest()
        assertEquals("/p/travail/v1/chat/completions", req.path)
        assertEquals("Bearer secret", req.getHeader("Authorization"))
        assertEquals(null, req.getHeader("X-Hermes-Session-Id"))
        val body = Json.parseToJsonElement(req.body.readUtf8()).jsonObject
        assertEquals("hermes-agent", body["model"]!!.jsonPrimitive.content)
        val parts = body["messages"]!!.jsonArray[0].jsonObject["content"]!!.jsonArray
        assertEquals("text", parts[0].jsonObject["type"]!!.jsonPrimitive.content)
        assertTrue(parts[0].jsonObject["text"]!!.jsonPrimitive.content.contains("notes.txt"))
        assertEquals("image_url", parts[1].jsonObject["type"]!!.jsonPrimitive.content)

        assertEquals(StreamEvent.Session("sess-42"), events.first())
        assertTrue(events.contains(StreamEvent.Tool("💻 ls -la", true, name = "terminal", detail = "ls -la")))
        assertTrue(events.contains(StreamEvent.Reasoning("je réfléchis")))
        assertEquals("Bonjour Alice", events.filterIsInstance<StreamEvent.Content>().joinToString("") { it.text })
        assertEquals(StreamEvent.Done, events.last())
    }

    @Test fun sessionHeaderSendsOnlyLastMessage() = runBlocking {
        server.enqueue(MockResponse().setHeader("Content-Type", "text/event-stream").setBody("data: [DONE]\n\n"))
        val history = listOf(
            ChatMessage(role = Role.USER, content = "un"),
            ChatMessage(role = Role.ASSISTANT, content = "deux"),
            ChatMessage(role = Role.USER, content = "trois"),
        )
        client.streamChat(profile().copy(serverSession = true), history, "sess-1").toList()
        val req = server.takeRequest()
        assertEquals("/v1/chat/completions", req.path)
        assertEquals("sess-1", req.getHeader("X-Hermes-Session-Id"))
        val msgs = Json.parseToJsonElement(req.body.readUtf8()).jsonObject["messages"]!!.jsonArray
        assertEquals(1, msgs.size)
        assertEquals("trois", msgs[0].jsonObject["content"]!!.jsonPrimitive.content)
    }

    @Test fun authErrorIsReported() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(401).setBody("""{"error":{"message":"Invalid gateway API key (API_SERVER_KEY)"}}"""))
        val events = client.streamChat(profile(), listOf(ChatMessage(role = Role.USER, content = "x")), null).toList()
        val f = events.filterIsInstance<StreamEvent.Failure>().single()
        assertTrue(f.message.startsWith("HTTP 401"))
        assertTrue(f.message.contains("Invalid gateway API key"))
    }

    @Test fun connectionTest() = runBlocking {
        server.enqueue(MockResponse().setBody("""{"status":"ok","platform":"hermes-agent"}"""))
        server.enqueue(MockResponse().setBody("""{"object":"list","data":[{"id":"hermes-agent","owned_by":"hermes"}]}"""))
        val r = client.testConnection(profile())
        assertTrue(r.details, r.ok)
        assertTrue(r.details.contains("hermes-agent"))
    }

    @Test fun detectsServerPaths() {
        val txt = "Voici le rapport : /home/u/.hermes/workspace/rapport final.pdf non, plutôt /home/u/out/rapport.pdf.\n" +
            "Image : MEDIA:/tmp/chart.png et `/srv/data/table.csv`, lien [CR](/home/u/cr.docx), @file:notes.txt.\n" +
            "Pas ceci : https://example.com/a/b.png ni /api/ws ni et/ou.txt"
        val files = parseBlocks(txt).filterIsInstance<Block.ServerFile>().map { it.path }
        assertEquals(listOf("/home/u/out/rapport.pdf", "/tmp/chart.png", "/srv/data/table.csv", "/home/u/cr.docx", "notes.txt"), files)
        assertEquals(listOf("/home/u/mes docs/a b.pdf"), parseBlocks("Fichier : `/home/u/mes docs/a b.pdf`").filterIsInstance<Block.ServerFile>().map { it.path })
        assertTrue(files.none { it.contains("example.com") })
    }

    @Test fun parsesBlocks() {
        val blocks = parseBlocks("Voici :\n```python\nprint(1)\n```\n![image](data:image/png;base64,AAAA)\nFin MEDIA:/tmp/rapport.pdf")
        assertEquals(Block.Text("Voici :"), blocks[0])
        assertEquals(Block.Code("python", "print(1)"), blocks[1])
        assertEquals(Block.Image("image", "data:image/png;base64,AAAA"), blocks[2])
        assertEquals(Block.Text("Fin "), blocks[3])
        assertEquals(Block.ServerFile("/tmp/rapport.pdf"), blocks[4])
    }
}

class NetErrorsTest {
    @Test fun refused() {
        val e = java.net.ConnectException("Failed to connect to /192.168.1.50:9119").apply {
            initCause(java.net.ConnectException("failed to connect to /192.168.1.50 (port 9119): connect failed: ECONNREFUSED (Connection refused)"))
        }
        val d = com.alcabat.hermesconnector.net.NetErrors.describe(e)
        assertTrue(d, d.startsWith("Connexion refusée (192.168.1.50:9119)"))
    }
    @Test fun timeout() {
        val e = java.net.SocketTimeoutException("failed to connect to /192.168.1.50 (port 9119) from /192.168.1.30 (port 57130) after 15000ms")
        val d = com.alcabat.hermesconnector.net.NetErrors.describe(e)
        assertTrue(d, d.startsWith("Délai dépassé (192.168.1.50:9119)"))
    }
    @Test fun refusedRealServer() {
        val port = java.net.ServerSocket(0).use { it.localPort } // port libre, plus personne n'écoute
        val e = runCatching { java.net.Socket("127.0.0.1", port).close() }.exceptionOrNull()!!
        assertTrue(com.alcabat.hermesconnector.net.NetErrors.describe(e).startsWith("Connexion refusée"))
    }
}
