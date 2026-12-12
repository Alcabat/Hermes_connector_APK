package com.alcabat.hermesconnector.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class ThemeMode { AUTO, LIGHT, DARK }

/** Préférences de l'appli (affichage, saisie, appel), propres à ce téléphone. */
data class AppSettings(
    val theme: ThemeMode = ThemeMode.AUTO,
    /** Échelle de toute l'interface (marges, icônes, texte). */
    val uiScale: Float = 1f,
    /** Échelle du texte seul, en plus de celle du téléphone. */
    val textScale: Float = 1f,
    val showTimestamps: Boolean = true,
    /** Entrée envoie le message (Maj+Entrée sur un clavier physique pour aller à la ligne). */
    val enterToSend: Boolean = false,
    /** Un appel vocal démarre sur le haut-parleur (sinon l'écouteur). */
    val callSpeaker: Boolean = true,
    /** Bloque captures et enregistrements d'écran, et masque l'aperçu dans les applis récentes. */
    val blockScreenshots: Boolean = false,
    /** Notifications sans le texte des messages, pour tous les agents. */
    val hideNotificationContent: Boolean = false,
)

class AppSettingsRepository(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val _settings = MutableStateFlow(load())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    private fun load() = AppSettings(
        theme = runCatching { ThemeMode.valueOf(prefs.getString("theme", null) ?: "AUTO") }.getOrDefault(ThemeMode.AUTO),
        uiScale = prefs.getFloat("ui_scale", 1f).coerceIn(0.8f, 1.4f),
        textScale = prefs.getFloat("text_scale", 1f).coerceIn(0.8f, 1.5f),
        showTimestamps = prefs.getBoolean("timestamps", true),
        enterToSend = prefs.getBoolean("enter_send", false),
        callSpeaker = prefs.getBoolean("call_speaker", true),
        blockScreenshots = prefs.getBoolean("block_screenshots", false),
        hideNotificationContent = prefs.getBoolean("hide_notif_content", false),
    )

    fun update(f: (AppSettings) -> AppSettings) {
        val s = f(_settings.value)
        _settings.value = s
        prefs.edit()
            .putString("theme", s.theme.name)
            .putFloat("ui_scale", s.uiScale)
            .putFloat("text_scale", s.textScale)
            .putBoolean("timestamps", s.showTimestamps)
            .putBoolean("enter_send", s.enterToSend)
            .putBoolean("call_speaker", s.callSpeaker)
            .putBoolean("block_screenshots", s.blockScreenshots)
            .putBoolean("hide_notif_content", s.hideNotificationContent)
            .apply()
    }
}
