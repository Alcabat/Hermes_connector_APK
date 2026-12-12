package com.alcabat.hermesconnector.util

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.alcabat.hermesconnector.MainActivity
import com.alcabat.hermesconnector.R

/**
 * Notifications quand l'appli n'est pas à l'écran (arrière-plan ou téléphone verrouillé) :
 * réponse de l'agent, demande d'autorisation / question, et notification discrète du service
 * qui garde la connexion pendant que l'agent travaille.
 * Sur l'écran de verrouillage, seul un texte générique apparaît (contenu masqué).
 */
object Notifier {
    private const val CH_REPLY = "replies"
    private const val CH_APPROVAL = "approvals"
    private const val CH_WORK = "work"
    const val ID_REPLY = 1001
    const val ID_APPROVAL = 1002
    const val ID_WORK = 1003
    const val ID_CALL = 1004
    private const val CH_CALL = "call"

    fun init(ctx: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannels(
            listOf(
                NotificationChannel(CH_REPLY, "Réponses de l'agent", NotificationManager.IMPORTANCE_DEFAULT).apply {
                    description = "Quand Hermes a fini de répondre et que l'appli n'est pas ouverte"
                },
                NotificationChannel(CH_APPROVAL, "Demandes d'autorisation", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "Quand Hermes attend une autorisation ou une réponse de votre part"
                },
                NotificationChannel(CH_CALL, "Appel vocal", NotificationManager.IMPORTANCE_LOW).apply {
                    description = "Pendant un appel vocal avec un agent"
                    setShowBadge(false)
                },
                NotificationChannel(CH_WORK, "Agent au travail", NotificationManager.IMPORTANCE_MIN).apply {
                    description = "Maintient la connexion pendant que Hermes travaille"
                    setShowBadge(false)
                },
            ),
        )
    }

    fun permitted(ctx: Context) = Build.VERSION.SDK_INT < 33 ||
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    private fun openApp(ctx: Context): PendingIntent = PendingIntent.getActivity(
        ctx, 0,
        Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun base(ctx: Context, channel: String, title: String) = NotificationCompat.Builder(ctx, channel)
        .setSmallIcon(R.drawable.ic_stat_hermes)
        .setColor(0xFF0000F2.toInt())
        .setContentTitle(title)
        .setContentIntent(openApp(ctx))
        .setAutoCancel(true)

    private fun post(ctx: Context, id: Int, n: Notification) {
        if (!permitted(ctx)) return
        try {
            NotificationManagerCompat.from(ctx).notify(id, n)
        } catch (_: SecurityException) {
        }
    }

    /** Texte lisible pour une notification : sans balises Markdown ni blocs de code. */
    fun plain(md: String): String = md
        .replace(Regex("```[\\s\\S]*?(```|$)"), " [code] ")
        .replace(Regex("!?\\[([^\\]]*)]\\([^)]*\\)"), "$1")
        .replace(Regex("[*_`#>]+"), "")
        .replace(Regex("\\s+"), " ")
        .trim()

    /** [hidden] : contenu masqué (réglage global ou de l'agent) — seul un texte générique apparaît. */
    fun reply(ctx: Context, agent: String, text: String, error: Boolean, hidden: Boolean = false) {
        val body = if (hidden) "Nouveau message — ouvrez l'appli pour le lire" else plain(text).take(400).ifBlank { "Réponse reçue" }
        val title = if (error) "$agent : erreur" else "$agent a répondu"
        val public = base(ctx, CH_REPLY, title).setContentText("Ouvrez l'appli pour lire la réponse").build()
        val n = base(ctx, CH_REPLY, title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(public)
            .build()
        post(ctx, ID_REPLY, n)
    }

    fun approval(ctx: Context, agent: String, title: String, detail: String?, hidden: Boolean = false) {
        val body = detail?.takeUnless { hidden }?.let { plain(it).take(300) }?.ifBlank { null } ?: "Ouvrez l'appli pour répondre"
        val public = base(ctx, CH_APPROVAL, "$agent attend votre réponse").setContentText("Ouvrez l'appli pour répondre").build()
        val n = base(ctx, CH_APPROVAL, "$agent : $title")
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(public)
            .build()
        post(ctx, ID_APPROVAL, n)
    }

    fun work(ctx: Context, agent: String): Notification =
        NotificationCompat.Builder(ctx, CH_WORK)
            .setSmallIcon(R.drawable.ic_stat_hermes)
            .setColor(0xFF0000F2.toInt())
            .setContentTitle("$agent travaille…")
            .setContentText("Vous serez prévenu de la réponse")
            .setContentIntent(openApp(ctx))
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .build()

    fun call(ctx: Context, agent: String, hangup: PendingIntent): Notification =
        NotificationCompat.Builder(ctx, CH_CALL)
            .setSmallIcon(R.drawable.ic_stat_hermes)
            .setColor(0xFF0000F2.toInt())
            .setContentTitle("Appel avec $agent")
            .setContentText("Touchez pour revenir à la conversation")
            .setContentIntent(openApp(ctx))
            .setOngoing(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setUsesChronometer(true)
            .addAction(0, "Raccrocher", hangup)
            .build()

    fun clear(ctx: Context) {
        NotificationManagerCompat.from(ctx).cancel(ID_REPLY)
        NotificationManagerCompat.from(ctx).cancel(ID_APPROVAL)
    }
}
