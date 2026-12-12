package com.alcabat.hermesconnector.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

/**
 * Stocke chaque conversation dans un fichier JSON du stockage privé de l'application.
 * Les fichiers ne sont lus qu'une fois : ensuite la liste vient de la mémoire (avant, chaque
 * réponse relisait et redécodait toutes les conversations).
 */
class ConversationRepository(context: Context) {
    private val dir = File(context.filesDir, "conversations").apply { mkdirs() }
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val lock = Mutex()
    private var cache: MutableMap<String, Conversation>? = null

    private fun loaded(): MutableMap<String, Conversation> = cache ?: dir.listFiles { f -> f.extension == "json" }.orEmpty()
        .mapNotNull { f -> runCatching { json.decodeFromString<Conversation>(f.readText()) }.getOrNull() }
        .associateByTo(mutableMapOf()) { it.id }
        .also { cache = it }

    suspend fun list(profileId: String): List<Conversation> = withContext(Dispatchers.IO) {
        lock.withLock { loaded().values.filter { it.profileId == profileId }.sortedByDescending { it.updatedAt } }
    }

    suspend fun save(conversation: Conversation) = withContext(Dispatchers.IO) {
        lock.withLock {
            File(dir, "${conversation.id}.json").writeText(json.encodeToString(conversation))
            loaded()[conversation.id] = conversation
        }
    }

    suspend fun delete(id: String) = withContext(Dispatchers.IO) {
        lock.withLock {
            File(dir, "$id.json").delete()
            loaded().remove(id)
        }
    }

    suspend fun deleteForProfile(profileId: String) {
        list(profileId).forEach { delete(it.id) }
    }
}
