package com.alcabat.hermesconnector

import android.app.Application
import com.alcabat.hermesconnector.data.ConversationRepository
import com.alcabat.hermesconnector.data.ProfileRepository
import com.alcabat.hermesconnector.net.HermesClient
import com.alcabat.hermesconnector.vpn.WireGuardManager

class HermesApp : Application() {
    lateinit var profiles: ProfileRepository
        private set
    lateinit var conversations: ConversationRepository
        private set
    lateinit var wireGuard: WireGuardManager
        private set
    lateinit var settings: com.alcabat.hermesconnector.data.AppSettingsRepository
        private set
    val client: HermesClient by lazy { HermesClient() }

    /** Vrai quand l'appli est à l'écran (sinon : arrière-plan ou téléphone verrouillé → notifications). */
    @Volatile var foreground = false

    override fun attachBaseContext(base: android.content.Context) {
        super.attachBaseContext(base)
        // Avant les ContentProvider (WorkManager…) : capture aussi les plantages au démarrage.
        CrashReporter.install(this)
    }

    override fun onCreate() {
        super.onCreate()
        if (CrashReporter.isCrashProcess()) return
        profiles = ProfileRepository(this)
        conversations = ConversationRepository(this)
        wireGuard = WireGuardManager(this)
        settings = com.alcabat.hermesconnector.data.AppSettingsRepository(this)
        com.alcabat.hermesconnector.util.Notifier.init(this)
        com.alcabat.hermesconnector.net.TrustStore.init(this)
        cleanCache()
    }

    /**
     * Fichiers temporaires laissés dans le cache (copies partagées avec d'autres applis, vocaux
     * interrompus) : supprimés après un jour, en tâche de fond, pour que l'appli reste légère.
     */
    private fun cleanCache() = Thread {
        val limit = System.currentTimeMillis() - 24 * 3_600_000L
        runCatching {
            java.io.File(cacheDir, "shared").listFiles()?.forEach { if (it.lastModified() < limit) it.delete() }
            cacheDir.listFiles { f -> f.name.startsWith("voice-") }?.forEach { if (it.lastModified() < limit) it.delete() }
        }
    }.apply { priority = Thread.MIN_PRIORITY; isDaemon = true }.start()
}
