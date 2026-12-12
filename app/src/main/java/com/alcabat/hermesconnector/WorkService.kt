package com.alcabat.hermesconnector

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.content.ContextCompat
import com.alcabat.hermesconnector.util.Notifier

/**
 * Service au premier plan actif seulement pendant qu'un tour de l'agent est en cours (ou qu'une
 * autorisation est attendue) : Android garde alors le processus et le réseau quand le téléphone
 * est verrouillé, ce qui permet de recevoir la réponse et de notifier.
 */
class WorkService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val n = Notifier.work(this, intent?.getStringExtra(EXTRA_AGENT) ?: "Hermes")
        if (Build.VERSION.SDK_INT >= 29) startForeground(Notifier.ID_WORK, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        else startForeground(Notifier.ID_WORK, n)
        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        stopSelf()
    }

    companion object {
        private const val EXTRA_AGENT = "agent"

        /** À appeler pendant que l'appli est à l'écran (Android interdit de démarrer depuis l'arrière-plan). */
        fun start(ctx: Context, agent: String) {
            runCatching {
                ContextCompat.startForegroundService(ctx, Intent(ctx, WorkService::class.java).putExtra(EXTRA_AGENT, agent))
            }
        }

        fun stop(ctx: Context) {
            runCatching { ctx.stopService(Intent(ctx, WorkService::class.java)) }
        }
    }
}
