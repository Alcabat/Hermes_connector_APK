package com.alcabat.hermesconnector.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.alcabat.hermesconnector.HermesApp
import com.alcabat.hermesconnector.data.Attachment
import com.alcabat.hermesconnector.data.ChatMessage
import com.alcabat.hermesconnector.data.ConnectionMode
import com.alcabat.hermesconnector.data.Conversation
import com.alcabat.hermesconnector.data.Profile
import com.alcabat.hermesconnector.data.Role
import com.alcabat.hermesconnector.data.ServerType
import com.alcabat.hermesconnector.data.Suggestion
import com.alcabat.hermesconnector.data.ToolState
import com.alcabat.hermesconnector.data.ToolStep
import com.alcabat.hermesconnector.net.ConnectionTest
import com.alcabat.hermesconnector.net.GatewayEvent
import com.alcabat.hermesconnector.net.HermesWebBackend
import com.alcabat.hermesconnector.net.RemoteAgent
import com.alcabat.hermesconnector.net.AgentSoul
import com.alcabat.hermesconnector.net.AgentCapability
import com.alcabat.hermesconnector.net.AgentUsage
import com.alcabat.hermesconnector.net.ModelProvider
import com.alcabat.hermesconnector.net.InboxItem
import com.alcabat.hermesconnector.net.HermesWebClient
import com.alcabat.hermesconnector.net.HermesWebException
import com.alcabat.hermesconnector.net.InteractivePrompt
import com.alcabat.hermesconnector.net.ServerRequest
import com.alcabat.hermesconnector.net.StreamEvent
import com.alcabat.hermesconnector.net.WebState
import com.alcabat.hermesconnector.util.Files
import com.alcabat.hermesconnector.util.LocalNetwork
import com.alcabat.hermesconnector.util.Tailscale
import com.alcabat.hermesconnector.util.VoiceRecorder
import com.alcabat.hermesconnector.util.Notifier
import com.alcabat.hermesconnector.WorkService
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import com.alcabat.hermesconnector.vpn.VpnState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import com.alcabat.hermesconnector.CallService
import com.alcabat.hermesconnector.util.CallAudio
import com.alcabat.hermesconnector.util.SpeechText
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.util.UUID

sealed interface Screen {
    data object Chat : Screen
    /** Paramètres › Serveurs et agents : les serveurs connectés, chacun avec ses agents. */
    data object Servers : Screen
    /** Serveurs et agents › connexion d'un serveur ; [base] = un de ses agents (ou modèle d'un nouveau serveur). */
    data class EditServer(val base: Profile, val isNew: Boolean, val from: Screen = Servers) : Screen
    /** Agents › <nom> (page « Agents › <nom> » de Hermes Desktop) ; [from] = écran de retour. */
    data class AgentSettings(val profileId: String, val from: Screen = Chat) : Screen
    /** Paramètres de l'appli (apparence, saisie, appel, à propos). */
    data object AppSettings : Screen
}

class ChatViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as HermesApp
    private val profilesRepo = app.profiles
    private val convRepo = app.conversations
    private val client = app.client
    val wireGuard = app.wireGuard

    val profiles: StateFlow<List<Profile>> = profilesRepo.profiles
    val activeProfile: StateFlow<Profile?> = combine(profilesRepo.profiles, profilesRepo.activeId) { list, id ->
        list.firstOrNull { it.id == id } ?: list.firstOrNull()
    }.stateIn(viewModelScope, SharingStarted.Eagerly, profilesRepo.get(profilesRepo.activeId.value))
    val vpnState: StateFlow<VpnState> = wireGuard.state

    private val _screen = MutableStateFlow<Screen>(if (profilesRepo.profiles.value.isEmpty()) firstServer() else Screen.Chat)
    val screen = _screen.asStateFlow()

    private val _conversations = MutableStateFlow<List<Conversation>>(emptyList())
    val conversations = _conversations.asStateFlow()

    private val _current = MutableStateFlow<Conversation?>(null)
    val current = _current.asStateFlow()

    private val _pending = MutableStateFlow<List<Attachment>>(emptyList())
    val pending = _pending.asStateFlow()

    private val _streaming = MutableStateFlow(false)
    val streaming = _streaming.asStateFlow()

    /** Activité en cours côté agent (outil exécuté, statut…). */
    private val _activity = MutableStateFlow<String?>(null)
    val activity = _activity.asStateFlow()

    private val _toast = MutableStateFlow<String?>(null)
    val toast = _toast.asStateFlow()

    /** Positionné quand l'autorisation VPN système doit être demandée par l'UI. */
    private val _needVpnPermission = MutableStateFlow(false)
    val needVpnPermission = _needVpnPermission.asStateFlow()

    private val _testResult = MutableStateFlow<ConnectionTest?>(null)
    val testResult = _testResult.asStateFlow()
    private val _testing = MutableStateFlow(false)
    val testing = _testing.asStateFlow()

    /** Approbations / clarifications en attente (serveur web Hermes). */
    private val _prompts = MutableStateFlow<List<InteractivePrompt>>(emptyList())
    val prompts = _prompts.asStateFlow()

    /** État de la connexion au serveur web Hermes du profil actif. */
    private val _webState = MutableStateFlow<WebState>(WebState.Disconnected)
    val webState = _webState.asStateFlow()

    private var streamJob: Job? = null
    private var pendingSendAfterVpn = false

    /** Positionné quand la permission « réseau local » (Android 17+) doit être demandée par l'UI. */
    private val _needLocalNetwork = MutableStateFlow(false)
    val needLocalNetwork = _needLocalNetwork.asStateFlow()
    private var afterLocalNetwork: (() -> Unit)? = null

    // ---------- Tailscale ----------
    /** Un VPN (Tailscale) est actif pour l'appli — suivi en direct. */
    private val _tailscaleUp = MutableStateFlow(Tailscale.vpnActive(application))
    val tailscaleUp = _tailscaleUp.asStateFlow()
    /** L'UI doit proposer d'ouvrir l'appli Tailscale (profil Tailscale, VPN inactif). */
    private val _needTailscale = MutableStateFlow(false)
    val needTailscale = _needTailscale.asStateFlow()
    private val netCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) = setVpn(caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN))
        override fun onLost(network: Network) = setVpn(Tailscale.vpnActive(getApplication()))
    }

    private fun setVpn(up: Boolean) {
        val was = _tailscaleUp.value
        _tailscaleUp.value = up
        if (up && !was) {
            _needTailscale.value = false
            val p = activeProfile.value
            if (p != null && p.connectionMode == ConnectionMode.TAILSCALE && p.isWeb) {
                viewModelScope.launch { reloadConversations(p, selectLatest = false) }
            }
        }
    }

    fun tailscaleInstalled(): Boolean = Tailscale.installed(getApplication())
    fun openTailscale() { _needTailscale.value = false; Tailscale.open(getApplication()) }
    fun dismissTailscale() {
        _needTailscale.value = false
        if (draftToSend != null) failDraft("Tailscale n'est pas connecté : message non envoyé.")
    }

    /** Profil Tailscale : vrai si le VPN du tailnet est actif, sinon demande à l'UI d'ouvrir Tailscale. */
    private fun tailscaleOk(p: Profile, prompt: Boolean = true): Boolean {
        if (p.connectionMode != ConnectionMode.TAILSCALE) return true
        val up = Tailscale.vpnActive(getApplication())
        _tailscaleUp.value = up
        if (!up && prompt) _needTailscale.value = true
        return up
    }

    /** Vrai si l'accès au réseau local est possible ; sinon demande la permission et rejoue [then] après accord. */
    private fun localNetworkOk(p: Profile, then: (() -> Unit)?): Boolean {
        if (!LocalNetwork.needsPermission(getApplication(), p)) return true
        afterLocalNetwork = then
        _needLocalNetwork.value = true
        return false
    }

    fun onLocalNetworkPermissionResult(granted: Boolean) {
        _needLocalNetwork.value = false
        val action = afterLocalNetwork
        afterLocalNetwork = null
        if (granted) {
            if (action != null) action() else activeProfile.value?.let { p -> viewModelScope.launch { reloadConversations(p, selectLatest = false) } }
        } else {
            _toast.value = "Sans l'autorisation « Appareils à proximité / réseau local », l'appli ne peut pas joindre un serveur sur votre réseau local (Paramètres > Applis > Hermes Connector > Autorisations)."
            if (draftToSend != null) failDraft("Accès au réseau local refusé : message non envoyé.")
        }
    }

    // --- serveur web : une connexion (et un CookieJar) par profil, jamais partagée.
    private data class WebEntry(val fingerprint: String, val backend: HermesWebBackend, val jobs: List<Job>)
    private val web = mutableMapOf<String, WebEntry>()
    private var liveSessionId: String? = null
    /** Connexion WebSocket sur laquelle [liveSessionId] a été ouverte. */
    private var liveConn: Long = -1
    private var executionGeneration: Long? = null
    private var webAssistantId: String? = null
    private var reconnecting = false

    /**
     * État d'un tour de l'agent. Le tour affiché ([fg]) est relié aux flux de l'écran ; quand on
     * change de conversation ou d'agent pendant qu'il travaille, son état part dans un [BgTurn] qui
     * continue de recevoir les événements (texte, réflexion, outils, autorisations), puis revient
     * tel quel à l'écran quand on rouvre la conversation.
     */
    private interface Turn {
        val profileId: String?
        val sessionId: String?
        var conv: Conversation?
        var streaming: Boolean
        var activity: String?
        var prompts: List<InteractivePrompt>
        var assistantId: String?
        var generation: Long?
        fun updateConv(f: (Conversation?) -> Conversation?) { conv = f(conv) }
        fun updatePrompts(f: (List<InteractivePrompt>) -> List<InteractivePrompt>) { prompts = f(prompts) }
    }

    private val fg = object : Turn {
        override val profileId get() = activeProfile.value?.id
        override val sessionId get() = liveSessionId
        override var conv: Conversation? get() = _current.value; set(v) { _current.value = v }
        override var streaming: Boolean get() = _streaming.value; set(v) { _streaming.value = v }
        override var activity: String? get() = _activity.value; set(v) { _activity.value = v }
        override var prompts: List<InteractivePrompt> get() = _prompts.value; set(v) { _prompts.value = v }
        override var assistantId: String? get() = webAssistantId; set(v) { webAssistantId = v }
        override var generation: Long? get() = executionGeneration; set(v) { executionGeneration = v }
    }

    private class BgTurn(
        override val profileId: String,
        override val sessionId: String,
        override var conv: Conversation?,
        override var streaming: Boolean,
        override var activity: String?,
        override var prompts: List<InteractivePrompt>,
        override var assistantId: String?,
        override var generation: Long?,
        val conn: Long = -1,
    ) : Turn {
        val storedId get() = conv?.serverSessionId
    }

    /** Tours qui continuent hors écran, par id de session live. */
    private val bg = mutableMapOf<String, BgTurn>()

    /** Activité d'un agent / d'une conversation pour la barre latérale. */
    data class Busy(val sessions: Set<String> = emptySet(), val working: Set<String> = emptySet(), val waiting: Set<String> = emptySet())
    private val _bgBusy = MutableStateFlow(Busy())
    /**
     * Identifiants de la conversation affichée (et si elle a des messages) : change à l'ouverture
     * d'une conversation, pas à chaque fragment de réponse — les flux qui en dépendent ne sont
     * pas recalculés pendant l'écriture.
     */
    private val currentIds = _current.map { c -> Triple(c?.id, c?.serverSessionId, c?.messages?.isNotEmpty() == true) }.distinctUntilChanged()
    val busy: StateFlow<Busy> = combine(_bgBusy, _streaming, _prompts, currentIds, activeProfile) { b, s, pr, c, p ->
        val pid = p?.id
        if (pid == null || (!s && pr.isEmpty())) b
        else Busy(
            sessions = b.sessions + setOfNotNull(c.second, c.first),
            working = if (s && pr.isEmpty()) b.working + pid else b.working,
            waiting = if (pr.isNotEmpty()) b.waiting + pid else b.waiting,
        )
    }.stateIn(viewModelScope, SharingStarted.Eagerly, Busy())

    private fun publishBg() {
        _bgBusy.value = Busy(
            sessions = bg.values.flatMap { listOfNotNull(it.storedId, it.conv?.id) }.toSet(),
            working = bg.values.filter { it.prompts.isEmpty() }.map { it.profileId }.toSet(),
            waiting = bg.values.filter { it.prompts.isNotEmpty() }.map { it.profileId }.toSet(),
        )
    }

    /** Événement du serveur d'un agent : vers le tour affiché, ou vers un tour qui tourne hors écran. */
    private fun routeWebEvent(profileId: String, backend: HermesWebBackend, e: GatewayEvent) {
        val shown = activeProfile.value?.id == profileId
        val t = e.sessionId?.let { bg[it] }?.takeIf { it.profileId == profileId }
        if (t != null && !(shown && liveSessionId == t.sessionId)) {
            val before = t.prompts.map { it.key }.toSet()
            onWebEvent(backend, e, t)
            if (bg[t.sessionId] === t) {
                t.prompts.filter { it.key !in before }.forEach { notifyBgPrompt(t, it) }
                publishBg()
            }
            return
        }
        if (shown) onWebEvent(backend, e)
    }

    private fun notifyBgPrompt(t: BgTurn, pr: InteractivePrompt) {
        val name = profiles.value.firstOrNull { it.id == t.profileId }?.name ?: "Hermes"
        val approval = pr.kind == InteractivePrompt.Kind.APPROVAL
        if (app.foreground) _toast.value = "$name attend ${if (approval) "une autorisation" else "une réponse"} : « ${t.conv?.title ?: "conversation"} »"
        else Notifier.approval(
            app, name, if (approval) "autorisation requise" else "une question pour vous",
            if (approval) listOfNotNull(pr.description, pr.command).joinToString(" — ") else pr.questions.firstOrNull()?.question,
            hidden = notifHidden(t.profileId),
        )
    }

    /** Met de côté le tour affiché s'il est en cours (appelé avant de quitter la conversation). */
    private fun parkForeground() {
        flushDeltas(fg)
        val p = activeProfile.value ?: return
        val sid = liveSessionId ?: return
        if (!p.isWeb || (!_streaming.value && _prompts.value.isEmpty())) return
        bg[sid] = BgTurn(p.id, sid, _current.value, _streaming.value, _activity.value, _prompts.value, webAssistantId, executionGeneration, liveConn)
        publishBg()
    }

    /** Ramène à l'écran un tour mis de côté ; faux si aucun ne correspond (ou connexion perdue entre-temps). */
    private fun restoreTurn(t: BgTurn): Boolean {
        val p = activeProfile.value ?: return false
        if (p.id != t.profileId) return false
        flushDeltas(t)
        bg.remove(t.sessionId); publishBg()
        val client = web[p.id]?.backend?.client
        if (client?.state?.value !is WebState.Connected || client.connectionGeneration != t.conn) return false
        liveConn = t.conn
        liveSessionId = t.sessionId; executionGeneration = t.generation; webAssistantId = t.assistantId
        _current.value = t.conv; _prompts.value = t.prompts; _activity.value = t.activity; _streaming.value = t.streaming
        return true
    }

    private fun bgFor(c: Conversation): BgTurn? = bg.values.firstOrNull { b ->
        b.profileId == c.profileId && (b.storedId != null && b.storedId == (c.serverSessionId ?: c.id) || b.conv?.id == c.id)
    }

    init {
        runCatching {
            application.getSystemService(ConnectivityManager::class.java)?.registerDefaultNetworkCallback(netCallback)
        }
        viewModelScope.launch {
            activeProfile.distinctUntilChanged { a, b -> a?.connectionKey() == b?.connectionKey() }.collect { p -> reloadConversations(p, selectLatest = true) }
        }
    }

    private val Profile.isWeb get() = serverType == ServerType.WEB

    // ---------- Navigation ----------
    fun navigate(s: Screen) { _screen.value = s; _testResult.value = null }

    init {
        // Page d'un agent non actif quittée : sa connexion (ouverte pour lire ses réglages) est refermée.
        viewModelScope.launch {
            var open: String? = null
            _screen.collect { now ->
                if (now is Screen.EditServer) return@collect // retour probable sur la page de l'agent
                val id = (now as? Screen.AgentSettings)?.profileId
                open?.takeIf { it != id }?.let { releaseIdle(it) }
                open = id
            }
        }
    }

    private fun releaseIdle(profileId: String) {
        if (profileId == activeProfile.value?.id || bg.values.any { it.profileId == profileId }) return
        web.remove(profileId)?.let { closeEntry(it, logout = true) }
    }
    fun back() {
        _screen.value = when (val s = _screen.value) {
            is Screen.EditServer -> if (profiles.value.isEmpty()) s else s.from.orChat()
            Screen.Servers -> Screen.AppSettings
            is Screen.AgentSettings -> s.from.orChat()
            Screen.AppSettings -> Screen.Chat
            Screen.Chat -> Screen.Chat
        }
        _testResult.value = null
    }

    /** Écran de retour encore valable (une page d'agent supprimé renvoie au chat). */
    private fun Screen.orChat(): Screen = when (this) {
        is Screen.AgentSettings -> if (profilesRepo.get(profileId) != null) this else Screen.Chat
        is Screen.EditServer -> if (isNew || profilesRepo.get(base.id) != null) this else Screen.Servers
        else -> this
    }

    private fun firstServer() = Screen.EditServer(Profile(name = "Hermes"), isNew = true, from = Screen.Chat)
    fun consumeToast() { _toast.value = null }

    // ---------- Préférences de l'appli ----------
    val settings = app.settings.settings
    fun updateSettings(f: (com.alcabat.hermesconnector.data.AppSettings) -> com.alcabat.hermesconnector.data.AppSettings) = app.settings.update(f)
    fun showToast(msg: String) { _toast.value = msg }

    // ---------- Profils ----------
    fun selectProfile(id: String) {
        if (id == activeProfile.value?.id) return
        detach()
        profilesRepo.setActive(id)
        val p = profilesRepo.get(id)
        val vpn = vpnState.value
        if (vpn is VpnState.Up && vpn.profileId != id) viewModelScope.launch { wireGuard.disconnect() }
        if (p?.connectionMode == ConnectionMode.WIREGUARD) connectVpn()
    }

    fun saveProfile(p: Profile) {
        if (p.connectionMode == ConnectionMode.WIREGUARD) {
            wireGuard.validate(p.wireGuardConfig)?.let { _toast.value = "WireGuard : $it"; return }
        }
        if (p.isWeb) runCatching { HermesWebClient.normalizeBase(p.baseUrl) }.onFailure { _toast.value = "URL invalide"; return }
        // Identifiants modifiés → l'ancienne connexion (et ses cookies) est fermée.
        web.remove(p.id)?.let { closeEntry(it, logout = true) }
        profilesRepo.upsert(p)
        if (profilesRepo.profiles.value.size == 1) profilesRepo.setActive(p.id)
        if (p.id == activeProfile.value?.id) viewModelScope.launch { reloadConversations(p, selectLatest = true) }
        _screen.value = Screen.Servers
    }

    // ---------- Serveurs ----------
    /** Agents (profils locaux) partageant la connexion d'un serveur. */
    fun serverAgents(key: String) = profiles.value.filter { it.serverKey() == key }

    private fun validConnection(p: Profile): Boolean {
        if (p.connectionMode == ConnectionMode.WIREGUARD) {
            wireGuard.validate(p.wireGuardConfig)?.let { _toast.value = "WireGuard : $it"; return false }
        }
        if (p.isWeb) runCatching { HermesWebClient.normalizeBase(p.baseUrl) }.onFailure { _toast.value = "URL invalide"; return false }
        return true
    }

    /**
     * Enregistre la connexion d'un serveur. Nouveau serveur : crée son premier agent (agent par défaut).
     * Serveur existant : applique adresse, identifiants et tunnel à tous ses agents.
     */
    fun saveServer(old: Profile, conn: Profile, isNew: Boolean, from: Screen = Screen.Servers) {
        if (!validConnection(conn)) return
        if (isNew) {
            val p = conn.copy(name = conn.name.ifBlank { if (conn.isWeb) "Hermes" else "Hermes (API)" })
            profilesRepo.upsert(p)
            if (profilesRepo.profiles.value.size == 1 || activeProfile.value == null) profilesRepo.setActive(p.id)
            _screen.value = if (from == Screen.Chat) Screen.Chat else Screen.Servers
            _toast.value = "Serveur ajouté — « Actualiser » liste ses autres agents"
            return
        }
        val key = old.serverKey()
        serverAgents(key).forEach { a ->
            val np = a.copy(
                baseUrl = conn.baseUrl, username = conn.username, password = conn.password, apiKey = conn.apiKey,
                connectionMode = conn.connectionMode, wireGuardConfig = conn.wireGuardConfig,
            )
            // Identifiants modifiés → l'ancienne connexion (et ses cookies) est fermée.
            if (np.connectionKey() != a.connectionKey()) web.remove(a.id)?.let { closeEntry(it, logout = true) }
            profilesRepo.upsert(np)
            if (a.id == activeProfile.value?.id && np.connectionKey() != a.connectionKey()) {
                viewModelScope.launch { reloadConversations(np, selectLatest = true) }
            }
        }
        _checks.update { it - key }
        _screen.value = from.orChat()
    }

    /** Supprime un serveur : tous ses agents et leurs conversations locales. */
    fun deleteServer(key: String) {
        serverAgents(key).forEach { removeProfile(it) }
        _checks.update { it - key }
        _screen.value = if (profiles.value.isEmpty()) firstServer() else Screen.Servers
    }

    /** Vérification d'un serveur depuis « Serveurs et agents » (bouton Actualiser). */
    data class ServerCheck(
        val loading: Boolean = true,
        val ok: Boolean? = null,
        val message: String = "",
        /** Agents du serveur pas encore ajoutés à l'appli. */
        val newAgents: List<RemoteAgent> = emptyList(),
        /** Routes (profil Hermes) des agents locaux introuvables sur le serveur. */
        val missing: Set<String> = emptySet(),
    )
    private val _checks = MutableStateFlow<Map<String, ServerCheck>>(emptyMap())
    val serverChecks = _checks.asStateFlow()

    private val autoChecked = mutableSetOf<String>()

    /**
     * Première ouverture de « Serveurs et agents » depuis le lancement : une vérification par serveur,
     * sans demande d'autorisation ni ouverture de tunnel WireGuard (ceux-là restent à « Actualiser »).
     */
    fun checkServersOnce() {
        profiles.value.groupBy { it.serverKey() }.forEach { (key, agents) ->
            if (!autoChecked.add(key) || _checks.value.containsKey(key)) return@forEach
            val p = agents.first()
            if (LocalNetwork.needsPermission(getApplication(), p)) return@forEach
            if (p.connectionMode == ConnectionMode.WIREGUARD && (vpnState.value as? VpnState.Up)?.profileId !in agents.map { it.id }) return@forEach
            refreshServer(key)
        }
    }

    /** Vérifie la connexion et, pour Hermes Web, récupère la liste des agents du serveur. */
    fun refreshServer(key: String) {
        val p = serverAgents(key).firstOrNull() ?: return
        if (_checks.value[key]?.loading == true) return
        if (!localNetworkOk(p) { refreshServer(key) }) {
            _checks.update { it + (key to ServerCheck(false, false, "Autorisez l'accès au réseau local (Android 17) puis réessayez.")) }
            return
        }
        fun done(c: ServerCheck) = _checks.update { it + (key to c.copy(loading = false)) }
        _checks.update { it + (key to ServerCheck()) }
        viewModelScope.launch {
            if (p.connectionMode == ConnectionMode.TAILSCALE && !tailscaleOk(p, prompt = false)) {
                done(ServerCheck(ok = false, message = "Tailscale n'est pas connecté.")); return@launch
            }
            if (p.connectionMode == ConnectionMode.WIREGUARD) {
                if (wireGuard.permissionIntent() != null) { _needVpnPermission.value = true; done(ServerCheck(ok = false, message = "Autorisez le VPN puis réessayez.")); return@launch }
                if (!wireGuard.connect(p)) { done(ServerCheck(ok = false, message = "Tunnel WireGuard indisponible.")); return@launch }
            }
            if (!p.isWeb) {
                val r = client.testConnection(p)
                done(ServerCheck(ok = r.ok, message = if (r.ok) "Connecté" else r.details.lineSequence().firstOrNull().orEmpty()))
                return@launch
            }
            val c = try { HermesWebClient(p.baseUrl, p.username, p.password, tunneled = p.connectionMode != ConnectionMode.DIRECT) } catch (e: HermesWebException) {
                done(ServerCheck(ok = false, message = e.message.orEmpty())); return@launch
            }
            try {
                val agents = HermesWebBackend(c).listAgents()
                if (agents == null) {
                    done(ServerCheck(ok = true, message = "Connecté — ce serveur ne publie pas la liste des agents."))
                } else {
                    val local = serverAgents(key)
                    val routes = agents.map { it.route() }.toSet()
                    val fresh = agents.filterNot { agentAlreadyAdded(p, it) }
                    done(
                        ServerCheck(
                            ok = true,
                            message = "Connecté · ${agents.size} agent${if (agents.size > 1) "s" else ""} sur le serveur" +
                                if (fresh.isEmpty()) " · tous ajoutés" else "",
                            newAgents = fresh,
                            missing = local.map { it.hermesProfile.trim() }.filter { it !in routes }.toSet(),
                        ),
                    )
                }
            } catch (e: HermesWebException) {
                done(ServerCheck(ok = false, message = e.message.orEmpty()))
            } finally {
                c.close(logout = true)
            }
        }
    }

    /** Ajoute un agent découvert par « Actualiser » (mêmes adresse, identifiants et connexion). */
    fun addServerAgent(key: String, a: RemoteAgent) {
        val base = serverAgents(key).firstOrNull() ?: return
        if (agentAlreadyAdded(base, a)) return
        profilesRepo.upsert(newAgentFrom(base, a.displayName, a.route()))
        _checks.update { m -> m[key]?.let { m + (key to it.copy(newAgents = it.newAgents - a)) } ?: m }
        _toast.value = "${a.displayName} ajouté"
    }

    /** Serveur API OpenAI : ajoute un agent (profil Hermes de la gateway) puis ouvre sa page. */
    fun addOpenAiAgent(key: String) {
        val base = serverAgents(key).firstOrNull() ?: return
        val np = newAgentFrom(base, "Agent ${serverAgents(key).size + 1}", "")
        profilesRepo.upsert(np)
        openAgentSettings(np.id, Screen.Servers)
    }

    private fun newAgentFrom(base: Profile, name: String, route: String) = Profile(
        name = name, serverType = base.serverType, baseUrl = base.baseUrl, username = base.username, password = base.password,
        apiKey = base.apiKey, hermesProfile = route, model = base.model, connectionMode = base.connectionMode,
        wireGuardConfig = base.wireGuardConfig, suggestions = base.suggestions,
    )

    /** Réglages locaux d'un agent (nom, routage, raccourcis…) ; la connexion se règle au niveau du serveur. */
    fun saveAgent(p: Profile) {
        val old = profilesRepo.get(p.id) ?: return
        if (p.name.isBlank()) { _toast.value = "Nom requis"; return }
        if (p.connectionKey() != old.connectionKey()) web.remove(p.id)?.let { closeEntry(it, logout = true) }
        profilesRepo.upsert(p)
        if (p.id == activeProfile.value?.id && p.connectionKey() != old.connectionKey()) {
            viewModelScope.launch { reloadConversations(p, selectLatest = true) }
        }
        if (p.isWeb && p.hermesProfile != old.hermesProfile) loadAgentSettings()
        _toast.value = "Agent enregistré"
    }

    /** Retire un agent de l'appli (il reste sur le serveur). */
    fun deleteAgent(p: Profile) {
        removeProfile(p)
        _screen.value = when {
            profiles.value.isEmpty() -> firstServer()
            else -> ((_screen.value as? Screen.AgentSettings)?.from ?: Screen.Chat).orChat()
        }
    }

    private fun removeProfile(p: Profile) {
        viewModelScope.launch { convRepo.deleteForProfile(p.id) }
        web.remove(p.id)?.let { closeEntry(it, logout = true) }
        profilesRepo.delete(p.id)
    }

    // ---------- Raccourcis de démarrage ----------
    /** Envoie directement le prompt du raccourci. */
    fun sendSuggestion(s: Suggestion): Boolean = send(s.prompt)

    /** Modifie les raccourcis du profil actif sans relancer la connexion. */
    fun updateSuggestions(list: List<Suggestion>) {
        val p = activeProfile.value ?: return
        profilesRepo.upsert(p.copy(suggestions = list))
    }

    /** Longueur maximale lue pendant un appel (0 = toute la réponse) ; réglage local, sans reconnexion. */
    fun setCallMaxChars(profileId: String, n: Int) {
        val p = profilesRepo.get(profileId) ?: return
        profilesRepo.upsert(p.copy(callMaxChars = n.coerceAtLeast(0)))
    }

    fun deleteProfile(p: Profile) {
        removeProfile(p)
        if (profiles.value.isEmpty()) _screen.value = firstServer()
    }

    fun testConnection(p: Profile) {
        if (!localNetworkOk(p) { testConnection(p) }) {
            _testResult.value = ConnectionTest(false, "Autorisez l'accès au réseau local (Android 17) puis relancez le test.")
            return
        }
        viewModelScope.launch {
            _testing.value = true
            _testResult.value = null
            try {
                if (p.connectionMode == ConnectionMode.TAILSCALE && !tailscaleOk(p, prompt = false)) {
                    _testResult.value = ConnectionTest(false, buildString {
                        append(if (tailscaleInstalled()) "Tailscale n'est pas connecté : ouvrez l'appli Tailscale et activez-la, puis relancez le test."
                        else "L'application Tailscale n'est pas installée : installez-la (Play Store) et connectez-vous à votre tailnet.")
                    }); return@launch
                }
                if (p.connectionMode == ConnectionMode.WIREGUARD) {
                    wireGuard.validate(p.wireGuardConfig)?.let {
                        _testResult.value = ConnectionTest(false, "Configuration WireGuard invalide : $it"); return@launch
                    }
                    if (wireGuard.permissionIntent() != null) {
                        _needVpnPermission.value = true
                        _testResult.value = ConnectionTest(false, "Autorisez la connexion VPN puis relancez le test."); return@launch
                    }
                    if (!wireGuard.connect(p)) {
                        _testResult.value = ConnectionTest(false, "Échec du tunnel WireGuard : ${(vpnState.value as? VpnState.Error)?.message}"); return@launch
                    }
                }
                val r = if (p.isWeb) testWeb(p) else client.testConnection(p)
                _testResult.value = if (p.connectionMode == ConnectionMode.TAILSCALE) r.copy(details = r.details + tailscaleNotes(p, r.ok)) else r
            } finally {
                _testing.value = false
            }
        }
    }

    private fun tailscaleNotes(p: Profile, ok: Boolean): String = buildString {
        val tailnet = Tailscale.isTailnet(p)
        append("\n\nTailscale : VPN actif ✓")
        if (!tailnet) {
            append("\nℹ️ Adresse hors tailnet : elle n'est joignable via Tailscale que si une machine de la maison annonce ce sous-réseau (subnet router). ")
            append("Plus simple : utilisez le nom MagicDNS (machine.votre-tailnet.ts.net) ou l'IP 100.x du serveur.")
        }
        val url = p.baseUrl.trim()
        if (url.startsWith("http://") && tailnet) {
            append("\nℹ️ HTTP via Tailscale : le trafic est déjà chiffré par WireGuard. Pour un vrai HTTPS, « tailscale serve » publie Hermes en https://<machine>.ts.net avec un certificat valide.")
        }
        if (!ok && tailnet) append("\nSi la connexion échoue : vérifiez que le serveur apparaît « Connected » dans l'appli Tailscale et que Hermes écoute sur l'interface Tailscale (pas seulement 127.0.0.1).")
    }

    private suspend fun testWeb(p: Profile): ConnectionTest {
        val c = try { HermesWebClient(p.baseUrl, p.username, p.password, tunneled = p.connectionMode != com.alcabat.hermesconnector.data.ConnectionMode.DIRECT) } catch (e: HermesWebException) { return ConnectionTest(false, e.message.orEmpty()) }
        return try {
            val st = c.status()
            val auth = (st["auth_required"] as? JsonPrimitive)?.contentOrNull ?: "?"
            c.ensureConnected()
            val canonical = c.isCanonical
            val ready = c.readyReceived
            // Un vrai appel RPC, puis une courte attente : vérifie que le serveur garde la socket ouverte.
            val list = runCatching { HermesWebBackend(c, p.hermesProfile).listSessions(200).size }
            delay(3000)
            val stillOpen = c.state.value is WebState.Connected
            val ok = list.isSuccess && stillOpen
            ConnectionTest(ok, buildString {
                append("Serveur joignable (authentification requise : $auth)\n")
                append("Connexion et ouverture WebSocket OK\n")
                append("Contrat : ${if (canonical) "canonical (hermes-gateway-v1)" else "legacy"}")
                if (!ready) append(" — ⚠️ gateway.ready non reçu")
                list.onSuccess { append("\nSessions visibles : $it") }
                list.onFailure { append("\n❌ Appel session.list : ${it.message}") }
                if (!stillOpen) append("\n❌ Le serveur a fermé le WebSocket : ${c.lastDisconnect ?: "motif inconnu"}")
                if (p.baseUrl.trim().startsWith("http://") && p.connectionMode == ConnectionMode.DIRECT) {
                    append("\n⚠️ HTTP non chiffré : utilisez HTTPS ou le tunnel WireGuard hors du réseau local.")
                }
            })
        } catch (e: HermesWebException) {
            ConnectionTest(false, e.message.orEmpty())
        } finally {
            c.close(logout = true)
        }
    }

    // ---------- VPN ----------
    fun connectVpn() {
        val p = activeProfile.value ?: return
        if (p.connectionMode != ConnectionMode.WIREGUARD) return
        if (wireGuard.permissionIntent() != null) { _needVpnPermission.value = true; return }
        viewModelScope.launch {
            if (!wireGuard.connect(p)) {
                val reason = "Tunnel WireGuard indisponible : ${(vpnState.value as? VpnState.Error)?.message ?: "échec"}"
                _toast.value = reason
                if (pendingSendAfterVpn) { pendingSendAfterVpn = false; failDraft(reason) }
            } else {
                if (pendingSendAfterVpn) { pendingSendAfterVpn = false; resumeSend() }
                else if (p.isWeb) reloadConversations(p, selectLatest = false)
            }
        }
    }

    fun disconnectVpn() { viewModelScope.launch { wireGuard.disconnect() } }

    fun onVpnPermissionResult(granted: Boolean) {
        _needVpnPermission.value = false
        if (granted) connectVpn() else {
            _toast.value = "Autorisation VPN refusée"
            if (pendingSendAfterVpn) { pendingSendAfterVpn = false; failDraft("Autorisation VPN refusée : message non envoyé.") }
        }
    }

    private fun vpnReady(p: Profile): Boolean {
        if (p.connectionMode != ConnectionMode.WIREGUARD) return true
        val v = vpnState.value
        return v is VpnState.Up && v.profileId == p.id
    }

    // ---------- Serveur web ----------
    private fun fingerprint(p: Profile) = listOf(p.baseUrl.trim(), p.username, p.password.hashCode().toString(), p.hermesProfile.trim(), p.connectionMode.name, com.alcabat.hermesconnector.net.TrustStore.version).joinToString("|")

    private fun backendFor(p: Profile): HermesWebBackend {
        val fp = fingerprint(p)
        web[p.id]?.let { if (it.fingerprint == fp) return it.backend else closeEntry(it, logout = true) }
        val backend = HermesWebBackend(HermesWebClient(p.baseUrl, p.username, p.password, tunneled = p.connectionMode != com.alcabat.hermesconnector.data.ConnectionMode.DIRECT), p.hermesProfile)
        val jobs = listOf(
            viewModelScope.launch { backend.client.events.collect { routeWebEvent(p.id, backend, it) } },
            viewModelScope.launch { backend.client.serverRequests.collect { onServerRequest(p.id, backend, it) } },
            viewModelScope.launch {
                backend.client.state.collect { st ->
                    // Connexion perdue : les tours mis de côté seront relus depuis le serveur à la réouverture.
                    if ((st is WebState.Disconnected || st is WebState.Failed) && bg.values.removeAll { it.profileId == p.id }) publishBg()
                    if (activeProfile.value?.id == p.id) {
                        _webState.value = st
                        if ((st is WebState.Disconnected || st is WebState.Failed) && _streaming.value && liveSessionId != null) reconnectAndReconcile(backend)
                    }
                }
            },
        )
        web[p.id] = WebEntry(fp, backend, jobs)
        return backend
    }

    private fun closeEntry(e: WebEntry, logout: Boolean) {
        e.jobs.forEach { it.cancel() }
        e.backend.client.close(logout)
    }

    private fun onServerRequest(profileId: String, backend: HermesWebBackend, req: ServerRequest) {
        val prompt = backend.legacyPrompt(req)
        if (prompt == null) {
            // Demande non prise en charge par l'appli : refus explicite pour ne pas bloquer l'agent.
            backend.client.fail(req.id, -32601, "Non pris en charge par l'application Android : ${req.method}")
            return
        }
        val parked = bg[prompt.sessionId]?.takeIf { it.profileId == profileId }
        if (parked != null && !(activeProfile.value?.id == profileId && liveSessionId == parked.sessionId)) {
            if (parked.prompts.none { it.key == prompt.key }) { parked.prompts = parked.prompts + prompt; notifyBgPrompt(parked, prompt); publishBg() }
            return
        }
        if (activeProfile.value?.id != profileId) return
        _prompts.update { list -> if (list.any { it.key == prompt.key }) list else list + prompt }
    }

    private fun updateAssistant(t: Turn = fg, transform: (ChatMessage) -> ChatMessage) {
        val id = t.assistantId ?: return
        t.updateConv { c -> c?.copy(messages = c.messages.map { if (it.id == id) transform(it) else it }) }
    }

    private fun ensureAssistant(t: Turn = fg): String {
        t.assistantId?.let { id -> if (t.conv?.messages?.any { it.id == id } == true) return id }
        val m = ChatMessage(role = Role.ASSISTANT, content = "")
        t.updateConv { c -> c?.copy(messages = c.messages + m) }
        t.assistantId = m.id
        return m.id
    }

    // Fragments de texte regroupés (~50 ms) : un seul rafraîchissement de l'écran pour plusieurs
    // fragments, au lieu de re-découper et re-mettre en page toute la réponse à chacun.
    private class Pending { val content = StringBuilder(); val reasoning = StringBuilder() }
    private val pendingDeltas = LinkedHashMap<Turn, Pending>()
    private var flushJob: Job? = null

    /** ~20 rafraîchissements/s pour une réponse courte, moins pour une longue (tout le texte est remis en page). */
    private fun flushDelay(length: Int) = when {
        length < 2_000 -> 50L
        length < 8_000 -> 90L
        else -> 140L
    }

    private fun queueDelta(turn: Turn, text: String, reasoning: Boolean) {
        val p = pendingDeltas.getOrPut(turn) { Pending() }
        (if (reasoning) p.reasoning else p.content).append(text)
        if (flushJob?.isActive != true) flushJob = viewModelScope.launch { delay(flushDelay(turn.conv?.messages?.lastOrNull()?.content?.length ?: 0)); flushDeltas() }
    }

    /** Applique les fragments en attente (de [only], ou de tous les tours). */
    private fun flushDeltas(only: Turn? = null) {
        val turns = if (only != null) listOfNotNull(only.takeIf { it in pendingDeltas }) else pendingDeltas.keys.toList()
        for (t in turns) {
            val p = pendingDeltas.remove(t) ?: continue
            if (p.content.isEmpty() && p.reasoning.isEmpty()) continue
            ensureAssistant(t)
            updateAssistant(t) { it.copy(content = it.content + p.content, reasoning = it.reasoning + p.reasoning) }
        }
        if (pendingDeltas.isEmpty()) { flushJob?.cancel(); flushJob = null }
    }

    private fun str(e: GatewayEvent, k: String) = (e.payload[k] as? JsonPrimitive)?.contentOrNull
    private fun toolId(e: GatewayEvent) = str(e, "tool_id") ?: str(e, "tool_call_id") ?: str(e, "call_id") ?: str(e, "id")

    private fun List<ToolStep>.indexFor(id: String?, name: String?): Int =
        if (id != null && any { it.id == id }) indexOfLast { it.id == id }
        else indexOfLast { it.state == ToolState.RUNNING && (name == null || it.name == name) }

    private fun List<ToolStep>.withDetail(id: String?, name: String?, detail: String): List<ToolStep> {
        val i = indexFor(id, name)
        return if (i < 0) this else toMutableList().also { it[i] = it[i].copy(detail = detail) }
    }

    private fun List<ToolStep>.finish(id: String?, name: String?, failed: Boolean, summary: String?): List<ToolStep> {
        val i = indexFor(id, name)
        if (i < 0) return this
        return toMutableList().also {
            val t = it[i]
            it[i] = t.copy(
                state = if (failed) ToolState.ERROR else ToolState.DONE,
                durationMs = System.currentTimeMillis() - t.startedAt,
                detail = summary?.take(200) ?: t.detail,
            )
        }
    }

    private fun List<ToolStep>.settle() = map { if (it.state == ToolState.RUNNING) it.copy(state = ToolState.DONE, durationMs = System.currentTimeMillis() - it.startedAt) else it }

    private fun onWebEvent(backend: HermesWebBackend, e: GatewayEvent, turn: Turn = fg) {
        val sid = turn.sessionId
        if (e.type == "sessions.changed") {
            if (turn === fg) {
                scheduleRemoteList(backend)
                activeProfile.value?.takeIf { it.isWeb && inboxByProfile.value[it.id]?.available == true }?.let { scheduleInbox(it) }
            }
            return
        }
        if (sid == null || (e.sessionId != null && e.sessionId != sid)) return
        e.executionGeneration?.let { g -> if (g >= (turn.generation ?: -1)) turn.generation = g }
        // Tout autre événement passe après le texte déjà reçu (ordre conservé).
        if (e.type != "message.delta" && e.type != "reasoning.delta" && e.type != "thinking.delta") flushDeltas(turn)
        when (e.type) {
            "message.start" -> { turn.streaming = true; ensureAssistant(turn) }
            "message.delta" -> {
                val t = str(e, "text") ?: return
                queueDelta(turn, t, reasoning = false); turn.activity = null
            }
            "reasoning.delta", "thinking.delta" -> {
                val t = str(e, "text") ?: return
                queueDelta(turn, t, reasoning = true)
            }
            "tool.start" -> {
                val name = str(e, "name") ?: str(e, "tool") ?: "outil"
                val detail = str(e, "context") ?: str(e, "preview") ?: ""
                ensureAssistant(turn)
                val id = toolId(e) ?: "$name-${System.nanoTime()}"
                updateAssistant(turn) { m -> m.copy(tools = m.tools.filterNot { it.id == id } + ToolStep(id, name, detail.take(200))) }
                turn.activity = "$name…"
            }
            "tool.progress" -> {
                val msg = str(e, "message") ?: str(e, "preview")
                if (msg != null) updateAssistant(turn) { m -> m.copy(tools = m.tools.withDetail(toolId(e), str(e, "name"), msg.take(200))) }
                turn.activity = (str(e, "name") ?: "outil") + (msg?.let { " · ${it.take(60)}" } ?: "")
            }
            "tool.complete" -> {
                val failed = str(e, "error") != null || str(e, "status") == "error"
                updateAssistant(turn) { m -> m.copy(tools = m.tools.finish(toolId(e), str(e, "name"), failed, str(e, "summary"))) }
                turn.activity = "Hermes réfléchit…"
            }
            "status.update" -> str(e, "text")?.let { turn.activity = it }
            "message.complete" -> {
                val final = str(e, "text")
                val err = str(e, "error") ?: str(e, "failure_reason")?.takeIf { str(e, "status") == "error" }
                ensureAssistant(turn)
                updateAssistant(turn) {
                    var content = if (!final.isNullOrBlank()) final else it.content
                    if (err != null) content = (content + "\n\n⚠️ $err").trim()
                    it.copy(content = content, reasoning = str(e, "reasoning") ?: it.reasoning, error = err != null && content.startsWith("⚠️"))
                }
                finishWebTurn(turn)
            }
            "error" -> {
                ensureAssistant(turn)
                updateAssistant(turn) { it.copy(content = (it.content + "\n\n⚠️ " + (str(e, "message") ?: "Erreur")).trim(), error = it.content.isBlank()) }
                finishWebTurn(turn)
            }
            "approval.request", "clarify.request" -> {
                backend.canonicalPrompt(e.type, sid, e.payload, e.executionGeneration ?: turn.generation)?.let { p ->
                    turn.updatePrompts { l -> if (l.any { it.key == p.key }) l else l + p }
                }
            }
            "approval.cancelled" -> {
                val ids = (e.payload["request_ids"] as? kotlinx.serialization.json.JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.orEmpty()
                turn.updatePrompts { l -> l.filterNot { it.key in ids || (ids.isEmpty() && it.kind == InteractivePrompt.Kind.APPROVAL) } }
            }
            "request.cancel" -> str(e, "id")?.let { id -> turn.updatePrompts { l -> l.filterNot { it.key == id } } }
            "session.title" -> str(e, "title")?.let { t -> turn.updateConv { it?.copy(title = t) } }
            else -> if (e.type.endsWith(".settled")) str(e, "prompt_id")?.let { id -> turn.updatePrompts { l -> l.filterNot { it.key == id } } }
        }
    }

    // ---------- Notifications (appli en arrière-plan / téléphone verrouillé) ----------
    private val notifiedPrompts = mutableSetOf<String>()
    init { startNotificationWatchers() } // après la déclaration ci-dessus (ordre d'initialisation)

    /** Contenu des notifications masqué : réglage global de l'appli, ou de cet agent. */
    private fun notifHidden(profileId: String?) =
        settings.value.hideNotificationContent || profilesRepo.get(profileId)?.hideNotifications == true

    /** Masquer (ou non) le contenu des notifications d'un agent ; réglage local, sans reconnexion. */
    fun setHideNotifications(profileId: String, hide: Boolean) {
        val p = profilesRepo.get(profileId) ?: return
        profilesRepo.upsert(p.copy(hideNotifications = hide))
    }

    private fun notifyReply(m: ChatMessage?) {
        if (app.foreground || m == null) return
        if (m.content.isBlank() && !m.error) return
        Notifier.reply(app, activeProfile.value?.name ?: "Hermes", m.content, m.error, hidden = notifHidden(activeProfile.value?.id))
    }

    private fun startNotificationWatchers() {
        // Service au premier plan pendant un tour : garde la connexion téléphone verrouillé.
        viewModelScope.launch {
            combine(_streaming, _prompts, _bgBusy) { s, p, b -> s || p.isNotEmpty() || b.working.isNotEmpty() || b.waiting.isNotEmpty() }.distinctUntilChanged().collect { busy ->
                if (busy) WorkService.start(app, activeProfile.value?.name ?: "Hermes") else WorkService.stop(app)
            }
        }
        // Nouvelle demande d'autorisation / question → notification si l'appli n'est pas à l'écran.
        viewModelScope.launch {
            _prompts.collect { list ->
                notifiedPrompts.retainAll(list.map { it.key }.toSet())
                list.filter { it.key !in notifiedPrompts }.forEach { pr ->
                    notifiedPrompts += pr.key
                    if (!app.foreground) {
                        val approval = pr.kind == InteractivePrompt.Kind.APPROVAL
                        Notifier.approval(
                            app, activeProfile.value?.name ?: "Hermes",
                            if (approval) "autorisation requise" else "une question pour vous",
                            if (approval) listOfNotNull(pr.description, pr.command).joinToString(" — ") else pr.questions.firstOrNull()?.question,
                            hidden = notifHidden(activeProfile.value?.id),
                        )
                    }
                }
            }
        }
    }

    private fun finishWebTurn(t: Turn = fg) {
        if (t is BgTurn) {
            // Tour terminé pendant qu'on regardait ailleurs : on prévient, l'historique serveur fait foi.
            val m = t.assistantId?.let { id -> t.conv?.messages?.firstOrNull { it.id == id } }
            val name = profiles.value.firstOrNull { it.id == t.profileId }?.name ?: "Hermes"
            if (app.foreground) _toast.value = "$name a terminé : « ${t.conv?.title ?: "conversation"} »"
            else if (m != null && (m.content.isNotBlank() || m.error)) Notifier.reply(app, name, m.content, m.error, hidden = notifHidden(t.profileId))
            bg.remove(t.sessionId)
            publishBg()
            activeProfile.value?.takeIf { it.id == t.profileId && it.isWeb }?.let { p -> scheduleRemoteList(backendFor(p)) }
            return
        }
        if (t.streaming) t.assistantId?.let { id -> notifyReply(t.conv?.messages?.firstOrNull { it.id == id }) }
        // La conversation vient de bouger : l'historique est relu (nouvelle session, titre, ordre).
        activeProfile.value?.takeIf { it.isWeb }?.let { p -> scheduleRemoteList(backendFor(p)) }
        t.streaming = false
        t.activity = null
        t.assistantId?.let { id -> t.updateConv { c -> c?.copy(messages = c.messages.map { if (it.id == id) it.copy(tools = it.tools.settle()) else it }) } }
        t.assistantId = null
        // Une réponse vide (ex. interruption) ne laisse pas de bulle vide.
        t.updateConv { c -> c?.copy(messages = c.messages.filterNot { it.role == Role.ASSISTANT && it.content.isBlank() && it.reasoning.isBlank() && it.tools.isEmpty() }) }
    }

    /** Après une coupure : nouveau ticket, reprise de la session et resynchronisation du transcript — sans renvoyer de prompt. */
    private fun reconnectAndReconcile(backend: HermesWebBackend) {
        if (reconnecting) return
        reconnecting = true
        viewModelScope.launch {
            _activity.value = "Connexion perdue — reconnexion…"
            var attempt = 0
            while (attempt < 5 && liveSessionId != null) {
                delay(1000L shl attempt)
                try {
                    // Sur la nouvelle connexion, l'id live de l'ancienne n'est plus valable : on rouvre par l'id stocké.
                    val s = backend.resume(_current.value?.serverSessionId ?: liveSessionId!!)
                    liveSessionId = s.sessionId
                    liveConn = backend.client.connectionGeneration
                    executionGeneration = s.executionGeneration
                    _current.update { it?.copy(messages = s.messages) }
                    webAssistantId = null
                    _prompts.value = s.prompts
                    if (s.running) { _activity.value = "Hermes travaille…"; ensureAssistant() } else finishWebTurn()
                    break
                } catch (e: HermesWebException) {
                    attempt++
                    if (attempt >= 5) {
                        finishWebTurn()
                        _toast.value = "Reconnexion impossible : ${e.message}"
                    }
                }
            }
            reconnecting = false
        }
    }

    /** Relecture groupée de la liste : une rafale d'événements (fin de tour, titre…) ne fait qu'une requête. */
    private var listJob: Job? = null
    private fun scheduleRemoteList(backend: HermesWebBackend, delayMs: Long = 1_000) {
        listJob?.cancel()
        listJob = viewModelScope.launch { delay(delayMs); refreshRemoteList(backend, quiet = true) }
    }

    private suspend fun refreshRemoteList(backend: HermesWebBackend, quiet: Boolean = false) {
        val p = activeProfile.value ?: return
        try {
            // Ordre du serveur conservé (dernière activité d'abord).
            _conversations.value = backend.listSessions().map {
                Conversation(id = it.id, profileId = p.id, title = it.title, serverSessionId = it.id, remote = true, updatedAt = it.lastActive)
            }
        } catch (e: HermesWebException) {
            if (!quiet) _toast.value = e.message
        }
    }

    // ---------- Conversations ----------
    private suspend fun reloadConversations(p: Profile?, selectLatest: Boolean) {
        if (p == null) { _conversations.value = emptyList(); _current.value = null; return }
        if (p.isWeb) {
            _webState.value = web[p.id]?.backend?.client?.state?.value ?: WebState.Disconnected
            if (_current.value?.profileId != p.id || selectLatest) {
                val parked = bg.values.lastOrNull { it.profileId == p.id }
                if (parked == null || !restoreTurn(parked)) newWebConversation(p)
            }
            _conversations.value = emptyList()
            if (localNetworkOk(p, null)) connectWeb(p, quiet = false)
            return
        }
        val list = convRepo.list(p.id)
        _conversations.value = list
        if (selectLatest || _current.value?.profileId != p.id) {
            _current.value = list.firstOrNull() ?: Conversation(profileId = p.id)
        }
    }

    private fun newWebConversation(p: Profile) {
        liveSessionId = null; executionGeneration = null; webAssistantId = null
        _prompts.value = emptyList()
        _current.value = Conversation(profileId = p.id, remote = true)
    }

    fun refreshConversations(quiet: Boolean = false) {
        val p = activeProfile.value ?: return
        if (p.isWeb && LocalNetwork.needsPermission(getApplication(), p)) { if (!quiet) localNetworkOk(p, null); return }
        viewModelScope.launch { if (p.isWeb) connectWeb(p, quiet) else reloadConversations(p, selectLatest = false) }
    }

    /** Retour au premier plan : rétablit la connexion si elle est tombée pendant la veille. */
    fun onForeground() {
        val p = activeProfile.value ?: return
        if (!p.isWeb || _streaming.value) return
        if (_webState.value is WebState.Connected || _webState.value is WebState.Connecting) return
        refreshConversations(quiet = true)
    }

    /**
     * Ouvre la connexion (tunnel si besoin, login, WebSocket) et relit l'historique. Aucune requête
     * de prompt n'est rejouée : on ne fait que se connecter, avec quelques essais espacés (réseau
     * encore en train de monter au lancement ou au déverrouillage).
     */
    private var connectJob: Job? = null
    private suspend fun connectWeb(p: Profile, quiet: Boolean) {
        if (p.connectionMode == ConnectionMode.WIREGUARD && !vpnReady(p)) {
            if (wireGuard.permissionIntent() != null) { if (!quiet) _needVpnPermission.value = true; return }
            if (!wireGuard.connect(p)) { if (!quiet) _toast.value = "Tunnel WireGuard indisponible"; return }
        }
        if (!tailscaleOk(p, prompt = !quiet)) return
        val backend = backendFor(p)
        connectJob?.cancel()
        connectJob = viewModelScope.launch {
            var attempt = 0
            while (true) {
                try { backend.client.ensureConnected(); break } catch (e: HermesWebException) {
                    if (++attempt >= 4 || activeProfile.value?.id != p.id) {
                        if (!quiet) _toast.value = e.message
                        break
                    }
                    delay(1500L shl (attempt - 1))
                }
            }
        }
        viewModelScope.launch {
            connectJob?.join()
            if (backend.client.state.value is WebState.Connected) {
                scheduleInbox(p, delayMs = 0)
                resyncCurrent(p, backend)
            }
        }
        refreshRemoteList(backend, quiet = true)
        // La liste a pu échouer pendant que le réseau montait : on la relit une fois connecté.
        if (_conversations.value.isEmpty()) {
            connectJob?.join()
            if (backend.client.state.value is WebState.Connected) refreshRemoteList(backend, quiet)
        }
    }

    /**
     * Après une reconnexion (retour de veille, notification) : la conversation affichée est rouverte
     * sur la nouvelle connexion et son contenu relu, pour y retrouver ce que l'agent a fait entre-temps.
     */
    private suspend fun resyncCurrent(p: Profile, backend: HermesWebBackend) {
        val stored = _current.value?.serverSessionId ?: return
        if (activeProfile.value?.id != p.id || liveSessionId == null || liveConn == backend.client.connectionGeneration) return
        if (_streaming.value || draftToSend != null) return
        try {
            val s = backend.resume(stored)
            if (_current.value?.serverSessionId != stored || activeProfile.value?.id != p.id) return
            liveSessionId = s.sessionId
            liveConn = backend.client.connectionGeneration
            executionGeneration = s.executionGeneration
            webAssistantId = null
            _current.update { it?.copy(messages = s.messages, serverSessionId = s.storedId) }
            _prompts.value = s.prompts
            if (s.running) { _streaming.value = true; _activity.value = "Hermes travaille…"; ensureAssistant() }
        } catch (_: HermesWebException) {
            // Rouverte à l'envoi suivant si besoin.
        }
    }

    // ---------- Inbox (comptes rendus des tâches planifiées) ----------
    /** Inbox d'un agent ; [available] = faux tant que le serveur n'a pas répondu à `inbox.list`. */
    data class InboxState(
        val available: Boolean = false,
        val loading: Boolean = false,
        val items: List<InboxItem> = emptyList(),
        val unread: Int = 0,
        val error: String? = null,
    )
    private val inboxByProfile = MutableStateFlow<Map<String, InboxState>>(emptyMap())
    val inbox: StateFlow<InboxState> = combine(inboxByProfile, activeProfile) { m, p -> m[p?.id] ?: InboxState() }
        .stateIn(viewModelScope, SharingStarted.Eagerly, InboxState())
    /** Non lus par agent (badges de la barre latérale). */
    val inboxUnread: StateFlow<Map<String, Int>> = combine(inboxByProfile, activeProfile) { m, _ -> m.mapValues { it.value.unread } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())
    /** Élément de l'Inbox affiché dans la conversation courante (bandeau « rapport planifié »). */
    val currentInboxItem: StateFlow<InboxItem?> = combine(inbox, currentIds) { s, c ->
        val ids = setOfNotNull(c.second, c.first)
        s.items.firstOrNull { it.sessionId in ids }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** Passages déjà vus terminés, par agent : seuls les suivants déclenchent une alerte. */
    private val inboxSettled = mutableMapOf<String, MutableSet<String>>()
    private val inboxJobs = mutableMapOf<String, Job>()

    private fun setInbox(profileId: String, f: (InboxState) -> InboxState) =
        inboxByProfile.update { it + (profileId to f(it[profileId] ?: InboxState())) }

    fun refreshInbox() {
        val p = activeProfile.value?.takeIf { it.isWeb } ?: return
        if (web[p.id]?.backend?.client?.state?.value !is WebState.Connected) { refreshConversations(quiet = true); return }
        scheduleInbox(p, delayMs = 0)
    }

    /** Relit l'Inbox (regroupé : une fin de passage modifie la base plusieurs fois de suite). */
    private fun scheduleInbox(p: Profile, delayMs: Long = 1500) {
        inboxJobs[p.id]?.cancel()
        inboxJobs[p.id] = viewModelScope.launch { delay(delayMs); loadInbox(p) }
    }

    private suspend fun loadInbox(p: Profile) {
        val backend = web[p.id]?.backend ?: return
        setInbox(p.id) { it.copy(loading = true) }
        try {
            val page = backend.listInbox()
            if (page == null) { setInbox(p.id) { InboxState(available = false) }; return }
            val settled = inboxSettled[p.id]
            val finished = page.items.filter { !it.running }
            if (settled != null) announceInbox(p, finished.filter { it.unread && it.sessionId !in settled })
            inboxSettled.getOrPut(p.id) { mutableSetOf() } += finished.map { it.sessionId }
            setInbox(p.id) { InboxState(available = true, items = page.items, unread = page.unreadCount) }
        } catch (e: HermesWebException) {
            setInbox(p.id) { it.copy(loading = false, error = e.message) }
        }
    }

    /** Nouveau compte rendu terminé depuis la dernière lecture (jamais au lancement ni à la reconnexion). */
    private fun announceInbox(p: Profile, fresh: List<InboxItem>) {
        if (fresh.isEmpty()) return
        val hidden = notifHidden(p.id)
        val title = when {
            fresh.size > 1 -> "${p.name} · ${fresh.size} nouveaux comptes rendus"
            hidden -> "${p.name} · nouveau compte rendu"
            else -> "${p.name} · ${fresh[0].jobName}"
        }
        val body = if (fresh.size == 1) fresh[0].preview.ifBlank { "Nouveau compte rendu dans l'Inbox" } else "Ouvrez l'Inbox pour les consulter"
        if (app.foreground) _toast.value = "📬 $title" else Notifier.reply(app, title, body, false, hidden = hidden)
    }

    /** Ouvre le rapport : c'est une session ; y écrire en fait une discussion avec l'agent (une fois le passage terminé). */
    fun openInboxItem(item: InboxItem) {
        val p = activeProfile.value?.takeIf { it.isWeb } ?: return
        if (item.unread) setInboxRead(item, true)
        openConversation(
            Conversation(
                id = item.sessionId, profileId = p.id, title = item.jobName, serverSessionId = item.sessionId,
                remote = true, updatedAt = item.deliveredAt,
            ),
        )
    }

    /** Lu / non lu, appliqué tout de suite puis confirmé par le serveur (annulé en cas d'échec). */
    fun setInboxRead(item: InboxItem, read: Boolean) {
        val p = activeProfile.value?.takeIf { it.isWeb } ?: return
        fun apply(r: Boolean) = setInbox(p.id) { s ->
            val items = s.items.map { if (it.sessionId == item.sessionId) it.copy(unread = !r) else it }
            s.copy(items = items, unread = items.count { it.unread })
        }
        apply(read)
        viewModelScope.launch {
            try { backendFor(p).markInboxRead(item.sessionId, read) } catch (e: HermesWebException) {
                apply(!read); _toast.value = "Inbox : ${e.message}"
            }
        }
    }

    // ---------- Import des agents du serveur ----------
    data class AgentImport(val loading: Boolean = false, val agents: List<RemoteAgent> = emptyList(), val error: String? = null)
    private val _agentImport = MutableStateFlow<AgentImport?>(null)
    val agentImport = _agentImport.asStateFlow()

    /** Se connecte avec l'identifiant du profil et liste les agents (profils Hermes) qu'il peut utiliser. */
    fun fetchAgents(p: Profile) {
        if (!localNetworkOk(p) { fetchAgents(p) }) return
        viewModelScope.launch {
            _agentImport.value = AgentImport(loading = true)
            if (p.connectionMode == ConnectionMode.TAILSCALE && !tailscaleOk(p, prompt = false)) {
                _agentImport.value = AgentImport(error = "Tailscale n'est pas connecté."); return@launch
            }
            if (p.connectionMode == ConnectionMode.WIREGUARD) {
                if (wireGuard.permissionIntent() != null) { _needVpnPermission.value = true; _agentImport.value = AgentImport(error = "Autorisez le VPN puis réessayez."); return@launch }
                if (!wireGuard.connect(p)) { _agentImport.value = AgentImport(error = "Tunnel WireGuard indisponible."); return@launch }
            }
            val c = try { HermesWebClient(p.baseUrl, p.username, p.password, tunneled = p.connectionMode != com.alcabat.hermesconnector.data.ConnectionMode.DIRECT) } catch (e: HermesWebException) {
                _agentImport.value = AgentImport(error = e.message); return@launch
            }
            try {
                val agents = HermesWebBackend(c).listAgents()
                _agentImport.value = when {
                    agents == null -> AgentImport(error = "Ce serveur ne publie pas la liste des agents (version de Hermes trop ancienne ?).")
                    agents.isEmpty() -> AgentImport(error = "Aucun agent visible avec cet identifiant.")
                    else -> AgentImport(agents = agents)
                }
            } catch (e: HermesWebException) {
                _agentImport.value = AgentImport(error = e.message)
            } finally {
                c.close(logout = true)
            }
        }
    }

    fun clearAgentImport() { _agentImport.value = null }

    // ---------- Paramètres de l'agent ----------
    data class AgentSettingsState(
        val profileId: String,
        val loading: Boolean = true,
        val error: String? = null,
        val agent: RemoteAgent? = null,
        val soul: AgentSoul? = null,
        val usage: AgentUsage? = null,
        val providers: List<ModelProvider>? = null,
        val providersLoading: Boolean = false,
        val providersError: String? = null,
        /** Champ en cours d'enregistrement : "soul", "description" ou "model". */
        val saving: String? = null,
        /** Compétences, outils et applis connectées ; null = route absente sur ce serveur. */
        val skills: List<AgentCapability>? = null,
        val toolsets: List<AgentCapability>? = null,
        val apps: List<AgentCapability>? = null,
        val capsLoading: Boolean = false,
        /** Capacités dont la bascule est en cours d'envoi (clé : kind/nom). */
        val toggling: Set<String> = emptySet(),
    )
    private val _agentSettings = MutableStateFlow<AgentSettingsState?>(null)
    val agentSettings = _agentSettings.asStateFlow()

    /** Ouvre la page d'un agent (l'agent actif par défaut) ; un agent API OpenAI n'a que ses réglages locaux. */
    fun openAgentSettings(profileId: String? = activeProfile.value?.id, from: Screen = _screen.value) {
        val p = profilesRepo.get(profileId) ?: return
        navigate(Screen.AgentSettings(p.id, if (from is Screen.AgentSettings) from.from else from))
        if (_agentSettings.value?.profileId != p.id) _agentSettings.value = null
        loadAgentSettings()
    }

    /** Agent de la page « Agents › <nom> » ouverte (Hermes Web seulement : réglages côté serveur). */
    private fun settingsTarget(): Profile? =
        (_screen.value as? Screen.AgentSettings)?.let { profilesRepo.get(it.profileId) }?.takeIf { it.isWeb }

    private inline fun updateSettings(id: String, f: (AgentSettingsState) -> AgentSettingsState) {
        _agentSettings.update { s -> if (s?.profileId == id) f(s) else s }
    }

    fun loadAgentSettings() {
        val p = settingsTarget() ?: return
        if (!localNetworkOk(p) { loadAgentSettings() }) return
        _agentSettings.value = AgentSettingsState(p.id)
        viewModelScope.launch {
            val backend = backendFor(p)
            try {
                val agent = backend.currentAgent()
                    ?: throw HermesWebException(if (p.hermesProfile.isBlank()) "Le serveur ne publie pas ses agents (version de Hermes trop ancienne ?)." else "Agent « ${p.hermesProfile} » introuvable sur ce serveur.")
                updateSettings(p.id) { it.copy(agent = agent) }
                val soul = runCatching { backend.soul(agent.name) }.getOrNull()
                val usage = runCatching { backend.usage() }.getOrNull()
                usage?.let { u ->
                    withContext(Dispatchers.IO) {
                        com.alcabat.hermesconnector.widget.WidgetStore.update(getApplication()) { snap ->
                            snap.copy(stats = snap.stats + (com.alcabat.hermesconnector.widget.WidgetStore.statsKey(p.id, u.days) to
                                com.alcabat.hermesconnector.widget.WStats(u.tokens, u.cost, u.sessions, u.apiCalls, u.days, System.currentTimeMillis())))
                        }
                    }
                }
                updateSettings(p.id) { it.copy(loading = false, soul = soul, usage = usage) }
                loadCapabilities(p, backend)
            } catch (e: HermesWebException) {
                updateSettings(p.id) { it.copy(loading = false, error = e.message) }
            }
        }
    }

    private suspend fun loadCapabilities(p: Profile, backend: HermesWebBackend) {
        updateSettings(p.id) { it.copy(capsLoading = true) }
        val skills = runCatching { backend.skills() }.getOrNull()
        updateSettings(p.id) { it.copy(skills = skills) }
        val apps = runCatching { backend.apps() }.getOrNull()
        updateSettings(p.id) { it.copy(apps = apps) }
        val tools = runCatching { backend.toolsets() }.getOrNull()
        updateSettings(p.id) { it.copy(toolsets = tools, capsLoading = false) }
    }

    private fun AgentCapability.key() = "${kind.name}/$name"

    private fun AgentSettingsState.replace(c: AgentCapability): AgentSettingsState {
        fun List<AgentCapability>?.swap() = this?.map { if (it.kind == c.kind && it.name == c.name) c else it }
        return when (c.kind) {
            AgentCapability.Kind.SKILL -> copy(skills = skills.swap())
            AgentCapability.Kind.TOOLSET -> copy(toolsets = toolsets.swap())
            AgentCapability.Kind.APP -> copy(apps = apps.swap())
        }
    }

    /** Active ou désactive une compétence, un outil ou une appli (affichage immédiat, annulé si le serveur refuse). */
    fun setCapability(c: AgentCapability, enabled: Boolean) {
        val p = settingsTarget() ?: return
        if (_agentSettings.value?.profileId != p.id || c.key() in _agentSettings.value!!.toggling) return
        updateSettings(p.id) { it.replace(c.copy(enabled = enabled)).copy(toggling = it.toggling + c.key()) }
        viewModelScope.launch {
            try {
                backendFor(p).setEnabled(c, enabled)
                updateSettings(p.id) { it.copy(toggling = it.toggling - c.key()) }
            } catch (e: HermesWebException) {
                updateSettings(p.id) { it.replace(c).copy(toggling = it.toggling - c.key()) }
                _toast.value = e.message ?: "Modification impossible"
            }
        }
    }

    private fun saveSetting(field: String, done: String, block: suspend (HermesWebBackend, RemoteAgent) -> Unit, after: (AgentSettingsState) -> AgentSettingsState) {
        val p = settingsTarget() ?: return
        val agent = _agentSettings.value?.takeIf { it.profileId == p.id }?.agent ?: return
        updateSettings(p.id) { it.copy(saving = field) }
        viewModelScope.launch {
            try {
                block(backendFor(p), agent)
                updateSettings(p.id) { after(it).copy(saving = null) }
                _toast.value = done
            } catch (e: HermesWebException) {
                updateSettings(p.id) { it.copy(saving = null) }
                _toast.value = e.message ?: "Enregistrement impossible"
            }
        }
    }

    fun saveAgentSoul(content: String) = saveSetting("soul", "Instructions enregistrées", { b, a -> b.saveSoul(a.name, content) }) {
        it.copy(soul = AgentSoul(content, true))
    }

    fun saveAgentDescription(text: String) = saveSetting("description", "Description enregistrée", { b, a -> b.saveDescription(a.name, text) }) {
        it.copy(agent = it.agent?.copy(description = text.trim()))
    }

    fun saveAgentModel(provider: String, model: String) = saveSetting("model", "Modèle : $model", { b, a -> b.saveModel(a.name, provider, model) }) {
        it.copy(agent = it.agent?.copy(provider = provider, model = model))
    }

    fun loadModelOptions() {
        val p = settingsTarget() ?: return
        if (_agentSettings.value?.profileId != p.id) return
        updateSettings(p.id) { it.copy(providersLoading = true, providersError = null) }
        viewModelScope.launch {
            try {
                val list = backendFor(p).modelOptions()
                updateSettings(p.id) {
                    it.copy(
                        providersLoading = false, providers = list.orEmpty(),
                        providersError = when {
                            list == null -> "Ce serveur ne publie pas la liste des modèles."
                            list.isEmpty() -> "Aucun fournisseur configuré sur le serveur."
                            else -> null
                        },
                    )
                }
            } catch (e: HermesWebException) {
                updateSettings(p.id) { it.copy(providersLoading = false, providersError = e.message) }
            }
        }
    }

    /** Nom d'agent envoyé au serveur : vide pour l'agent par défaut (pas de routage). */
    private fun RemoteAgent.route() = if (isDefault) "" else name

    fun agentAlreadyAdded(base: Profile, a: RemoteAgent) = profiles.value.any {
        it.serverType == ServerType.WEB && it.baseUrl.trim().trimEnd('/') == base.baseUrl.trim().trimEnd('/') &&
            it.username == base.username && it.hermesProfile.trim() == a.route()
    }


    /** Crée un profil par agent choisi (mêmes adresse, identifiants et mode de connexion). */
    fun importAgents(base: Profile, isNew: Boolean, chosen: List<RemoteAgent>) {
        if (chosen.isEmpty()) return
        var first: String? = null
        chosen.filterNot { agentAlreadyAdded(base, it) }.forEach { a ->
            val np = newAgentFrom(base.copy(serverType = ServerType.WEB), a.displayName, a.route())
            profilesRepo.upsert(np)
            if (first == null) first = np.id
        }
        _agentImport.value = null
        first?.let { id ->
            if (activeProfile.value == null || isNew) selectProfile(id)
        }
        _toast.value = "${chosen.size} agent${if (chosen.size > 1) "s" else ""} ajouté${if (chosen.size > 1) "s" else ""}"
        _screen.value = Screen.Chat
    }

    fun newConversation() {
        val p = activeProfile.value ?: return
        detach()
        _pending.value = emptyList()
        if (p.isWeb) newWebConversation(p) else _current.value = Conversation(profileId = p.id)
    }

    fun openConversation(c: Conversation) {
        detach()
        if (!c.remote) { _current.value = c; return }
        val p = activeProfile.value ?: return
        bgFor(c.copy(profileId = p.id))?.let { if (restoreTurn(it)) return }
        if (!localNetworkOk(p) { openConversation(c) }) return
        if (!tailscaleOk(p)) return
        _current.value = c.copy(messages = emptyList())
        _activity.value = "Chargement de la conversation…"
        streamJob = viewModelScope.launch {
            try {
                val backend = backendFor(p)
                val s = backend.resume(c.serverSessionId ?: c.id)
                liveSessionId = s.sessionId
                liveConn = backend.client.connectionGeneration
                executionGeneration = s.executionGeneration
                _current.value = c.copy(messages = s.messages, serverSessionId = s.storedId)
                _prompts.value = s.prompts
                if (s.running) { _streaming.value = true; _activity.value = "Hermes travaille…"; ensureAssistant() } else _activity.value = null
            } catch (e: HermesWebException) {
                _activity.value = null
                _toast.value = e.message
            }
        }
    }

    fun deleteConversation(c: Conversation) {
        viewModelScope.launch {
            if (c.remote) {
                val p = activeProfile.value ?: return@launch
                try {
                    val b = backendFor(p)
                    b.delete(c.serverSessionId ?: c.id)
                    if (_current.value?.id == c.id) newWebConversation(p)
                    refreshRemoteList(b)
                } catch (e: HermesWebException) { _toast.value = e.message }
                return@launch
            }
            convRepo.delete(c.id)
            if (_current.value?.id == c.id) _current.value = null
            reloadConversations(activeProfile.value, selectLatest = _current.value == null)
        }
    }

    fun renameConversation(c: Conversation, title: String) {
        if (title.isBlank()) return
        viewModelScope.launch {
            if (c.remote) {
                val p = activeProfile.value ?: return@launch
                try {
                    val b = backendFor(p)
                    b.rename(c.serverSessionId ?: c.id, title)
                    if (_current.value?.id == c.id) _current.update { it?.copy(title = title) }
                    refreshRemoteList(b)
                } catch (e: HermesWebException) { _toast.value = e.message }
                return@launch
            }
            val updated = c.copy(title = title)
            convRepo.save(updated)
            if (_current.value?.id == c.id) _current.value = updated
            reloadConversations(activeProfile.value, selectLatest = false)
        }
    }

    // ---------- Fichiers produits par l'agent ----------
    /** Télécharge un fichier du serveur web Hermes (chemin renvoyé par l'agent). */
    suspend fun downloadServerFile(path: String): Pair<String, ByteArray> {
        val p = activeProfile.value ?: throw HermesWebException("Aucun profil actif")
        if (!p.isWeb) throw HermesWebException("Téléchargement disponible uniquement avec le type Hermes Web.")
        val stored = _current.value?.serverSessionId
        return backendFor(p).client.download(path, stored)
    }

    // ---------- Demandes interactives ----------
    fun answerPrompt(prompt: InteractivePrompt, choice: String?, answers: Map<String, String>) {
        val p = activeProfile.value ?: return
        _prompts.update { l -> l.filterNot { it.key == prompt.key } }
        viewModelScope.launch {
            try {
                backendFor(p).answer(prompt, choice, answers)
            } catch (e: HermesWebException) {
                _toast.value = "Réponse non transmise : ${e.message}"
            }
        }
    }

    // ---------- Messages vocaux ----------
    enum class Voice { IDLE, RECORDING, TRANSCRIBING }
    private val recorder = VoiceRecorder(application)
    private val _voice = MutableStateFlow(Voice.IDLE)
    val voice = _voice.asStateFlow()

    /** Les vocaux passent par la transcription du serveur web Hermes. */
    fun voiceAvailable() = activeProfile.value?.isWeb == true

    fun voiceLevel() = recorder.level()

    fun startVoice(): Boolean {
        if (_voice.value != Voice.IDLE || _streaming.value || !voiceAvailable()) return false
        if (!recorder.start()) { _toast.value = "Micro indisponible"; return false }
        _voice.value = Voice.RECORDING
        return true
    }

    /** Fin de l'appui : [send] = false si l'utilisateur a glissé pour annuler. */
    fun stopVoice(send: Boolean) {
        if (_voice.value != Voice.RECORDING) return
        if (!send) { recorder.cancel(); _voice.value = Voice.IDLE; return }
        val (file, duration) = recorder.stop() ?: run { _voice.value = Voice.IDLE; _toast.value = "Enregistrement vide"; return }
        if (duration < 700) { file.delete(); _voice.value = Voice.IDLE; _toast.value = "Maintenez le micro pour enregistrer"; return }
        val p = activeProfile.value ?: run { file.delete(); _voice.value = Voice.IDLE; return }
        _voice.value = Voice.TRANSCRIBING
        viewModelScope.launch {
            try {
                if (!vpnReady(p) || !tailscaleOk(p) || LocalNetwork.needsPermission(getApplication(), p)) {
                    _toast.value = "Serveur injoignable : vocal non envoyé"; return@launch
                }
                val bytes = withContext(Dispatchers.IO) { file.readBytes() }
                when (val text = backendFor(p).transcribe(bytes, "audio/mp4")) {
                    null -> _toast.value = "Ce serveur Hermes ne propose pas la transcription vocale (mettez-le à jour)."
                    "" -> _toast.value = "Aucune parole détectée"
                    else -> send(text)
                }
            } catch (e: HermesWebException) {
                _toast.value = "Transcription impossible : ${e.message}"
            } finally {
                withContext(Dispatchers.IO) { file.delete() }
                _voice.value = Voice.IDLE
            }
        }
    }

    // ---------- Widgets ----------
    private val _pendingCall = MutableStateFlow(false)
    /** Un widget a demandé un appel : l'écran le lance (après l'accord du micro si besoin). */
    val pendingCall = _pendingCall.asStateFlow()
    fun consumePendingCall() { _pendingCall.value = false }

    private fun convKey(c: Conversation) = c.serverSessionId ?: c.id
    /** Tours terminés hors de la vue (point dans le widget) jusqu'à ce que la conversation soit ouverte. */
    private val widgetDone = mutableSetOf<String>()
    private var widgetRunning = emptySet<String>()

    private fun widgetStatus(): Map<String, String> {
        val m = mutableMapOf<String, String>()
        bg.values.forEach { t ->
            val k = t.conv?.let(::convKey) ?: t.sessionId
            when {
                t.prompts.isNotEmpty() -> m[k] = "waiting"
                t.streaming -> m[k] = "running"
            }
        }
        _current.value?.let { c ->
            when {
                _prompts.value.isNotEmpty() -> m[convKey(c)] = "waiting"
                _streaming.value && c.messages.isNotEmpty() -> m[convKey(c)] = "running"
            }
        }
        return m
    }

    /** Publie conversations récentes et état des tours pour les widgets (sans contenu de message). */
    private suspend fun publishWidgets() {
        val ctx = getApplication<Application>()
        val active = _current.value?.let(::convKey)
        val status = widgetStatus()
        // Un tour qui vient de finir alors qu'on ne le regarde pas : point « non vu ».
        (widgetRunning - status.keys).forEach { k -> if (!(app.foreground && k == active)) widgetDone += k }
        widgetRunning = status.keys
        if (app.foreground && active != null) widgetDone -= active
        val p = activeProfile.value
        val recents = p?.let { prof ->
            _conversations.value.take(12).map { c ->
                com.alcabat.hermesconnector.widget.WConv(prof.id, convKey(c), c.id, c.title, c.updatedAt, c.remote, c.serverSessionId)
            }
        }
        val names = profiles.value.associate { it.id to it.name }
        val statusAll = widgetDone.associateWith { "done" } + status
        // Lecture / écriture du fichier hors du thread principal.
        val changed = withContext(Dispatchers.IO) {
            com.alcabat.hermesconnector.widget.WidgetStore.update(ctx) { snap ->
                snap.copy(
                    names = names,
                    recents = if (p != null && recents != null && recents.isNotEmpty()) snap.recents + (p.id to recents) else snap.recents,
                    status = statusAll,
                )
            }
        }
        if (changed) viewModelScope.launch { com.alcabat.hermesconnector.widget.WidgetActions.refreshAll(ctx) }
    }

    init {
        viewModelScope.launch {
            combine(busy, _conversations, currentIds, _prompts, profiles) { _, _, _, _, _ -> }
                .conflate().collect { delay(800); runCatching { publishWidgets() } }
        }
    }

    fun openFromWidget(kind: String, profileId: String?, key: String?) {
        val pid = profileId?.takeIf { profilesRepo.get(it) != null } ?: activeProfile.value?.id ?: return
        _screen.value = Screen.Chat
        viewModelScope.launch {
            if (activeProfile.value?.id != pid) {
                selectProfile(pid)
                activeProfile.first { it?.id == pid }
                delay(400)
            }
            when (kind) {
                com.alcabat.hermesconnector.widget.WidgetActions.CALL -> if (_call.value == null) {
                    if (!(_current.value?.messages.isNullOrEmpty() && !_streaming.value)) newConversation()
                    _pendingCall.value = true
                }
                com.alcabat.hermesconnector.widget.WidgetActions.NEW ->
                    if (!(_current.value?.messages.isNullOrEmpty() && !_streaming.value)) newConversation()
                com.alcabat.hermesconnector.widget.WidgetActions.OPEN -> if (key != null) {
                    widgetDone -= key
                    if (_current.value?.let(::convKey) == key) return@launch
                    val known = _conversations.value.firstOrNull { convKey(it) == key }
                        ?: withTimeoutOrNull(4_000) { _conversations.first { l -> l.any { convKey(it) == key } } }?.firstOrNull { convKey(it) == key }
                    val c = known ?: com.alcabat.hermesconnector.widget.WidgetStore.snapshot(getApplication()).recents[pid]
                        ?.firstOrNull { it.key == key && it.remote }
                        ?.let { w -> Conversation(id = w.id, profileId = pid, title = w.title, serverSessionId = w.serverSessionId, remote = true, updatedAt = w.updatedAt) }
                    if (c != null) openConversation(c) else _toast.value = "Conversation introuvable"
                }
            }
        }
    }

    // ---------- Appel vocal ----------
    /**
     * Phases d'un appel : on écoute l'utilisateur, le serveur transcrit, l'agent répond dans la
     * conversation courante, puis la réponse est lue (voix du serveur) avant de réécouter.
     */
    enum class CallPhase { CONNECTING, LISTENING, TRANSCRIBING, THINKING, WAITING, SPEAKING }
    data class CallState(
        val phase: CallPhase,
        val speaker: Boolean,
        val muted: Boolean = false,
        val startedAt: Long = System.currentTimeMillis(),
        /** Dernière phrase comprise. */
        val heard: String? = null,
        val error: String? = null,
    )
    private val _call = MutableStateFlow<CallState?>(null)
    val call = _call.asStateFlow()
    private val callAudio = CallAudio(application)
    private var callJob: Job? = null

    init {
        viewModelScope.launch { CallService.hangups.collect { endCall() } }
    }

    fun callLevel() = callAudio.level

    fun startCall(): Boolean {
        val p = activeProfile.value?.takeIf { it.isWeb } ?: return false
        if (_call.value != null || _voice.value != Voice.IDLE) return false
        val speaker = settings.value.callSpeaker
        _call.value = CallState(CallPhase.CONNECTING, speaker)
        CallService.start(app, p.name)
        callAudio.begin(speaker)
        callJob = viewModelScope.launch { runCall(p) }
        return true
    }

    fun endCall() {
        if (_call.value == null) return
        callJob?.cancel(); callJob = null
        callAudio.end()
        CallService.stop(app)
        _call.value = null
        activeProfile.value?.takeIf { it.isWeb }?.let { p -> viewModelScope.launch { backendFor(p).voiceLease(CALL_LEASE, false) } }
    }

    fun toggleCallSpeaker() {
        val c = _call.value ?: return
        callAudio.route(!c.speaker)
        _call.value = c.copy(speaker = !c.speaker)
    }

    fun toggleCallMute() { _call.update { it?.copy(muted = !it.muted) } }

    private fun callPhase(ph: CallPhase, error: String? = null) {
        _call.update { it?.copy(phase = ph, error = error) }
    }

    private suspend fun runCall(p: Profile) {
        if (!vpnReady(p) || !tailscaleOk(p) || LocalNetwork.needsPermission(getApplication(), p)) {
            _toast.value = "Serveur Hermes injoignable : appel impossible"; endCall(); return
        }
        val backend = backendFor(p)
        viewModelScope.launch { backend.voiceLease(CALL_LEASE, true) }
        var lastSpoken = ""
        while (true) {
            if (_streaming.value) { callPhase(CallPhase.THINKING); _streaming.first { !it } }
            callPhase(CallPhase.LISTENING, _call.value?.error)
            val wav = try {
                callAudio.listen(muted = { _call.value?.muted == true })
            } catch (e: IllegalStateException) {
                _toast.value = e.message ?: "Micro indisponible"; endCall(); return
            } ?: continue
            callPhase(CallPhase.TRANSCRIBING)
            val text = try {
                backend.transcribe(wav, "audio/wav")
            } catch (e: HermesWebException) {
                callPhase(CallPhase.LISTENING, "Transcription impossible : ${e.message}"); continue
            }
            when {
                text == null -> { _toast.value = "Ce serveur Hermes ne propose pas la transcription vocale."; endCall(); return }
                text.isBlank() -> continue
                // Sa propre voix captée malgré tout (haut-parleur fort) : ignorée.
                SpeechText.isEcho(text, lastSpoken) -> continue
            }
            _call.update { it?.copy(heard = text) }
            callPhase(CallPhase.THINKING)
            if (!send(text!!)) { callPhase(CallPhase.LISTENING, "Message non envoyé"); continue }
            lastSpoken = speakReply(backend, text)
            delay(250)
        }
    }

    /** Texte des réponses de l'agent qui suivent le message [userText] dans la conversation. */
    private fun replyTo(conv: Conversation, userText: String): String {
        val i = conv.messages.indexOfLast { it.role == Role.USER && it.content == userText }
        if (i < 0) return ""
        return conv.messages.drop(i + 1).filter { it.role == Role.ASSISTANT }.joinToString("\n\n") { it.content }
    }

    /**
     * Lit la réponse au fil de sa rédaction : chaque groupe de phrases terminé est synthétisé par
     * le serveur (le suivant pendant que le précédent est lu). Renvoie le texte prononcé.
     */
    private suspend fun speakReply(backend: HermesWebBackend, userText: String): String {
        val convId = _current.value?.id
        if (withTimeoutOrNull(30_000) { _streaming.first { it } } == null && _current.value?.let { replyTo(it, userText) }.isNullOrBlank()) {
            callPhase(CallPhase.LISTENING, "Pas de réponse de l'agent"); return ""
        }
        val spoken = StringBuilder()
        var ttsMissing = false
        coroutineScope {
            val queue = Channel<Deferred<Result<ByteArray?>>>(capacity = 2)
            launch {
                var pos = 0
                var promptSaid = false
                while (true) {
                    val conv = _current.value
                    if (conv?.id != convId) break
                    val done = !_streaming.value
                    val (parts, next) = SpeechText.chunks(SpeechText.speakable(replyTo(conv!!, userText)), pos, final = done)
                    pos = next
                    var cut = false
                    for (c in parts) {
                        val max = activeProfile.value?.callMaxChars ?: 3_000
                        val say = if (max > 0 && spoken.length + c.length > max) { cut = true; "La suite est affichée à l'écran." } else c
                        spoken.append(say).append(' ')
                        queue.send(async { runCatching { backend.speak(say) } })
                        if (cut) break
                    }
                    if (done || cut) break
                    if (_prompts.value.isNotEmpty()) {
                        callPhase(CallPhase.WAITING)
                        if (!promptSaid) {
                            promptSaid = true
                            queue.send(async { runCatching { backend.speak("J'ai besoin de votre réponse à l'écran.") } })
                        }
                    }
                    delay(250)
                }
                queue.close()
            }
            for (d in queue) {
                val audio = d.await().getOrElse { e ->
                    callPhase(CallPhase.THINKING, "Synthèse vocale impossible : ${e.message}"); null
                }
                if (audio == null) { if (d.await().isSuccess) ttsMissing = true; continue }
                callPhase(CallPhase.SPEAKING)
                runCatching { callAudio.play(audio) }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }
                callPhase(if (_streaming.value) CallPhase.THINKING else CallPhase.SPEAKING)
            }
        }
        if (ttsMissing) _toast.value = "Ce serveur Hermes ne propose pas la synthèse vocale."
        return spoken.toString()
    }

    // ---------- Pièces jointes ----------
    fun addAttachments(uris: List<Uri>) {
        val allowBinary = activeProfile.value?.isWeb == true
        viewModelScope.launch {
            for (uri in uris) {
                try {
                    val a = withContext(Dispatchers.IO) { Files.readAttachment(getApplication(), uri, allowBinary) }
                    _pending.update { it + a }
                } catch (e: Exception) {
                    _toast.value = e.message ?: "Fichier illisible"
                }
            }
        }
    }

    fun removeAttachment(a: Attachment) { _pending.update { it - a } }

    // ---------- Envoi ----------
    private var draftToSend: Pair<String, List<Attachment>>? = null

    fun send(text: String): Boolean {
        val p = activeProfile.value ?: return false
        if (_streaming.value) return false
        val atts = _pending.value
        if (text.isBlank() && atts.isEmpty()) return false
        if (currentInboxItem.value?.running == true) {
            _toast.value = "Le passage de cette tâche est encore en cours : vous pourrez en discuter une fois terminé."
            return false
        }
        draftToSend = text.trim() to atts
        _pending.value = emptyList()
        if (!localNetworkOk(p) { send2() }) return true
        if (!tailscaleOk(p)) return true
        if (!vpnReady(p)) {
            pendingSendAfterVpn = true
            connectVpn()
            return true
        }
        resumeSend()
        return true
    }

    /** Reprise d'un envoi après l'accord de la permission réseau local. */
    private fun send2() {
        val p = activeProfile.value ?: return
        if (!tailscaleOk(p)) return
        if (!vpnReady(p)) { pendingSendAfterVpn = true; connectVpn(); return }
        resumeSend()
    }

    /** Conserve le message de l'utilisateur dans la conversation avec une erreur (réessayable). */
    private fun failDraft(reason: String) {
        val p = activeProfile.value ?: return
        val (text, atts) = draftToSend ?: return
        draftToSend = null
        val base = _current.value ?: Conversation(profileId = p.id)
        val conv = base.copy(
            title = if (base.messages.isEmpty()) titleFrom(text, atts) else base.title,
            messages = base.messages + ChatMessage(role = Role.USER, content = text, attachments = atts) +
                ChatMessage(role = Role.ASSISTANT, content = "⚠️ $reason", error = true),
            updatedAt = System.currentTimeMillis(),
        )
        _current.value = conv
        if (!conv.remote) persist(conv)
    }

    private fun titleFrom(text: String, atts: List<Attachment>) =
        text.ifBlank { atts.firstOrNull()?.name ?: "Conversation" }.lineSequence().first().take(48)

    private fun resumeSend() {
        val p = activeProfile.value ?: return
        if (p.isWeb) { sendWeb(p); return }
        val (text, atts) = draftToSend ?: return
        draftToSend = null
        val base = _current.value ?: Conversation(profileId = p.id)
        val userMsg = ChatMessage(role = Role.USER, content = text, attachments = atts)
        val title = if (base.messages.isEmpty()) titleFrom(text, atts) else base.title
        var conv = base.copy(title = title, messages = base.messages + userMsg, updatedAt = System.currentTimeMillis())
        val assistant = ChatMessage(role = Role.ASSISTANT, content = "")
        conv = conv.copy(messages = conv.messages + assistant)
        _current.value = conv
        persist(conv)
        startStream(p, conv, assistant.id)
    }

    private fun sendWeb(p: Profile) {
        val (text, atts) = draftToSend ?: return
        draftToSend = null
        val backend = backendFor(p)
        // Identifiant de soumission créé AVANT l'envoi (idempotence ; jamais régénéré pour ce message).
        val submissionId = UUID.randomUUID().toString()
        val userMsg = ChatMessage(role = Role.USER, content = text, attachments = atts)
        _current.update { c ->
            val base = c ?: Conversation(profileId = p.id, remote = true)
            base.copy(title = if (base.messages.isEmpty()) titleFrom(text, atts) else base.title, messages = base.messages + userMsg)
        }
        _streaming.value = true
        _activity.value = "Connexion à Hermes…"
        webAssistantId = null
        streamJob = viewModelScope.launch {
            var submitted = false
            try {
                backend.client.ensureConnected()
                // Connexion remplacée depuis l'ouverture (veille, réseau, retour par une notification) :
                // la session doit être rouverte sur la connexion actuelle avant d'y écrire.
                if (liveSessionId != null && liveConn != backend.client.connectionGeneration) liveSessionId = null
                var sid = liveSessionId
                if (sid == null) {
                    val stored = _current.value?.serverSessionId
                    val s = if (stored != null) backend.resume(stored) else backend.create().also { scheduleRemoteList(backend, 0) }
                    sid = s.sessionId
                    liveSessionId = sid
                    liveConn = backend.client.connectionGeneration
                    executionGeneration = s.executionGeneration
                    _current.update { it?.copy(serverSessionId = s.storedId) }
                }
                val staged = atts.mapIndexed { i, a ->
                    _activity.value = "Envoi de ${a.name} (${i + 1}/${atts.size})…"
                    if (!a.isImage && backend.client.isCanonical && !a.payload.startsWith("data:")) null // texte inséré ci-dessous
                    else backend.attach(sid, a.name, a.mime, Files.attachmentBytes(a))
                }.filterNotNull()
                val inlineText = atts.filter { !it.isImage && backend.client.isCanonical && !it.payload.startsWith("data:") }
                    .joinToString("") { "\n\n[Fichier joint : ${it.name}]\n```\n${it.payload}\n```" }
                _activity.value = "Hermes réfléchit…"
                submitted = true
                try {
                    backend.submit(sid, text + inlineText, submissionId, staged)
                } catch (e: HermesWebException) {
                    // Refus explicite (le message n'a pas été admis) d'une session plus rattachée à cette
                    // connexion : on la rouvre et on renvoie une fois, avec le même identifiant de soumission.
                    val stored = _current.value?.serverSessionId
                    if (!staleSession(e) || stored == null || staged.isNotEmpty()) throw e
                    val s = backend.resume(stored)
                    sid = s.sessionId
                    liveSessionId = sid
                    liveConn = backend.client.connectionGeneration
                    executionGeneration = s.executionGeneration
                    backend.submit(sid, text + inlineText, submissionId, staged)
                }
                ensureAssistant()
                refreshRemoteList(backend)
            } catch (e: HermesWebException) {
                val msg = if (submitted && e.code == null)
                    "Envoi incertain : ${e.message}. Le message n'est pas renvoyé automatiquement ; la conversation sera resynchronisée à la reconnexion."
                else e.message ?: "Erreur"
                _current.update { c -> c?.copy(messages = c.messages + ChatMessage(role = Role.ASSISTANT, content = "⚠️ $msg", error = true)) }
                if (submitted && e.code == null && liveSessionId != null) reconnectAndReconcile(backend) else finishWebTurn()
            }
        }
    }

    /** Refus du serveur indiquant une session live inconnue ou non rattachée à cette connexion. */
    private fun staleSession(e: HermesWebException): Boolean {
        if (e.code == null) return false // sans réponse du serveur : envoi ambigu, jamais renvoyé
        return listOfNotNull(e.reason, e.message).map { it.trim().lowercase() }.any { r ->
            r == "permission_denied" || r == "not_found" || r.contains("session not found") || r.contains("unknown session")
        }
    }

    fun retryLast() {
        val p = activeProfile.value ?: return
        if (p.isWeb) { _toast.value = "Renvoyez votre message pour réessayer."; return }
        if (!vpnReady(p)) { connectVpn(); _toast.value = "Connexion du tunnel… réessayez ensuite."; return }
        val conv = _current.value ?: return
        if (_streaming.value) return
        val lastUserIdx = conv.messages.indexOfLast { it.role == Role.USER }
        if (lastUserIdx < 0) return
        val assistant = ChatMessage(role = Role.ASSISTANT, content = "")
        val updated = conv.copy(messages = conv.messages.take(lastUserIdx + 1) + assistant)
        _current.value = updated
        startStream(p, updated, assistant.id)
    }

    private fun startStream(p: Profile, conv: Conversation, assistantId: String) {
        _streaming.value = true
        _activity.value = "Hermes réfléchit…"
        val history = conv.messages.filter { it.id != assistantId }
        streamJob = viewModelScope.launch {
            val content = StringBuilder()
            val reasoning = StringBuilder()
            var tools = listOf<ToolStep>()
            var failed: String? = null
            var lastUi = 0L
            fun push(force: Boolean = false) {
                val now = System.currentTimeMillis()
                if (!force && now - lastUi < flushDelay(content.length)) return
                lastUi = now
                _current.update { c ->
                    c?.copy(messages = c.messages.map {
                        if (it.id == assistantId) it.copy(content = content.toString(), reasoning = reasoning.toString(), tools = tools) else it
                    })
                }
            }
            try {
                client.streamChat(p, history, conv.serverSessionId).collect { ev ->
                    when (ev) {
                        is StreamEvent.Session -> _current.update { it?.copy(serverSessionId = ev.id) }
                        is StreamEvent.Content -> { content.append(ev.text); _activity.value = null; push() }
                        is StreamEvent.Reasoning -> { reasoning.append(ev.text); push() }
                        is StreamEvent.Tool -> {
                            tools = if (ev.running) {
                                if (tools.any { it.state == ToolState.RUNNING && it.name == ev.name }) tools.withDetail(null, ev.name, ev.detail)
                                else tools + ToolStep("${ev.name}-${System.nanoTime()}", ev.name, ev.detail)
                            } else tools.finish(null, ev.name, false, null)
                            _activity.value = if (ev.running) ev.label else null
                            push(force = true)
                        }
                        is StreamEvent.Status -> _activity.value = ev.text
                        is StreamEvent.Failure -> failed = ev.message
                        StreamEvent.Done -> Unit
                    }
                }
            } finally {
                val errorText = failed
                _current.update { c ->
                    c?.copy(
                        updatedAt = System.currentTimeMillis(),
                        messages = c.messages.mapNotNull {
                            if (it.id != assistantId) it
                            else if (errorText != null && content.isEmpty()) it.copy(content = "⚠️ $errorText", error = true)
                            else if (content.isEmpty() && reasoning.isEmpty() && tools.isEmpty()) null
                            else it.copy(content = content.toString() + (errorText?.let { e -> "\n\n⚠️ $e" } ?: ""), reasoning = reasoning.toString(), tools = tools.settle())
                        },
                    )
                }
                _streaming.value = false
                _activity.value = null
                _current.value?.let { persist(it) }
                if (streamJob?.isCancelled != true) notifyReply(_current.value?.messages?.firstOrNull { it.id == assistantId })
            }
        }
    }

    /** Arrêt demandé par l'utilisateur. */
    fun stop() {
        val p = activeProfile.value
        if (p?.isWeb == true) {
            val sid = liveSessionId ?: return
            _activity.value = "Arrêt en cours…"
            viewModelScope.launch {
                try {
                    backendFor(p).interrupt(sid, executionGeneration)
                    delay(8000)
                    if (_streaming.value) finishWebTurn()
                } catch (e: HermesWebException) {
                    _toast.value = "Arrêt impossible : ${e.message}"
                }
            }
            return
        }
        streamJob?.cancel()
        streamJob = null
    }

    /** Quitte la conversation affichée (le tour continue côté serveur web). */
    private fun detach() {
        parkForeground()
        pendingDeltas.remove(fg)
        streamJob?.cancel()
        streamJob = null
        if (activeProfile.value?.isWeb == true) {
            liveSessionId = null; executionGeneration = null; webAssistantId = null
            _prompts.value = emptyList()
            _streaming.value = false
            _activity.value = null
        }
    }

    private fun persist(c: Conversation) {
        if (c.remote) return
        viewModelScope.launch {
            convRepo.save(c)
            _conversations.value = convRepo.list(c.profileId)
        }
    }

    fun exportConversationMarkdown(): Pair<String, ByteArray>? {
        val c = _current.value ?: return null
        if (c.messages.isEmpty()) return null
        val md = buildString {
            append("# ").append(c.title).append("\n\n")
            c.messages.forEach { m ->
                append(if (m.role == Role.USER) "## 🧑 Vous\n\n" else "## 🤖 Hermes\n\n")
                append(m.content).append("\n")
                m.attachments.forEach { a -> append("\n> 📎 ").append(a.name).append("\n") }
                append("\n")
            }
        }
        val safe = c.title.replace(Regex("[^\\p{L}\\p{N} _-]"), "").trim().ifBlank { "conversation" }
        return "$safe.md" to md.toByteArray()
    }

    override fun onCleared() {
        recorder.cancel()
        endCall()
        WorkService.stop(app)
        runCatching { getApplication<Application>().getSystemService(ConnectivityManager::class.java)?.unregisterNetworkCallback(netCallback) }
        web.values.forEach { closeEntry(it, logout = false) }
        web.clear()
    }
}

/** Nom du préchauffage des moteurs vocaux du serveur pendant un appel. */
private const val CALL_LEASE = "android:conversation"
