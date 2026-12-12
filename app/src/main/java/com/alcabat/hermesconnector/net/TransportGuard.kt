package com.alcabat.hermesconnector.net

import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.Response
import java.io.IOException
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress

/**
 * Garde réseau appliquée à chaque requête (y compris l'ouverture du WebSocket et chaque étape
 * d'une redirection) :
 * - **même origine** : aucune requête ne part vers un autre schéma / hôte / port que celui du
 *   profil. Une redirection (307/308 conserve le corps) ne peut donc pas envoyer le mot de passe,
 *   les cookies ou le contenu d'une conversation ailleurs, ni passer de HTTPS à HTTP ;
 * - **pas de HTTP en clair vers Internet** : en HTTP, l'adresse réellement jointe doit être locale
 *   (LAN, boucle locale, tailnet 100.64/10, IPv6 ULA) — sauf à travers le tunnel WireGuard ou
 *   Tailscale du profil, déjà chiffré.
 */
class TransportGuard(private val origin: HttpUrl?, private val tunneled: Boolean) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val url = chain.request().url
        if (origin != null && (url.scheme != origin.scheme || url.host != origin.host || url.port != origin.port)) {
            throw IOException("Requête vers un autre serveur (${url.host}) refusée : redirection suspecte.")
        }
        if (!url.isHttps && !tunneled) {
            val addr = chain.connection()?.route()?.socketAddress?.address
            if (addr != null && !isPrivate(addr)) {
                throw IOException("HTTP non chiffré vers une adresse Internet refusé : utilisez HTTPS, Tailscale ou WireGuard.")
            }
        }
        return chain.proceed(chain.request())
    }

    companion object {
        fun isPrivate(a: InetAddress): Boolean {
            if (a.isLoopbackAddress || a.isSiteLocalAddress || a.isLinkLocalAddress || a.isAnyLocalAddress) return true
            val b = a.address
            return when (a) {
                is Inet4Address -> (b[0].toInt() and 0xff) == 100 && (b[1].toInt() and 0xc0) == 64 // 100.64.0.0/10
                is Inet6Address -> (b[0].toInt() and 0xfe) == 0xfc // fc00::/7
                else -> false
            }
        }
    }
}
