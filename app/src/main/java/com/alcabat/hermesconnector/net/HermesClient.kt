package com.alcabat.hermesconnector.net

import com.alcabat.hermesconnector.data.ChatMessage
import com.alcabat.hermesconnector.data.Profile
import com.alcabat.hermesconnector.data.Role
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.Call
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

sealed interface StreamEvent {
    data class Session(val id: String) : StreamEvent
    data class Content(val text: String) : StreamEvent
    data class Reasoning(val text: String) : StreamEvent
    data class Tool(val label: String, val running: Boolean, val name: String = label, val detail: String = "") : StreamEvent
    data class Status(val text: String) : StreamEvent
    data class Failure(val message: String) : StreamEvent
    data object Done : StreamEvent
}

data class ConnectionTest(val ok: Boolean, val details: String)

/**
 * Client de l'API server OpenAI-compatible de Hermes Agent
 * (POST /v1/chat/completions en streaming SSE, Authorization: Bearer API_SERVER_KEY).
 */
class HermesClient {
    private val json = Json { ignoreUnknownKeys = true }
    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        // La gateway envoie un keepalive toutes les 10 s pendant les longues exécutions d'outils.
        .readTimeout(180, TimeUnit.SECONDS)
        .writeTimeout(120, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    /** Client du profil : même origine uniquement, pas de HTTP en clair vers Internet hors tunnel. */
    private fun httpFor(p: Profile): OkHttpClient = http.newBuilder()
        .addNetworkInterceptor(TransportGuard(runCatching { p.apiRoot().toHttpUrlOrNull() }.getOrNull(), p.connectionMode != com.alcabat.hermesconnector.data.ConnectionMode.DIRECT))
        .let(TrustStore::applyTo)
        .build()

    private fun Request.Builder.auth(profile: Profile): Request.Builder = apply {
        if (profile.apiKey.isNotBlank()) header("Authorization", "Bearer ${profile.apiKey.trim()}")
    }

    suspend fun testConnection(profile: Profile): ConnectionTest = withContext(Dispatchers.IO) {
        val root = profile.apiRoot()
        val http = httpFor(profile)
        val sb = StringBuilder()
        try {
            http.newCall(Request.Builder().url("$root/health").get().build()).execute().use { r ->
                sb.append("Santé (/health) : HTTP ${r.code}\n")
                if (!r.isSuccessful) return@withContext ConnectionTest(false, sb.toString() + (r.body?.string()?.take(300) ?: ""))
            }
            http.newCall(Request.Builder().url("$root/v1/models").auth(profile).get().build()).execute().use { r ->
                val body = r.body?.string().orEmpty()
                if (r.code == 401 || r.code == 403) {
                    return@withContext ConnectionTest(false, sb.append("Authentification refusée (HTTP ${r.code}) : vérifiez API_SERVER_KEY.").toString())
                }
                if (!r.isSuccessful) return@withContext ConnectionTest(false, sb.append("/v1/models : HTTP ${r.code}\n${body.take(300)}").toString())
                val models = runCatching {
                    json.parseToJsonElement(body).jsonObject["data"]!!.jsonArray
                        .mapNotNull { it.jsonObject["id"]?.jsonPrimitive?.contentOrNull }
                }.getOrDefault(emptyList())
                sb.append("Authentification OK\nModèles : ${models.joinToString().ifEmpty { "(aucun)" }}")
            }
            ConnectionTest(true, sb.toString())
        } catch (e: IOException) {
            ConnectionTest(false, sb.append("Erreur réseau — " + NetErrors.describe(e)).toString())
        } catch (e: IllegalArgumentException) {
            ConnectionTest(false, "URL invalide : ${e.message}")
        }
    }

    private fun messageToJson(m: ChatMessage, includeImages: Boolean): JsonObject {
        val role = if (m.role == Role.USER) "user" else "assistant"
        if (m.attachments.isEmpty()) {
            return buildJsonObject { put("role", role); put("content", m.content) }
        }
        val text = buildString {
            append(m.content)
            m.attachments.filterNot { it.isImage }.forEach { a ->
                append("\n\n[Fichier joint : ${a.name} (${a.mime}, ${a.size} octets)]\n")
                append("```\n").append(a.payload).append("\n```")
            }
            // Les images des tours précédents ne sont pas renvoyées (limite de 10 Mo par requête).
            if (!includeImages) m.attachments.filter { it.isImage }.forEach { append("\n[Image jointe précédemment : ${it.name}]") }
        }.trim()
        if (!includeImages) return buildJsonObject { put("role", role); put("content", text) }
        val parts = buildJsonArray {
            if (text.isNotEmpty()) add(buildJsonObject { put("type", "text"); put("text", text) })
            m.attachments.filter { it.isImage }.forEach { a ->
                add(buildJsonObject {
                    put("type", "image_url")
                    put("image_url", buildJsonObject { put("url", a.payload) })
                })
            }
        }
        return buildJsonObject { put("role", role); put("content", parts) }
    }

    /**
     * Envoie la conversation et émet les événements du flux SSE.
     * Si [sessionId] est fourni, Hermes reprend l'historique depuis sa base de sessions :
     * seul le dernier message utilisateur est alors transmis.
     */
    fun streamChat(profile: Profile, history: List<ChatMessage>, sessionId: String?): Flow<StreamEvent> = callbackFlow {
        val usable = history.filter { (it.role == Role.USER || it.role == Role.ASSISTANT) && !it.error }
        val toSend = if (sessionId != null && profile.serverSession) usable.takeLast(1) else usable
        val messages = buildJsonArray {
            if (profile.systemPrompt.isNotBlank()) {
                add(buildJsonObject { put("role", "system"); put("content", profile.systemPrompt) })
            }
            toSend.forEachIndexed { i, m -> add(messageToJson(m, includeImages = i == toSend.lastIndex)) }
        }
        val body = buildJsonObject {
            put("model", profile.model.ifBlank { "hermes-agent" })
            put("messages", messages)
            put("stream", true)
        }.toString()

        val builder = Request.Builder()
            .url("${profile.apiRoot()}/v1/chat/completions")
            .auth(profile)
            .header("Accept", "text/event-stream")
            .post(body.toRequestBody("application/json".toMediaType()))
        if (profile.serverSession && sessionId != null) builder.header("X-Hermes-Session-Id", sessionId)

        val call: Call = httpFor(profile).newCall(builder.build())
        try {
            call.execute().use { resp ->
                resp.header("X-Hermes-Session-Id")?.takeIf { it.isNotBlank() }?.let { trySend(StreamEvent.Session(it)) }
                if (!resp.isSuccessful) {
                    val err = resp.body?.string().orEmpty()
                    trySend(StreamEvent.Failure(describeError(resp.code, err)))
                    close(); return@callbackFlow
                }
                val contentType = resp.header("Content-Type").orEmpty()
                val source = resp.body!!.source()
                if (!contentType.contains("event-stream")) {
                    // Réponse non streamée (proxy, ancienne version…)
                    parseNonStreaming(source.readUtf8()).forEach { trySend(it) }
                    trySend(StreamEvent.Done); close(); return@callbackFlow
                }
                var event: String? = null
                while (!source.exhausted()) {
                    val line = source.readUtf8Line() ?: break
                    when {
                        line.isEmpty() -> event = null
                        line.startsWith(":") -> Unit // keepalive
                        line.startsWith("event:") -> event = line.substringAfter("event:").trim()
                        line.startsWith("data:") -> {
                            val data = line.substringAfter("data:").trim()
                            if (data == "[DONE]") break
                            handleData(event, data)?.let { trySend(it) }
                        }
                    }
                }
                trySend(StreamEvent.Done)
            }
        } catch (e: IOException) {
            if (!call.isCanceled()) trySend(StreamEvent.Failure("Erreur réseau — " + NetErrors.describe(e)))
        } catch (e: IllegalArgumentException) {
            trySend(StreamEvent.Failure("URL invalide : ${e.message}"))
        }
        close()
        awaitClose { call.cancel() }
    }.flowOn(Dispatchers.IO)

    private fun handleData(event: String?, data: String): StreamEvent? {
        val obj = runCatching { json.parseToJsonElement(data).jsonObject }.getOrNull() ?: return null
        return when (event) {
            "hermes.tool.progress" -> {
                val label = listOfNotNull(
                    obj.str("emoji"),
                    obj.str("label") ?: obj.str("tool"),
                ).joinToString(" ")
                StreamEvent.Tool(
                    label.ifBlank { "outil" }, obj.str("status") != "completed",
                    name = obj.str("tool") ?: obj.str("label") ?: "outil",
                    detail = obj.str("label")?.takeIf { it != obj.str("tool") }.orEmpty(),
                )
            }
            "hermes.status" -> StreamEvent.Status(obj.str("message") ?: obj.str("status") ?: obj.str("text") ?: data)
            "approval.request" -> StreamEvent.Status(
                "⚠️ Approbation requise côté serveur : " + (obj.str("description") ?: obj.str("command") ?: data)
            )
            "error" -> StreamEvent.Failure(obj.errorMessage() ?: data)
            else -> {
                obj.errorMessage()?.let { return StreamEvent.Failure(it) }
                val delta = obj["choices"]?.jsonArray?.firstOrNull()?.jsonObject?.get("delta")?.jsonObject ?: return null
                delta.str("content")?.takeIf { it.isNotEmpty() }?.let { return StreamEvent.Content(it) }
                (delta.str("reasoning_content") ?: delta.str("reasoning"))?.takeIf { it.isNotEmpty() }
                    ?.let { return StreamEvent.Reasoning(it) }
                null
            }
        }
    }

    private fun parseNonStreaming(body: String): List<StreamEvent> {
        val obj = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull()
            ?: return listOf(StreamEvent.Failure("Réponse illisible : ${body.take(200)}"))
        obj.errorMessage()?.let { return listOf(StreamEvent.Failure(it)) }
        val msg = obj["choices"]?.jsonArray?.firstOrNull()?.jsonObject?.get("message")?.jsonObject
        return listOfNotNull(
            msg?.str("reasoning_content")?.let { StreamEvent.Reasoning(it) },
            msg?.str("content")?.let { StreamEvent.Content(it) },
        )
    }

    private fun describeError(code: Int, body: String): String {
        val msg = runCatching { json.parseToJsonElement(body).jsonObject.errorMessage() }.getOrNull()
        val hint = when (code) {
            401 -> " — clé API invalide (API_SERVER_KEY)."
            403 -> " — accès refusé."
            404 -> " — point d'accès introuvable (profil Hermes inexistant ou URL incorrecte)."
            413 -> " — requête trop volumineuse (limite 10 Mo)."
            else -> ""
        }
        return "HTTP $code$hint" + (msg?.let { "\n$it" } ?: body.take(300).let { if (it.isBlank()) "" else "\n$it" })
    }

    private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull

    private fun JsonObject.errorMessage(): String? {
        val err = this["error"] ?: return null
        return when (err) {
            is JsonObject -> err.str("message") ?: err.toString()
            is JsonPrimitive -> err.contentOrNull
            else -> err.toString()
        }
    }
}
