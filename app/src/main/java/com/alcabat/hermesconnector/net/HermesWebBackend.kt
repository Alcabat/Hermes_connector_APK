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
import java.util.UUID

data class RemoteSession(val id: String, val title: String, val preview: String, val startedAt: Long, val messageCount: Int)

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
 * Aucun champ non déclaré n'est envoyé ; aucun sélecteur de profil n'est transmis (profil imposé
 * côté serveur), ni modèle / outils / clés.
 */
class HermesWebBackend(val client: HermesWebClient) {
    private val canonical get() = client.isCanonical

    suspend fun listSessions(limit: Int = 50): List<RemoteSession> {
        client.ensureConnected()
        val params = if (canonical) buildJsonObject { put("scope", "stored"); put("limit", limit) }
        else buildJsonObject { put("limit", limit) }
        val res = client.request("session.list", params) as? JsonObject ?: return emptyList()
        val rows = res["sessions"] as? JsonArray ?: return emptyList()
        return rows.mapNotNull { r ->
            val o = r as? JsonObject ?: return@mapNotNull null
            val id = o.str("session_id") ?: o.str("id") ?: return@mapNotNull null
            RemoteSession(
                id = id,
                title = o.str("title")?.takeIf { it.isNotBlank() } ?: o.str("root_title") ?: o.str("preview")?.take(48) ?: "Conversation",
                preview = o.str("preview").orEmpty(),
                startedAt = o.num("started_at")?.let { if (it < 1e12) (it * 1000).toLong() else it.toLong() } ?: 0L,
                messageCount = o.num("message_count")?.toInt() ?: 0,
            )
        }
    }

    suspend fun create(): OpenedSession {
        client.ensureConnected()
        val params = if (canonical) buildJsonObject {
            put("request_id", UUID.randomUUID().toString())
            put("source", "gui")
        } else JsonObject(emptyMap())
        return opened(client.request("session.create", params))
    }

    suspend fun resume(sessionId: String): OpenedSession {
        client.ensureConnected()
        val params = if (canonical) buildJsonObject { put("session_id", sessionId); put("omit_messages", false) }
        else buildJsonObject { put("session_id", sessionId) }
        return opened(client.request("session.resume", params, timeoutMs = 60_000))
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
            val res = client.request("image.attach_bytes", buildJsonObject {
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
        val res = client.request("file.attach", buildJsonObject {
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
        return client.request("prompt.submit", params) as? JsonObject
    }

    suspend fun interrupt(sessionId: String, generation: Long?) {
        val params = if (canonical) {
            if (generation == null) throw HermesWebException("Identité d'exécution inconnue : reconnectez-vous avant d'arrêter.")
            buildJsonObject { put("session_id", sessionId); put("execution_generation", generation) }
        } else buildJsonObject { put("session_id", sessionId) }
        client.request("session.interrupt", params, timeoutMs = 30_000)
    }

    /** Renommer (contrat legacy uniquement). */
    suspend fun rename(sessionId: String, title: String) {
        client.ensureConnected()
        if (canonical) throw HermesWebException("Renommage non pris en charge par ce serveur.")
        client.request("session.title", buildJsonObject { put("session_id", sessionId); put("title", title) })
    }

    /** Supprimer une session stockée (contrat legacy uniquement ; refusé si elle est active). */
    suspend fun delete(sessionId: String) {
        client.ensureConnected()
        if (canonical) throw HermesWebException("Suppression non prise en charge par ce serveur.")
        client.request("session.delete", buildJsonObject { put("session_id", sessionId) })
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
            InteractivePrompt.Kind.APPROVAL -> client.request("approval.respond", buildJsonObject {
                put("session_id", prompt.sessionId); put("execution_generation", gen); put("prompt_id", prompt.key); put("choice", choice ?: "deny")
            }, timeoutMs = 300_000)
            InteractivePrompt.Kind.CLARIFY -> client.request("clarify.respond", buildJsonObject {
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
