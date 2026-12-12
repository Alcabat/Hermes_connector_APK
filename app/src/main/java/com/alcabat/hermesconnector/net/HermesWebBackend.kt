package com.alcabat.hermesconnector.net

import com.alcabat.hermesconnector.data.ChatMessage
import com.alcabat.hermesconnector.data.Role
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.util.Base64
import java.util.UUID

data class RemoteSession(val id: String, val title: String, val preview: String, val startedAt: Long, val messageCount: Int, val lastActive: Long = startedAt)

/** Agent (profil Hermes) servi par le serveur web : `GET /api/profiles`. */
/** Élément de l'Inbox : un passage de tâche planifiée (cron) déposé comme session. */
data class InboxItem(
    val sessionId: String,
    val jobId: String,
    val jobName: String,
    val deliveredAt: Long,
    val preview: String,
    val unread: Boolean,
    val running: Boolean,
)

data class InboxPage(val items: List<InboxItem>, val unreadCount: Int)

data class RemoteAgent(
    val name: String,
    val displayName: String,
    val description: String,
    val isDefault: Boolean,
    val model: String = "",
    val provider: String = "",
    val skillCount: Int? = null,
)

/** SOUL.md de l'agent (ses « Instructions » dans Hermes Desktop). */
data class AgentSoul(val content: String, val exists: Boolean)

/** Consommation de l'agent sur une période (GET /api/analytics/usage). */
data class AgentUsage(val tokens: Long, val cost: Double?, val sessions: Int?, val days: Int, val apiCalls: Int? = null)

/** Une capacité activable de l'agent : compétence, outil (toolset) ou appli connectée (serveur MCP). */
data class AgentCapability(
    val kind: Kind,
    val name: String,
    val label: String,
    val description: String,
    val enabled: Boolean,
    /** Compétence : catégorie ; outil : clés configurées ou non ; appli : transport. */
    val group: String = "",
    val detail: String = "",
) {
    enum class Kind { SKILL, TOOLSET, APP }
}

data class ModelProvider(val slug: String, val name: String, val models: List<String>, val current: Boolean)

/** Session ouverte : identifiant vivant + identité d'exécution (canonical). */
data class OpenedSession(
    val sessionId: String,
    val storedId: String,
    val messages: List<ChatMessage>,
    val running: Boolean,
    val executionGeneration: Long?,
    val prompts: List<InteractivePrompt>,
)

/** Pièce jointe téléversée et prête à accompagner le prochain prompt. */
data class StagedAttachment(val refText: String?, val canonicalPath: String?, val mime: String?)

/** Demande interactive (approbation / clarification) à afficher à l'utilisateur. */
data class InteractivePrompt(
    val key: String,
    val kind: Kind,
    val sessionId: String,
    val command: String? = null,
    val description: String? = null,
    val choices: List<String> = emptyList(),
    val questions: List<Question> = emptyList(),
    /** Contrat legacy : id de la requête serveur→client à laquelle répondre. */
    val rpcId: String? = null,
    /** Contrat canonical : génération d'exécution attendue. */
    val executionGeneration: Long? = null,
) {
    enum class Kind { APPROVAL, CLARIFY }
    data class Question(val qid: String, val question: String, val choices: List<String>, val multiSelect: Boolean)
}

/**
 * Opérations de haut niveau sur le serveur web Hermes, avec bascule explicite entre le contrat
 * legacy (`RpcMethods`) et canonical (`CanonicalRpcMethods`) selon `gateway.ready`.
 * Aucun champ non déclaré n'est envoyé (ni modèle / outils / clés). Si un agent est nommé, il est
 * transmis dans le champ `profile` des méthodes de session ; sinon c'est l'agent par défaut du serveur.
 */
class HermesWebBackend(val client: HermesWebClient, private val profile: String? = null) {
    private val canonical get() = client.isCanonical
    private val agent = profile?.trim()?.takeIf { it.isNotEmpty() }

    /**
     * Appel RPC routé vers l'agent du profil : le serveur accepte un champ `profile` sur les
     * méthodes de session (routage « host-scoped » de Hermes Desktop). clarify.respond n'en a pas.
     */
    private suspend fun call(method: String, params: JsonObject, timeoutMs: Long? = null): JsonElement {
        val routed = if (agent != null && method != "clarify.respond" && "profile" !in params) JsonObject(params + ("profile" to JsonPrimitive(agent))) else params
        return if (timeoutMs != null) client.request(method, routed, timeoutMs = timeoutMs) else client.request(method, routed)
    }

    /** Agents visibles avec ces identifiants (null si le serveur n'expose pas la liste). */
    suspend fun listAgents(): List<RemoteAgent>? {
        val res = client.getJson("api/profiles") ?: return null
        return (res["profiles"] as? JsonArray).orEmpty().mapNotNull { r ->
            val o = r as? JsonObject ?: return@mapNotNull null
            val name = o.str("name")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            RemoteAgent(
                name = name,
                displayName = o.str("display_name")?.takeIf { it.isNotBlank() } ?: o.str("bot_title")?.takeIf { it.isNotBlank() } ?: name,
                description = o.str("description").orEmpty(),
                isDefault = (o["is_default"] as? JsonPrimitive)?.booleanOrNull == true,
                model = o.str("model").orEmpty(),
                provider = o.str("provider").orEmpty(),
                skillCount = o2int(o["skill_count"]),
            )
        }
    }

    // ---------- Paramètres de l'agent (page « Agents › <nom> » de Hermes Desktop) ----------

    /** L'agent de ce backend : celui nommé, ou l'agent par défaut du serveur. */
    suspend fun currentAgent(): RemoteAgent? {
        val all = listAgents() ?: return null
        return if (agent != null) all.firstOrNull { it.name == agent } else all.firstOrNull { it.isDefault }
    }

    private fun agentPath(name: String, leaf: String): String {
        if (!AGENT_NAME.matches(name)) throw HermesWebException("Nom d'agent invalide.")
        return "api/profiles/$name/$leaf"
    }

    suspend fun soul(name: String): AgentSoul? {
        val o = client.getJson(agentPath(name, "soul")) ?: return null
        return AgentSoul(o.str("content").orEmpty(), (o["exists"] as? JsonPrimitive)?.booleanOrNull == true)
    }

    suspend fun saveSoul(name: String, content: String) {
        client.putJson(agentPath(name, "soul"), buildJsonObject { put("content", content) })
            ?: throw HermesWebException("Ce serveur ne permet pas de modifier les instructions.")
    }

    suspend fun saveDescription(name: String, description: String) {
        client.putJson(agentPath(name, "description"), buildJsonObject { put("description", description.trim()) })
            ?: throw HermesWebException("Ce serveur ne permet pas de modifier la description.")
    }

    suspend fun saveModel(name: String, provider: String, model: String) {
        client.putJson(agentPath(name, "model"), buildJsonObject { put("provider", provider); put("model", model) })
            ?: throw HermesWebException("Ce serveur ne permet pas de changer le modèle.")
    }

    private fun scope(): Map<String, String> = agent?.let { mapOf("profile" to it) }.orEmpty()

    suspend fun usage(days: Int = 30): AgentUsage? {
        val o = client.getJson("api/analytics/usage", scope() + ("days" to days.toString())) ?: return null
        val t = o["totals"] as? JsonObject ?: return null
        fun n(k: String) = (t[k] as? JsonPrimitive)?.contentOrNull?.toDoubleOrNull()
        val tokens = (n("total_input") ?: 0.0) + (n("total_output") ?: 0.0) + (n("total_cache_read") ?: 0.0)
        val cost = n("total_actual_cost")?.takeIf { it > 0 } ?: n("total_estimated_cost")
        return AgentUsage(tokens.toLong(), cost, n("total_sessions")?.toInt(), days, n("total_api_calls")?.toInt())
    }

    // ---------- Compétences, outils et applis connectées ----------

    private suspend fun getArray(path: String): JsonArray? {
        // Ces routes renvoient une liste JSON brute ou un objet { servers: [...] }.
        return client.getJsonAny(path, scope())?.let { e -> e as? JsonArray ?: (e as? JsonObject)?.values?.firstOrNull { it is JsonArray } as? JsonArray }
    }

    suspend fun skills(): List<AgentCapability>? = getArray("api/skills")?.mapNotNull { r ->
        val o = r as? JsonObject ?: return@mapNotNull null
        val name = o.str("name")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
        AgentCapability(
            AgentCapability.Kind.SKILL, name, name, o.str("description").orEmpty(),
            (o["enabled"] as? JsonPrimitive)?.booleanOrNull != false, group = o.str("category").orEmpty(),
        )
    }?.sortedWith(compareBy({ it.group.ifBlank { "~" }.lowercase() }, { it.name.lowercase() }))

    suspend fun toolsets(): List<AgentCapability>? = getArray("api/tools/toolsets")?.mapNotNull { r ->
        val o = r as? JsonObject ?: return@mapNotNull null
        val name = o.str("name")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
        val configured = (o["configured"] as? JsonPrimitive)?.booleanOrNull
        AgentCapability(
            AgentCapability.Kind.TOOLSET, name, o.str("label")?.takeIf { it.isNotBlank() } ?: name, o.str("description").orEmpty(),
            (o["enabled"] as? JsonPrimitive)?.booleanOrNull == true,
            detail = if (configured == false) "Clés à configurer sur le serveur" else "",
        )
    }

    /** Serveurs MCP : seuls nom, transport et état sont lus (jamais l'environnement, qui peut contenir des secrets). */
    suspend fun apps(): List<AgentCapability>? = getArray("api/mcp/servers")?.mapNotNull { r ->
        val o = r as? JsonObject ?: return@mapNotNull null
        val name = o.str("name")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
        val tools = (o["tools"] as? JsonArray)?.size
        AgentCapability(
            AgentCapability.Kind.APP, name, name, o.str("description").orEmpty(),
            (o["enabled"] as? JsonPrimitive)?.booleanOrNull != false,
            group = o.str("transport").orEmpty(),
            detail = tools?.let { "$it outil${if (it > 1) "s" else ""} autorisé${if (it > 1) "s" else ""}" }.orEmpty(),
        )
    }

    suspend fun setEnabled(c: AgentCapability, enabled: Boolean) {
        if (!CAPABILITY_NAME.matches(c.name)) throw HermesWebException("Nom invalide : ${c.name.take(40)}")
        val body = buildJsonObject { put("enabled", enabled) }
        val res = when (c.kind) {
            AgentCapability.Kind.SKILL -> client.putJson("api/skills/toggle", buildJsonObject { put("name", c.name); put("enabled", enabled) }, scope())
            AgentCapability.Kind.TOOLSET -> client.putJson("api/tools/toolsets/${c.name}", body, scope())
            AgentCapability.Kind.APP -> client.putJson("api/mcp/servers/${c.name}/enabled", body, scope())
        }
        res ?: throw HermesWebException("« ${c.label} » est introuvable sur le serveur.")
    }

    /** Fournisseurs authentifiés et leurs modèles (GET /api/model/options). */
    suspend fun modelOptions(): List<ModelProvider>? {
        val o = client.getJson("api/model/options", scope()) ?: return null
        return (o["providers"] as? JsonArray).orEmpty().mapNotNull { r ->
            val p = r as? JsonObject ?: return@mapNotNull null
            val slug = p.str("slug")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            if ((p["authenticated"] as? JsonPrimitive)?.booleanOrNull == false) return@mapNotNull null
            val models = (p["models"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
            ModelProvider(slug, p.str("name") ?: slug, models, (p["is_current"] as? JsonPrimitive)?.booleanOrNull == true)
        }.filter { it.models.isNotEmpty() }
    }

    private fun seconds(v: Double?) = v?.let { if (it < 1e12) (it * 1000).toLong() else it.toLong() }

    /**
     * Liste REST du dashboard, celle qu'utilise Hermes Desktop (triée par dernière activité, avec
     * `last_active`) : `/api/sessions` pour l'agent du serveur, `/api/profiles/sessions` pour un agent nommé.
     */
    private suspend fun listSessionsRest(name: String?, limit: Int): List<RemoteSession>? {
        val q = mapOf("limit" to "${limit.coerceIn(1, 100)}", "order" to "recent", "exclude_sources" to "cron")
        val res = runCatching {
            if (name == null) client.getJson("api/sessions", q)
            else client.getJson("api/profiles/sessions", q + ("profile" to name))
        }.getOrNull() ?: return null
        val rows = res["sessions"] as? JsonArray ?: return null
        return rows.mapNotNull { r ->
            val o = r as? JsonObject ?: return@mapNotNull null
            val id = o.str("id") ?: o.str("session_id") ?: return@mapNotNull null
            val started = seconds(o.num("started_at")) ?: 0L
            RemoteSession(
                id = id,
                title = o.str("title")?.takeIf { it.isNotBlank() } ?: o.str("preview")?.take(48)?.takeIf { it.isNotBlank() } ?: "Conversation",
                preview = o.str("preview").orEmpty(),
                startedAt = started,
                messageCount = o.num("message_count")?.toInt() ?: 0,
                lastActive = seconds(o.num("last_active")) ?: started,
            )
        }
    }

    /**
     * Inbox de l'agent (comptes rendus des tâches planifiées), du plus récent au plus ancien.
     * Null si le serveur ne la propose pas (méthode inconnue : version ou connexion sans Inbox).
     */
    suspend fun listInbox(limit: Int = 200): InboxPage? {
        client.ensureConnected()
        val res = try {
            call("inbox.list", buildJsonObject { put("limit", limit.coerceIn(1, 200)) })
        } catch (e: HermesWebException) {
            if (e.code == -32601) return null // méthode inconnue : serveur ou connexion sans Inbox
            throw e
        } as? JsonObject ?: return null
        val items = (res["items"] as? JsonArray).orEmpty().mapNotNull { r ->
            val o = r as? JsonObject ?: return@mapNotNull null
            val sid = o.str("session_id") ?: return@mapNotNull null
            InboxItem(
                sessionId = sid,
                jobId = o.str("job_id").orEmpty(),
                jobName = o.str("job_name")?.takeIf { it.isNotBlank() } ?: o.str("job_id").orEmpty().ifBlank { "Tâche planifiée" },
                deliveredAt = seconds(o.num("delivered_at")) ?: 0L,
                preview = o.str("preview").orEmpty(),
                unread = (o["unread"] as? JsonPrimitive)?.booleanOrNull == true,
                running = (o["running"] as? JsonPrimitive)?.booleanOrNull == true,
            )
        }
        val unread = o2int(res["unread_count"]) ?: items.count { it.unread }
        return InboxPage(items, unread)
    }

    /** Marque un élément de l'Inbox lu (ou non lu) ; l'état est partagé avec Desktop. */
    suspend fun markInboxRead(sessionId: String, read: Boolean = true) {
        client.ensureConnected()
        call("inbox.read", buildJsonObject { put("session_id", sessionId); put("read", read) })
    }

    private fun o2int(e: JsonElement?) = (e as? JsonPrimitive)?.contentOrNull?.toDoubleOrNull()?.toInt()

    /**
     * Transcription d'un message vocal par le serveur (route utilisée par Hermes Desktop, même
     * moteur STT que l'agent). Null si le serveur n'expose pas la route ; "" si aucune parole.
     */
    suspend fun transcribe(audio: ByteArray, mime: String): String? {
        val body = buildJsonObject {
            put("data_url", "data:$mime;base64," + Base64.getEncoder().encodeToString(audio))
            put("mime_type", mime)
        }
        val q = scope()
        val res = client.postJson("api/audio/transcribe", body, q, timeoutMs = 120_000) ?: return null
        return res.str("transcript").orEmpty().trim()
    }

    /**
     * Synthèse vocale par le serveur (POST /api/audio/speak), avec la voix configurée pour l'agent.
     * Renvoie l'audio décodé ; null si le serveur ne propose pas la route.
     */
    suspend fun speak(text: String): ByteArray? {
        val res = client.postJson("api/audio/speak", buildJsonObject { put("text", text) }, scope(), timeoutMs = 120_000) ?: return null
        val dataUrl = res.str("data_url") ?: throw HermesWebException("Réponse de synthèse vocale illisible.")
        if (!dataUrl.startsWith("data:") || ";base64," !in dataUrl) throw HermesWebException("Réponse de synthèse vocale illisible.")
        return runCatching { Base64.getDecoder().decode(dataUrl.substringAfter(";base64,")) }
            .getOrElse { throw HermesWebException("Audio de synthèse illisible.") }
    }

    /** Préchauffe (ou libère) les moteurs vocaux du serveur ; les échecs sont ignorés. */
    suspend fun voiceLease(lease: String, active: Boolean) {
        val body = buildJsonObject { put("lease", lease); put("active", active) }
        runCatching { client.postJson("api/audio/tts-lease", body, scope(), timeoutMs = 180_000) }
        if (active) runCatching { client.postJson("api/audio/stt-lease", body, scope(), timeoutMs = 180_000) }
    }

    suspend fun listSessions(limit: Int = 100): List<RemoteSession> {
        // REST d'abord (même liste que Hermes Desktop) ; RPC si le serveur ne l'expose pas.
        listSessionsRest(agent, limit)?.let { return it }
        client.ensureConnected()
        val params = if (canonical) buildJsonObject { put("scope", "stored"); put("limit", limit); put("picker", true) }
        else buildJsonObject { put("limit", limit) }
        val res = call("session.list", params) as? JsonObject ?: return emptyList()
        val rows = res["sessions"] as? JsonArray ?: return emptyList()
        return rows.mapNotNull { r ->
            val o = r as? JsonObject ?: return@mapNotNull null
            val id = o.str("session_id") ?: o.str("id") ?: return@mapNotNull null
            RemoteSession(
                id = id,
                title = o.str("title")?.takeIf { it.isNotBlank() } ?: o.str("root_title") ?: o.str("preview")?.take(48) ?: "Conversation",
                preview = o.str("preview").orEmpty(),
                startedAt = seconds(o.num("started_at")) ?: 0L,
                messageCount = o.num("message_count")?.toInt() ?: 0,
                lastActive = seconds(o.num("last_active_at") ?: o.num("last_active") ?: o.num("started_at")) ?: 0L,
            )
        }
    }

    suspend fun create(): OpenedSession {
        client.ensureConnected()
        val params = if (canonical) buildJsonObject {
            put("request_id", UUID.randomUUID().toString())
            put("source", "gui")
        } else JsonObject(emptyMap())
        return opened(call("session.create", params))
    }

    suspend fun resume(sessionId: String): OpenedSession {
        client.ensureConnected()
        val params = if (canonical) buildJsonObject { put("session_id", sessionId); put("omit_messages", false) }
        else buildJsonObject { put("session_id", sessionId) }
        return opened(call("session.resume", params, timeoutMs = 60_000))
    }

    private fun opened(result: JsonElement): OpenedSession {
        val o = result as? JsonObject ?: throw HermesWebException("Réponse de session invalide")
        val sid = o.str("session_id") ?: throw HermesWebException("session_id manquant")
        val generation = o.long("execution_generation") ?: (o["info"] as? JsonObject)?.long("execution_generation")
        val prompts = (o["prompts"] as? JsonArray).orEmpty().mapNotNull { p ->
            val po = p as? JsonObject ?: return@mapNotNull null
            canonicalPrompt(po["kind"]?.let { (it as? JsonPrimitive)?.contentOrNull } + ".request", sid, po, po.long("execution_generation") ?: generation)
        }
        return OpenedSession(
            sessionId = sid,
            storedId = o.str("stored_session_id") ?: sid,
            messages = transcript(o["display_messages"] as? JsonArray ?: o["messages"] as? JsonArray),
            running = (o["running"] as? JsonPrimitive)?.booleanOrNull == true,
            executionGeneration = generation,
            prompts = prompts,
        )
    }

    /**
     * Téléverse un fichier pour le prochain tour.
     * - image : `image.attach_bytes` (base64) ;
     * - autre fichier (legacy) : `file.attach` (data URL) → référence `@file:` à insérer dans le texte.
     */
    suspend fun attach(sessionId: String, name: String, mime: String, bytes: ByteArray): StagedAttachment {
        client.ensureConnected()
        val b64 = java.util.Base64.getEncoder().encodeToString(bytes)
        if (mime.startsWith("image/")) {
            val res = call("image.attach_bytes", buildJsonObject {
                put("session_id", sessionId); put("content_base64", b64); put("filename", name)
            }, timeoutMs = 120_000) as? JsonObject ?: throw HermesWebException("Réponse image.attach_bytes invalide")
            if ((res["attached"] as? JsonPrimitive)?.booleanOrNull == false) {
                throw HermesWebException(res.str("message") ?: "Image refusée par le serveur")
            }
            return StagedAttachment(refText = null, canonicalPath = res.str("path"), mime = res.str("mime") ?: mime)
        }
        if (canonical) {
            throw HermesWebException("Ce serveur (contrat canonical) n'accepte que les images en pièce jointe.")
        }
        val res = call("file.attach", buildJsonObject {
            put("session_id", sessionId); put("data_url", "data:$mime;base64,$b64"); put("name", name)
        }, timeoutMs = 120_000) as? JsonObject ?: throw HermesWebException("Réponse file.attach invalide")
        if ((res["attached"] as? JsonPrimitive)?.booleanOrNull == false) throw HermesWebException("Fichier refusé par le serveur")
        return StagedAttachment(refText = res.str("ref_text") ?: res.str("ref_path"), canonicalPath = null, mime = mime)
    }

    /**
     * Soumet un tour utilisateur. [submissionId] doit être créé AVANT l'envoi et réutilisé
     * tel quel en cas de réponse perdue (idempotence côté canonical).
     */
    suspend fun submit(sessionId: String, text: String, submissionId: String, staged: List<StagedAttachment>): JsonObject? {
        client.ensureConnected()
        val refs = staged.mapNotNull { it.refText }
        val fullText = (listOf(text) + refs).filter { it.isNotBlank() }.joinToString("\n")
        val params = if (canonical) buildJsonObject {
            put("session_id", sessionId)
            put("text", fullText)
            put("submission_id", submissionId)
            val atts = staged.filter { it.canonicalPath != null }
            if (atts.isNotEmpty()) put("attachments", buildJsonArray {
                atts.forEach { a -> add(buildJsonObject { put("path", a.canonicalPath!!); put("mime", a.mime ?: "image/png") }) }
            })
        } else buildJsonObject { put("session_id", sessionId); put("text", fullText) }
        return call("prompt.submit", params) as? JsonObject
    }

    suspend fun interrupt(sessionId: String, generation: Long?) {
        val params = if (canonical) {
            if (generation == null) throw HermesWebException("Identité d'exécution inconnue : reconnectez-vous avant d'arrêter.")
            buildJsonObject { put("session_id", sessionId); put("execution_generation", generation) }
        } else buildJsonObject { put("session_id", sessionId) }
        call("session.interrupt", params, timeoutMs = 30_000)
    }

    /** Renommer (contrat legacy uniquement). */
    suspend fun rename(sessionId: String, title: String) {
        client.ensureConnected()
        if (canonical) throw HermesWebException("Renommage non pris en charge par ce serveur.")
        call("session.title", buildJsonObject { put("session_id", sessionId); put("title", title) })
    }

    /** Supprimer une session stockée (contrat legacy uniquement ; refusé si elle est active). */
    suspend fun delete(sessionId: String) {
        client.ensureConnected()
        if (canonical) throw HermesWebException("Suppression non prise en charge par ce serveur.")
        call("session.delete", buildJsonObject { put("session_id", sessionId) })
    }

    /** Réponse à une approbation ou clarification. [answers] : qid → réponse. */
    suspend fun answer(prompt: InteractivePrompt, choice: String?, answers: Map<String, String>) {
        if (prompt.rpcId != null) {
            when (prompt.kind) {
                InteractivePrompt.Kind.APPROVAL -> client.respond(prompt.rpcId, buildJsonObject { put("choice", choice ?: "deny") })
                InteractivePrompt.Kind.CLARIFY -> client.respond(prompt.rpcId, buildJsonObject {
                    put("answers", buildJsonObject { answers.forEach { (k, v) -> put(k, v) } })
                    put("outcome", "submitted")
                })
            }
            return
        }
        val gen = prompt.executionGeneration ?: throw HermesWebException("Demande périmée : reconnectez-vous avant de répondre.")
        when (prompt.kind) {
            InteractivePrompt.Kind.APPROVAL -> call("approval.respond", buildJsonObject {
                put("session_id", prompt.sessionId); put("execution_generation", gen); put("prompt_id", prompt.key); put("choice", choice ?: "deny")
            }, timeoutMs = 300_000)
            InteractivePrompt.Kind.CLARIFY -> call("clarify.respond", buildJsonObject {
                put("session_id", prompt.sessionId); put("execution_generation", gen); put("prompt_id", prompt.key)
                put("answer", answers.values.firstOrNull().orEmpty())
            }, timeoutMs = 300_000)
        }
    }

    /** Requêtes serveur→client du contrat legacy que l'appli sait afficher ; null sinon. */
    fun legacyPrompt(req: ServerRequest): InteractivePrompt? {
        val p = req.params
        val sid = p.str("session_id").orEmpty()
        return when (req.method) {
            "approval" -> InteractivePrompt(
                key = req.id, kind = InteractivePrompt.Kind.APPROVAL, sessionId = sid,
                command = p.str("command"), description = p.str("description"),
                choices = (p["choices"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
                    ?.takeIf { it.isNotEmpty() } ?: listOf("once", "deny"),
                rpcId = req.id,
            )
            "clarify" -> InteractivePrompt(
                key = req.id, kind = InteractivePrompt.Kind.CLARIFY, sessionId = sid, rpcId = req.id,
                questions = (p["questions"] as? JsonArray).orEmpty().mapNotNull { q ->
                    val qo = q as? JsonObject ?: return@mapNotNull null
                    InteractivePrompt.Question(
                        qid = qo.str("qid") ?: return@mapNotNull null,
                        question = qo.str("question").orEmpty(),
                        choices = (qo["choices"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.orEmpty(),
                        multiSelect = (qo["multi_select"] as? JsonPrimitive)?.booleanOrNull == true,
                    )
                },
            )
            else -> null
        }
    }

    /** Événements `approval.request` / `clarify.request` du contrat canonical. */
    fun canonicalPrompt(type: String, sessionId: String, payload: JsonObject, generation: Long?): InteractivePrompt? {
        val id = payload.str("prompt_id") ?: return null
        val choices = (payload["choices"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.orEmpty()
        return when (type) {
            "approval.request" -> InteractivePrompt(
                key = id, kind = InteractivePrompt.Kind.APPROVAL, sessionId = sessionId,
                command = payload.str("command"), description = payload.str("description"),
                choices = choices.ifEmpty { listOf("once", "deny") }, executionGeneration = generation,
            )
            "clarify.request" -> InteractivePrompt(
                key = id, kind = InteractivePrompt.Kind.CLARIFY, sessionId = sessionId, executionGeneration = generation,
                questions = listOf(InteractivePrompt.Question("answer", payload.str("question").orEmpty(), choices,
                    (payload["multi_select"] as? JsonPrimitive)?.booleanOrNull == true)),
            )
            else -> null
        }
    }

    companion object {
        private val AGENT_NAME = Regex("^[A-Za-z0-9_][A-Za-z0-9_.-]{0,63}$")
        /** Nom de compétence, d'outil ou de serveur MCP placé dans un chemin d'URL : ni « / » ni « .. ». */
        private val CAPABILITY_NAME = Regex("^[A-Za-z0-9_@:][A-Za-z0-9_.:@+-]{0,127}$")
        fun transcript(arr: JsonArray?): List<ChatMessage> = arr.orEmpty().mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            val role = when (o.str("role")) { "user" -> Role.USER; "assistant" -> Role.ASSISTANT; else -> return@mapNotNull null }
            if (o.str("display_kind") == "hidden") return@mapNotNull null
            val text = o.str("text") ?: contentText(o["content"])
            if (text.isBlank()) return@mapNotNull null
            ChatMessage(
                role = role, content = text, reasoning = o.str("reasoning").orEmpty(),
                timestamp = o.num("timestamp")?.let { if (it < 1e12) (it * 1000).toLong() else it.toLong() } ?: System.currentTimeMillis(),
            )
        }

        fun contentText(c: JsonElement?): String = when (c) {
            is JsonPrimitive -> c.contentOrNull.orEmpty()
            is JsonArray -> c.mapNotNull { p -> (p as? JsonObject)?.let { it.str("text") } }.joinToString("\n")
            else -> ""
        }

        fun JsonObject.str(k: String): String? = (this[k] as? JsonPrimitive)?.contentOrNull
        fun JsonObject.long(k: String): Long? = (this[k] as? JsonPrimitive)?.longOrNull
        fun JsonObject.num(k: String): Double? = (this[k] as? JsonPrimitive)?.doubleOrNull
    }
}
