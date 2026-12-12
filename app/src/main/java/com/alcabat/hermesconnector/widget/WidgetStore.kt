package com.alcabat.hermesconnector.widget

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

/** Conversation récente affichée par le widget (copie légère, sans messages). */
@Serializable
data class WConv(
    val profileId: String,
    val key: String,
    val id: String,
    val title: String,
    val updatedAt: Long,
    val remote: Boolean,
    val serverSessionId: String? = null,
)

/** Consommation mise en cache pour le widget de statistiques. */
@Serializable
data class WStats(
    val tokens: Long,
    val cost: Double? = null,
    val sessions: Int? = null,
    val apiCalls: Int? = null,
    val days: Int,
    val at: Long,
)

/**
 * Ce que l'appli publie pour les widgets : noms des agents, conversations récentes par agent,
 * état des tours (running / waiting / done) et statistiques. Rien d'autre (ni messages, ni
 * identifiants) ne quitte l'appli.
 */
@Serializable
data class WidgetSnapshot(
    val names: Map<String, String> = emptyMap(),
    val recents: Map<String, List<WConv>> = emptyMap(),
    val status: Map<String, String> = emptyMap(),
    val stats: Map<String, WStats> = emptyMap(),
    /** Dernier échec de lecture des stats (clé [WidgetStore.statsKey]) ; effacé au prochain succès. */
    val statsError: Map<String, String> = emptyMap(),
)

/** Réglages d'un widget posé sur l'écran d'accueil. */
@Serializable
data class WidgetConfig(
    /** Agent (profil local) ; null = agent actif, ALL = tous les agents. */
    val profileId: String? = null,
    val days: Int = 30,
    val note: String = "",
    val noteTitle: String = "",
    val noteColor: Int = 0,
    val noteSize: Int = 1,
)

object WidgetStore {
    const val ALL = "*"
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val lock = Any()

    /** Incrémenté à chaque changement : les widgets ouverts relisent config et instantané. */
    val changes = kotlinx.coroutines.flow.MutableStateFlow(0L)
    fun touch() { changes.value = changes.value + 1 }

    private fun snapFile(ctx: Context) = File(ctx.filesDir, "widget-snapshot.json")
    private fun confFile(ctx: Context) = File(ctx.filesDir, "widget-config.json")

    fun snapshot(ctx: Context): WidgetSnapshot = synchronized(lock) {
        runCatching { json.decodeFromString<WidgetSnapshot>(snapFile(ctx).readText()) }.getOrDefault(WidgetSnapshot())
    }

    /** Applique [f] ; renvoie vrai si le contenu a changé (les widgets sont alors à redessiner). */
    fun update(ctx: Context, f: (WidgetSnapshot) -> WidgetSnapshot): Boolean = synchronized(lock) {
        val old = snapshot(ctx)
        val new = f(old)
        if (new == old) return false
        val tmp = File(ctx.filesDir, "widget-snapshot.tmp")
        tmp.writeText(json.encodeToString(new))
        tmp.renameTo(snapFile(ctx))
        touch()
        true
    }

    private fun configs(ctx: Context): Map<Int, WidgetConfig> =
        runCatching { json.decodeFromString<Map<Int, WidgetConfig>>(confFile(ctx).readText()) }.getOrDefault(emptyMap())

    fun config(ctx: Context, widgetId: Int): WidgetConfig = synchronized(lock) { configs(ctx)[widgetId] ?: WidgetConfig() }

    fun setConfig(ctx: Context, widgetId: Int, c: WidgetConfig) = synchronized(lock) {
        confFile(ctx).writeText(json.encodeToString(configs(ctx) + (widgetId to c)))
        touch()
    }

    fun removeConfigs(ctx: Context, ids: IntArray) = synchronized(lock) {
        confFile(ctx).writeText(json.encodeToString(configs(ctx) - ids.toSet()))
    }

    fun statsKey(profileId: String, days: Int) = "$profileId|$days"
}
