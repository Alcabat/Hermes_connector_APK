package com.alcabat.hermesconnector.ui

import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.VpnKey
import androidx.compose.material.icons.filled.VpnKeyOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.alcabat.hermesconnector.data.Attachment
import com.alcabat.hermesconnector.data.ChatMessage
import com.alcabat.hermesconnector.data.ConnectionMode
import com.alcabat.hermesconnector.data.Conversation
import com.alcabat.hermesconnector.data.Role
import com.alcabat.hermesconnector.data.ServerType
import com.alcabat.hermesconnector.net.WebState
import com.alcabat.hermesconnector.util.Files
import com.alcabat.hermesconnector.vpn.VpnState
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

@OptIn(ExperimentalMaterial3Api::class)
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
    val isWeb = profile?.serverType == ServerType.WEB

    val drawer = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    var input by rememberSaveable { mutableStateOf("") }
    var profileMenu by remember { mutableStateOf(false) }
    var overflow by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf<Conversation?>(null) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) vm.addAttachments(uris)
    }

    ModalNavigationDrawer(
        drawerState = drawer,
        drawerContent = {
            ModalDrawerSheet {
                Text("Conversations — ${profile?.name.orEmpty()}", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(16.dp))
                NavigationDrawerItem(
                    label = { Text("Nouvelle conversation") },
                    icon = { Icon(Icons.Default.Add, null) },
                    selected = false,
                    onClick = { vm.newConversation(); scope.launch { drawer.close() } },
                    modifier = Modifier.padding(horizontal = 12.dp),
                )
                if (isWeb) {
                    NavigationDrawerItem(
                        label = { Text("Actualiser (sessions du serveur)") },
                        icon = { Icon(Icons.Default.Refresh, null) },
                        selected = false,
                        onClick = { vm.refreshConversations() },
                        modifier = Modifier.padding(horizontal = 12.dp),
                    )
                }
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                LazyColumn(Modifier.weight(1f)) {
                    items(conversations, key = { it.id }) { c ->
                        NavigationDrawerItem(
                            label = {
                                Column {
                                    Text(c.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(c.updatedAt)),
                                        style = MaterialTheme.typography.labelSmall,
                                    )
                                }
                            },
                            selected = c.id == conv?.id,
                            onClick = { vm.openConversation(c); scope.launch { drawer.close() } },
                            badge = {
                                Row {
                                    IconButton(onClick = { renaming = c }) { Icon(Icons.Default.Edit, "Renommer") }
                                    IconButton(onClick = { vm.deleteConversation(c) }) { Icon(Icons.Default.Delete, "Supprimer") }
                                }
                            },
                            modifier = Modifier.padding(horizontal = 12.dp),
                        )
                    }
                }
                HorizontalDivider()
                NavigationDrawerItem(
                    label = { Text("Gérer les profils") },
                    icon = { Icon(Icons.Default.Person, null) },
                    selected = false,
                    onClick = { vm.navigate(Screen.Profiles); scope.launch { drawer.close() } },
                    modifier = Modifier.padding(12.dp),
                )
            }
        },
    ) {
        Scaffold(
            topBar = {
                TopAppBar(
                    navigationIcon = { IconButton(onClick = { scope.launch { drawer.open() } }) { Icon(Icons.Default.Menu, "Menu") } },
                    title = {
                        Box {
                            Row(Modifier.clickable { profileMenu = true }, verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f, fill = false)) {
                                    Text(profile?.name ?: "Hermes", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        conv?.title ?: "",
                                        style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Icon(Icons.Default.ExpandMore, "Changer de profil")
                            }
                            DropdownMenu(expanded = profileMenu, onDismissRequest = { profileMenu = false }) {
                                profiles.forEach { p ->
                                    DropdownMenuItem(
                                        text = { Text((if (p.id == profile?.id) "✓ " else "   ") + p.name) },
                                        onClick = { profileMenu = false; vm.selectProfile(p.id) },
                                    )
                                }
                                HorizontalDivider()
                                DropdownMenuItem(text = { Text("Gérer les profils…") }, onClick = { profileMenu = false; vm.navigate(Screen.Profiles) })
                            }
                        }
                    },
                    actions = {
                        if (profile?.connectionMode == ConnectionMode.WIREGUARD) {
                            when (val v = vpn) {
                                is VpnState.Up -> IconButton(onClick = { vm.disconnectVpn() }) {
                                    Icon(Icons.Default.VpnKey, "Tunnel actif (déconnecter)", tint = MaterialTheme.colorScheme.primary)
                                }
                                VpnState.Connecting -> CircularProgressIndicator(Modifier.size(24.dp).padding(2.dp), strokeWidth = 2.dp)
                                else -> IconButton(onClick = { vm.connectVpn() }) {
                                    Icon(Icons.Default.VpnKeyOff, if (v is VpnState.Error) "Erreur tunnel" else "Connecter le tunnel",
                                        tint = if (v is VpnState.Error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                        IconButton(onClick = { vm.newConversation() }) { Icon(Icons.Default.Add, "Nouvelle conversation") }
                        Box {
                            IconButton(onClick = { overflow = true }) { Icon(Icons.Default.MoreVert, "Plus") }
                            DropdownMenu(expanded = overflow, onDismissRequest = { overflow = false }) {
                                DropdownMenuItem(text = { Text("Exporter la conversation (.md)") }, onClick = {
                                    overflow = false
                                    vm.exportConversationMarkdown()?.let { (n, d) -> actions.save(n, "text/markdown", d) }
                                })
                                DropdownMenuItem(text = { Text("Partager la conversation") }, onClick = {
                                    overflow = false
                                    vm.exportConversationMarkdown()?.let { (n, d) -> actions.share(n, "text/markdown", d) }
                                })
                                DropdownMenuItem(text = { Text("Régénérer la dernière réponse") }, onClick = { overflow = false; vm.retryLast() })
                            }
                        }
                    },
                )
            },
        ) { pad ->
            Column(Modifier.fillMaxSize().padding(pad).imePadding()) {
                val messages = conv?.messages.orEmpty()
                val listState = rememberLazyListState()
                val lastLen = messages.lastOrNull()?.content?.length ?: 0
                LaunchedEffect(messages.size, lastLen) {
                    if (messages.isNotEmpty()) listState.scrollToItem(messages.lastIndex, Int.MAX_VALUE / 2)
                }
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    if (messages.isEmpty()) {
                        EmptyState(profile?.name ?: "Hermes", profile?.connectionMode == ConnectionMode.WIREGUARD, vpn, if (isWeb) webState else null)
                    }
                    LazyColumn(
                        state = listState,
                        contentPadding = PaddingValues(12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        items(messages, key = { it.id }) { m ->
                            MessageBubble(m, profile?.showReasoning == true, streaming && m == messages.last(), actions)
                        }
                    }
                }
                activity?.let {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.size(8.dp))
                        Text(it, style = MaterialTheme.typography.labelMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
                prompts.firstOrNull()?.let { pr ->
                    InteractivePromptCard(pr, onAnswer = { choice, answers -> vm.answerPrompt(pr, choice, answers) })
                }
                if (pending.isNotEmpty()) {
                    LazyRow(Modifier.padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(pending) { a ->
                            InputChip(
                                selected = false, onClick = { vm.removeAttachment(a) },
                                label = { Text(a.name, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 160.dp)) },
                                leadingIcon = { Icon(Icons.AutoMirrored.Filled.InsertDriveFile, null, Modifier.size(18.dp)) },
                                trailingIcon = { Icon(Icons.Default.Close, "Retirer", Modifier.size(18.dp)) },
                            )
                        }
                    }
                }
                Row(
                    Modifier.fillMaxWidth().navigationBarsPadding().padding(8.dp),
                    verticalAlignment = Alignment.Bottom,
                ) {
                    IconButton(onClick = { picker.launch(arrayOf("*/*")) }) { Icon(Icons.Default.AttachFile, "Joindre un fichier") }
                    OutlinedTextField(
                        value = input, onValueChange = { input = it },
                        placeholder = { Text("Message à ${profile?.name ?: "Hermes"}…") },
                        modifier = Modifier.weight(1f), maxLines = 6, shape = RoundedCornerShape(24.dp),
                    )
                    Spacer(Modifier.size(4.dp))
                    if (streaming) {
                        IconButton(onClick = { vm.stop() }) { Icon(Icons.Default.Stop, "Arrêter") }
                    } else {
                        IconButton(
                            onClick = { if (vm.send(input)) input = "" },
                            enabled = profile != null && (input.isNotBlank() || pending.isNotEmpty()),
                        ) { Icon(Icons.AutoMirrored.Filled.Send, "Envoyer") }
                    }
                }
            }
        }
    }

    renaming?.let { c ->
        var title by remember(c.id) { mutableStateOf(c.title) }
        AlertDialog(
            onDismissRequest = { renaming = null },
            title = { Text("Renommer") },
            text = { OutlinedTextField(title, { title = it }, singleLine = true) },
            confirmButton = { TextButton(onClick = { vm.renameConversation(c, title); renaming = null }) { Text("OK") } },
            dismissButton = { TextButton(onClick = { renaming = null }) { Text("Annuler") } },
        )
    }
}

@Composable
private fun EmptyState(name: String, wireguard: Boolean, vpn: VpnState, web: WebState?) {
    Column(Modifier.fillMaxSize().padding(32.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Text("☤", style = MaterialTheme.typography.displayLarge, color = MaterialTheme.colorScheme.primary)
        Text("Discuter avec $name", style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(8.dp))
        val sub = when {
            !wireguard -> "Connexion directe (réseau local)"
            vpn is VpnState.Up -> "Tunnel WireGuard actif"
            vpn is VpnState.Error -> "Tunnel WireGuard en erreur : ${vpn.message}"
            else -> "Le tunnel WireGuard sera ouvert au premier message"
        }
        Text(sub, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (web != null) {
            Spacer(Modifier.height(4.dp))
            Text(
                when (web) {
                    is WebState.Connected -> "Connecté au serveur Hermes" + if (web.canonical) " (contrat canonical)" else ""
                    WebState.Connecting -> "Connexion au serveur Hermes…"
                    is WebState.Failed -> "Serveur Hermes : ${web.message}"
                    WebState.Disconnected -> "Serveur Hermes : connexion au premier message"
                },
                style = MaterialTheme.typography.bodySmall,
                color = if (web is WebState.Failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun MessageBubble(m: ChatMessage, showReasoning: Boolean, live: Boolean, actions: FileActions) {
    val clipboard = LocalClipboardManager.current
    val isUser = m.role == Role.USER
    Row(Modifier.fillMaxWidth(), horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start) {
        Surface(
            color = when {
                m.error -> MaterialTheme.colorScheme.errorContainer
                isUser -> MaterialTheme.colorScheme.primaryContainer
                else -> MaterialTheme.colorScheme.surfaceContainerHigh
            },
            shape = RoundedCornerShape(
                topStart = 18.dp, topEnd = 18.dp,
                bottomStart = if (isUser) 18.dp else 4.dp, bottomEnd = if (isUser) 4.dp else 18.dp,
            ),
            modifier = Modifier.widthIn(max = 340.dp),
        ) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                m.attachments.forEach { AttachmentPreview(it, actions) }
                if (showReasoning && m.reasoning.isNotBlank()) {
                    Text(
                        m.reasoning, style = MaterialTheme.typography.bodySmall, fontStyle = FontStyle.Italic,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    HorizontalDivider()
                }
                when {
                    isUser -> if (m.content.isNotEmpty()) SelectionContainer { Text(m.content, style = MaterialTheme.typography.bodyLarge) }
                    m.content.isEmpty() && live -> Text("…", style = MaterialTheme.typography.bodyLarge)
                    else -> AssistantContent(m.content, actions)
                }
                if (!isUser && !live && m.content.isNotEmpty()) {
                    Row(Modifier.align(Alignment.End)) {
                        IconButton(onClick = { clipboard.setText(AnnotatedString(m.content)) }, modifier = Modifier.size(32.dp)) {
                            Icon(Icons.Default.ContentCopy, "Copier", Modifier.size(16.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AttachmentPreview(a: Attachment, actions: FileActions) {
    if (a.isImage) {
        val bmp = remember(a.payload) {
            Files.decodeDataUrl(a.payload)?.second?.let { BitmapFactory.decodeByteArray(it, 0, it.size)?.asImageBitmap() }
        }
        if (bmp != null) {
            Image(
                bmp, a.name, contentScale = ContentScale.Crop,
                modifier = Modifier.size(180.dp).clip(RoundedCornerShape(10.dp)),
            )
            return
        }
    }
    Row(
        Modifier.clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surface.copy(alpha = 0.5f))
            .clickable {
                actions.share(a.name, a.mime, Files.attachmentBytes(a))
            }
            .padding(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(32.dp).clip(CircleShape).background(MaterialTheme.colorScheme.secondaryContainer), contentAlignment = Alignment.Center) {
            Icon(Icons.AutoMirrored.Filled.InsertDriveFile, null, Modifier.size(18.dp))
        }
        Spacer(Modifier.size(8.dp))
        Column {
            Text(a.name, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("${a.size / 1024} Ko", style = MaterialTheme.typography.labelSmall)
        }
    }
}


private val approvalLabels = mapOf(
    "once" to "Autoriser une fois", "session" to "Pour cette session", "always" to "Toujours", "deny" to "Refuser",
)

/** Carte d'approbation (commande sensible) ou de clarification (questions de l'agent). */
@Composable
private fun InteractivePromptCard(
    prompt: com.alcabat.hermesconnector.net.InteractivePrompt,
    onAnswer: (choice: String?, answers: Map<String, String>) -> Unit,
) {
    androidx.compose.material3.Card(
        colors = androidx.compose.material3.CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (prompt.kind == com.alcabat.hermesconnector.net.InteractivePrompt.Kind.APPROVAL) {
                Text("⚠️ Hermes demande une autorisation", style = MaterialTheme.typography.titleSmall)
                prompt.description?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                prompt.command?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace, maxLines = 6, overflow = TextOverflow.Ellipsis)
                }
                androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    prompt.choices.forEach { c ->
                        val label = approvalLabels[c] ?: c
                        if (c == "deny") androidx.compose.material3.OutlinedButton(onClick = { onAnswer(c, emptyMap()) }) { Text(label) }
                        else androidx.compose.material3.Button(onClick = { onAnswer(c, emptyMap()) }) { Text(label) }
                    }
                }
            } else {
                Text("❓ Hermes a une question", style = MaterialTheme.typography.titleSmall)
                val answers = remember(prompt.key) { androidx.compose.runtime.mutableStateMapOf<String, String>() }
                prompt.questions.forEach { q ->
                    Text(q.question, style = MaterialTheme.typography.bodyMedium)
                    if (q.choices.isNotEmpty()) {
                        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            q.choices.forEach { c ->
                                androidx.compose.material3.FilterChip(
                                    selected = answers[q.qid] == c,
                                    onClick = { answers[q.qid] = c },
                                    label = { Text(c) },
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
                    androidx.compose.material3.Button(
                        onClick = { onAnswer(null, prompt.questions.associate { it.qid to answers[it.qid].orEmpty() }) },
                        enabled = prompt.questions.all { !answers[it.qid].isNullOrBlank() },
                    ) { Text("Répondre") }
                }
            }
        }
    }
}
