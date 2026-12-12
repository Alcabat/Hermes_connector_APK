package com.alcabat.hermesconnector.net

import android.content.Context
import okhttp3.OkHttpClient
import java.io.ByteArrayInputStream
import java.io.File
import java.security.KeyStore
import java.security.MessageDigest
import java.security.cert.CertificateException
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

/**
 * Certificats ajoutés par l'utilisateur (serveur Hermes en HTTPS avec un certificat auto-signé ou
 * une autorité privée). Ils ne valent QUE pour cette appli, en plus des autorités du système ;
 * la vérification du nom d'hôte reste faite. Les certificats « utilisateur » d'Android ne sont
 * pas reconnus (voir network_security_config).
 */
object TrustStore {
    private var dir: File? = null
    @Volatile private var certs: List<X509Certificate> = emptyList()
    @Volatile private var cached: Pair<javax.net.ssl.SSLSocketFactory, X509TrustManager>? = null

    /** Change à chaque ajout / retrait : les connexions sont alors recréées. */
    @Volatile var version = 0L
        private set

    fun init(ctx: Context) {
        dir = File(ctx.filesDir, "trusted-certs").apply { mkdirs() }
        reload()
    }

    fun list(): List<X509Certificate> = certs

    /** Lit un ou plusieurs certificats (PEM ou DER) ; exception si le fichier n'en contient pas. */
    fun parse(bytes: ByteArray): List<X509Certificate> {
        val cf = CertificateFactory.getInstance("X.509")
        val out = runCatching { cf.generateCertificates(ByteArrayInputStream(bytes)).filterIsInstance<X509Certificate>() }.getOrDefault(emptyList())
        if (out.isEmpty()) throw CertificateException("Aucun certificat X.509 lisible dans ce fichier (formats acceptés : .crt, .cer, .pem, .der).")
        return out
    }

    fun add(cert: X509Certificate) {
        val d = dir ?: return
        File(d, fingerprint(cert).replace(":", "") + ".der").writeBytes(cert.encoded)
        reload()
    }

    fun remove(cert: X509Certificate) {
        val d = dir ?: return
        File(d, fingerprint(cert).replace(":", "") + ".der").delete()
        reload()
    }

    private fun reload() {
        val cf = CertificateFactory.getInstance("X.509")
        certs = dir?.listFiles { f -> f.extension == "der" }.orEmpty().mapNotNull { f ->
            runCatching { cf.generateCertificate(f.inputStream().buffered()) as X509Certificate }.getOrNull()
        }.sortedBy { it.subjectX500Principal.name }
        cached = null
        version++
    }

    /** Empreinte SHA-256 (à comparer avec `openssl x509 -noout -fingerprint -sha256 -in cert.pem`). */
    fun fingerprint(c: X509Certificate): String =
        MessageDigest.getInstance("SHA-256").digest(c.encoded).joinToString(":") { "%02X".format(it) }

    /** Ajoute les certificats de l'utilisateur au client (sans effet s'il n'y en a aucun). */
    fun applyTo(b: OkHttpClient.Builder): OkHttpClient.Builder {
        if (certs.isEmpty()) return b
        val (factory, tm) = cached ?: build().also { cached = it }
        return b.sslSocketFactory(factory, tm)
    }

    private fun build(): Pair<javax.net.ssl.SSLSocketFactory, X509TrustManager> {
        fun tmOf(ks: KeyStore?) = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
            .apply { init(ks) }.trustManagers.filterIsInstance<X509TrustManager>().first()
        val system = tmOf(null)
        val ks = KeyStore.getInstance(KeyStore.getDefaultType()).apply {
            load(null, null)
            certs.forEachIndexed { i, c -> setCertificateEntry("user-$i", c) }
        }
        val user = tmOf(ks)
        val tm = object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) = system.checkClientTrusted(chain, authType)
            override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {
                try {
                    system.checkServerTrusted(chain, authType)
                } catch (e: CertificateException) {
                    try { user.checkServerTrusted(chain, authType) } catch (_: CertificateException) { throw e }
                }
            }
            override fun getAcceptedIssuers(): Array<X509Certificate> = system.acceptedIssuers + user.acceptedIssuers
        }
        val ctx = SSLContext.getInstance("TLS").apply { init(null, arrayOf(tm), null) }
        return ctx.socketFactory to tm
    }
}
