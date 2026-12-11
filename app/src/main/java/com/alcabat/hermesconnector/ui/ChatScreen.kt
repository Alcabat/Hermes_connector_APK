package com.alcabat.hermesconnector.ui

import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
private data class Status(val color: Color, val label: String, val busy: Boolean = false)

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
    val vpn by vm.vpnState.collectAsState()
    val prompts by vm.prompts.collectAsState()
    val webState by vm.webState.collectAsState()
    val tailscaleUp by vm.tailscaleUp.collectAsState()
    val needTailscale by vm.needTailscale.collectAsState()
    val isWeb = profile?.serverType == ServerType.WEB
    val colors = Hermes.colors
    val status = connectionStatus(profile, webState, vpn, tailscaleUp)

    val drawer = rememberDrawerState(DrawerValue.Closed)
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
                drawerShape = RoundedCornerShape(topEnd = 15.dp, bottomEnd = 15.dp),
                modifier = Modifier.width(310.dp),
            ) {
                Sidebar(
                    profile = profile, profiles = profiles, conversations = conversations, currentId = conv?.id,
                    isWeb = isWeb, status = status,
                    onNew = { vm.newConversation(); scope.launch { drawer.close() } },
                    onRefresh = { vm.refreshConversations() },
                    onOpen = { vm.openConversation(it); scope.launch { drawer.close() } },
                    onRename = { renaming = it },
                    onDelete = { vm.deleteConversation(it) },
                    onSelectProfile = { vm.selectProfile(it) },
                    onManageProfiles = { vm.navigate(Screen.Profiles); scope.launch { drawer.close() } },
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
            LaunchedEffect(messages.size, last?.content?.length, last?.tools?.size) {
                if (messages.isNotEmpty()) listState.scrollToItem(messages.lastIndex, Int.MAX_VALUE / 2)
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                if (messages.isEmpty()) {
                    Welcome(profile, status, if (isWeb) webState else null, onSuggestion = { input = it })
                }
                LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 8.dp, bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(20.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    items(messages, key = { it.id }) { m ->
                        val live = streaming && m == messages.last()
                        if (m.role == Role.USER) UserMessage(m, actions)
                        else AssistantMessage(m, profile?.showReasoning == true, live, actions)
                    }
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
                placeholder = "Message à ${profile?.name ?: "Hermes"}…",
                pending = pending, streaming = streaming,
                canSend = profile != null && (input.isNotBlank() || pending.isNotEmpty()),
                onAttach = { picker.launch(arrayOf("*/*")) },
                onRemove = { vm.removeAttachment(it) },
                onSend = { if (vm.send(input)) input = "" },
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
private fun StatusDot(color: Color, size: Dp = 7.dp, pulse: Boolean = false) {
    val a = if (pulse) {
        val t = rememberInfiniteTransition(label = "dot")
        t.animateFloat(0.35f, 1f, infiniteRepeatable(tween(700), RepeatMode.Reverse), label = "a").value
    } else 1f
    Box(Modifier.size(size).alpha(a).clip(CircleShape).background(color))
}

// ---------------------------------------------------------------- Barre latérale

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
private fun Sidebar(
    profile: Profile?, profiles: List<Profile>, conversations: List<Conversation>, currentId: String?,
    isWeb: Boolean, status: Status,
    onNew: () -> Unit, onRefresh: () -> Unit, onOpen: (Conversation) -> Unit,
    onRename: (Conversation) -> Unit, onDelete: (Conversation) -> Unit,
    onSelectProfile: (String) -> Unit, onManageProfiles: () -> Unit,
) {
    val colors = Hermes.colors
    var query by rememberSaveable { mutableStateOf("") }
    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
        Row(Modifier.fillMaxWidth().padding(top = 18.dp, bottom = 14.dp, start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("☤", color = colors.brandInk, fontSize = 22.sp)
            Spacer(Modifier.width(8.dp))
            Text(
                "HERMES AGENT", fontFamily = Oswald, fontWeight = FontWeight.Medium, fontSize = 18.sp,
                letterSpacing = 0.06.em, modifier = Modifier.weight(1f),
            )
            if (isWeb) IconButton(onClick = onRefresh) { Icon(Icons.Default.Refresh, "Actualiser", tint = colors.textTertiary) }
        }
        // Bouton « Nouveau chat » plein, couleur marque.
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(colors.brand).clickable(onClick = onNew)
                .padding(horizontal = 14.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Default.Add, null, tint = Color.White, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Nouveau chat", color = Color.White, style = MaterialTheme.typography.labelLarge)
        }
        Spacer(Modifier.height(10.dp))
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp)).background(colors.fill)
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
        val filtered = conversations.filter { query.isBlank() || it.title.contains(query.trim(), ignoreCase = true) }.sortedByDescending { it.updatedAt }
        LazyColumn(Modifier.weight(1f).padding(top = 8.dp)) {
            if (filtered.isEmpty()) {
                item {
                    Text(
                        if (query.isBlank()) "Aucune conversation" else "Aucun résultat",
                        style = MaterialTheme.typography.bodySmall, color = colors.textTertiary,
                        modifier = Modifier.padding(8.dp),
                    )
                }
            }
            var lastGroup: String? = null
            filtered.forEach { c ->
                val g = dayGroup(c.updatedAt)
                if (g != lastGroup) {
                    lastGroup = g
                    item(key = "g-$g") {
                        Text(
                            g.uppercase(), style = MaterialTheme.typography.labelSmall, letterSpacing = 0.08.em,
                            color = colors.textTertiary, modifier = Modifier.padding(start = 8.dp, top = 14.dp, bottom = 4.dp),
                        )
                    }
                }
                item(key = c.id) {
                    SessionRow(c, c.id == currentId, onOpen = { onOpen(c) }, onRename = { onRename(c) }, onDelete = { onDelete(c) })
                }
            }
        }
        HorizontalDivider(color = colors.border, thickness = 0.5.dp)
        ProfileSwitcher(profile, profiles, status, onSelectProfile, onManageProfiles)
    }
}

@Composable
private fun SessionRow(c: Conversation, selected: Boolean, onOpen: () -> Unit, onRename: () -> Unit, onDelete: () -> Unit) {
    val colors = Hermes.colors
    var menu by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp))
            .background(if (selected) colors.brandSelected.copy(alpha = 0.18f) else Color.Transparent)
            .clickable(onClick = onOpen).padding(start = 10.dp, top = 2.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            c.title, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
            color = if (selected) MaterialTheme.colorScheme.onSurface else colors.textSecondary,
            fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
            modifier = Modifier.weight(1f).padding(vertical = 8.dp),
        )
        Box {
            IconButton(onClick = { menu = true }, modifier = Modifier.size(32.dp)) {
                Icon(Icons.Default.MoreHoriz, "Options", tint = colors.textTertiary, modifier = Modifier.size(18.dp))
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }, containerColor = colors.card) {
                DropdownMenuItem(text = { Text("Renommer") }, onClick = { menu = false; onRename() })
                DropdownMenuItem(text = { Text("Supprimer", color = colors.danger) }, onClick = { menu = false; onDelete() })
            }
        }
    }
}

@Composable
private fun ProfileSwitcher(
    profile: Profile?, profiles: List<Profile>, status: Status,
    onSelect: (String) -> Unit, onManage: () -> Unit,
) {
    val colors = Hermes.colors
    var open by remember { mutableStateOf(false) }
    Box(Modifier.padding(vertical = 10.dp).navigationBarsPadding()) {
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable { open = true }.padding(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Avatar(profile?.name ?: "?")
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(profile?.name ?: "Aucun profil", style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    StatusDot(status.color, 6.dp, status.busy)
                    Spacer(Modifier.width(5.dp))
                    Text(status.label, style = MaterialTheme.typography.labelSmall, color = colors.textTertiary, maxLines = 1)
                }
            }
            Icon(Icons.Default.ExpandLess, null, tint = colors.textTertiary)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }, containerColor = colors.card) {
            profiles.forEach { p ->
                DropdownMenuItem(
                    leadingIcon = { Avatar(p.name, 24.dp) },
                    text = {
                        Column {
                            Text(p.name, fontWeight = if (p.id == profile?.id) FontWeight.SemiBold else FontWeight.Normal)
                            Text(modeLabel(p), style = MaterialTheme.typography.labelSmall, color = colors.textTertiary)
                        }
                    },
                    trailingIcon = { if (p.id == profile?.id) StatusDot(colors.brandInk) },
                    onClick = { open = false; onSelect(p.id) },
                )
            }
            HorizontalDivider(color = colors.border)
            DropdownMenuItem(
                leadingIcon = { Icon(Icons.Default.Settings, null) },
                text = { Text("Gérer les profils") },
                onClick = { open = false; onManage() },
            )
        }
    }
}

fun modeLabel(p: Profile): String =
    (if (p.serverType == ServerType.WEB) "Hermes Web" else "API OpenAI") + " · " + when (p.connectionMode) {
        ConnectionMode.DIRECT -> "Direct"
        ConnectionMode.WIREGUARD -> "WireGuard"
        ConnectionMode.TAILSCALE -> "Tailscale"
    }

@Composable
fun Avatar(name: String, size: Dp = 32.dp) {
    val colors = Hermes.colors
    Box(
        Modifier.size(size).clip(RoundedCornerShape(size / 4)).background(colors.brand),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            name.trim().take(1).uppercase().ifEmpty { "?" }, color = Color.White,
            fontFamily = Oswald, fontWeight = FontWeight.Medium, fontSize = (size.value * 0.5f).sp,
        )
    }
}

// ---------------------------------------------------------------- Accueil

@Composable
private fun Welcome(profile: Profile?, status: Status, web: WebState?, onSuggestion: (String) -> Unit) {
    val colors = Hermes.colors
    Column(
        Modifier.fillMaxSize().padding(horizontal = 28.dp),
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
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            listOf(
                "Résume mes derniers fichiers",
                "Qu'as-tu fait aujourd'hui ?",
                "Planifie une tâche récurrente",
            ).forEach { s ->
                Text(
                    s, style = MaterialTheme.typography.labelMedium, color = colors.textSecondary,
                    modifier = Modifier.clip(RoundedCornerShape(8.dp)).border(0.5.dp, colors.border, RoundedCornerShape(8.dp))
                        .clickable { onSuggestion(s) }.padding(horizontal = 12.dp, vertical = 8.dp),
                )
            }
        }
    }
}

// ---------------------------------------------------------------- Messages

@Composable
private fun UserMessage(m: ChatMessage, actions: FileActions) {
    val colors = Hermes.colors
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.End) {
        m.attachments.forEach {
            AttachmentPreview(it, actions)
            Spacer(Modifier.height(6.dp))
        }
        if (m.content.isNotEmpty()) {
            Box(
                Modifier.widthIn(max = 320.dp).clip(RoundedCornerShape(12.dp)).background(colors.userBubble)
                    .border(0.5.dp, colors.border.copy(alpha = 0.5f), RoundedCornerShape(12.dp))
                    .padding(horizontal = 14.dp, vertical = 10.dp),
            ) {
                SelectionContainer { Text(m.content, style = MaterialTheme.typography.bodyMedium) }
            }
        }
    }
}

@Composable
private fun AssistantMessage(m: ChatMessage, showReasoning: Boolean, live: Boolean, actions: FileActions) {
    val colors = Hermes.colors
    val clipboard = LocalClipboardManager.current
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (m.reasoning.isNotBlank()) ReasoningDisclosure(m.reasoning, initiallyOpen = showReasoning, live = live && m.content.isEmpty())
        if (m.tools.isNotEmpty()) ToolFold(m.tools, live)
        m.attachments.forEach { AttachmentPreview(it, actions) }
        when {
            m.error -> Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp)).background(colors.danger.copy(alpha = 0.10f))
                    .border(0.5.dp, colors.danger.copy(alpha = 0.4f), RoundedCornerShape(6.dp)).padding(12.dp),
            ) { Text(m.content, style = MaterialTheme.typography.bodyMedium, color = colors.danger) }
            m.content.isEmpty() && live -> if (m.tools.isEmpty()) TypingDots()
            else -> AssistantContent(m.content, actions)
        }
        if (!live && m.content.isNotEmpty() && !m.error) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { clipboard.setText(AnnotatedString(m.content)) }, modifier = Modifier.size(28.dp)) {
                    Icon(Icons.Default.ContentCopy, "Copier", Modifier.size(15.dp), tint = colors.textTertiary)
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
            val a by t.animateFloat(
                0.25f, 1f, infiniteRepeatable(tween(600, delayMillis = i * 150), RepeatMode.Reverse), label = "d$i",
            )
            Box(Modifier.size(6.dp).alpha(a).clip(CircleShape).background(colors.brandInk))
        }
    }
}

/** Trait vertical à gauche, comme le « rail » des étapes dans Hermes Desktop. */
private fun Modifier.rail(color: Color) = drawBehind {
    drawLine(color, Offset(1.dp.toPx(), 0f), Offset(1.dp.toPx(), size.height), strokeWidth = 1.dp.toPx())
}

@Composable
private fun ReasoningDisclosure(text: String, initiallyOpen: Boolean, live: Boolean) {
    val colors = Hermes.colors
    var open by rememberSaveable { mutableStateOf(initiallyOpen) }
    Column {
        Row(
            Modifier.clip(RoundedCornerShape(4.dp)).clickable { open = !open }.padding(vertical = 4.dp, horizontal = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Default.Psychology, null, tint = colors.textTertiary, modifier = Modifier.size(15.dp))
            Spacer(Modifier.width(6.dp))
            Text(if (live) "Réflexion…" else "Réflexion", style = MaterialTheme.typography.labelMedium, color = colors.textTertiary)
            Icon(if (open) Icons.Default.ExpandLess else Icons.Default.ExpandMore, null, tint = colors.textTertiary, modifier = Modifier.size(16.dp))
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

/** Étapes d'outils repliées en une ligne (« 3 outils · 12 s »), dépliables. */
@Composable
private fun ToolFold(tools: List<ToolStep>, live: Boolean) {
    val colors = Hermes.colors
    val running = tools.lastOrNull { it.state == ToolState.RUNNING }
    var open by rememberSaveable { mutableStateOf(false) }
    val total = tools.mapNotNull { it.durationMs }.sum()
    val errors = tools.count { it.state == ToolState.ERROR }
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(colors.fill)
            .border(0.5.dp, colors.border.copy(alpha = 0.7f), RoundedCornerShape(8.dp)),
    ) {
        Row(
            Modifier.fillMaxWidth().clickable { open = !open }.padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (running != null && live) CircularProgressIndicator(Modifier.size(13.dp), strokeWidth = 1.5.dp, color = colors.brandInk)
            else Icon(Icons.Default.Build, null, tint = colors.textTertiary, modifier = Modifier.size(14.dp))
            Spacer(Modifier.width(8.dp))
            Text(
                if (running != null && live) running.name + (running.detail.takeIf { it.isNotBlank() }?.let { " · $it" } ?: "")
                else "${tools.size} outil${if (tools.size > 1) "s" else ""}" + (if (total > 0) " · ${duration(total)}" else "") +
                    (if (errors > 0) " · $errors en erreur" else ""),
                style = MaterialTheme.typography.labelMedium, color = colors.textSecondary,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
            )
            Icon(if (open) Icons.Default.ExpandLess else Icons.Default.ExpandMore, null, tint = colors.textTertiary, modifier = Modifier.size(18.dp))
        }
        AnimatedVisibility(open) {
            Column(Modifier.padding(start = 18.dp, end = 12.dp, bottom = 10.dp).rail(colors.dash)) {
                tools.forEach { t -> ToolRow(t, live) }
            }
        }
    }
}

@Composable
private fun ToolRow(t: ToolStep, live: Boolean) {
    val colors = Hermes.colors
    Row(Modifier.fillMaxWidth().padding(start = 12.dp, top = 6.dp), verticalAlignment = Alignment.Top) {
        Box(Modifier.padding(top = 5.dp)) {
            when {
                t.state == ToolState.RUNNING && live -> StatusDot(colors.brandInk, 7.dp, pulse = true)
                t.state == ToolState.ERROR -> StatusDot(colors.danger)
                else -> StatusDot(colors.success.copy(alpha = 0.7f))
            }
        }
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(t.name, fontFamily = FontFamily.Monospace, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (t.detail.isNotBlank()) {
                Text(t.detail, style = MaterialTheme.typography.bodySmall, color = colors.textTertiary, maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
        }
        t.durationMs?.let { Text(duration(it), style = MaterialTheme.typography.labelSmall, color = colors.textTertiary) }
    }
}

@Composable
private fun WorkingRow(text: String) {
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
        val bmp = remember(a.payload) {
            Files.decodeDataUrl(a.payload)?.second?.let { BitmapFactory.decodeByteArray(it, 0, it.size)?.asImageBitmap() }
        }
        if (bmp != null) {
            Image(bmp, a.name, contentScale = ContentScale.Crop, modifier = Modifier.size(180.dp).clip(RoundedCornerShape(12.dp)))
            return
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

@Composable
private fun Composer(
    input: String, onInput: (String) -> Unit, placeholder: String,
    pending: List<Attachment>, streaming: Boolean, canSend: Boolean,
    onAttach: () -> Unit, onRemove: (Attachment) -> Unit, onSend: () -> Unit, onStop: () -> Unit,
) {
    val colors = Hermes.colors
    Column(
        Modifier.fillMaxWidth().navigationBarsPadding().padding(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 10.dp)
            .clip(RoundedCornerShape(12.dp)).background(colors.composer)
            .border(0.5.dp, colors.border, RoundedCornerShape(12.dp)),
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
        }
        Box(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 4.dp)) {
            if (input.isEmpty()) Text(placeholder, style = MaterialTheme.typography.bodyLarge, color = colors.textTertiary)
            BasicTextField(
                value = input, onValueChange = onInput, maxLines = 8,
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                cursorBrush = SolidColor(colors.brandInk),
                modifier = Modifier.fillMaxWidth().heightIn(min = 24.dp),
            )
        }
        Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(34.dp).clip(RoundedCornerShape(10.dp)).border(0.5.dp, colors.border, RoundedCornerShape(10.dp))
                    .clickable(onClick = onAttach),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Default.Add, "Joindre un fichier", tint = colors.textSecondary, modifier = Modifier.size(19.dp)) }
            Spacer(Modifier.weight(1f))
            val enabled = streaming || canSend
            Box(
                Modifier.size(36.dp).clip(CircleShape).background(colors.ctaFill.copy(alpha = if (enabled) colors.ctaFill.alpha else 0.25f))
                    .clickable(enabled = enabled) { if (streaming) onStop() else onSend() },
                contentAlignment = Alignment.Center,
            ) {
                if (streaming) Icon(Icons.Default.Stop, "Arrêter", tint = colors.ctaInk, modifier = Modifier.size(18.dp))
                else Icon(Icons.Default.ArrowUpward, "Envoyer", tint = colors.ctaInk, modifier = Modifier.size(19.dp))
            }
        }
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
