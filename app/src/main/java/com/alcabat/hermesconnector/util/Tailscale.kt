package com.alcabat.hermesconnector.util

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import com.alcabat.hermesconnector.data.Profile
import java.net.URI

/**
 * Intégration Tailscale : l'appli ne contient pas Tailscale, elle s'appuie sur l'application
 * officielle (com.tailscale.ipn) qui fournit le VPN du tailnet. Ici on vérifie seulement
 * qu'elle est installée et qu'un VPN est actif pour notre appli, et on sait l'ouvrir.
 */
object Tailscale {
    const val PACKAGE = "com.tailscale.ipn"

    fun installed(context: Context): Boolean =
        context.packageManager.getLaunchIntentForPackage(PACKAGE) != null

    /** Un VPN (normalement Tailscale) achemine actuellement le trafic de l'appli. */
    fun vpnActive(context: Context): Boolean {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return false
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
    }

    fun host(profile: Profile): String? {
        val raw = profile.baseUrl.trim().let { if ("://" in it) it else "http://$it" }
        return runCatching { URI(raw).host }.getOrNull()?.lowercase()?.trim('[', ']')
    }

    /** Adresse du tailnet : nom MagicDNS (*.ts.net), IPv4 100.64.0.0/10 ou IPv6 fd7a:115c:a1e0::/48. */
    fun isTailnetHost(host: String?): Boolean {
        if (host == null) return false
        if (host.endsWith(".ts.net")) return true
        if (host.startsWith("fd7a:115c:a1e0:")) return true
        val p = host.split('.').mapNotNull { it.toIntOrNull() }
        return p.size == 4 && p[0] == 100 && p[1] in 64..127
    }

    fun isTailnet(profile: Profile) = isTailnetHost(host(profile))

    /** Ouvre l'appli Tailscale (ou sa fiche Play Store si elle n'est pas installée). */
    fun open(context: Context) {
        val launch = context.packageManager.getLaunchIntentForPackage(PACKAGE)
        val intent = launch ?: Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$PACKAGE"))
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            context.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            context.startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=$PACKAGE"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }
}
