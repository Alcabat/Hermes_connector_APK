package com.alcabat.hermesconnector

import android.os.Looper
import androidx.lifecycle.ViewModelProvider
import com.alcabat.hermesconnector.data.ConnectionMode
import com.alcabat.hermesconnector.data.Profile
import com.alcabat.hermesconnector.data.ServerType
import com.alcabat.hermesconnector.ui.ChatViewModel
import com.alcabat.hermesconnector.ui.Screen
import kotlinx.coroutines.android.asCoroutineDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Serveurs et agents : regroupement, connexion partagée, navigation vers la page d'un agent. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = HermesApp::class)
class NavigationTest {
    @org.junit.Before fun mainDispatcher() {
        @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
        kotlinx.coroutines.Dispatchers.setMain(android.os.Handler(Looper.getMainLooper()).asCoroutineDispatcher())
    }
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    @org.junit.After fun resetMain() = kotlinx.coroutines.Dispatchers.resetMain()
    private fun idle() = shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(1))

    private fun web(name: String, route: String, base: String = "http://127.0.0.1:9") =
        Profile(name = name, serverType = ServerType.WEB, baseUrl = base, username = "moi", hermesProfile = route, connectionMode = ConnectionMode.TAILSCALE)

    private fun vm(): Pair<ChatViewModel, org.robolectric.android.controller.ActivityController<MainActivity>> {
        val c = Robolectric.buildActivity(MainActivity::class.java).setup(); idle()
        return ViewModelProvider(c.get())[ChatViewModel::class.java] to c
    }

    @Test fun serverGroupsAndSharedConnection() {
        val (vm, c) = vm()
        vm.profiles.value.toList().forEach { vm.deleteProfile(it) }
        val a = web("Hermes", ""); val b = web("Alice", "alice"); val other = web("Bureau", "", "http://127.0.0.1:10")
        listOf(a, b, other).forEach { vm.saveProfile(it) }; idle()
        assertEquals(2, vm.serverAgents(a.serverKey()).size)
        assertEquals(1, vm.serverAgents(other.serverKey()).size)

        // Modifier la connexion du serveur (adresse, identifiant…) la change pour tous ses agents, pas pour l'autre serveur.
        vm.navigate(Screen.EditServer(a, isNew = false))
        vm.saveServer(a, a.copy(baseUrl = "http://127.0.0.1:11", username = "autre"), isNew = false); idle()
        val moved = vm.profiles.value.filter { it.baseUrl == "http://127.0.0.1:11" }
        assertEquals(setOf(a.id, b.id), moved.map { it.id }.toSet())
        assertTrue(moved.all { it.username == "autre" && it.hermesProfile == (if (it.id == a.id) "" else "alice") })
        assertEquals("http://127.0.0.1:10", vm.profiles.value.first { it.id == other.id }.baseUrl)
        assertEquals(Screen.Servers, vm.screen.value)

        // Supprimer un serveur retire tous ses agents.
        vm.deleteServer(moved.first().serverKey()); idle()
        assertEquals(listOf(other.id), vm.profiles.value.map { it.id })
        c.pause().stop().destroy()
    }

    @Test fun agentPageFromEverywhere() {
        val (vm, c) = vm()
        vm.profiles.value.toList().forEach { vm.deleteProfile(it) }
        val a = web("Hermes", ""); val b = web("Alice", "alice")
        vm.saveProfile(a); vm.saveProfile(b); vm.selectProfile(a.id); vm.navigate(Screen.Chat); idle()

        // Les « … » du menu de gauche : page de l'agent, même s'il n'est pas actif ; retour au chat.
        vm.openAgentSettings(b.id, Screen.Chat); idle()
        assertEquals(Screen.AgentSettings(b.id, Screen.Chat), vm.screen.value)
        assertEquals(a.id, vm.activeProfile.value?.id)
        vm.back()
        assertEquals(Screen.Chat, vm.screen.value)

        // Depuis Serveurs et agents : retour à la liste ; la connexion du serveur revient à la page de l'agent.
        vm.navigate(Screen.Servers)
        vm.openAgentSettings(b.id, Screen.Servers)
        val page = vm.screen.value
        vm.navigate(Screen.EditServer(b, isNew = false, from = page))
        vm.back()
        assertEquals(page, vm.screen.value)
        vm.back()
        assertEquals(Screen.Servers, vm.screen.value)
        vm.back()
        assertEquals(Screen.AppSettings, vm.screen.value)

        // Réglages locaux de l'agent : nom et routage, sans toucher l'autre agent.
        vm.saveAgent(vm.profiles.value.first { it.id == b.id }.copy(name = "Alice (perso)")); idle()
        assertEquals("Alice (perso)", vm.profiles.value.first { it.id == b.id }.name)
        assertEquals("Hermes", vm.profiles.value.first { it.id == a.id }.name)

        // Retirer un agent depuis sa page : retour à l'écran d'où on venait.
        vm.openAgentSettings(b.id, Screen.Servers)
        vm.deleteAgent(vm.profiles.value.first { it.id == b.id }); idle()
        assertEquals(Screen.Servers, vm.screen.value)
        assertEquals(listOf(a.id), vm.profiles.value.map { it.id })
        c.pause().stop().destroy()
    }

    @Test fun openAiServerAddsAgent() {
        val (vm, c) = vm()
        vm.profiles.value.toList().forEach { vm.deleteProfile(it) }
        val conn = Profile(serverType = ServerType.OPENAI, baseUrl = "http://127.0.0.1:8642", model = "m1")
        vm.saveServer(conn, conn, isNew = true); idle()
        val first = vm.profiles.value.single()
        assertEquals("Hermes (API)", first.name)
        vm.addOpenAiAgent(first.serverKey()); idle()
        assertEquals(2, vm.serverAgents(first.serverKey()).size)
        val added = vm.profiles.value.first { it.id != first.id }
        assertEquals("m1", added.model)
        assertEquals(Screen.AgentSettings(added.id, Screen.Servers), vm.screen.value)
        c.pause().stop().destroy()
    }

    /** Garde-fou : chaque version publiée a son entrée dans Paramètres › Nouveautés. */
    @Test fun changelogCoversInstalledVersion() {
        val app = androidx.test.core.app.ApplicationProvider.getApplicationContext<HermesApp>()
        val installed = app.packageManager.getPackageInfo(app.packageName, 0).versionName
        assertEquals(installed, com.alcabat.hermesconnector.data.Changelog.releases.first().version)
        assertTrue(com.alcabat.hermesconnector.data.Changelog.releases.all { it.changes.isNotEmpty() })
    }
}
