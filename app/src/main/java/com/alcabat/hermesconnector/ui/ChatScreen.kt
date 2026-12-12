package com.alcabat.hermesconnector.ui

import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.FocusRequester
import com.alcabat.hermesconnector.net.InboxItem
import androidx.compose.material.icons.filled.Inbox
import androidx.compose.runtime.MutableState
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import android.content.pm.PackageManager
import android.Manifest
import kotlinx.coroutines.delay
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Mic
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.graphics.graphicsLayer
import kotlin.math.roundToInt
import androidx.compose.ui.unit.IntOffset
import androidx.compose.foundation.layout.offset
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.animation.fadeOut
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.animation.AnimatedContent
import androidx.activity.compose.BackHandler
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Call
import androidx.compose.ui.platform.LocalView
import androidx.compose.runtime.DisposableEffect
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.HelpOutline
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.alcabat.hermesconnector.data.Attachment
import com.alcabat.hermesconnector.data.ChatMessage
import com.alcabat.hermesconnector.data.ConnectionMode
import com.alcabat.hermesconnector.data.Conversation
import com.alcabat.hermesconnector.data.Profile
import com.alcabat.hermesconnector.data.Role
import com.alcabat.hermesconnector.data.ServerType
import com.alcabat.hermesconnector.data.ToolState
import com.alcabat.hermesconnector.data.ToolStep
import com.alcabat.hermesconnector.net.InteractivePrompt
import com.alcabat.hermesconnector.net.WebState
import com.alcabat.hermesconnector.util.Files
import com.alcabat.hermesconnector.vpn.VpnState
import kotlinx.coroutines.launch
import java.util.Calendar

/** Pastille d'état de la connexion (couleur + libellé). */
internal data class Status(val color: Color, val label: String, val busy: Boolean = false)

@Composable
private fun connectionStatus(
    profile: Profile?, web: WebState, vpn: VpnState, tailscaleUp: Boolean,
): Status {
    val c = Hermes.colors
    if (profile == null) return Status(c.textTertiary, "Aucun profil")
    when (profile.connectionMode) {
        ConnectionMode.TAILSCALE -> if (!tailscaleUp) return Status(c.warning, "Tailscale déconnecté")
        ConnectionMode.WIREGUARD -> when (vpn) {
            VpnState.Connecting -> return Status(c.warning, "Tunnel WireGuard…", busy = true)
            is VpnState.Error -> return Status(c.danger, "Tunnel en erreur")
            is VpnState.Up -> Unit
            else -> return Status(c.textTertiary, "Tunnel fermé")
        }
        ConnectionMode.DIRECT -> Unit
    }
    val via = when (profile.connectionMode) {
        ConnectionMode.TAILSCALE -> " · Tailscale"
        ConnectionMode.WIREGUARD -> " · WireGuard"
        ConnectionMode.DIRECT -> ""
    }
    if (profile.serverType == ServerType.OPENAI) return Status(c.success, "API$via")
    return when (web) {
        is WebState.Connected -> Status(c.success, "Connecté$via")
        WebState.Connecting -> Status(c.warning, "Connexion…", busy = true)
        is WebState.Failed -> Status(c.danger, "Hors ligne$via")
        WebState.Disconnected -> Status(c.textTertiary, "En attente$via")
    }
}

@Composable
fun ChatScreen(vm: ChatViewModel, actions: FileActions) {
    val profile by vm.activeProfile.collectAsState()
    val profiles by vm.profiles.collectAsState()
    val conversations by vm.conversations.collectAsState()
    val conv by vm.current.collectAsState()
    val streaming by vm.streaming.collectAsState()
    val activity by vm.activity.collectAsState()
    val pending by vm.pending.collectAsState()
    val voice by vm.voice.collectAsState()
    val busy by vm.busy.collectAsState()
    val inbox by vm.inbox.collectAsState()
    val inboxUnread by vm.inboxUnread.collectAsState()
    val inboxItem by vm.currentInboxItem.collectAsState()
    val composerFocus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val appCtx = LocalContext.current
    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) vm.showToast("Micro autorisé : maintenez le bouton pour enregistrer")
        else vm.showToast("Sans accès au micro, les vocaux sont désactivés")
    }
    val vpn by vm.vpnState.collectAsState()
    val prompts by vm.prompts.collectAsState()
    val webState by vm.webState.collectAsState()
    val tailscaleUp by vm.tailscaleUp.collectAsState()
    val needTailscale by vm.needTailscale.collectAsState()
    val isWeb = profile?.serverType == ServerType.WEB
    val call by vm.call.collectAsState()
    val callPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) vm.startCall() else vm.showToast("Autorisez le micro pour appeler l'agent (Paramètres > Applis > Hermes Connector > Autorisations).")
    }
    // Appel demandé par le widget « Accès rapide ».
    val pendingCall by vm.pendingCall.collectAsState()
    val ctxForCall = LocalContext.current
    LaunchedEffect(pendingCall, isWeb) {
        if (!pendingCall || !isWeb) return@LaunchedEffect
        vm.consumePendingCall()
        if (ContextCompat.checkSelfPermission(ctxForCall, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) vm.startCall()
        else callPermission.launch(Manifest.permission.RECORD_AUDIO)
    }
    // Pendant un appel, l'écran ne se met pas en veille (à l'oreille, le capteur de proximité l'éteint).
    val view = LocalView.current
    DisposableEffect(call != null) {
        view.keepScreenOn = call != null
        onDispose { view.keepScreenOn = false }
    }
    val colors = Hermes.colors
    val status = connectionStatus(profile, webState, vpn, tailscaleUp)

    val drawer = rememberDrawerState(DrawerValue.Closed)
    // Ouvrir le panneau relit l'historique (titres, nouvelles conversations, ordre d'activité).
    LaunchedEffect(drawer.targetValue) { if (drawer.targetValue == DrawerValue.Open) vm.refreshConversations(quiet = true) }
    val scope = rememberCoroutineScope()
    var input by rememberSaveable { mutableStateOf("") }
    var renaming by remember { mutableStateOf<Conversation?>(null) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) vm.addAttachments(uris)
    }

    ModalNavigationDrawer(
        drawerState = drawer,
        drawerContent = {
            ModalDrawerSheet(
                drawerContainerColor = colors.sidebar,
                drawerContentColor = MaterialTheme.colorScheme.onSurface,
                drawerShape = RoundedCornerShape(topEnd = 15.dp, bottomEnd = 15.dp),
                modifier = Modifier.width(330.dp),
            ) {
                Sidebar(
                    profile = profile, profiles = profiles, conversations = conversations, currentId = conv?.id,
                    isWeb = isWeb, status = status, streaming = streaming,
                    onNew = { vm.newConversation(); scope.launch { drawer.close() } },
                    onRefresh = { vm.refreshConversations() },
                    onOpen = { vm.openConversation(it); scope.launch { drawer.close() } },
                    onRename = { renaming = it },
                    onDelete = { vm.deleteConversation(it) },
                    onSelectProfile = { vm.selectProfile(it) },
                    onAddAgent = { t ->
                        // Hermes Web : la page du serveur cherche ses nouveaux agents ; API OpenAI : nouvel agent à régler.
                        if (t.serverType == ServerType.WEB) { vm.navigate(Screen.Servers); vm.refreshServer(t.serverKey()) }
                        else vm.addOpenAiAgent(t.serverKey())
                        scope.launch { drawer.close() }
                    },
                    onEditAgent = { vm.openAgentSettings(it.id, Screen.Chat); scope.launch { drawer.close() } },
                    onManageProfiles = { vm.navigate(Screen.AppSettings); scope.launch { drawer.close() } },
                    busy = busy,
                    inbox = inbox, inboxUnread = inboxUnread,
                    onShowInbox = { vm.refreshInbox() },
                    onInboxOpen = { vm.openInboxItem(it); scope.launch { drawer.close() } },
                    onInboxDiscuss = {
                        vm.openInboxItem(it)
                        scope.launch {
                            drawer.close()
                            runCatching { composerFocus.requestFocus() }
                            keyboard?.show()
                        }
                    },
                    onInboxRead = { item, read -> vm.setInboxRead(item, read) },
                )
            }
        },
    ) {
        Column(Modifier.fillMaxSize().background(colors.canvas).statusBarsPadding().imePadding()) {
            TopBar(
                title = conv?.title?.takeIf { (conv?.messages?.isNotEmpty() == true) } ?: "Nouveau chat",
                profileName = profile?.name ?: "Hermes",
                status = status,
                showVpnToggle = profile?.connectionMode == ConnectionMode.WIREGUARD,
                vpn = vpn,
                showTailscale = profile?.connectionMode == ConnectionMode.TAILSCALE && !tailscaleUp,
                onMenu = { scope.launch { drawer.open() } },
                onNew = { vm.newConversation() },
                onVpn = { if (vpn is VpnState.Up) vm.disconnectVpn() else vm.connectVpn() },
                onTailscale = { vm.openTailscale() },
                onExport = { vm.exportConversationMarkdown()?.let { (n, d) -> actions.save(n, "text/markdown", d) } },
                onShare = { vm.exportConversationMarkdown()?.let { (n, d) -> actions.share(n, "text/markdown", d) } },
                onRetry = { vm.retryLast() },
            )

            val messages = conv?.messages.orEmpty()
            val listState = rememberLazyListState()
            val last = messages.lastOrNull()
            // Suit la réponse seulement si l'on est en bas : remonter pour relire n'est plus interrompu.
            val (followState, userScroll) = rememberFollowBottom(
                listState, conv?.id, itemIndex = messages.size - 1 + (if (inboxItem != null) 1 else 0), lastIsUser = last?.role == Role.USER, itemCount = messages.size,
                progress = listOf(last?.content?.length, last?.reasoning?.length, last?.tools?.size),
            )
            var follow by followState
            Box(Modifier.weight(1f).fillMaxWidth()) {
                if (messages.isEmpty()) {
                    Welcome(
                        profile, status, if (isWeb) webState else null,
                        onSend = { vm.sendSuggestion(it) },
                        onChange = { vm.updateSuggestions(it) },
                    )
                } else LazyColumn(
                    state = listState,
                    // Place sous la puce flottante de l'agent (ou le panneau d'appel).
                    contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = if (call != null) 170.dp else 58.dp, bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(20.dp),
                    modifier = Modifier.fillMaxSize().nestedScroll(userScroll),
                ) {
                    inboxItem?.let { ib -> item(key = "inbox-banner") { InboxBanner(ib, profile?.name ?: "l'agent") } }
                    items(messages, key = { it.id }) { m ->
                        val live = streaming && m.id == last?.id
                        if (m.role == Role.USER) UserMessage(m, actions)
                        else AssistantMessage(m, profile?.showReasoning == true, live, actions)
                    }
                }
                // Appel vocal en cours : panneau flottant avec les commandes.
                call?.let { c ->
                    CallPanel(
                        profile?.name ?: "Hermes", c, level = { vm.callLevel() },
                        onMute = { vm.toggleCallMute() }, onSpeaker = { vm.toggleCallSpeaker() }, onHangUp = { vm.endCall() },
                        modifier = Modifier.align(Alignment.TopCenter).padding(horizontal = 12.dp, vertical = 8.dp),
                    )
                }
                // Puce de l'agent, fixe en haut à gauche : ouvre ses paramètres.
                if (messages.isNotEmpty() && call == null) {
                    AgentChip(
                        profile?.name ?: "Hermes", onClick = { vm.openAgentSettings() },
                        modifier = Modifier.align(Alignment.TopStart).padding(start = 18.dp, top = 8.dp),
                    )
                }
                if (!follow && messages.isNotEmpty()) {
                    Box(
                        Modifier.align(Alignment.BottomEnd).padding(end = 16.dp, bottom = 10.dp).size(38.dp)
                            .clip(CircleShape).background(colors.card).border(0.5.dp, colors.border, CircleShape)
                            .clickable { follow = true },
                        contentAlignment = Alignment.Center,
                    ) { Icon(Icons.Default.KeyboardArrowDown, "Aller en bas", tint = colors.textSecondary) }
                }
            }

            prompts.firstOrNull()?.let { pr ->
                InteractivePromptCard(pr, onAnswer = { choice, answers -> vm.answerPrompt(pr, choice, answers) })
            }
            AnimatedVisibility(visible = activity != null) {
                WorkingRow(activity.orEmpty())
            }
            Composer(
                input = input, onInput = { input = it },
                placeholder = "Demandez à ${profile?.name ?: "Hermes"}…",
                chip = profile?.takeIf { it.serverType == ServerType.OPENAI && it.model.isNotBlank() && it.model != "hermes-agent" }?.model,
                pending = pending, streaming = streaming,
                canSend = profile != null && (input.isNotBlank() || pending.isNotEmpty()),
                onAttach = { picker.launch(arrayOf("*/*")) },
                onRemove = { vm.removeAttachment(it) },
                onSend = { if (vm.send(input)) input = "" },
                focusRequester = composerFocus,
                voice = voice, voiceEnabled = isWeb && call == null,
                onCall = if (isWeb && call == null) ({
                    if (ContextCompat.checkSelfPermission(appCtx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) vm.startCall()
                    else callPermission.launch(Manifest.permission.RECORD_AUDIO)
                }) else null,
                onVoiceStart = {
                    if (ContextCompat.checkSelfPermission(appCtx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) vm.startVoice()
                    else { micPermission.launch(Manifest.permission.RECORD_AUDIO); false }
                },
                onVoiceEnd = { vm.stopVoice(it) },
                voiceLevel = { vm.voiceLevel() },
                onStop = { vm.stop() },
            )
        }
    }

    renaming?.let { c ->
        var title by remember(c.id) { mutableStateOf(c.title) }
        AlertDialog(
            onDismissRequest = { renaming = null },
            containerColor = colors.card,
            title = { Text("Renommer") },
            text = { OutlinedTextField(title, { title = it }, singleLine = true) },
            confirmButton = { TextButton(onClick = { vm.renameConversation(c, title); renaming = null }) { Text("OK") } },
            dismissButton = { TextButton(onClick = { renaming = null }) { Text("Annuler") } },
        )
    }

    if (needTailscale) {
        val installed = vm.tailscaleInstalled()
        AlertDialog(
            onDismissRequest = { vm.dismissTailscale() },
            containerColor = colors.card,
            icon = { Icon(Icons.Default.Shield, null, tint = colors.brandInk) },
            title = { Text(if (installed) "Tailscale n'est pas connecté" else "Tailscale n'est pas installé") },
            text = {
                Text(
                    if (installed) "Ce profil passe par votre tailnet. Ouvrez Tailscale, activez la connexion, puis revenez : la session reprendra automatiquement."
                    else "Ce profil passe par Tailscale. Installez l'application Tailscale et connectez-vous au même tailnet que votre serveur Hermes.",
                )
            },
            confirmButton = { TextButton(onClick = { vm.openTailscale() }) { Text(if (installed) "Ouvrir Tailscale" else "Installer") } },
            dismissButton = { TextButton(onClick = { vm.dismissTailscale() }) { Text("Annuler") } },
        )
    }
}

// ---------------------------------------------------------------- Barre du haut

@Composable
private fun TopBar(
    title: String, profileName: String, status: Status,
    showVpnToggle: Boolean, vpn: VpnState, showTailscale: Boolean,
    onMenu: () -> Unit, onNew: () -> Unit, onVpn: () -> Unit, onTailscale: () -> Unit,
    onExport: () -> Unit, onShare: () -> Unit, onRetry: () -> Unit,
) {
    val colors = Hermes.colors
    var overflow by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onMenu) { Icon(Icons.Default.Menu, "Conversations", tint = colors.textSecondary) }
        Column(Modifier.weight(1f).padding(horizontal = 4.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically) {
                StatusDot(status.color, pulse = status.busy)
                Spacer(Modifier.width(6.dp))
                Text(
                    "$profileName · ${status.label}", style = MaterialTheme.typography.labelSmall,
                    color = colors.textTertiary, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (showTailscale) {
            IconButton(onClick = onTailscale) { Icon(Icons.Default.Shield, "Ouvrir Tailscale", tint = colors.warning) }
        }
        if (showVpnToggle) {
            if (vpn == VpnState.Connecting) {
                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = colors.brandInk)
                Spacer(Modifier.width(10.dp))
            } else {
                IconButton(onClick = onVpn) {
                    Icon(
                        Icons.Default.Shield, if (vpn is VpnState.Up) "Couper le tunnel" else "Ouvrir le tunnel",
                        tint = when (vpn) { is VpnState.Up -> colors.success; is VpnState.Error -> colors.danger; else -> colors.textTertiary },
                    )
                }
            }
        }
        IconButton(onClick = onNew) { Icon(Icons.Default.EditNote, "Nouveau chat", tint = colors.textSecondary) }
        Box {
            IconButton(onClick = { overflow = true }) { Icon(Icons.Default.MoreVert, "Plus", tint = colors.textSecondary) }
            DropdownMenu(expanded = overflow, onDismissRequest = { overflow = false }, containerColor = colors.card) {
                DropdownMenuItem(text = { Text("Exporter (.md)") }, onClick = { overflow = false; onExport() })
                DropdownMenuItem(text = { Text("Partager la conversation") }, onClick = { overflow = false; onShare() })
                DropdownMenuItem(text = { Text("Régénérer la réponse") }, onClick = { overflow = false; onRetry() })
            }
        }
    }
    HorizontalDivider(color = colors.border.copy(alpha = 0.6f), thickness = 0.5.dp)
}

@Composable
internal fun StatusDot(color: Color, size: Dp = 7.dp, pulse: Boolean = false) {
    // Alpha lue à l'étape de dessin : la pulsation ne recompose pas l'écran à chaque image.
    val a = if (pulse) {
        val t = rememberInfiniteTransition(label = "dot")
        t.animateFloat(0.35f, 1f, infiniteRepeatable(tween(700), RepeatMode.Reverse), label = "a")
    } else null
    Box(Modifier.size(size).graphicsLayer { alpha = a?.value ?: 1f }.clip(CircleShape).background(color))
}

// ---------------------------------------------------------------- Barre latérale (colonne « Chats »)

/** Temps relatif court, comme la liste des sessions de Hermes Desktop (« 2 j »). */
private fun ago(ts: Long): String {
    val s = (System.currentTimeMillis() - ts) / 1000
    return when {
        s < 60 -> "maint."
        s < 3600 -> "${s / 60} min"
        s < 86_400 -> "${s / 3600} h"
        s < 30 * 86_400 -> "${s / 86_400} j"
        else -> "${s / (30 * 86_400)} mois"
    }
}

/** Clé de regroupement des agents : l'hôte:port du serveur (« 192.168.1.50:9119 »). */
private fun serverKey(p: Profile): String {
    val raw = p.baseUrl.trim().let { if ("://" in it) it else "http://$it" }
    val u = runCatching { java.net.URI(raw) }.getOrNull()
    val host = u?.host ?: return p.baseUrl.ifBlank { "Sans adresse" }
    return if (u.port > 0) "$host:${u.port}" else host
}

@Composable
internal fun Sidebar(
    profile: Profile?, profiles: List<Profile>, conversations: List<Conversation>, currentId: String?,
    isWeb: Boolean, status: Status, streaming: Boolean,
    onNew: () -> Unit, onRefresh: () -> Unit, onOpen: (Conversation) -> Unit,
    onRename: (Conversation) -> Unit, onDelete: (Conversation) -> Unit,
    onSelectProfile: (String) -> Unit, onAddAgent: (Profile) -> Unit,
    onEditAgent: (Profile) -> Unit, onManageProfiles: () -> Unit,
    startOnAll: Boolean = false, busy: ChatViewModel.Busy = ChatViewModel.Busy(),
    inbox: ChatViewModel.InboxState = ChatViewModel.InboxState(), inboxUnread: Map<String, Int> = emptyMap(),
    onShowInbox: () -> Unit = {}, onInboxOpen: (InboxItem) -> Unit = {}, onInboxDiscuss: (InboxItem) -> Unit = {},
    onInboxRead: (InboxItem, Boolean) -> Unit = { _, _ -> }, startOnInbox: Boolean = false,
) {
    // Pages : l'accueil (3 dernières conversations par agent), la liste complète et l'Inbox,
    // qui glissent de la droite vers la gauche.
    var page by rememberSaveable { mutableStateOf(if (startOnInbox) "inbox" else if (startOnAll) "all" else "main") }
    BackHandler(enabled = page != "main") { page = "main" }
    AnimatedContent(
        targetState = (page != "main") to page,
        transitionSpec = {
            if (targetState.first) slideInHorizontally { it } togetherWith slideOutHorizontally { -it / 3 } + fadeOut()
            else slideInHorizontally { -it / 3 } + fadeIn() togetherWith slideOutHorizontally { it }
        },
        label = "sidebar",
    ) { (sub, which) ->
        if (sub && which == "inbox" && profile != null) {
            InboxPage(
                profile, inbox, currentId,
                onBack = { page = "main" }, onRefresh = onShowInbox,
                onOpen = { onInboxOpen(it); page = "main" }, onDiscuss = { onInboxDiscuss(it); page = "main" }, onRead = onInboxRead,
            )
        } else if (sub && profile != null) {
            AllConversations(
                profile, conversations, currentId, isWeb, busy,
                onBack = { page = "main" }, onNew = onNew, onRefresh = onRefresh,
                onOpen = { onOpen(it); page = "main" }, onRename = onRename, onDelete = onDelete,
            )
        } else {
            SidebarMain(
                profile, profiles, conversations, currentId, isWeb, status, streaming,
                onNew, onRefresh, onOpen, onRename, onDelete, onSelectProfile, onAddAgent, onEditAgent, onManageProfiles,
                onShowAll = { page = "all" }, busy = busy,
                inbox = inbox, inboxUnread = inboxUnread, onShowInbox = { onShowInbox(); page = "inbox" },
            )
        }
    }
}

/** Page « toutes les conversations » de l'agent actif. */
@Composable
private fun AllConversations(
    profile: Profile, conversations: List<Conversation>, currentId: String?, isWeb: Boolean, busy: ChatViewModel.Busy,
    onBack: () -> Unit, onNew: () -> Unit, onRefresh: () -> Unit, onOpen: (Conversation) -> Unit,
    onRename: (Conversation) -> Unit, onDelete: (Conversation) -> Unit,
) {
    val colors = Hermes.colors
    var query by rememberSaveable { mutableStateOf("") }
    val list = conversations.filter { query.isBlank() || it.title.contains(query.trim(), ignoreCase = true) }
    Column(Modifier.fillMaxSize().background(colors.sidebar)) {
        Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 8.dp, top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Retour", tint = colors.textSecondary) }
            Avatar(profile.name, 30.dp)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(profile.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    "${conversations.size} conversation${if (conversations.size > 1) "s" else ""}",
                    style = MaterialTheme.typography.labelSmall, color = colors.textTertiary,
                )
            }
            if (isWeb) IconButton(onClick = onRefresh) { Icon(Icons.Default.Refresh, "Actualiser", tint = colors.textSecondary) }
            IconButton(onClick = onNew) { Icon(Icons.Default.EditNote, "Nouveau chat", tint = colors.textSecondary) }
        }
        Text(
            "Conversations", fontFamily = Oswald, fontWeight = FontWeight.Medium, fontSize = 28.sp,
            modifier = Modifier.padding(start = 18.dp, top = 6.dp, bottom = 8.dp),
        )
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp).clip(RoundedCornerShape(6.dp)).background(colors.fill)
                .border(0.5.dp, colors.border, RoundedCornerShape(6.dp)).padding(horizontal = 10.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Default.Search, null, tint = colors.textTertiary, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(8.dp))
            Box(Modifier.weight(1f)) {
                if (query.isEmpty()) Text("Rechercher", style = MaterialTheme.typography.bodyMedium, color = colors.textTertiary)
                BasicTextField(
                    query, { query = it }, singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurface),
                    cursorBrush = SolidColor(colors.brandInk), modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(start = 6.dp, end = 12.dp, top = 8.dp, bottom = 12.dp)) {
            if (list.isEmpty()) {
                item {
                    Text(
                        if (query.isBlank()) "Aucune conversation" else "Aucun résultat",
                        style = MaterialTheme.typography.bodySmall, color = colors.textTertiary, modifier = Modifier.padding(16.dp),
                    )
                }
            }
            var lastGroup: String? = null
            list.forEach { c ->
                val g = dayGroup(c.updatedAt)
                if (g != lastGroup) {
                    lastGroup = g
                    item(key = "g-$g") {
                        Text(
                            g.uppercase(), style = MaterialTheme.typography.labelSmall, letterSpacing = 0.08.em,
                            color = colors.textTertiary, modifier = Modifier.padding(start = 26.dp, top = 14.dp, bottom = 4.dp),
                        )
                    }
                }
                item(key = c.id) {
                    SessionRow(c, c.id == currentId, busy.has(c), onOpen = { onOpen(c) }, onRename = { onRename(c) }, onDelete = { onDelete(c) })
                }
            }
        }
        Spacer(Modifier.navigationBarsPadding())
    }
}

private fun dayGroup(ts: Long): String {
    val now = Calendar.getInstance()
    val d = Calendar.getInstance().apply { timeInMillis = ts }
    fun startOfDay(c: Calendar) = (c.clone() as Calendar).apply {
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis
    val days = ((startOfDay(now) - startOfDay(d)) / 86_400_000L).toInt()
    return when {
        days <= 0 -> "Aujourd'hui"
        days == 1 -> "Hier"
        days < 7 -> "7 derniers jours"
        days < 30 -> "30 derniers jours"
        else -> "Plus ancien"
    }
}

@Composable
private fun SidebarMain(
    profile: Profile?, profiles: List<Profile>, conversations: List<Conversation>, currentId: String?,
    isWeb: Boolean, status: Status, streaming: Boolean,
    onNew: () -> Unit, onRefresh: () -> Unit, onOpen: (Conversation) -> Unit,
    onRename: (Conversation) -> Unit, onDelete: (Conversation) -> Unit,
    onSelectProfile: (String) -> Unit, onAddAgent: (Profile) -> Unit,
    onEditAgent: (Profile) -> Unit, onManageProfiles: () -> Unit,
    onShowAll: () -> Unit, busy: ChatViewModel.Busy = ChatViewModel.Busy(),
    inbox: ChatViewModel.InboxState = ChatViewModel.InboxState(), inboxUnread: Map<String, Int> = emptyMap(),
    onShowInbox: () -> Unit = {},
) {
    val colors = Hermes.colors
    var query by rememberSaveable { mutableStateOf("") }
    var searching by rememberSaveable { mutableStateOf(false) }
    val groups = profiles.groupBy { serverKey(it) }
    val activeKey = profile?.let { serverKey(it) }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 8.dp, top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(24.dp).clip(RoundedCornerShape(5.dp)).background(colors.brand), contentAlignment = Alignment.Center) {
                Text("☤", color = Color.White, fontSize = 15.sp)
            }
            Spacer(Modifier.width(8.dp))
            Text("Hermes Agent", fontFamily = Oswald, fontWeight = FontWeight.Medium, fontSize = 19.sp, modifier = Modifier.weight(1f))
            IconButton(onClick = onManageProfiles) { Icon(Icons.Default.Settings, "Paramètres", tint = colors.textTertiary) }
        }
        Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 8.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Chats", fontFamily = Oswald, fontWeight = FontWeight.Medium, fontSize = 32.sp, modifier = Modifier.weight(1f))
            if (isWeb) IconButton(onClick = onRefresh) { Icon(Icons.Default.Refresh, "Actualiser", tint = colors.textSecondary) }
            IconButton(onClick = { searching = !searching; if (!searching) query = "" }) {
                Icon(Icons.Default.Search, "Rechercher", tint = if (searching) colors.brandInk else colors.textSecondary)
            }
        }
        // « New chat » : carte sombre bordée, l'agent actif à droite.
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp).clip(RoundedCornerShape(8.dp)).background(colors.fill)
                .border(0.5.dp, colors.border, RoundedCornerShape(8.dp)).clickable(onClick = onNew)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Default.EditNote, null, tint = colors.textSecondary, modifier = Modifier.size(19.dp))
            Spacer(Modifier.width(10.dp))
            Text("Nouveau chat", style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
            profile?.let { Avatar(it.name, 24.dp) }
        }
        if (isWeb && inbox.available) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 14.dp).clip(RoundedCornerShape(8.dp)).clickable(onClick = onShowInbox)
                    .padding(horizontal = 14.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Default.Inbox, null, tint = colors.textSecondary, modifier = Modifier.size(19.dp))
                Spacer(Modifier.width(10.dp))
                Text("Inbox", style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
                if (inbox.items.any { it.running }) {
                    CircularProgressIndicator(Modifier.size(12.dp), strokeWidth = 1.5.dp, color = colors.brandInk)
                    Spacer(Modifier.width(8.dp))
                }
                if (inbox.unread > 0) CountBadge(inbox.unread)
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = colors.textTertiary, modifier = Modifier.size(18.dp))
            }
        }
        if (searching) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 2.dp).clip(RoundedCornerShape(6.dp))
                    .border(0.5.dp, colors.brandInk.copy(alpha = 0.6f), RoundedCornerShape(6.dp)).padding(horizontal = 10.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.weight(1f)) {
                    if (query.isEmpty()) Text("Rechercher une conversation", style = MaterialTheme.typography.bodyMedium, color = colors.textTertiary)
                    BasicTextField(
                        query, { query = it }, singleLine = true,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurface),
                        cursorBrush = SolidColor(colors.brandInk), modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, top = 12.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Agents", style = MaterialTheme.typography.labelLarge, color = colors.textSecondary, modifier = Modifier.weight(1f))
            Box(Modifier.size(20.dp).clip(CircleShape).background(colors.brandSelected), contentAlignment = Alignment.Center) {
                Text("${profiles.size}", style = MaterialTheme.typography.labelSmall, color = colors.brandInk)
            }
        }
        val filtered = conversations.filter { query.isBlank() || it.title.contains(query.trim(), ignoreCase = true) }
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 12.dp)) {
            groups.forEach { (key, agents) ->
                val isActive = key == activeKey
                item(key = "srv-$key") {
                    Column(
                        Modifier.fillMaxWidth().padding(top = 6.dp)
                            .clip(RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp)).background(colors.fill)
                            .padding(start = 12.dp, end = 4.dp, top = 4.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            StatusDot(if (isActive) status.color else colors.textTertiary, pulse = isActive && status.busy)
                            Spacer(Modifier.width(8.dp))
                            Text(key, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            if (isActive) Text(shortStatus(status), style = MaterialTheme.typography.labelMedium, color = status.color)
                            IconButton(onClick = { onAddAgent(agents.first()) }, modifier = Modifier.size(36.dp)) {
                                Icon(Icons.Default.Add, "Chercher de nouveaux agents sur ce serveur", tint = colors.textSecondary, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
                agents.forEachIndexed { i, a ->
                    val active = a.id == profile?.id
                    item(key = "agent-${a.id}") {
                        Box(Modifier.fillMaxWidth().background(colors.fill).padding(horizontal = 8.dp, vertical = 4.dp)) {
                            AgentCard(a, active, working = a.id in busy.working || (active && streaming), waiting = a.id in busy.waiting, unread = inboxUnread[a.id] ?: 0, onClick = { onSelectProfile(a.id) }, onEdit = { onEditAgent(a) })
                        }
                    }
                    if (active) {
                        if (filtered.isEmpty()) {
                            item(key = "empty-${a.id}") {
                                Text(
                                    if (query.isBlank()) "Aucune conversation" else "Aucun résultat",
                                    style = MaterialTheme.typography.bodySmall, color = colors.textTertiary,
                                    modifier = Modifier.fillMaxWidth().background(colors.fill).padding(horizontal = 22.dp, vertical = 10.dp),
                                )
                            }
                        }
                        items(if (query.isBlank()) filtered.take(3) else filtered, key = { "c-" + it.id }) { c ->
                            Box(Modifier.fillMaxWidth().background(colors.fill).padding(horizontal = 8.dp)) {
                                SessionRow(c, c.id == currentId, busy.has(c), onOpen = { onOpen(c) }, onRename = { onRename(c) }, onDelete = { onDelete(c) })
                            }
                        }
                        if (query.isBlank() && filtered.size > 3) {
                            item(key = "more-${a.id}") {
                                Box(Modifier.fillMaxWidth().background(colors.fill).padding(horizontal = 8.dp)) {
                                    Row(
                                        Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp)).clickable(onClick = onShowAll)
                                            .padding(start = 26.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text("Afficher plus", style = MaterialTheme.typography.labelLarge, color = colors.brandInk, modifier = Modifier.weight(1f))
                                        Text("${filtered.size}", style = MaterialTheme.typography.labelSmall, color = colors.textTertiary)
                                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = colors.brandInk, modifier = Modifier.size(20.dp))
                                    }
                                }
                            }
                        }
                    }
                    if (i == agents.lastIndex) {
                        item(key = "end-$key") {
                            Spacer(Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(bottomStart = 12.dp, bottomEnd = 12.dp)).background(colors.fill))
                        }
                    }
                }
            }
        }
        Spacer(Modifier.navigationBarsPadding())
    }
}

private fun shortStatus(s: Status) = s.label.substringBefore(" ·")

@Composable
private fun AgentCard(p: Profile, active: Boolean, working: Boolean, waiting: Boolean = false, unread: Int = 0, onClick: () -> Unit, onEdit: () -> Unit) {
    val colors = Hermes.colors
    val shape = RoundedCornerShape(10.dp)
    Row(
        Modifier.fillMaxWidth().clip(shape)
            .background(if (active) colors.brand.copy(alpha = 0.78f) else colors.card)
            .border(1.dp, if (active) colors.brandInk.copy(alpha = 0.7f) else colors.brandInk.copy(alpha = 0.28f), shape)
            .clickable(onClick = onClick).padding(start = 12.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Avatar(p.name, 38.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    p.name, style = MaterialTheme.typography.titleSmall, color = if (active) Color.White else MaterialTheme.colorScheme.onSurface,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
                )
                if (unread > 0) {
                    Spacer(Modifier.width(6.dp))
                    Icon(Icons.Default.Inbox, "Comptes rendus non lus", tint = if (active) Color.White else colors.brandInk, modifier = Modifier.size(13.dp))
                    Spacer(Modifier.width(3.dp))
                    CountBadge(unread, onBrand = active)
                }
            }
            if (waiting) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Shield, null, tint = colors.warning, modifier = Modifier.size(12.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Attend votre réponse", style = MaterialTheme.typography.labelMedium, color = colors.warning)
                }
            } else if (working) {
                val ink = if (active) Color.White else colors.brandInk
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(10.dp), strokeWidth = 1.5.dp, color = ink)
                    Spacer(Modifier.width(6.dp))
                    Text("Au travail…", style = MaterialTheme.typography.labelMedium, color = ink.copy(alpha = 0.85f))
                }
            } else {
                Text(
                    listOfNotNull(p.username.takeIf { it.isNotBlank() }, modeLabel(p)).joinToString(" · "),
                    style = MaterialTheme.typography.labelMedium,
                    color = if (active) Color.White.copy(alpha = 0.8f) else colors.textTertiary,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
        IconButton(onClick = onEdit) {
            Icon(Icons.Default.MoreHoriz, "Page de l'agent", tint = if (active) Color.White.copy(alpha = 0.85f) else colors.textTertiary, modifier = Modifier.size(18.dp))
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SessionRow(c: Conversation, selected: Boolean, busy: Boolean = false, onOpen: () -> Unit, onRename: () -> Unit, onDelete: () -> Unit) {
    val colors = Hermes.colors
    var menu by remember { mutableStateOf(false) }
    Box {
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp))
                .background(if (selected) colors.fill else Color.Transparent)
                .combinedClickable(onClick = onOpen, onLongClick = { menu = true })
                .padding(start = 26.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                c.title, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                color = if (selected) MaterialTheme.colorScheme.onSurface else colors.textSecondary,
                fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(8.dp))
            if (busy) CircularProgressIndicator(Modifier.size(12.dp), strokeWidth = 1.5.dp, color = colors.brandInk)
            else Text(ago(c.updatedAt), style = MaterialTheme.typography.labelSmall, color = colors.textTertiary)
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }, containerColor = colors.card) {
            DropdownMenuItem(text = { Text("Renommer") }, onClick = { menu = false; onRename() })
            DropdownMenuItem(text = { Text("Supprimer", color = colors.danger) }, onClick = { menu = false; onDelete() })
        }
    }
}

fun modeLabel(p: Profile): String =
    (if (p.serverType == ServerType.WEB) "Hermes Web" else "API OpenAI") + " · " + when (p.connectionMode) {
        ConnectionMode.DIRECT -> "Direct"
        ConnectionMode.WIREGUARD -> "WireGuard"
        ConnectionMode.TAILSCALE -> "Tailscale"
    }

private val avatarBrushes = listOf(
    listOf(Color(0xFF0000F2), Color(0xFF8585FF), Color(0xFFF2F2F2)),
    listOf(Color(0xFF00B86B), Color(0xFF3FD68A), Color(0xFFE8FFF2)),
    listOf(Color(0xFFAA1515), Color(0xFFF0949E), Color(0xFFF2F2F2)),
    listOf(Color(0xFF00A3C4), Color(0xFF6BE3F2), Color(0xFFF2FFFF)),
    listOf(Color(0xFF6A2BD9), Color(0xFFB794FF), Color(0xFFF7F2FF)),
    listOf(Color(0xFFD97A00), Color(0xFFFFC46B), Color(0xFFFFF8EC)),
).map { Brush.linearGradient(it) }
private val avatarShadow = androidx.compose.ui.text.TextStyle(shadow = androidx.compose.ui.graphics.Shadow(Color(0x66000000), blurRadius = 4f))

/** Avatar rond en dégradé, déterministe d'après le nom (évoque les illustrations des agents Hermes). */
@Composable
fun Avatar(name: String, size: Dp = 32.dp) {
    val brush = avatarBrushes[(name.trim().lowercase().hashCode() and 0x7fffffff) % avatarBrushes.size]
    Box(
        Modifier.size(size).clip(CircleShape).background(brush),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            name.trim().take(1).uppercase().ifEmpty { "?" }, color = Color.White.copy(alpha = 0.95f),
            fontFamily = Oswald, fontWeight = FontWeight.SemiBold, fontSize = (size.value * 0.44f).sp,
            style = avatarShadow,
        )
    }
}

// ---------------------------------------------------------------- Accueil

@Composable
private fun Welcome(
    profile: Profile?, status: Status, web: WebState?,
    onSend: (com.alcabat.hermesconnector.data.Suggestion) -> Unit,
    onChange: (List<com.alcabat.hermesconnector.data.Suggestion>) -> Unit,
) {
    val colors = Hermes.colors
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) {
    val minH = maxHeight
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).heightIn(min = minH).padding(horizontal = 22.dp, vertical = 24.dp),
        verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("☤", color = colors.brandInk, fontSize = 52.sp)
        Spacer(Modifier.height(6.dp))
        Text(
            (profile?.name ?: "Hermes").uppercase(), fontFamily = Oswald, fontWeight = FontWeight.Medium,
            fontSize = 30.sp, letterSpacing = 0.04.em, textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(4.dp))
        Text("Que puis-je faire pour vous ?", style = MaterialTheme.typography.bodyLarge, color = colors.textSecondary)
        Spacer(Modifier.height(16.dp))
        Row(
            Modifier.clip(RoundedCornerShape(999.dp)).background(colors.fill)
                .border(0.5.dp, colors.border, RoundedCornerShape(999.dp)).padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            StatusDot(status.color, pulse = status.busy)
            Spacer(Modifier.width(8.dp))
            Text(status.label, style = MaterialTheme.typography.labelMedium, color = colors.textSecondary)
        }
        if (web is WebState.Failed) {
            Spacer(Modifier.height(8.dp))
            Text(web.message, style = MaterialTheme.typography.bodySmall, color = colors.danger, textAlign = TextAlign.Center)
        }
        Spacer(Modifier.height(24.dp))
        if (profile != null) SuggestionGrid(profile.suggestions, onSend = onSend, onChange = onChange)
    }
    }
}

// ---------------------------------------------------------------- Messages

private val timeFmt = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.FRANCE)
private fun clock(ts: Long) = timeFmt.format(java.util.Date(ts))

/** Puce de l'agent, flottante en tête de conversation : un appui ouvre ses paramètres. */
@Composable
internal fun AgentChip(name: String, onClick: (() -> Unit)? = null, modifier: Modifier = Modifier) {
    val colors = Hermes.colors
    val shape = RoundedCornerShape(8.dp)
    Row(
        modifier.shadow(4.dp, shape, ambientColor = colors.border, spotColor = colors.border).clip(shape).background(colors.card)
            .border(0.5.dp, colors.border, shape)
            .then(if (onClick != null) Modifier.clickable(onClickLabel = "Paramètres de l'agent", onClick = onClick) else Modifier)
            .padding(start = 6.dp, end = 8.dp, top = 5.dp, bottom = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Avatar(name, 24.dp)
        Spacer(Modifier.width(8.dp))
        Text(name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 220.dp))
        if (onClick != null) {
            Spacer(Modifier.width(2.dp))
            Icon(Icons.Default.KeyboardArrowDown, null, Modifier.size(18.dp), tint = colors.textTertiary)
        }
    }
}

@Composable
internal fun UserMessage(m: ChatMessage, actions: FileActions) {
    val colors = Hermes.colors
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.End) {
        if (LocalAppSettings.current.showTimestamps) {
            Text(clock(m.timestamp), style = MaterialTheme.typography.labelSmall, color = colors.textTertiary)
            Spacer(Modifier.height(6.dp))
        }
        m.attachments.forEach {
            AttachmentPreview(it, actions)
            Spacer(Modifier.height(6.dp))
        }
        if (m.content.isNotEmpty()) {
            Box(
                Modifier.widthIn(max = 330.dp).clip(RoundedCornerShape(8.dp)).background(colors.userBubble)
                    .padding(horizontal = 14.dp, vertical = 10.dp),
            ) {
                val linkColor = colors.brandInk
                val text = remember(m.content, linkColor) { linkify(m.content, linkColor) }
                SelectionContainer { Text(text, style = MaterialTheme.typography.bodyMedium) }
            }
        }
    }
}

@Composable
internal fun AssistantMessage(m: ChatMessage, showReasoning: Boolean, live: Boolean, actions: FileActions) {
    val colors = Hermes.colors
    val clipboard = LocalClipboardManager.current
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (m.reasoning.isNotBlank()) ReasoningRow(m.reasoning, initiallyOpen = showReasoning, live = live && m.content.isEmpty())
        if (m.tools.isNotEmpty()) ToolTimeline(m.tools, live)
        m.attachments.forEach { AttachmentPreview(it, actions) }
        when {
            m.error -> Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp)).background(colors.danger.copy(alpha = 0.10f))
                    .border(0.5.dp, colors.danger.copy(alpha = 0.4f), RoundedCornerShape(6.dp)).padding(12.dp),
            ) { Text(m.content, style = MaterialTheme.typography.bodyMedium, color = colors.danger) }
            m.content.isEmpty() && live -> if (m.tools.isEmpty()) TypingDots()
            else -> AssistantContent(m.content, actions, live)
        }
        if (!live) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (LocalAppSettings.current.showTimestamps) Text(clock(m.timestamp), style = MaterialTheme.typography.labelSmall, color = colors.textTertiary)
                if (m.content.isNotEmpty() && !m.error) {
                    Spacer(Modifier.width(4.dp))
                    IconButton(onClick = { clipboard.setText(AnnotatedString(m.content)) }, modifier = Modifier.size(28.dp)) {
                        Icon(Icons.Default.ContentCopy, "Copier", Modifier.size(14.dp), tint = colors.textTertiary)
                    }
                }
            }
        }
    }
}

@Composable
private fun TypingDots() {
    val colors = Hermes.colors
    val t = rememberInfiniteTransition(label = "typing")
    Row(horizontalArrangement = Arrangement.spacedBy(5.dp), modifier = Modifier.padding(vertical = 6.dp)) {
        repeat(3) { i ->
            val a = t.animateFloat(
                0.25f, 1f, infiniteRepeatable(tween(600, delayMillis = i * 150), RepeatMode.Reverse), label = "d$i",
            )
            Box(Modifier.size(6.dp).graphicsLayer { alpha = a.value }.clip(CircleShape).background(colors.brandInk))
        }
    }
}

/** Trait vertical à gauche (texte déplié). */
private fun Modifier.rail(color: Color) = drawBehind {
    drawLine(color, Offset(1.dp.toPx(), 0f), Offset(1.dp.toPx(), size.height), strokeWidth = 1.dp.toPx())
}

/** « Réflexion › première ligne », dépliable — équivalent du « Thought for 7s » desktop. */
@Composable
private fun ReasoningRow(text: String, initiallyOpen: Boolean, live: Boolean) {
    val colors = Hermes.colors
    var open by rememberSaveable { mutableStateOf(initiallyOpen) }
    val headline = text.trim().lineSequence().firstOrNull { it.isNotBlank() }.orEmpty().trim('*', '#', ' ')
    Column {
        Row(Modifier.fillMaxWidth().clickable { open = !open }.padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Psychology, null, tint = colors.textTertiary, modifier = Modifier.size(15.dp))
            Spacer(Modifier.width(8.dp))
            Text(if (live) "Réflexion…" else "Réflexion", style = MaterialTheme.typography.labelMedium, color = colors.textSecondary)
            if (!open && headline.isNotEmpty()) {
                Text(
                    "  ›  $headline", style = MaterialTheme.typography.labelMedium, color = colors.textTertiary,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                )
            } else Spacer(Modifier.weight(1f))
        }
        AnimatedVisibility(open) {
            Text(
                text.trim(), style = MaterialTheme.typography.bodySmall, fontStyle = FontStyle.Italic, color = colors.textTertiary,
                modifier = Modifier.padding(start = 7.dp, top = 4.dp).rail(colors.dash).padding(start = 12.dp),
            )
        }
    }
}

private fun duration(ms: Long?): String = when {
    ms == null -> ""
    ms < 1000 -> "${ms} ms"
    ms < 60_000 -> "%.1f s".format(ms / 1000.0)
    else -> "${ms / 60_000} min ${(ms % 60_000) / 1000} s"
}

private fun toolIcon(name: String) = name.lowercase().let { n ->
    when {
        "terminal" in n || "shell" in n || "exec" in n || "bash" in n || "command" in n || "process" in n -> Icons.Default.Terminal
        "read" in n || "file" in n || "cat" in n || "view" in n -> Icons.Default.Description
        "write" in n || "patch" in n || "edit" in n -> Icons.Default.EditNote
        "search" in n || "web" in n || "browse" in n || "fetch" in n -> Icons.Default.Search
        else -> Icons.Default.Build
    }
}

/**
 * Étapes d'outils à plat, une ligne chacune (« Ran podman inspect … 5.2s ») comme dans Hermes Desktop.
 * Au-delà de 6 étapes, les plus anciennes sont repliées.
 */
@Composable
private fun ToolTimeline(tools: List<ToolStep>, live: Boolean) {
    val colors = Hermes.colors
    var showAll by rememberSaveable { mutableStateOf(false) }
    val hidden = if (showAll) 0 else (tools.size - 6).coerceAtLeast(0)
    Column(Modifier.fillMaxWidth()) {
        if (hidden > 0) {
            Row(Modifier.fillMaxWidth().clickable { showAll = true }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.ExpandMore, null, tint = colors.textTertiary, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(8.dp))
                Text("$hidden étape${if (hidden > 1) "s" else ""} précédente${if (hidden > 1) "s" else ""}", style = MaterialTheme.typography.labelMedium, color = colors.textTertiary)
            }
        }
        tools.drop(hidden).forEach { ToolRow(it, live) }
    }
}

@Composable
private fun ToolRow(t: ToolStep, live: Boolean) {
    val colors = Hermes.colors
    var open by remember { mutableStateOf(false) }
    val running = t.state == ToolState.RUNNING && live
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(4.dp)).clickable { open = !open }.padding(vertical = 4.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Box(Modifier.padding(top = 2.dp).size(15.dp), contentAlignment = Alignment.Center) {
            if (running) CircularProgressIndicator(Modifier.size(12.dp), strokeWidth = 1.5.dp, color = colors.brandInk)
            else Icon(toolIcon(t.name), null, tint = if (t.state == ToolState.ERROR) colors.danger else colors.textTertiary, modifier = Modifier.size(15.dp))
        }
        Spacer(Modifier.width(8.dp))
        Text(
            buildAnnotatedString {
                withStyle(SpanStyle(color = if (running) MaterialTheme.colorScheme.onSurface else colors.textSecondary)) { append(t.name) }
                if (t.detail.isNotBlank()) withStyle(SpanStyle(color = colors.textTertiary)) { append("  " + t.detail) }
                if (t.state == ToolState.ERROR) withStyle(SpanStyle(color = colors.danger)) { append("  échec") }
            },
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Normal, fontSize = 13.sp, lineHeight = 18.sp),
            maxLines = if (open) 12 else 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
        )
        t.durationMs?.let {
            Spacer(Modifier.width(8.dp))
            Text(duration(it), style = MaterialTheme.typography.labelSmall, color = colors.textTertiary, modifier = Modifier.padding(top = 2.dp))
        }
    }
}

@Composable
internal fun WorkingRow(text: String) {
    val colors = Hermes.colors
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StatusDot(colors.brandInk, 6.dp, pulse = true)
        Spacer(Modifier.width(10.dp))
        Text(
            text, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.alpha(0.6f),
        )
    }
}

@Composable
private fun AttachmentPreview(a: Attachment, actions: FileActions) {
    val colors = Hermes.colors
    if (a.isImage) {
        // Décodé hors du thread d'affichage (et gardé en cache) : pas d'à-coup au défilement.
        val thumb by androidx.compose.runtime.produceState(Thumbs.peek(a.payload), a.payload) {
            if (value == Thumbs.Loading) value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { Thumbs.load(a.payload) }
        }
        when (val t = thumb) {
            is Thumbs.Ready -> {
                Image(t.image, a.name, contentScale = ContentScale.Crop, modifier = Modifier.size(180.dp).clip(RoundedCornerShape(8.dp)))
                return
            }
            // Le temps du décodage (quelques ms) : emplacement de même taille, sans clignotement.
            Thumbs.Loading -> { Box(Modifier.size(180.dp).clip(RoundedCornerShape(8.dp)).background(colors.fill)); return }
            Thumbs.Failed -> Unit
        }
    }
    Row(
        Modifier.widthIn(max = 280.dp).clip(RoundedCornerShape(8.dp)).background(colors.card)
            .border(0.5.dp, colors.border, RoundedCornerShape(8.dp))
            .clickable { actions.share(a.name, a.mime, Files.attachmentBytes(a)) }.padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(32.dp).clip(RoundedCornerShape(6.dp)).background(colors.brandSelected), contentAlignment = Alignment.Center) {
            Icon(Icons.AutoMirrored.Filled.InsertDriveFile, null, Modifier.size(17.dp), tint = colors.brandInk)
        }
        Spacer(Modifier.width(10.dp))
        Column {
            Text(a.name, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("${(a.size / 1024).coerceAtLeast(1)} Ko", style = MaterialTheme.typography.labelSmall, color = colors.textTertiary)
        }
    }
}

// ---------------------------------------------------------------- Compositeur

/** Liseré dégradé sous le compositeur (bleu → violet → rouge), repris de Hermes Desktop. */
private val composerGlow = Brush.horizontalGradient(
    listOf(Color(0xFF0000F2), Color(0xFF5B3DF5), Color(0xFFB0306A), Color(0xFFAA1515), Color(0x00AA1515)),
)

@Composable
internal fun Composer(
    input: String, onInput: (String) -> Unit, placeholder: String, chip: String?,
    pending: List<Attachment>, streaming: Boolean, canSend: Boolean,
    onAttach: () -> Unit, onRemove: (Attachment) -> Unit, onSend: () -> Unit, onStop: () -> Unit,
    focusRequester: FocusRequester? = null,
    voice: ChatViewModel.Voice = ChatViewModel.Voice.IDLE, voiceEnabled: Boolean = false,
    onVoiceStart: () -> Boolean = { false }, onVoiceEnd: (send: Boolean) -> Unit = {}, voiceLevel: () -> Float = { 0f },
    /** Appel vocal avec l'agent (bouton à gauche du micro) ; null = indisponible. */
    onCall: (() -> Unit)? = null,
) {
    val colors = Hermes.colors
    val enterToSend = LocalAppSettings.current.enterToSend
    val shape = RoundedCornerShape(12.dp)
    Column(
        Modifier.fillMaxWidth().navigationBarsPadding().padding(start = 10.dp, end = 10.dp, top = 4.dp, bottom = 10.dp)
            .clip(shape).background(colors.composer).border(0.5.dp, colors.border, shape)
            .drawBehind {
                val h = 2.dp.toPx()
                drawRect(composerGlow, topLeft = Offset(0f, size.height - h), size = androidx.compose.ui.geometry.Size(size.width, h))
            },
    ) {
        if (pending.isNotEmpty()) {
            LazyRow(
                contentPadding = PaddingValues(start = 10.dp, end = 10.dp, top = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                items(pending) { a ->
                    Row(
                        Modifier.clip(RoundedCornerShape(6.dp)).background(colors.fill)
                            .border(0.5.dp, colors.border, RoundedCornerShape(6.dp)).padding(start = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.AutoMirrored.Filled.InsertDriveFile, null, Modifier.size(14.dp), tint = colors.brandInk)
                        Spacer(Modifier.width(6.dp))
                        Text(
                            a.name, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.widthIn(max = 150.dp),
                        )
                        IconButton(onClick = { onRemove(a) }, modifier = Modifier.size(28.dp)) {
                            Icon(Icons.Default.Close, "Retirer", Modifier.size(14.dp), tint = colors.textTertiary)
                        }
                    }
                }
            }
            HorizontalDivider(color = colors.border.copy(alpha = 0.5f), thickness = 0.5.dp, modifier = Modifier.padding(top = 8.dp))
        }
        var cancelArmed by remember { mutableStateOf(false) }
        var dragX by remember { mutableStateOf(0f) }
        Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 8.dp, top = 6.dp, bottom = 8.dp), verticalAlignment = Alignment.Bottom) {
            when (voice) {
                ChatViewModel.Voice.RECORDING -> RecordingBar(cancelArmed, voiceLevel, Modifier.weight(1f).heightIn(min = 38.dp))
                ChatViewModel.Voice.TRANSCRIBING -> Row(Modifier.weight(1f).heightIn(min = 38.dp).padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = colors.brandInk)
                    Spacer(Modifier.width(10.dp))
                    Text("Transcription du vocal…", style = MaterialTheme.typography.bodyLarge, color = colors.textSecondary)
                }
                else -> {
                    IconButton(onClick = onAttach) { Icon(Icons.Default.Add, "Joindre un fichier", tint = colors.textSecondary) }
                    Box(Modifier.weight(1f).padding(vertical = 11.dp)) {
                        if (input.isEmpty()) Text(placeholder, style = MaterialTheme.typography.bodyLarge, color = colors.textTertiary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        BasicTextField(
                            value = input, onValueChange = onInput, maxLines = 8,
                            textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                            cursorBrush = SolidColor(colors.brandInk),
                            // Comme une messagerie : majuscule en début de phrase, correcteur, Entrée = nouvelle ligne
                            // (ou envoi, selon les paramètres).
                            keyboardOptions = KeyboardOptions(
                                capitalization = KeyboardCapitalization.Sentences,
                                autoCorrectEnabled = true,
                                keyboardType = KeyboardType.Text,
                                imeAction = if (enterToSend) ImeAction.Send else ImeAction.Default,
                            ),
                            keyboardActions = KeyboardActions(onSend = { if (canSend && !streaming) onSend() }),
                            singleLine = false,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 24.dp).let { m -> focusRequester?.let { m.focusRequester(it) } ?: m },
                        )
                    }
                    if (chip != null && input.isEmpty()) {
                        Text(chip, style = MaterialTheme.typography.labelLarge, color = colors.textSecondary, maxLines = 1, modifier = Modifier.padding(horizontal = 8.dp, vertical = 12.dp))
                    }
                }
            }
            val showMic = voiceEnabled && !streaming && input.isBlank() && pending.isEmpty()
            if (showMic && voice == ChatViewModel.Voice.IDLE && onCall != null) {
                Box(
                    Modifier.padding(bottom = 3.dp, end = 8.dp).size(38.dp).clip(CircleShape)
                        .border(1.dp, colors.border, CircleShape).background(colors.fill)
                        .clickable(onClickLabel = "Appeler l'agent", onClick = onCall),
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Default.Call, "Appel vocal", tint = colors.textSecondary, modifier = Modifier.size(19.dp)) }
            }
            if (showMic || voice != ChatViewModel.Voice.IDLE) {
                val start by rememberUpdatedState(onVoiceStart)
                val end by rememberUpdatedState(onVoiceEnd)
                val density = LocalDensity.current
                val cancelPx = with(density) { 90.dp.toPx() }
                val recording = voice == ChatViewModel.Voice.RECORDING
                val scale by animateFloatAsState(if (recording) 1.35f else 1f, label = "mic")
                Box(
                    Modifier.padding(bottom = 3.dp).offset { IntOffset(dragX.roundToInt().coerceAtMost(0), 0) }
                        .size(38.dp).graphicsLayer { scaleX = scale; scaleY = scale }
                        .clip(CircleShape).background(if (recording && cancelArmed) colors.danger else colors.ctaFill)
                        .semantics { contentDescription = "Maintenir pour enregistrer un vocal" }
                        .pointerInput(Unit) {
                            awaitEachGesture {
                                val down = awaitFirstDown()
                                down.consume()
                                if (!start()) return@awaitEachGesture
                                cancelArmed = false; dragX = 0f
                                while (true) {
                                    val ev = awaitPointerEvent()
                                    val c = ev.changes.firstOrNull { it.id == down.id } ?: break
                                    dragX = c.position.x - down.position.x
                                    cancelArmed = dragX < -cancelPx
                                    c.consume()
                                    if (!c.pressed) break
                                }
                                end(!cancelArmed)
                                cancelArmed = false; dragX = 0f
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    if (voice == ChatViewModel.Voice.TRANSCRIBING) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = colors.ctaInk)
                    else Icon(if (cancelArmed) Icons.Default.Delete else Icons.Default.Mic, null, tint = colors.ctaInk, modifier = Modifier.size(20.dp))
                }
            } else {
                val enabled = streaming || canSend
                Box(
                    Modifier.padding(bottom = 3.dp).size(38.dp).clip(CircleShape).background(colors.ctaFill.copy(alpha = if (enabled) colors.ctaFill.alpha else 0.25f))
                        .clickable(enabled = enabled) { if (streaming) onStop() else onSend() },
                    contentAlignment = Alignment.Center,
                ) {
                    if (streaming) Box(Modifier.size(12.dp).clip(RoundedCornerShape(2.dp)).background(colors.ctaInk))
                    else Icon(Icons.Default.ArrowUpward, "Envoyer", tint = colors.ctaInk, modifier = Modifier.size(19.dp))
                }
            }
        }
    }
}

/** Pendant l'enregistrement : point rouge pulsé, durée, niveau sonore et consigne d'annulation. */
@Composable
private fun RecordingBar(cancelArmed: Boolean, level: () -> Float, modifier: Modifier) {
    val colors = Hermes.colors
    // Durée mise à jour à la seconde ; le niveau n'est lu qu'au dessin (pas de recomposition à 12 Hz).
    var sec by remember { mutableStateOf(0L) }
    val lvl = remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) {
        val t0 = System.currentTimeMillis()
        while (true) { sec = (System.currentTimeMillis() - t0) / 1000; lvl.floatValue = lvl.floatValue * 0.6f + level() * 0.4f; delay(80) }
    }
    val pulse by rememberInfiniteTransition(label = "rec").animateFloat(0.35f, 1f, infiniteRepeatable(tween(600), RepeatMode.Reverse), label = "dot")
    Row(modifier.padding(start = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(10.dp).graphicsLayer { alpha = pulse }.clip(CircleShape).background(colors.danger))
        Spacer(Modifier.width(10.dp))
        Text("%d:%02d".format(sec / 60, sec % 60), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
        Spacer(Modifier.width(10.dp))
        Box(Modifier.width(36.dp).height(4.dp).clip(RoundedCornerShape(2.dp)).background(colors.fill)) {
            Box(
                Modifier.fillMaxSize().graphicsLayer {
                    val f = lvl.floatValue.coerceIn(0.05f, 1f)
                    scaleX = f; transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, 0.5f)
                }.background(colors.brandInk),
            )
        }
        Spacer(Modifier.weight(1f))
        Text(
            if (cancelArmed) "Relâchez pour annuler" else "‹ Glissez pour annuler",
            style = MaterialTheme.typography.labelLarge, color = if (cancelArmed) colors.danger else colors.textTertiary, maxLines = 1,
            modifier = Modifier.padding(end = 10.dp),
        )
    }
}

// ---------------------------------------------------------------- Approbation / clarification

private val approvalLabels = mapOf(
    "once" to "Autoriser une fois", "session" to "Pour cette session", "always" to "Toujours", "deny" to "Refuser",
)

@Composable
private fun InteractivePromptCard(prompt: InteractivePrompt, onAnswer: (choice: String?, answers: Map<String, String>) -> Unit) {
    val colors = Hermes.colors
    Surface(
        color = colors.card, shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)
            .border(1.dp, colors.brandInk.copy(alpha = 0.5f), RoundedCornerShape(12.dp)),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val approval = prompt.kind == InteractivePrompt.Kind.APPROVAL
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(if (approval) Icons.Default.Shield else Icons.Default.HelpOutline, null, tint = colors.brandInk, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(if (approval) "Autorisation requise" else "Hermes a une question", style = MaterialTheme.typography.titleSmall)
            }
            if (approval) {
                prompt.description?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = colors.textSecondary) }
                prompt.command?.let {
                    Text(
                        it, fontFamily = FontFamily.Monospace, fontSize = 12.sp, maxLines = 6, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(4.dp)).background(colors.fill).padding(10.dp),
                    )
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    prompt.choices.forEach { c -> PortalButton(approvalLabels[c] ?: c, primary = c != "deny") { onAnswer(c, emptyMap()) } }
                }
            } else {
                val answers = remember(prompt.key) { mutableStateMapOf<String, String>() }
                prompt.questions.forEach { q ->
                    Text(q.question, style = MaterialTheme.typography.bodyMedium)
                    if (q.choices.isNotEmpty()) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            q.choices.forEach { c ->
                                val sel = answers[q.qid] == c
                                Text(
                                    c, style = MaterialTheme.typography.labelMedium,
                                    color = if (sel) MaterialTheme.colorScheme.onSurface else colors.textSecondary,
                                    modifier = Modifier.clip(RoundedCornerShape(6.dp))
                                        .background(if (sel) colors.brandSelected else Color.Transparent)
                                        .border(0.5.dp, if (sel) colors.brandInk else colors.border, RoundedCornerShape(6.dp))
                                        .clickable { answers[q.qid] = c }.padding(horizontal = 10.dp, vertical = 7.dp),
                                )
                            }
                        }
                    }
                    OutlinedTextField(
                        value = answers[q.qid].orEmpty(), onValueChange = { answers[q.qid] = it },
                        placeholder = { Text("Votre réponse") }, modifier = Modifier.fillMaxWidth(), maxLines = 4,
                    )
                }
                Row(Modifier.align(Alignment.End)) {
                    PortalButton("Répondre", primary = true, enabled = prompt.questions.all { !answers[it.qid].isNullOrBlank() }) {
                        onAnswer(null, prompt.questions.associate { it.qid to answers[it.qid].orEmpty() })
                    }
                }
            }
        }
    }
}

@Composable
fun PortalButton(label: String, primary: Boolean, enabled: Boolean = true, onClick: () -> Unit) {
    val colors = Hermes.colors
    Text(
        label, style = MaterialTheme.typography.labelLarge,
        color = if (primary) Color.White else MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.alpha(if (enabled) 1f else 0.4f).clip(RoundedCornerShape(8.dp))
            .background(if (primary) colors.brand else Color.Transparent)
            .border(0.5.dp, if (primary) colors.brand else colors.border, RoundedCornerShape(8.dp))
            .clickable(enabled = enabled, onClick = onClick).padding(horizontal = 14.dp, vertical = 9.dp),
    )
}

private fun ChatViewModel.Busy.has(c: Conversation) = c.id in sessions || (c.serverSessionId != null && c.serverSessionId in sessions)

/**
 * Suit le bas de la liste pendant qu'une réponse s'écrit, sauf si l'utilisateur remonte : le moindre
 * glissement vers le haut coupe le suivi avant tout défilement automatique (qui sinon annulait le
 * geste et ramenait en bas). Revenir tout en bas à la main, ou envoyer un message, le relance.
 * [itemIndex] = index du dernier élément ; [progress] change à chaque rafraîchissement de la réponse.
 */
@Composable
internal fun rememberFollowBottom(
    listState: LazyListState, key: Any?, itemIndex: Int, lastIsUser: Boolean, itemCount: Int, progress: Any?,
): Pair<MutableState<Boolean>, NestedScrollConnection> {
    val followState = remember(key) { mutableStateOf(true) }
    val connection = remember(followState) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput && available.y > 0f) followState.value = false
                return Offset.Zero
            }
        }
    }
    LaunchedEffect(listState, followState) {
        snapshotFlow { listState.isScrollInProgress to listState.canScrollForward }
            .collect { (scrolling, canForward) ->
                if (!scrolling && !canForward && !followState.value && listState.layoutInfo.totalItemsCount > 0) followState.value = true
            }
    }
    LaunchedEffect(itemCount) { if (lastIsUser) followState.value = true }
    LaunchedEffect(itemCount, progress, followState.value) {
        if (followState.value && itemCount > 0 && !listState.isScrollInProgress) listState.scrollToItem(itemIndex, Int.MAX_VALUE / 2)
    }
    return followState to connection
}

@Composable
private fun CountBadge(n: Int, onBrand: Boolean = false) {
    val colors = Hermes.colors
    Box(
        Modifier.padding(end = 4.dp).heightIn(min = 18.dp).widthIn(min = 18.dp).clip(CircleShape)
            .background(if (onBrand) Color.White else colors.brand).padding(horizontal = 5.dp),
        contentAlignment = Alignment.Center,
    ) { Text(if (n > 99) "99+" else "$n", style = MaterialTheme.typography.labelSmall, color = if (onBrand) colors.brand else Color.White) }
}

/** Inbox de l'agent actif : comptes rendus des tâches planifiées, du plus récent au plus ancien. */
@Composable
private fun InboxPage(
    profile: Profile, inbox: ChatViewModel.InboxState, currentId: String?,
    onBack: () -> Unit, onRefresh: () -> Unit, onOpen: (InboxItem) -> Unit, onDiscuss: (InboxItem) -> Unit,
    onRead: (InboxItem, Boolean) -> Unit,
) {
    val colors = Hermes.colors
    Column(Modifier.fillMaxSize().background(colors.sidebar)) {
        Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 8.dp, top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Retour", tint = colors.textSecondary) }
            Avatar(profile.name, 30.dp)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(profile.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    if (inbox.unread > 0) "${inbox.unread} non lu${if (inbox.unread > 1) "s" else ""}" else "Tout est lu",
                    style = MaterialTheme.typography.labelSmall, color = colors.textTertiary,
                )
            }
            if (inbox.loading) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = colors.brandInk)
            else IconButton(onClick = onRefresh) { Icon(Icons.Default.Refresh, "Actualiser", tint = colors.textSecondary) }
        }
        Text(
            "Inbox", fontFamily = Oswald, fontWeight = FontWeight.Medium, fontSize = 28.sp,
            modifier = Modifier.padding(start = 18.dp, top = 6.dp, bottom = 2.dp),
        )
        Text(
            "Comptes rendus des tâches planifiées. Ouvrez-en un pour le lire, ou écrivez-y pour en discuter avec l'agent.",
            style = MaterialTheme.typography.bodySmall, color = colors.textTertiary, modifier = Modifier.padding(horizontal = 18.dp),
        )
        inbox.error?.let { Text("⚠️ $it", style = MaterialTheme.typography.bodySmall, color = colors.danger, modifier = Modifier.padding(horizontal = 18.dp, vertical = 6.dp)) }
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (inbox.items.isEmpty() && !inbox.loading) {
                item {
                    Text(
                        "Aucun compte rendu pour le moment.", style = MaterialTheme.typography.bodySmall,
                        color = colors.textTertiary, modifier = Modifier.padding(16.dp),
                    )
                }
            }
            items(inbox.items, key = { it.sessionId }) { item ->
                InboxRow(item, item.sessionId == currentId, onOpen = { onOpen(item) }, onDiscuss = { onDiscuss(item) }, onRead = { onRead(item, it) })
            }
        }
        Spacer(Modifier.navigationBarsPadding())
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun InboxRow(item: InboxItem, selected: Boolean, onOpen: () -> Unit, onDiscuss: () -> Unit, onRead: (Boolean) -> Unit) {
    val colors = Hermes.colors
    var menu by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(10.dp)
    Box {
        Column(
            Modifier.fillMaxWidth().clip(shape).background(if (selected) colors.fill else colors.card)
                .border(0.5.dp, if (item.unread) colors.brandInk.copy(alpha = 0.6f) else colors.border, shape)
                .combinedClickable(onClick = onOpen, onLongClick = { menu = true })
                .padding(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 4.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (item.unread) { Box(Modifier.size(7.dp).clip(CircleShape).background(colors.brandInk)); Spacer(Modifier.width(7.dp)) }
                Text("📬", fontSize = 14.sp)
                Spacer(Modifier.width(6.dp))
                Text(
                    item.jobName, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    fontWeight = if (item.unread) FontWeight.SemiBold else FontWeight.Medium, modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(8.dp))
                if (item.running) CircularProgressIndicator(Modifier.size(12.dp), strokeWidth = 1.5.dp, color = colors.brandInk)
                else Text(inboxDate(item.deliveredAt), style = MaterialTheme.typography.labelSmall, color = colors.textTertiary)
            }
            if (item.preview.isNotBlank()) {
                Text(
                    item.preview, style = MaterialTheme.typography.bodySmall, color = colors.textSecondary, maxLines = 2,
                    overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp),
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onOpen, contentPadding = PaddingValues(horizontal = 0.dp)) {
                    Text("Ouvrir le rapport", style = MaterialTheme.typography.labelLarge, color = colors.brandInk)
                }
                Text("·", color = colors.textTertiary, modifier = Modifier.padding(horizontal = 8.dp))
                TextButton(onClick = onDiscuss, enabled = !item.running, contentPadding = PaddingValues(horizontal = 0.dp)) {
                    Text(
                        if (item.running) "En cours…" else "En discuter", style = MaterialTheme.typography.labelLarge,
                        color = if (item.running) colors.textTertiary else colors.brandInk,
                    )
                }
            }
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }, containerColor = colors.card) {
            DropdownMenuItem(
                text = { Text(if (item.unread) "Marquer comme lu" else "Marquer comme non lu") },
                onClick = { menu = false; onRead(item.unread) },
            )
        }
    }
}

private fun inboxDate(ms: Long): String {
    if (ms <= 0) return ""
    val d = java.util.Calendar.getInstance().apply { timeInMillis = ms }
    val now = java.util.Calendar.getInstance()
    val sameDay = d.get(java.util.Calendar.YEAR) == now.get(java.util.Calendar.YEAR) && d.get(java.util.Calendar.DAY_OF_YEAR) == now.get(java.util.Calendar.DAY_OF_YEAR)
    val fmt = if (sameDay) "HH:mm" else if (d.get(java.util.Calendar.YEAR) == now.get(java.util.Calendar.YEAR)) "d MMM" else "d MMM yyyy"
    return java.text.SimpleDateFormat(fmt, java.util.Locale.FRENCH).format(d.time)
}

/** En tête d'un rapport de l'Inbox ouvert dans le chat. */
@Composable
internal fun InboxBanner(item: InboxItem, agent: String) {
    val colors = Hermes.colors
    val shape = RoundedCornerShape(10.dp)
    Row(
        Modifier.fillMaxWidth().clip(shape).background(colors.card).border(0.5.dp, colors.brandInk.copy(alpha = 0.45f), shape)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("📬", fontSize = 18.sp)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                item.jobName + (inboxDate(item.deliveredAt).takeIf { it.isNotBlank() }?.let { " — $it" } ?: ""),
                style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Text(
                if (item.running) "Tâche planifiée en cours d'exécution — lecture seule pour l'instant."
                else "Compte rendu de tâche planifiée. Écrivez ci-dessous pour en discuter avec $agent.",
                style = MaterialTheme.typography.bodySmall, color = colors.textTertiary,
            )
        }
    }
}
