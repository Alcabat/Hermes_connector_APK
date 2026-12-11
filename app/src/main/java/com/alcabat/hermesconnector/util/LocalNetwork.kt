package com.alcabat.hermesconnector.util

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.alcabat.hermesconnector.data.Profile
import java.net.URI

/**
 * Android 17 (API 37) : les applications qui ciblent l'API 37 doivent obtenir la permission
 * d'exécution ACCESS_LOCAL_NETWORK pour joindre une adresse du réseau local ; sans elle, les
 * connexions TCP expirent (« Failed to connect … after 15000ms »).
 */
object LocalNetwork {
    const val PERMISSION = "android.permission.ACCESS_LOCAL_NETWORK"

    fun required(): Boolean = Build.VERSION.SDK_INT >= 37

    fun granted(context: Context): Boolean =
        !required() || ContextCompat.checkSelfPermission(context, PERMISSION) == PackageManager.PERMISSION_GRANTED

    /** Vrai si l'hôte du profil est (probablement) sur le réseau local. */
    fun isLocal(profile: Profile): Boolean {
        val raw = profile.baseUrl.trim().let { if ("://" in it) it else "http://$it" }
        val host = runCatching { URI(raw).host }.getOrNull()?.lowercase()?.trim('[', ']') ?: return false
        if (host.endsWith(".local") || host.endsWith(".lan") || host.endsWith(".home") || host.endsWith(".internal") || '.' !in host && ':' !in host) return true
        if (host.startsWith("fe80:") || host.startsWith("fc") || host.startsWith("fd")) return true
        val parts = host.split('.').mapNotNull { it.toIntOrNull() }
        if (parts.size != 4) return false
        val (a, b) = parts[0] to parts[1]
        // 100.64.0.0/10 (CGNAT, utilisé par Tailscale) figure dans la liste « réseau local » d'Android 17.
        // La doc exclut le trafic VPN, mais sans garantie : on demande la permission par précaution.
        return a == 10 || (a == 172 && b in 16..31) || (a == 192 && b == 168) || (a == 169 && b == 254) ||
            (a == 100 && b in 64..127)
    }

    /** La permission doit être demandée avant de contacter ce profil. */
    fun needsPermission(context: Context, profile: Profile): Boolean =
        required() && !granted(context) && isLocal(profile)
}
