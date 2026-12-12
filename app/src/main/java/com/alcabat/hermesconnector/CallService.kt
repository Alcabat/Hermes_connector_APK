package com.alcabat.hermesconnector

import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.content.ContextCompat
import com.alcabat.hermesconnector.util.Notifier
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * Service au premier plan pendant un appel vocal : Android garde alors l'accès au micro quand
 * l'écran s'éteint (téléphone à l'oreille) ou que l'on passe à une autre appli.
 * La notification permet de raccrocher.
 */
class CallService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_HANGUP) {
            _hangups.tryEmit(Unit)
            stopSelf()
            return START_NOT_STICKY
        }
        val hangup = PendingIntent.getService(
            this, 1, Intent(this, CallService::class.java).setAction(ACTION_HANGUP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val n = Notifier.call(this, intent?.getStringExtra(EXTRA_AGENT) ?: "Hermes", hangup)
        try {
            if (Build.VERSION.SDK_INT >= 30) {
                startForeground(Notifier.ID_CALL, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE or ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
            } else startForeground(Notifier.ID_CALL, n)
        } catch (e: Exception) {
            stopSelf()
        }
        return START_NOT_STICKY
    }

    companion object {
        private const val EXTRA_AGENT = "agent"
        private const val ACTION_HANGUP = "hangup"
        private val _hangups = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
        /** « Raccrocher » touché dans la notification. */
        val hangups = _hangups.asSharedFlow()

        /** À appeler pendant que l'appli est à l'écran (Android l'exige pour le micro). */
        fun start(ctx: Context, agent: String) {
            runCatching { ContextCompat.startForegroundService(ctx, Intent(ctx, CallService::class.java).putExtra(EXTRA_AGENT, agent)) }
        }

        fun stop(ctx: Context) {
            runCatching { ctx.stopService(Intent(ctx, CallService::class.java)) }
        }
    }
}
