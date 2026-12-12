package com.alcabat.hermesconnector

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import com.alcabat.hermesconnector.data.ChatMessage
import com.alcabat.hermesconnector.data.ConnectionMode
import com.alcabat.hermesconnector.data.Conversation
import com.alcabat.hermesconnector.data.Profile
import com.alcabat.hermesconnector.data.Role
import com.alcabat.hermesconnector.data.ToolState
import com.alcabat.hermesconnector.data.ToolStep
import com.alcabat.hermesconnector.ui.AgentChip
import com.alcabat.hermesconnector.ui.AssistantMessage
import com.alcabat.hermesconnector.ui.Composer
import com.alcabat.hermesconnector.ui.FileActions
import com.alcabat.hermesconnector.ui.Hermes
import com.alcabat.hermesconnector.ui.HermesTheme
import com.alcabat.hermesconnector.ui.Sidebar
import com.alcabat.hermesconnector.ui.Status
import com.alcabat.hermesconnector.ui.SuggestionGrid
import com.alcabat.hermesconnector.data.Suggestion
import com.alcabat.hermesconnector.ui.UserMessage
import org.junit.Assume.assumeTrue
import org.junit.Rule
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Captures de contrôle du design (données fictives). Lancer avec SCREENSHOTS=1. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "w400dp-h860dp-night-xxhdpi")
class ScreenshotTest {
    @get:Rule val rule = createComposeRule()

    private val noop = FileActions(save = { _, _, _ -> }, share = { _, _, _ -> }, open = { _, _, _ -> })
    private val now = System.currentTimeMillis()
    private val agents = listOf("alice", "Hermes", "maison", "bob").map {
        Profile(name = it, baseUrl = "https://192.168.1.50:9119", username = it.lowercase(), connectionMode = ConnectionMode.TAILSCALE)
    } + Profile(name = "Bureau", baseUrl = "https://bureau.tail1234.ts.net")

    private fun save(name: String) {
        val bmp = rule.onRoot().captureToImage().asAndroidBitmap()
        val out = File("build/screenshots").apply { mkdirs() }
        File(out, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun sidebarAndChat() = sidebar(false, "sidebar")

    @Test
    fun allConversations() = sidebar(true, "sidebar-all")

    private fun sidebar(all: Boolean, file: String) {
        assumeTrue(System.getenv("SCREENSHOTS") != null)
        val convs = listOf("Salut hermes", "Réparer le conteneur de bob", "Liste de courses", "Facture EDF", "Vacances d'été", "Mise à jour du NAS", "Recette du gâteau").mapIndexed { i, t ->
            Conversation(profileId = agents[1].id, title = t, updatedAt = now - i * 86_400_000L * (i + 1))
        }
        rule.setContent {
            HermesTheme {
                val c = Hermes.colors
                Row(Modifier.fillMaxSize().background(c.canvas)) {
                    Box(Modifier.width(330.dp).background(c.sidebar)) {
                        Sidebar(
                            profile = agents[1], profiles = agents, conversations = convs, currentId = convs[1].id,
                            isWeb = true, status = Status(c.success, "Connecté · Tailscale"), streaming = true,
                            onNew = {}, onRefresh = {}, onOpen = {}, onRename = {}, onDelete = {},
                            onSelectProfile = {}, onAddAgent = {}, onEditAgent = {}, onManageProfiles = {},
                            startOnAll = all,
                            busy = com.alcabat.hermesconnector.ui.ChatViewModel.Busy(
                                sessions = setOf(convs[0].id), working = setOf(agents[0].id), waiting = setOf(agents[3].id),
                            ),
                        )
                    }
                }
            }
        }
        save(file)
    }

    @Test
    fun conversation() {
        assumeTrue(System.getenv("SCREENSHOTS") != null)
        val user = ChatMessage(role = Role.USER, content = "Tu peux mettre à jour et réparer le conteneur ? Confirme-moi d'abord sur quel PC tu travailles.", timestamp = now - 60_000)
        val tools = listOf(
            ToolStep("1", "read_file", "actions.py L160-219", ToolState.DONE, durationMs = 18),
            ToolStep("2", "terminal", "podman inspect hermes-demo-bob --format '{{json .Mounts}}'", ToolState.DONE, durationMs = 5200),
            ToolStep("3", "terminal", "systemctl --user show hermes-demo@bob.service", ToolState.ERROR, durationMs = 109),
            ToolStep("4", "write_file", "verify_bob_restart.py", ToolState.DONE, durationMs = 40),
            ToolStep("5", "terminal", "podman exec hermes-demo-bob python -m hermes_cli.main", ToolState.RUNNING),
        )
        val asst = ChatMessage(
            role = Role.ASSISTANT, reasoning = "**Vérification du gestionnaire de processus**\nJe regarde d'abord les montages.",
            content = "Je travaille sur **pc-maison**. Le conteneur `hermes-demo-bob` redémarre bien :\n\n```bash\npodman restart hermes-demo-bob\n```\nRésultat dans `/home/bob/rapport.md`.",
            tools = tools.map { if (it.state == ToolState.RUNNING) it.copy(state = ToolState.DONE, durationMs = 9200) else it },
        )
        val live = ChatMessage(role = Role.ASSISTANT, content = "", tools = tools)
        rule.setContent {
            HermesTheme {
                val c = Hermes.colors
                Column(Modifier.fillMaxSize().background(c.canvas)) {
                    Column(Modifier.weight(1f).padding(18.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
                        AgentChip("Hermes", onClick = {})
                        UserMessage(user, noop)
                        AssistantMessage(asst, showReasoning = false, live = false, actions = noop)
                        AssistantMessage(live, showReasoning = false, live = true, actions = noop)
                    }
                    Composer(
                        input = "", onInput = {}, placeholder = "Demandez à Hermes…", chip = null, pending = emptyList(),
                        streaming = true, canSend = false, onAttach = {}, onRemove = {}, onSend = {}, onStop = {},
                    )
                }
            }
        }
        save("conversation")
    }

    @Test
    fun welcomeSuggestions() {
        assumeTrue(System.getenv("SCREENSHOTS") != null)
        rule.setContent {
            HermesTheme {
                Column(Modifier.fillMaxSize().background(Hermes.colors.canvas).padding(22.dp)) {
                    SuggestionGrid(Suggestion.defaults, onSend = {}, onChange = {})
                }
            }
        }
        save("suggestions")
    }

    @Test
    fun composerStates() {
        assumeTrue(System.getenv("SCREENSHOTS") != null)
        rule.setContent {
            HermesTheme {
                Column(Modifier.fillMaxSize().background(Hermes.colors.canvas), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Composer(
                        input = "", onInput = {}, placeholder = "Demandez à Hermes…", chip = null, pending = emptyList(),
                        streaming = false, canSend = false, onAttach = {}, onRemove = {}, onSend = {}, onStop = {}, voiceEnabled = true,
                    )
                    Composer(
                        input = "Salut Hermes.\nTu peux regarder mes mails ?", onInput = {}, placeholder = "", chip = null, pending = emptyList(),
                        streaming = false, canSend = true, onAttach = {}, onRemove = {}, onSend = {}, onStop = {}, voiceEnabled = true,
                    )
                    Composer(
                        input = "", onInput = {}, placeholder = "", chip = null, pending = emptyList(),
                        streaming = false, canSend = false, onAttach = {}, onRemove = {}, onSend = {}, onStop = {},
                        voice = com.alcabat.hermesconnector.ui.ChatViewModel.Voice.RECORDING, voiceEnabled = true, voiceLevel = { 0.6f },
                    )
                    Composer(
                        input = "", onInput = {}, placeholder = "", chip = null, pending = emptyList(),
                        streaming = false, canSend = false, onAttach = {}, onRemove = {}, onSend = {}, onStop = {},
                        voice = com.alcabat.hermesconnector.ui.ChatViewModel.Voice.TRANSCRIBING, voiceEnabled = true,
                    )
                }
            }
        }
        save("composer")
    }

    @Test
    fun inboxPage() {
        assumeTrue(System.getenv("SCREENSHOTS") != null)
        val items = listOf(
            com.alcabat.hermesconnector.net.InboxItem("s1", "j1", "Topo Courrier", now - 3_600_000, "3 mails importants : facture EDF, rendez-vous dentiste, colis en attente.", unread = true, running = false),
            com.alcabat.hermesconnector.net.InboxItem("s0", "j2", "Veille marchés", now - 60_000, "", unread = false, running = true),
            com.alcabat.hermesconnector.net.InboxItem("s2", "j1", "Topo Courrier", now - 86_400_000, "Rien d'urgent hier.", unread = false, running = false),
        )
        rule.setContent {
            HermesTheme {
                val c = Hermes.colors
                Row(Modifier.fillMaxSize().background(c.canvas)) {
                    Box(Modifier.width(330.dp).background(c.sidebar)) {
                        Sidebar(
                            profile = agents[1], profiles = agents, conversations = emptyList(), currentId = null,
                            isWeb = true, status = Status(c.success, "Connecté · Tailscale"), streaming = false,
                            onNew = {}, onRefresh = {}, onOpen = {}, onRename = {}, onDelete = {},
                            onSelectProfile = {}, onAddAgent = {}, onEditAgent = {}, onManageProfiles = {},
                            inbox = com.alcabat.hermesconnector.ui.ChatViewModel.InboxState(available = true, items = items, unread = 1),
                            startOnInbox = true,
                        )
                    }
                }
            }
        }
        save("inbox")
    }

    @Test
    fun inboxBannerAndEntry() {
        assumeTrue(System.getenv("SCREENSHOTS") != null)
        val item = com.alcabat.hermesconnector.net.InboxItem("s1", "j1", "Topo Courrier", now - 3_600_000, "", unread = false, running = false)
        rule.setContent {
            HermesTheme {
                val c = Hermes.colors
                Row(Modifier.fillMaxSize().background(c.canvas)) {
                    Box(Modifier.width(330.dp).background(c.sidebar)) {
                        Sidebar(
                            profile = agents[1], profiles = agents, conversations = emptyList(), currentId = null,
                            isWeb = true, status = Status(c.success, "Connecté · Tailscale"), streaming = false,
                            onNew = {}, onRefresh = {}, onOpen = {}, onRename = {}, onDelete = {},
                            onSelectProfile = {}, onAddAgent = {}, onEditAgent = {}, onManageProfiles = {},
                            inbox = com.alcabat.hermesconnector.ui.ChatViewModel.InboxState(available = true, items = listOf(item.copy(unread = true)), unread = 2),
                            inboxUnread = mapOf(agents[1].id to 2, agents[3].id to 1),
                        )
                    }
                    Column(Modifier.padding(12.dp)) { com.alcabat.hermesconnector.ui.InboxBanner(item, "Hermes") }
                }
            }
        }
        save("inbox-entry")
    }

    @Test
    fun agentSettings() {
        assumeTrue(System.getenv("SCREENSHOTS") != null)
        val p = agents[0].copy(baseUrl = "http://192.168.1.50:9119")
        val st = com.alcabat.hermesconnector.ui.ChatViewModel.AgentSettingsState(
            p.id, loading = false, agent = com.alcabat.hermesconnector.ui.previewAgent(),
            soul = com.alcabat.hermesconnector.net.AgentSoul("# Hermes\nTu es un assistant posé et précis.", true),
            usage = com.alcabat.hermesconnector.net.AgentUsage(50_400_000, 12.5, 31, 30),
        )
        rule.setContent {
            HermesTheme { com.alcabat.hermesconnector.ui.AgentOverview(p, st, onBack = {}, onRefresh = {}, onEdit = {}, onConnection = {}) }
        }
        save("agent-settings")
    }

    @Test
    fun serversPage() {
        assumeTrue(System.getenv("SCREENSHOTS") != null)
        val shared = agents.take(3).map { it.copy(username = "moi", hermesProfile = if (it.name == "Hermes") "" else it.name) }
        val list = shared + agents[4] + Profile(name = "Labo", serverType = com.alcabat.hermesconnector.data.ServerType.OPENAI, baseUrl = "http://192.168.1.60:8642")
        val checks = mapOf(
            shared[0].serverKey() to com.alcabat.hermesconnector.ui.ChatViewModel.ServerCheck(
                loading = false, ok = true, message = "Connecté · 4 agents sur le serveur",
                newAgents = listOf(com.alcabat.hermesconnector.net.RemoteAgent("bob", "Bob", "Assistant de Bob", false, "", "", null)),
            ),
            agents[4].serverKey() to com.alcabat.hermesconnector.ui.ChatViewModel.ServerCheck(loading = false, ok = false, message = "Tailscale n'est pas connecté."),
        )
        rule.setContent {
            HermesTheme {
                com.alcabat.hermesconnector.ui.ServersContent(
                    list, shared[1].id, checks, onBack = {}, onAddServer = {}, onRefresh = {}, onConnection = {},
                    onAgent = {}, onAddRemote = { _, _ -> }, onAddOpenAi = {},
                )
            }
        }
        save("servers")
        rule.onRoot().performTouchInput { swipeUp(startY = bottom * 0.9f, endY = top, durationMillis = 300) }
        rule.waitForIdle()
        save("servers-bottom")
    }

    @Test
    fun changelog() {
        assumeTrue(System.getenv("SCREENSHOTS") != null)
        rule.setContent { HermesTheme { com.alcabat.hermesconnector.ui.ChangelogScreen("1.16.1", onBack = {}) } }
        save("changelog")
    }

    @Test
    fun capabilitiesAndLinks() {
        assumeTrue(System.getenv("SCREENSHOTS") != null)
        fun skill(n: String, d: String, g: String, on: Boolean = true) = com.alcabat.hermesconnector.net.AgentCapability(com.alcabat.hermesconnector.net.AgentCapability.Kind.SKILL, n, n, d, on, group = g)
        val st = com.alcabat.hermesconnector.ui.ChatViewModel.AgentSettingsState(
            agents[0].id, loading = false,
            skills = listOf(
                skill("pdf", "Lire, découper et remplir des PDF", "documents"),
                skill("docx", "Documents Word", "documents", false),
                skill("arxiv", "Chercher des articles scientifiques", "recherche"),
                skill("web-research", "Recherche web approfondie avec sources", "recherche"),
                skill("gmail-triage", "Trier la boîte mail et préparer des réponses", "productivité"),
            ),
        )
        val msg = ChatMessage(
            role = Role.ASSISTANT,
            content = "**Mon choix : N168.**\n\n**Liens :** [14] *[Michaud N168 – 93,75 €](https://www.exemple.fr/n168.html)* · [10] *[Notice de pose](https://www.exemple.fr/notice.pdf)* · voir aussi https://www.exemple.fr/s20.",
        )
        rule.setContent {
            HermesTheme {
                Column(Modifier.fillMaxSize().background(Hermes.colors.canvas)) {
                    Box(Modifier.weight(1f)) { com.alcabat.hermesconnector.ui.CapabilityList("skills", st, onBack = {}, onRefresh = {}, onToggle = { _, _ -> }) }
                    Column(Modifier.padding(18.dp)) { AssistantMessage(msg, showReasoning = false, live = false, actions = noop) }
                }
            }
        }
        save("capabilities-links")
    }

    @Test
    fun callPanelAndButton() {
        assumeTrue(System.getenv("SCREENSHOTS") != null)
        val st = com.alcabat.hermesconnector.ui.ChatViewModel.CallState(
            com.alcabat.hermesconnector.ui.ChatViewModel.CallPhase.LISTENING, speaker = true,
            startedAt = System.currentTimeMillis() - 83_000, heard = "Et pour une gaine de soixante-trois, la N168 passe ?",
        )
        val msg = ChatMessage(role = Role.ASSISTANT, content = "Avec une gaine Ø63, vérifie le passage : la notice ne documente que le Ø32/40.")
        rule.setContent {
            HermesTheme {
                val c = Hermes.colors
                Column(Modifier.fillMaxSize().background(c.canvas)) {
                    Box(Modifier.weight(1f)) {
                        Column(Modifier.padding(start = 18.dp, end = 18.dp, top = 180.dp)) { AssistantMessage(msg, showReasoning = false, live = false, actions = noop) }
                        com.alcabat.hermesconnector.ui.CallPanel(
                            "Hermes", st, level = { 0.4f }, onMute = {}, onSpeaker = {}, onHangUp = {},
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        )
                    }
                    Composer(
                        input = "", onInput = {}, placeholder = "Demandez à Hermes…", chip = null, pending = emptyList(),
                        streaming = false, canSend = false, onAttach = {}, onRemove = {}, onSend = {}, onStop = {},
                        voiceEnabled = true, onCall = {},
                    )
                }
            }
        }
        save("call")
    }

    @Test
    fun appSettingsLight() {
        assumeTrue(System.getenv("SCREENSHOTS") != null)
        val st = com.alcabat.hermesconnector.data.AppSettings(theme = com.alcabat.hermesconnector.data.ThemeMode.LIGHT)
        rule.setContent {
            HermesTheme(st) {
                com.alcabat.hermesconnector.ui.AppSettingsContent(
                    st, "1.13.0 (build 24)", onBack = {}, onChange = {}, onProfiles = {}, onNotifications = {},
                    cleartextAgents = listOf("Atlas"), certCount = 1,
                )
            }
        }
        save("settings-light")
        rule.onRoot().performTouchInput { swipeUp(startY = bottom * 0.9f, endY = top, durationMillis = 300) }
        rule.waitForIdle()
        save("settings-security")
    }

    @Test
    fun bigInterfaceLight() {
        assumeTrue(System.getenv("SCREENSHOTS") != null)
        val st = com.alcabat.hermesconnector.data.AppSettings(
            theme = com.alcabat.hermesconnector.data.ThemeMode.LIGHT, uiScale = 1.2f, textScale = 1.15f, showTimestamps = false,
        )
        val user = ChatMessage(role = Role.USER, content = "Quel coffret me conseilles-tu ?")
        val asst = ChatMessage(role = Role.ASSISTANT, content = "**Mon choix : N168** si tes gaines sont en Ø32/40. Voir la [notice](https://ex.fr/n.pdf).")
        rule.setContent {
            HermesTheme(st) {
                Column(Modifier.fillMaxSize().background(Hermes.colors.canvas)) {
                    Column(Modifier.weight(1f).padding(18.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
                        AgentChip("Hermes", onClick = {})
                        UserMessage(user, noop)
                        AssistantMessage(asst, showReasoning = false, live = false, actions = noop)
                    }
                    Composer(
                        input = "", onInput = {}, placeholder = "Demandez à Hermes…", chip = null, pending = emptyList(),
                        streaming = false, canSend = false, onAttach = {}, onRemove = {}, onSend = {}, onStop = {},
                        voiceEnabled = true, onCall = {},
                    )
                }
            }
        }
        save("big-light")
    }
}
