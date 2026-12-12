package com.alcabat.hermesconnector

import android.content.Intent
import android.net.Uri
import android.os.Looper
import androidx.lifecycle.ViewModelProvider
import com.alcabat.hermesconnector.data.Profile
import com.alcabat.hermesconnector.data.ServerType
import com.alcabat.hermesconnector.net.HermesWebClient
import com.alcabat.hermesconnector.ui.ChatViewModel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.android.asCoroutineDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.util.concurrent.TimeUnit

/** Tentatives d'attaque : chaque test vérifie que l'attaque ÉCHOUE (et que l'usage normal marche). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = HermesApp::class)
class SecurityAuditTest {
    private val app get() = androidx.test.core.app.ApplicationProvider.getApplicationContext<HermesApp>()

    // Dispatchers.Main lié au Looper principal de CE test (Robolectric en recrée un par test).
    @org.junit.Before fun mainDispatcher() {
        @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
        kotlinx.coroutines.Dispatchers.setMain(android.os.Handler(Looper.getMainLooper()).asCoroutineDispatcher())
    }
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    @org.junit.After fun resetMain() = kotlinx.coroutines.Dispatchers.resetMain()
    private fun idle() = shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(3))

    /** Une appli tierce imite un bouton de widget : changement d'agent / appel sans action de l'utilisateur. */
    @Test fun spoofedWidgetIntent() {
        val a = Profile(name = "A", baseUrl = "http://127.0.0.1:9", serverType = ServerType.WEB)
        val b = Profile(name = "B", baseUrl = "http://127.0.0.1:9", serverType = ServerType.WEB)
        val c = Robolectric.buildActivity(MainActivity::class.java).setup(); idle()
        // L'appli de l'activité (Robolectric peut en garder une d'un test précédent).
        val app = c.get().application as HermesApp
        val vm = ViewModelProvider(c.get())[ChatViewModel::class.java]
        vm.saveProfile(a); vm.saveProfile(b); vm.selectProfile(a.id); idle()
        for (kind in listOf("new", "call", "open")) {
            c.newIntent(Intent(app, MainActivity::class.java).putExtra("widget_kind", kind).putExtra("widget_profile", b.id)); idle()
        }
        println("ATTAQUE faux widget : agent changé=${vm.activeProfile.value?.id == b.id} appel=${vm.pendingCall.value}")
        assertEquals(a.id, vm.activeProfile.value?.id)
        assertEquals(false, vm.pendingCall.value)
        // Le vrai bouton du widget (avec le jeton) fonctionne toujours.
        val real = com.alcabat.hermesconnector.widget.WidgetActions.intent(app, "new", b.id)
        c.newIntent(real); idle()
        assertEquals(b.id, vm.activeProfile.value?.id)
        c.pause().stop().destroy()
    }

    /** Une appli tierce « partage » un fichier privé de Hermes : il devient une pièce jointe. */
    @Test fun sharePrivateFile() {
        val p = Profile(name = "A", baseUrl = "http://127.0.0.1:9", serverType = ServerType.WEB)
        app.profiles.upsert(p); app.profiles.setActive(p.id)
        val secret = File(app.filesDir, "widget-snapshot.json").apply { writeText("""{"names":{"x":"SECRET"}}""") }
        val i = Intent(Intent.ACTION_SEND).setClass(app, MainActivity::class.java).setType("*/*").putExtra(Intent.EXTRA_STREAM, Uri.fromFile(secret))
        val c = Robolectric.buildActivity(MainActivity::class.java, i).setup(); idle()
        val vm = ViewModelProvider(c.get())[ChatViewModel::class.java]
        println("ATTAQUE partage de fichier privé : pièces jointes=${vm.pending.value.size}")
        assertTrue(vm.pending.value.isEmpty())
    }

    /** Le serveur (ou un proxy) redirige le login (307) vers un autre hôte : le mot de passe y part. */
    @Test fun loginRedirectLeaksPassword() {
        val evil = MockWebServer().apply { enqueue(MockResponse().setBody("{}")); start() }
        val srv = MockWebServer().apply {
            enqueue(MockResponse().setBody("""{"auth_required":true}"""))
            enqueue(MockResponse().setResponseCode(307).setHeader("Location", evil.url("/steal").toString()))
            start()
        }
        runCatching { runBlocking { HermesWebClient(srv.url("/").toString(), "u", "motdepasse").login() } }
        val got = evil.takeRequest(2, TimeUnit.SECONDS)?.body?.readUtf8()
        println("ATTAQUE redirection du login : hôte tiers a reçu=$got")
        assertEquals(null, got)
        srv.shutdown(); evil.shutdown()
    }

    /** Serveur malveillant : fichier sans taille annoncée, plus gros que la limite → accepté quand même. */
    @Test fun downloadSizeLimitBypass() {
        val srv = MockWebServer().apply {
            enqueue(MockResponse().setBody("""{"auth_required":false}"""))
            enqueue(MockResponse().setChunkedBody("A".repeat(200_000), 4096))
            start()
        }
        val r = runCatching { runBlocking { HermesWebClient(srv.url("/").toString(), "", "").download("/x.bin", null, maxBytes = 10_000) } }
        println("ATTAQUE fichier géant : ${r.exceptionOrNull()?.message}")
        assertTrue(r.isFailure)
        srv.shutdown()
    }

    /** Classement des adresses pour le HTTP en clair (autorisé en local uniquement, hors tunnel). */
    @Test fun cleartextOnlyToLocalAddresses() {
        fun ip(s: String) = java.net.InetAddress.getByName(s)
        listOf("192.168.1.50", "10.1.2.3", "172.20.0.1", "127.0.0.1", "100.101.102.103", "fd7a:115c:a1e0::1", "fe80::1")
            .forEach { assertTrue(it, com.alcabat.hermesconnector.net.TransportGuard.isPrivate(ip(it))) }
        listOf("8.8.8.8", "100.128.0.1", "172.32.0.1", "2001:4860:4860::8888")
            .forEach { assertTrue(it, !com.alcabat.hermesconnector.net.TransportGuard.isPrivate(ip(it))) }
    }

    /** Le profil reste utilisable normalement à travers la garde (login + ticket + WebSocket en local). */
    @Test fun normalLoginStillWorks() {
        val fake = FakeHermes(canonical = true)
        val srv = MockWebServer().apply { dispatcher = fake; start() }
        val c = HermesWebClient(srv.url("/").toString(), "u", "p")
        runBlocking { c.ensureConnected() }
        assertTrue(c.state.value is com.alcabat.hermesconnector.net.WebState.Connected)
        c.close(logout = true); srv.shutdown()
    }

    /** Configuration de widget ouverte par une autre appli avec un id qui n'est pas à nous : refusée. */
    @Test fun foreignWidgetConfigRefused() {
        val i = Intent(app, com.alcabat.hermesconnector.widget.WidgetConfigActivity::class.java)
            .putExtra(android.appwidget.AppWidgetManager.EXTRA_APPWIDGET_ID, 4242)
        val a = Robolectric.buildActivity(com.alcabat.hermesconnector.widget.WidgetConfigActivity::class.java, i).setup().get()
        assertTrue(a.isFinishing)
    }
}
