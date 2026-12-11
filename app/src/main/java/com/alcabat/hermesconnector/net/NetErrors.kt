package com.alcabat.hermesconnector.net

import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

/** Traduit une erreur réseau en diagnostic exploitable (cause précise + piste de correction). */
object NetErrors {
    fun describe(e: Throwable): String {
        val chain = generateSequence(e) { it.cause }.toList()
        val text = chain.joinToString(" | ") { (it.message ?: "") + " " + it.javaClass.simpleName }
        val target = Regex("to /?([^\\s]+?)(?: \\(port (\\d+)\\)|:(\\d+))").find(e.message.orEmpty())
            ?.let { m -> m.groupValues[1] + ":" + (m.groupValues[2].ifEmpty { m.groupValues[3] }) }
        val where = target?.let { " ($it)" } ?: ""
        val tailnet = target?.let { t ->
            val h = t.substringBeforeLast(':')
            val p = h.split('.').mapNotNull { it.toIntOrNull() }
            p.size == 4 && p[0] == 100 && p[1] in 64..127
        } == true || text.contains(".ts.net")
        val tsHint = if (tailnet) " Adresse Tailscale : vérifiez que l'appli Tailscale est connectée (même tailnet) et que le serveur est en ligne dans la console Tailscale." else ""
        return when {
            text.contains("ECONNREFUSED") || text.contains("Connection refused") ->
                "Connexion refusée$where : la machine répond mais aucun service n'écoute sur ce port pour le réseau. " +
                    "Hermes écoute probablement seulement sur 127.0.0.1 : lancez-le sur 0.0.0.0 (ou l'IP du LAN), et vérifiez le port."
            text.contains("EPERM") || text.contains("Operation not permitted") ->
                "Connexion bloquée par Android$where : autorisez « Appareils à proximité / réseau local » pour l'appli."
            chain.any { it is SocketTimeoutException } || text.contains("after ") && text.contains("ms") || text.contains("ETIMEDOUT") ->
                "Délai dépassé$where : aucune réponse. Causes probables : pare-feu du serveur qui bloque le port, " +
                    "mauvaise IP, ou téléphone sur un autre réseau (Wi-Fi invité, données mobiles, VPN actif)." + tsHint
            chain.any { it is NoRouteToHostException } || text.contains("EHOSTUNREACH") || text.contains("ENETUNREACH") ->
                "Hôte injoignable$where : le téléphone n'a pas de route vers cette adresse (autre réseau ou Wi-Fi coupé ?)." + tsHint
            chain.any { it is UnknownHostException } ->
                if (text.contains(".ts.net")) "Nom Tailscale introuvable : l'appli Tailscale est-elle connectée, avec MagicDNS activé ?"
                else "Nom d'hôte introuvable : vérifiez l'adresse."
            chain.any { it is SSLException } -> "Erreur TLS/HTTPS : ${e.message}. Si le serveur est en HTTP simple, saisissez http://."
            chain.any { it is ConnectException } -> "Connexion impossible$where : ${chain.last().message ?: e.message}"
            else -> e.message ?: e.javaClass.simpleName
        }
    }
}
