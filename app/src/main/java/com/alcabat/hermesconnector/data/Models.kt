package com.alcabat.hermesconnector.data

import kotlinx.serialization.Serializable
import java.util.UUID

@Serializable
enum class ConnectionMode { DIRECT, WIREGUARD }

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
    val baseUrl: String = "http://192.168.1.10:8642",
    val apiKey: String = "",
    val hermesProfile: String = "",
    val model: String = "hermes-agent",
    val systemPrompt: String = "",
    val serverSession: Boolean = false,
    val showReasoning: Boolean = false,
    val connectionMode: ConnectionMode = ConnectionMode.DIRECT,
    val wireGuardConfig: String = "",
) {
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
)

@Serializable
data class Conversation(
    val id: String = UUID.randomUUID().toString(),
    val profileId: String,
    val title: String = "Nouvelle conversation",
    val messages: List<ChatMessage> = emptyList(),
    /** Identifiant de session renvoyé par Hermes (en-tête X-Hermes-Session-Id). */
    val serverSessionId: String? = null,
    val updatedAt: Long = System.currentTimeMillis(),
)
