package com.alcabat.hermesconnector.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.Json

class ProfileRepository(context: Context) {
    private val prefs = context.getSharedPreferences("profiles", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private val _profiles = MutableStateFlow(load())
    val profiles: StateFlow<List<Profile>> = _profiles.asStateFlow()

    private val _activeId = MutableStateFlow(prefs.getString("active", null) ?: _profiles.value.firstOrNull()?.id)
    val activeId: StateFlow<String?> = _activeId.asStateFlow()

    private fun load(): List<Profile> {
        val raw = prefs.getString("list", null) ?: return emptyList()
        return try {
            // Profils créés avant l'ajout du type de serveur : c'étaient des profils API OpenAI.
            val migrated = kotlinx.serialization.json.JsonArray(
                (json.parseToJsonElement(raw) as kotlinx.serialization.json.JsonArray).map { e ->
                    val o = e as kotlinx.serialization.json.JsonObject
                    if ("serverType" in o) o else kotlinx.serialization.json.JsonObject(o + ("serverType" to kotlinx.serialization.json.JsonPrimitive("OPENAI")))
                }
            )
            json.decodeFromJsonElement<List<Profile>>(migrated).map {
                it.copy(
                    apiKey = SecretBox.decrypt(it.apiKey), password = SecretBox.decrypt(it.password), wireGuardConfig = SecretBox.decrypt(it.wireGuardConfig),
                    // Raccourcis d'exemple de la 1.4.0 (4 tuiles) → nouveaux exemples (3 lignes).
                    suggestions = if (it.suggestions.size == 4 && it.suggestions[0].label.startsWith("📅")) Suggestion.defaults else it.suggestions,
                )
            }
        } catch (e: Exception) {
            emptyList()
        }
    }

    private fun persist(list: List<Profile>) {
        val stored = list.map {
            it.copy(apiKey = SecretBox.encrypt(it.apiKey), password = SecretBox.encrypt(it.password), wireGuardConfig = SecretBox.encrypt(it.wireGuardConfig))
        }
        prefs.edit().putString("list", json.encodeToString(stored)).apply()
        _profiles.value = list
    }

    fun get(id: String?): Profile? = _profiles.value.firstOrNull { it.id == id }

    fun upsert(profile: Profile) {
        val list = _profiles.value.toMutableList()
        val idx = list.indexOfFirst { it.id == profile.id }
        if (idx >= 0) list[idx] = profile else list.add(profile)
        persist(list)
        if (_activeId.value == null) setActive(profile.id)
    }

    fun delete(id: String) {
        persist(_profiles.value.filterNot { it.id == id })
        if (_activeId.value == id) setActive(_profiles.value.firstOrNull()?.id)
    }

    fun setActive(id: String?) {
        prefs.edit().putString("active", id).apply()
        _activeId.value = id
    }
}
