package com.alcabat.hermesconnector

import android.app.NotificationManager
import android.os.Looper
import android.view.WindowManager
import com.alcabat.hermesconnector.data.ConnectionMode
import com.alcabat.hermesconnector.data.Profile
import com.alcabat.hermesconnector.net.HermesWebClient
import com.alcabat.hermesconnector.net.TrustStore
import com.alcabat.hermesconnector.util.Notifier
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.android.asCoroutineDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = HermesApp::class)
class SecurityOptionsTest {
    private val app get() = androidx.test.core.app.ApplicationProvider.getApplicationContext<HermesApp>()

    // Dispatchers.Main lié au Looper principal de CE test (Robolectric en recrée un par test).
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    @org.junit.Before fun mainDispatcher() = kotlinx.coroutines.Dispatchers.setMain(android.os.Handler(Looper.getMainLooper()).asCoroutineDispatcher())
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    @org.junit.After fun resetMain() = kotlinx.coroutines.Dispatchers.resetMain()

    /** Serveur HTTPS auto-signé : refusé par défaut, accepté une fois son certificat ajouté (puis retiré). */
    @Test fun selfSignedCertificateNeedsExplicitTrust() {
        TrustStore.init(app)
        val srv = MockWebServer()
        val cert = HeldCertificate.Builder().addSubjectAlternativeName("localhost").build()
        srv.useHttps(HandshakeCertificates.Builder().heldCertificate(cert).build().sslSocketFactory(), false)
        srv.dispatcher = object : okhttp3.mockwebserver.Dispatcher() {
            override fun dispatch(request: okhttp3.mockwebserver.RecordedRequest) = MockResponse().setBody("""{"auth_required":false}""")
        }
        srv.start(java.net.InetAddress.getByName("localhost"), 0)
        val url = srv.url("/").toString()
        val before = runCatching { runBlocking { HermesWebClient(url, "", "").status() } }
        println("HTTPS auto-signé sans certificat : ${before.exceptionOrNull()?.message}")
        assertTrue(before.isFailure)

        val parsed = TrustStore.parse(cert.certificatePem().toByteArray())
        parsed.forEach(TrustStore::add)
        val after = runCatching { runBlocking { HermesWebClient(url, "", "").status() } }
        println("HTTPS auto-signé avec certificat : ${after.isSuccess} ${after.exceptionOrNull()?.message}")
        assertTrue(after.isSuccess)

        parsed.forEach(TrustStore::remove)
        assertTrue(runCatching { runBlocking { HermesWebClient(url, "", "").status() } }.isFailure)
        srv.shutdown()
    }

    @Test fun garbageIsNotACertificate() {
        assertTrue(runCatching { TrustStore.parse("pas un certificat".toByteArray()) }.isFailure)
    }

    /** Contenu masqué : le texte de la réponse n'apparaît nulle part dans la notification. */
    @Test fun hiddenNotificationHasNoContent() {
        shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        Notifier.init(app)
        Notifier.reply(app, "Agent", "Code secret 1234", false, hidden = true)
        val n = shadowOf(app.getSystemService(NotificationManager::class.java)).allNotifications.single()
        val texts = listOf(n.extras.getCharSequence("android.text"), n.extras.getCharSequence("android.bigText"), n.extras.getCharSequence("android.title")).joinToString()
        println("Notification masquée : $texts")
        assertFalse(texts.contains("1234"))
        Notifier.reply(app, "Agent", "Code secret 1234", false, hidden = false)
        val shown = shadowOf(app.getSystemService(NotificationManager::class.java)).allNotifications.single()
        assertTrue(shown.extras.getCharSequence("android.text").toString().contains("1234"))
    }

    /** Option « bloquer les captures d'écran » : FLAG_SECURE posé / retiré sur la fenêtre. */
    @Test fun screenshotBlocking() {
        fun idle() = shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(1))
        // Réglage posé avant l'ouverture : la fenêtre doit naître protégée.
        val c = Robolectric.buildActivity(MainActivity::class.java).create()
        val settings = (c.get().application as HermesApp).settings
        settings.update { it.copy(blockScreenshots = true) }
        c.start().resume().visible(); idle()
        assertTrue(c.get().window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0)
        settings.update { it.copy(blockScreenshots = false) }; idle()
        assertEquals(0, c.get().window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE)
        c.pause().stop().destroy()
    }

    @Test fun cleartextDetection() {
        assertTrue(Profile(baseUrl = "http://192.168.1.50:9119").cleartext)
        assertFalse(Profile(baseUrl = "http://hermes.example.ts.net", connectionMode = ConnectionMode.TAILSCALE).cleartext)
        assertFalse(Profile(baseUrl = "http://10.8.0.1:8642", connectionMode = ConnectionMode.WIREGUARD).cleartext)
        assertFalse(Profile(baseUrl = "https://hermes.example.org").cleartext)
    }
}
