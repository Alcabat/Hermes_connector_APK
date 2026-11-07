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
import com.alcabat.hermesconnector.net.ConnectionTest
import com.alcabat.hermesconnector.net.StreamEvent
import com.alcabat.hermesconnector.util.Files
import com.alcabat.hermesconnector.vpn.VpnState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface Screen {
    data object Chat : Screen
    data object Profiles : Screen
    data class EditProfile(val profile: Profile, val isNew: Boolean) : Screen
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

    private val _screen = MutableStateFlow<Screen>(if (profilesRepo.profiles.value.isEmpty()) Screen.EditProfile(Profile(name = "Hermes"), true) else Screen.Chat)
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

    private var streamJob: Job? = null
    private var pendingSendAfterVpn = false

    init {
        viewModelScope.launch {
            activeProfile.collect { p -> reloadConversations(p, selectLatest = true) }
        }
    }

    // ---------- Navigation ----------
    fun navigate(s: Screen) { _screen.value = s; _testResult.value = null }
    fun back() {
        _screen.value = when (_screen.value) {
            is Screen.EditProfile -> if (profiles.value.isEmpty()) _screen.value else Screen.Profiles
            Screen.Profiles -> Screen.Chat
            Screen.Chat -> Screen.Chat
        }
        _testResult.value = null
    }
    fun consumeToast() { _toast.value = null }
    fun showToast(msg: String) { _toast.value = msg }

    // ---------- Profils ----------
    fun selectProfile(id: String) {
        if (id == activeProfile.value?.id) return
        stop()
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
        profilesRepo.upsert(p)
        if (profilesRepo.profiles.value.size == 1) profilesRepo.setActive(p.id)
        _screen.value = Screen.Profiles
    }

    fun deleteProfile(p: Profile) {
        viewModelScope.launch { convRepo.deleteForProfile(p.id) }
        profilesRepo.delete(p.id)
        if (profiles.value.isEmpty()) _screen.value = Screen.EditProfile(Profile(name = "Hermes"), true)
    }

    fun testConnection(p: Profile) {
        viewModelScope.launch {
            _testing.value = true
            _testResult.value = null
            if (p.connectionMode == ConnectionMode.WIREGUARD) {
                wireGuard.validate(p.wireGuardConfig)?.let {
                    _testResult.value = ConnectionTest(false, "Configuration WireGuard invalide : $it")
                    _testing.value = false
                    return@launch
                }
                if (wireGuard.permissionIntent() != null) {
                    _needVpnPermission.value = true
                    _testResult.value = ConnectionTest(false, "Autorisez la connexion VPN puis relancez le test.")
                    _testing.value = false
                    return@launch
                }
                if (!wireGuard.connect(p)) {
                    _testResult.value = ConnectionTest(false, "Échec du tunnel WireGuard : ${(vpnState.value as? VpnState.Error)?.message}")
                    _testing.value = false
                    return@launch
                }
            }
            _testResult.value = client.testConnection(p)
            _testing.value = false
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
            } else if (pendingSendAfterVpn) {
                pendingSendAfterVpn = false
                resumeSend()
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

    // ---------- Conversations ----------
    private suspend fun reloadConversations(p: Profile?, selectLatest: Boolean) {
        if (p == null) { _conversations.value = emptyList(); _current.value = null; return }
        val list = convRepo.list(p.id)
        _conversations.value = list
        if (selectLatest || _current.value?.profileId != p.id) {
            _current.value = list.firstOrNull() ?: Conversation(profileId = p.id)
        }
    }

    fun newConversation() {
        val p = activeProfile.value ?: return
        stop()
        _current.value = Conversation(profileId = p.id)
        _pending.value = emptyList()
    }

    fun openConversation(c: Conversation) { stop(); _current.value = c }

    fun deleteConversation(c: Conversation) {
        viewModelScope.launch {
            convRepo.delete(c.id)
            if (_current.value?.id == c.id) _current.value = null
            reloadConversations(activeProfile.value, selectLatest = _current.value == null)
        }
    }

    fun renameConversation(c: Conversation, title: String) {
        val updated = c.copy(title = title.ifBlank { c.title })
        viewModelScope.launch {
            convRepo.save(updated)
            if (_current.value?.id == c.id) _current.value = updated
            reloadConversations(activeProfile.value, selectLatest = false)
        }
    }

    // ---------- Pièces jointes ----------
    fun addAttachments(uris: List<Uri>) {
        viewModelScope.launch {
            for (uri in uris) {
                try {
                    val a = withContext(Dispatchers.IO) { Files.readAttachment(getApplication(), uri) }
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
        draftToSend = text.trim() to atts
        _pending.value = emptyList()

        val vpn = vpnState.value
        if (p.connectionMode == ConnectionMode.WIREGUARD && !(vpn is VpnState.Up && vpn.profileId == p.id)) {
            pendingSendAfterVpn = true
            connectVpn()
            return true
        }
        resumeSend()
        return true
    }

    /** Conserve le message de l'utilisateur dans la conversation avec une erreur (réessayable). */
    private fun failDraft(reason: String) {
        val p = activeProfile.value ?: return
        val (text, atts) = draftToSend ?: return
        draftToSend = null
        val base = _current.value ?: Conversation(profileId = p.id)
        val conv = base.copy(
            title = if (base.messages.isEmpty()) text.ifBlank { atts.firstOrNull()?.name ?: "Conversation" }.lineSequence().first().take(48) else base.title,
            messages = base.messages + ChatMessage(role = Role.USER, content = text, attachments = atts) +
                ChatMessage(role = Role.ASSISTANT, content = "⚠️ $reason", error = true),
            updatedAt = System.currentTimeMillis(),
        )
        _current.value = conv
        persist(conv)
    }

    private fun resumeSend() {
        val p = activeProfile.value ?: return
        val (text, atts) = draftToSend ?: return
        draftToSend = null
        val base = _current.value ?: Conversation(profileId = p.id)
        val userMsg = ChatMessage(role = Role.USER, content = text, attachments = atts)
        val title = if (base.messages.isEmpty()) {
            (text.ifBlank { atts.firstOrNull()?.name ?: "Conversation" }).lineSequence().first().take(48)
        } else base.title
        var conv = base.copy(title = title, messages = base.messages + userMsg, updatedAt = System.currentTimeMillis())
        val assistant = ChatMessage(role = Role.ASSISTANT, content = "")
        conv = conv.copy(messages = conv.messages + assistant)
        _current.value = conv
        persist(conv)
        startStream(p, conv, assistant.id)
    }

    fun retryLast() {
        val p = activeProfile.value ?: return
        val vpn = vpnState.value
        if (p.connectionMode == ConnectionMode.WIREGUARD && !(vpn is VpnState.Up && vpn.profileId == p.id)) {
            connectVpn(); _toast.value = "Connexion du tunnel… réessayez ensuite."; return
        }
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
            var failed: String? = null
            var lastUi = 0L
            fun push(force: Boolean = false) {
                val now = System.currentTimeMillis()
                if (!force && now - lastUi < 60) return
                lastUi = now
                _current.update { c ->
                    c?.copy(messages = c.messages.map {
                        if (it.id == assistantId) it.copy(content = content.toString(), reasoning = reasoning.toString()) else it
                    })
                }
            }
            try {
                client.streamChat(p, history, conv.serverSessionId).collect { ev ->
                    when (ev) {
                        is StreamEvent.Session -> _current.update { it?.copy(serverSessionId = ev.id) }
                        is StreamEvent.Content -> { content.append(ev.text); _activity.value = null; push() }
                        is StreamEvent.Reasoning -> { reasoning.append(ev.text); push() }
                        is StreamEvent.Tool -> _activity.value = if (ev.running) "🔧 ${ev.label}" else null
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
                            else if (content.isEmpty() && reasoning.isEmpty()) null
                            else it.copy(content = content.toString() + (errorText?.let { e -> "\n\n⚠️ $e" } ?: ""), reasoning = reasoning.toString())
                        },
                    )
                }
                _streaming.value = false
                _activity.value = null
                _current.value?.let { persist(it) }
            }
        }
    }

    fun stop() {
        streamJob?.cancel()
        streamJob = null
    }

    private fun persist(c: Conversation) {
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
}
