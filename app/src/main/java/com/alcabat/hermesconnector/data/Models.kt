package com.alcabat.hermesconnector.data

import kotlinx.serialization.Serializable
import java.util.UUID

/**
 * - [DIRECT] : réseau local (Wi-Fi de la maison) ou Internet.
 * - [WIREGUARD] : tunnel WireGuard intégré à l'appli (fichier .conf).
 * - [TAILSCALE] : passe par l'application Tailscale officielle (tailnet, MagicDNS *.ts.net / 100.x).
 */
@Serializable
enum class ConnectionMode { DIRECT, WIREGUARD, TAILSCALE }

/**
 * - [WEB] : serveur web Hermes (dashboard / `hermes serve`) — login, ticket, WebSocket JSON-RPC.
 *   Sessions, pièces jointes et approbations gérées côté serveur.
 * - [OPENAI] : API server OpenAI-compatible de la gateway (`/v1/chat/completions`, API_SERVER_KEY).
 */
@Serializable
enum class ServerType { WEB, OPENAI }

/**
 * Un profil de connexion vers un serveur Hermes Agent (API server de la gateway).
 *
 * @property baseUrl URL de la gateway, ex. http://192.168.1.20:8642 ou http://10.8.0.1:8642
 * @property hermesProfile profil Hermes secondaire servi par la même gateway
 *   (multiplexage `gateway.multiplex_profiles` → préfixe `/p/<profil>`). Vide = profil par défaut.
 * @property model nom de modèle envoyé à l'API. `hermes-agent` = modèle par défaut de la gateway.
 */
@Serializable
data class Profile(
    val id: String = UUID.randomUUID().toString(),
    val name: String = "",
    val serverType: ServerType = ServerType.WEB,
    val baseUrl: String = "",
    /** Identifiants Hermes (type WEB) : ceux du serveur Hermes, pas du téléphone ni du fournisseur LLM. */
    val username: String = "",
    val password: String = "",
    val apiKey: String = "",
    val hermesProfile: String = "",
    val model: String = "hermes-agent",
    val systemPrompt: String = "",
    val serverSession: Boolean = false,
    val showReasoning: Boolean = false,
    val connectionMode: ConnectionMode = ConnectionMode.DIRECT,
    val wireGuardConfig: String = "",
    /** Raccourcis affichés au début d'une conversation (personnalisables). */
    val suggestions: List<Suggestion> = Suggestion.defaults,
    /** Appel vocal : nombre de caractères d'une réponse lus à voix haute (0 = sans limite). */
    val callMaxChars: Int = 3_000,
    /** Notifications de cet agent sans le texte des messages (réglage local). */
    val hideNotifications: Boolean = false,
) {
    /** HTTP en clair hors tunnel : identifiants et messages lisibles sur le réseau. */
    val cleartext: Boolean get() = connectionMode == ConnectionMode.DIRECT && baseUrl.trim().startsWith("http://", ignoreCase = true)

    /** Identifie le serveur (adresse, identifiant, tunnel) partagé par plusieurs agents. */
    fun serverKey() = listOf(serverType.name, baseUrl.trim().trimEnd('/').lowercase(), username.trim(), connectionMode.name).joinToString("|")

    /** Ce qui change la connexion (une modification des raccourcis ne doit pas la relancer). */
    fun connectionKey() = listOf(id, serverType, baseUrl, username, password, apiKey, hermesProfile, connectionMode, wireGuardConfig).hashCode()

    /** Racine de l'API pour ce profil, sans slash final. */
    fun apiRoot(): String {
        val base = baseUrl.trim().trimEnd('/').removeSuffix("/v1")
        val p = hermesProfile.trim().trim('/')
        return if (p.isEmpty()) base else "$base/p/$p"
    }
}

@Serializable
data class Attachment(
    val name: String,
    val mime: String,
    val size: Long,
    /** Contenu encodé : data URL pour les images, texte brut pour les fichiers texte. */
    val payload: String,
    val isImage: Boolean,
)

@Serializable
enum class Role { USER, ASSISTANT, SYSTEM_INFO }

@Serializable
data class ChatMessage(
    val id: String = UUID.randomUUID().toString(),
    val role: Role,
    val content: String,
    val reasoning: String = "",
    val attachments: List<Attachment> = emptyList(),
    val timestamp: Long = System.currentTimeMillis(),
    val error: Boolean = false,
    /** Outils appelés par l'agent pendant ce tour (affichés comme dans Hermes Desktop). */
    val tools: List<ToolStep> = emptyList(),
)

@Serializable
data class ToolStep(
    val id: String,
    val name: String,
    val detail: String = "",
    val state: ToolState = ToolState.RUNNING,
    val startedAt: Long = System.currentTimeMillis(),
    val durationMs: Long? = null,
)

@Serializable
enum class ToolState { RUNNING, DONE, ERROR }

@Serializable
data class Conversation(
    val id: String = UUID.randomUUID().toString(),
    val profileId: String,
    val title: String = "Nouvelle conversation",
    val messages: List<ChatMessage> = emptyList(),
    /** OPENAI : en-tête X-Hermes-Session-Id. WEB : identifiant de session stockée (reprise). */
    val serverSessionId: String? = null,
    /** WEB : conversation hébergée par le serveur (non sauvegardée localement). */
    val remote: Boolean = false,
    val updatedAt: Long = System.currentTimeMillis(),
)

/** Raccourci de démarrage : [label] affiché, [prompt] envoyé tel quel à l'agent. */
@Serializable
data class Suggestion(val label: String, val prompt: String) {
    companion object {
        const val MAX = 3
        val defaults = listOf(
            Suggestion("Résumer mon agenda", "Résume mon agenda d'aujourd'hui et des 7 prochains jours : rendez-vous, conflits éventuels et ce que je dois préparer."),
            Suggestion("Quels sont mes derniers mails ?", "Quels sont mes derniers e-mails importants ? Résume-les et signale ceux qui attendent une réponse de ma part."),
            Suggestion("Préparer une routine", "Aide-moi à préparer une routine récurrente : pose-moi d'abord les questions utiles (quoi, quand, à quelle fréquence, où m'envoyer le résultat), puis crée-la."),
        )
    }
}
