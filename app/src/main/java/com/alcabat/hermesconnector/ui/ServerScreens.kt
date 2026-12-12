package com.alcabat.hermesconnector.ui

import androidx.compose.foundation.shape.RoundedCornerShape

import androidx.compose.foundation.background

import androidx.compose.material.icons.filled.Warning

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.filled.Download
import androidx.compose.material3.Checkbox
import androidx.compose.runtime.DisposableEffect
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import com.alcabat.hermesconnector.net.RemoteAgent
import com.alcabat.hermesconnector.data.ConnectionMode
import com.alcabat.hermesconnector.data.Profile
import com.alcabat.hermesconnector.data.ServerType
import com.alcabat.hermesconnector.util.Files
import com.alcabat.hermesconnector.util.Tailscale

/** En-tête « Parent › Page » : le parent est cliquable quand il mène quelque part. */
@Composable
internal fun Crumbs(parent: String?, current: String, onBack: (() -> Unit)?, onParent: (() -> Unit)? = null, actions: @Composable () -> Unit = {}) {
    val colors = Hermes.colors
    Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 8.dp, top = 4.dp).heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        if (onBack != null) IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Retour", tint = colors.textSecondary) }
        else Spacer(Modifier.width(14.dp))
        if (parent != null) {
            Text(
                parent, style = MaterialTheme.typography.bodyMedium, color = colors.textTertiary, maxLines = 1,
                modifier = if (onParent != null) Modifier.clip(RoundedCornerShape(4.dp)).clickable(onClick = onParent).padding(2.dp) else Modifier,
            )
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, Modifier.size(16.dp), tint = colors.textTertiary)
        }
        Text(current, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        actions()
    }
}

/** Paramètres › Serveurs et agents : chaque serveur (connexion) avec ses agents en dessous. */
@Composable
fun ServersScreen(vm: ChatViewModel) {
    val profiles by vm.profiles.collectAsState()
    val active by vm.activeProfile.collectAsState()
    val checks by vm.serverChecks.collectAsState()
    androidx.compose.runtime.LaunchedEffect(Unit) { vm.checkServersOnce() }
    ServersContent(
        profiles, active?.id, checks,
        onBack = { vm.back() },
        onAddServer = { vm.navigate(Screen.EditServer(Profile(name = ""), isNew = true)) },
        onRefresh = { vm.refreshServer(it) },
        onConnection = { vm.navigate(Screen.EditServer(it, isNew = false)) },
        onAgent = { vm.openAgentSettings(it.id, Screen.Servers) },
        onAddRemote = { key, a -> vm.addServerAgent(key, a) },
        onAddOpenAi = { vm.addOpenAiAgent(it) },
    )
}

@Composable
internal fun ServersContent(
    profiles: List<Profile>, activeId: String?, checks: Map<String, ChatViewModel.ServerCheck>,
    onBack: () -> Unit, onAddServer: () -> Unit, onRefresh: (String) -> Unit, onConnection: (Profile) -> Unit,
    onAgent: (Profile) -> Unit, onAddRemote: (String, RemoteAgent) -> Unit, onAddOpenAi: (String) -> Unit,
) {
    val colors = Hermes.colors
    val groups = remember(profiles) { profiles.groupBy { it.serverKey() } }
    Box(Modifier.fillMaxSize().background(colors.canvas).statusBarsPadding()) {
        Column(Modifier.fillMaxSize()) {
            Crumbs("Paramètres", "Serveurs et agents", onBack, onParent = onBack)
            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 4.dp, bottom = 96.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                item(key = "hint") {
                    Text(
                        "Un serveur porte la connexion (adresse, identifiants, tunnel) ; ses agents la partagent. " +
                            "« Actualiser » vérifie la connexion et cherche de nouveaux agents.",
                        style = MaterialTheme.typography.bodySmall, color = colors.textTertiary,
                    )
                }
                groups.forEach { (key, agents) ->
                    item(key = key) {
                        ServerCard(
                            agents, activeId, checks[key],
                            onRefresh = { onRefresh(key) }, onConnection = { onConnection(agents.first()) },
                            onAgent = onAgent, onAddRemote = { onAddRemote(key, it) }, onAddOpenAi = { onAddOpenAi(key) },
                        )
                    }
                }
            }
        }
        ExtendedFloatingActionButton(
            onClick = onAddServer, icon = { Icon(Icons.Default.Add, null) }, text = { Text("Ajouter un serveur") },
            containerColor = colors.ctaFill, contentColor = colors.ctaInk,
            modifier = Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(18.dp),
        )
    }
}

@Composable
private fun ServerCard(
    agents: List<Profile>, activeId: String?, check: ChatViewModel.ServerCheck?,
    onRefresh: () -> Unit, onConnection: () -> Unit, onAgent: (Profile) -> Unit,
    onAddRemote: (RemoteAgent) -> Unit, onAddOpenAi: () -> Unit,
) {
    val colors = Hermes.colors
    val p = agents.first()
    val web = p.serverType == ServerType.WEB
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(colors.card)
            .border(0.5.dp, colors.border, RoundedCornerShape(12.dp)),
    ) {
        Row(Modifier.padding(start = 14.dp, end = 6.dp, top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            StatusDot(
                when (check?.ok) { true -> colors.success; false -> colors.danger; null -> colors.textTertiary },
                size = 9.dp, pulse = check?.loading == true,
            )
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(hostOf(p.baseUrl), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    listOfNotNull(modeLabel(p), p.username.takeIf { web && it.isNotBlank() }).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall, color = colors.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (p.cleartext) {
            Row(Modifier.padding(start = 14.dp, end = 14.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Warning, null, Modifier.size(14.dp), tint = colors.danger)
                Spacer(Modifier.width(6.dp))
                Text("HTTP non chiffré", style = MaterialTheme.typography.labelMedium, color = colors.danger)
            }
        }
        Row(Modifier.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onRefresh, enabled = check?.loading != true) {
                if (check?.loading == true) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = colors.brandInk)
                else Icon(Icons.Default.Refresh, null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp)); Text("Actualiser")
            }
            TextButton(onClick = onConnection) {
                Icon(Icons.Default.Settings, null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp)); Text("Connexion")
            }
        }
        check?.takeIf { !it.loading && it.message.isNotBlank() }?.let { c ->
            Text(
                (if (c.ok == true) "✓ " else "✕ ") + c.message,
                style = MaterialTheme.typography.bodySmall, color = if (c.ok == true) colors.success else colors.danger,
                modifier = Modifier.padding(start = 14.dp, end = 14.dp, bottom = 6.dp),
            )
        }
        Box(Modifier.fillMaxWidth().height(0.5.dp).background(colors.border))
        agents.forEach { a ->
            val missing = check?.missing?.contains(a.hermesProfile.trim()) == true
            Row(
                Modifier.fillMaxWidth().clickable { onAgent(a) }.padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Avatar(a.name, 32.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(a.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                        if (a.id == activeId) { Spacer(Modifier.width(6.dp)); Pill("Actif") }
                    }
                    Text(
                        when {
                            missing -> "⚠️ Introuvable sur le serveur"
                            web -> a.hermesProfile.ifBlank { "Agent par défaut" }
                            else -> listOf(a.model, a.hermesProfile.ifBlank { "profil par défaut" }).joinToString(" · ")
                        },
                        style = MaterialTheme.typography.bodySmall, color = if (missing) colors.warning else colors.textTertiary, maxLines = 1,
                    )
                }
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Page de l'agent", tint = colors.textTertiary)
            }
        }
        check?.newAgents?.takeIf { it.isNotEmpty() }?.let { fresh ->
            Box(Modifier.fillMaxWidth().height(0.5.dp).background(colors.border))
            Text(
                "Nouveaux sur le serveur", style = MaterialTheme.typography.labelMedium, color = colors.brandInk,
                modifier = Modifier.padding(start = 14.dp, top = 10.dp),
            )
            fresh.forEach { a ->
                Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 8.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Avatar(a.displayName, 32.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(a.displayName + if (a.isDefault) " · par défaut" else "", style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(a.description.ifBlank { a.name }, style = MaterialTheme.typography.bodySmall, color = colors.textTertiary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    TextButton(onClick = { onAddRemote(a) }) { Text("Ajouter") }
                }
            }
        }
        if (!web) {
            Box(Modifier.fillMaxWidth().height(0.5.dp).background(colors.border))
            TextButton(onClick = onAddOpenAi, modifier = Modifier.padding(horizontal = 8.dp)) {
                Icon(Icons.Default.Add, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Ajouter un agent")
            }
        }
        Spacer(Modifier.height(4.dp))
    }
}

/**
 * Serveurs et agents › connexion d'un serveur : adresse, identifiants et tunnel, partagés par tous
 * ses agents. Pour un nouveau serveur Hermes Web, propose aussi d'importer ses agents.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ServerEditScreen(vm: ChatViewModel, initial: Profile, isNew: Boolean, from: Screen) {
    val ctx = LocalContext.current
    val colors = Hermes.colors
    var p by remember(initial.id) { mutableStateOf(initial) }
    var showKey by remember { mutableStateOf(false) }
    val testing by vm.testing.collectAsState()
    val test by vm.testResult.collectAsState()
    val hasOthers = vm.profiles.collectAsState().value.isNotEmpty()
    val agentCount = if (isNew) 0 else vm.serverAgents(initial.serverKey()).size
    var confirmDelete by remember { mutableStateOf(false) }
    // HTTP en clair : confirmation avant d'enregistrer (nouveau serveur, ou adresse / mode modifiés).
    var confirmCleartext by remember { mutableStateOf(false) }
    val doSave = { vm.saveServer(initial, p, isNew, from) }
    val save = {
        if (p.cleartext && (isNew || !initial.cleartext || initial.baseUrl != p.baseUrl)) confirmCleartext = true
        else doSave()
    }
    if (confirmCleartext) {
        AlertDialog(
            onDismissRequest = { confirmCleartext = false },
            icon = { Icon(Icons.Default.Warning, null, tint = MaterialTheme.colorScheme.error) },
            title = { Text("Connexion non chiffrée") },
            text = {
                Text(
                    "Ce serveur est en HTTP sans tunnel : votre mot de passe (ou clé API) et vos messages circulent en clair. " +
                        "Toute personne sur le même réseau peut les lire, ou se faire passer pour votre serveur (Wi-Fi public, box compromise…).\n\n" +
                        "Recommandé : choisissez « Tailscale » ou « WireGuard » comme connexion, ou une adresse https://.\n\n" +
                        "Les adresses Internet en HTTP sont de toute façon refusées : seul le réseau local est permis.",
                )
            },
            confirmButton = { TextButton(onClick = { confirmCleartext = false; doSave() }) { Text("Enregistrer quand même") } },
            dismissButton = { TextButton(onClick = { confirmCleartext = false }) { Text("Modifier") } },
        )
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Supprimer le serveur ${hostOf(initial.baseUrl)} ?") },
            text = {
                Text(
                    "Ses $agentCount agent${if (agentCount > 1) "s" else ""} et leurs conversations locales seront retirés de l'appli. " +
                        "Rien n'est supprimé sur le serveur.",
                )
            },
            confirmButton = { TextButton(onClick = { confirmDelete = false; vm.deleteServer(initial.serverKey()) }) { Text("Supprimer", color = colors.danger) } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Annuler") } },
        )
    }

    val confPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val text = runCatching { Files.readText(ctx, uri) }.getOrDefault("")
            p = p.copy(wireGuardConfig = text)
            vm.wireGuard.validate(text)?.let { vm.showToast("Config invalide : $it") }
        }
    }
    val valid = p.baseUrl.isNotBlank()

    Column(Modifier.fillMaxSize().background(colors.canvas).statusBarsPadding().imePadding()) {
        Crumbs(
            "Serveurs et agents", if (isNew) "Nouveau serveur" else hostOf(initial.baseUrl),
            onBack = if (hasOthers) ({ vm.back() }) else null,
            onParent = if (hasOthers) ({ vm.navigate(Screen.Servers) }) else null,
        ) { TextButton(onClick = save, enabled = valid) { Text("Enregistrer") } }
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (!isNew) {
                Text(
                    "Connexion partagée par ${if (agentCount > 1) "les $agentCount agents" else "l'agent"} de ce serveur. " +
                        "Le nom, les raccourcis et les notifications se règlent sur la page de chaque agent.",
                    style = MaterialTheme.typography.bodySmall, color = colors.textTertiary,
                )
            }
            Text("Type de serveur", style = MaterialTheme.typography.titleMedium)
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                SegmentedButton(
                    selected = p.serverType == ServerType.WEB, enabled = isNew,
                    onClick = { p = p.copy(serverType = ServerType.WEB) },
                    shape = SegmentedButtonDefaults.itemShape(0, 2),
                ) { Text("Hermes Web") }
                SegmentedButton(
                    selected = p.serverType == ServerType.OPENAI, enabled = isNew,
                    onClick = { p = p.copy(serverType = ServerType.OPENAI) },
                    shape = SegmentedButtonDefaults.itemShape(1, 2),
                ) { Text("API OpenAI") }
            }
            if (p.serverType == ServerType.WEB) {
                Text(
                    "Serveur web Hermes (dashboard) : connexion par identifiant, conversations, fichiers et approbations gérés par le serveur.",
                    style = MaterialTheme.typography.bodySmall,
                )
                OutlinedTextField(
                    p.baseUrl, { p = p.copy(baseUrl = it.trim()) },
                    label = { Text("Adresse du serveur Hermes") },
                    placeholder = { Text("https://hermes.exemple.fr") },
                    supportingText = { Text("Origine exacte du dashboard Hermes : https://machine.tailnet.ts.net (Tailscale), https://192.168.x.x:port (maison)…") },
                    singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri), modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    p.username, { p = p.copy(username = it.trim()) },
                    label = { Text("Identifiant Hermes") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    p.password, { p = p.copy(password = it) },
                    label = { Text("Mot de passe Hermes") },
                    supportingText = { Text("Celui du serveur Hermes — pas celui du téléphone ni du fournisseur d'IA. Stocké chiffré sur l'appareil.") },
                    singleLine = true,
                    visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    trailingIcon = {
                        IconButton(onClick = { showKey = !showKey }) {
                            Icon(if (showKey) Icons.Default.VisibilityOff else Icons.Default.Visibility, "Afficher")
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            } else {
                OutlinedTextField(
                    p.baseUrl, { p = p.copy(baseUrl = it.trim()) },
                    label = { Text("URL de l'API server Hermes") },
                    placeholder = { Text("http://192.168.1.20:8642") },
                    supportingText = { Text("Port 8642 par défaut ; via WireGuard, l'IP du serveur dans le tunnel") },
                    singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri), modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    p.apiKey, { p = p.copy(apiKey = it) },
                    label = { Text("Clé API (API_SERVER_KEY)") }, singleLine = true,
                    visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { showKey = !showKey }) {
                            Icon(if (showKey) Icons.Default.VisibilityOff else Icons.Default.Visibility, "Afficher")
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            Text("Connexion", style = MaterialTheme.typography.titleMedium)
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                SegmentedButton(
                    selected = p.connectionMode == ConnectionMode.DIRECT,
                    onClick = { p = p.copy(connectionMode = ConnectionMode.DIRECT) },
                    shape = SegmentedButtonDefaults.itemShape(0, 3),
                ) { Text("Direct") }
                SegmentedButton(
                    selected = p.connectionMode == ConnectionMode.TAILSCALE,
                    onClick = { p = p.copy(connectionMode = ConnectionMode.TAILSCALE) },
                    shape = SegmentedButtonDefaults.itemShape(1, 3),
                ) { Text("Tailscale") }
                SegmentedButton(
                    selected = p.connectionMode == ConnectionMode.WIREGUARD,
                    onClick = { p = p.copy(connectionMode = ConnectionMode.WIREGUARD) },
                    shape = SegmentedButtonDefaults.itemShape(2, 3),
                ) { Text("WireGuard") }
            }
            if (p.connectionMode == ConnectionMode.DIRECT) {
                Text(
                    "Connexion directe : réseau local de la maison, ou adresse publique (HTTPS).",
                    style = MaterialTheme.typography.bodySmall,
                )
            } else if (p.connectionMode == ConnectionMode.TAILSCALE) {
                TailscalePanel(vm, p)
            } else {
                Text(
                    "Tunnel WireGuard intégré : collez ou importez le fichier .conf du pair (sections [Interface] et [Peer]). " +
                        "Le tunnel s'ouvre automatiquement à l'utilisation du serveur.",
                    style = MaterialTheme.typography.bodySmall,
                )
                OutlinedButton(onClick = { confPicker.launch(arrayOf("*/*")) }) {
                    Icon(Icons.Default.FileOpen, null); Spacer(Modifier.size(8.dp)); Text("Importer un fichier .conf")
                }
                OutlinedTextField(
                    p.wireGuardConfig, { p = p.copy(wireGuardConfig = it) },
                    label = { Text("Configuration WireGuard") },
                    placeholder = { Text("[Interface]\nPrivateKey = …\nAddress = 10.8.0.2/32\n\n[Peer]\nPublicKey = …\nEndpoint = mon.domaine:51820\nAllowedIPs = 10.8.0.0/24") },
                    textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace, fontSize = 12.sp),
                    minLines = 8, modifier = Modifier.fillMaxWidth().heightIn(min = 160.dp),
                )
            }

            if (p.cleartext) {
                Row(
                    Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.errorContainer, RoundedCornerShape(8.dp)).padding(12.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Icon(Icons.Default.Warning, null, tint = MaterialTheme.colorScheme.onErrorContainer, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.size(10.dp))
                    Text(
                        "HTTP non chiffré : identifiants et messages circulent en clair sur le réseau. " +
                            "Préférez Tailscale ou WireGuard (ci-dessus), ou une adresse https://. Les adresses Internet en HTTP sont refusées.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onErrorContainer,
                    )
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Button(onClick = { vm.testConnection(p) }, enabled = !testing && valid) { Text("Tester la connexion") }
                if (testing) { Spacer(Modifier.size(12.dp)); CircularProgressIndicator(Modifier.size(24.dp)) }
            }
            test?.let {
                Card {
                    Text(
                        (if (it.ok) "✅ " else "❌ ") + it.details,
                        modifier = Modifier.padding(12.dp), style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }

            if (isNew && p.serverType == ServerType.WEB) AgentImportSection(vm, p, isNew)

            Button(onClick = save, enabled = valid, modifier = Modifier.fillMaxWidth()) {
                Text(if (isNew && p.serverType == ServerType.WEB) "Enregistrer avec l'agent par défaut" else "Enregistrer")
            }
            if (!isNew) {
                TextButton(onClick = { confirmDelete = true }, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Default.Delete, null, tint = colors.danger); Spacer(Modifier.size(8.dp))
                    Text("Supprimer ce serveur de l'appli", color = colors.danger)
                }
            }
            Spacer(Modifier.size(24.dp))
        }
    }
}

/**
 * Agents › <nom> › Réglages de l'agent : ce qui est propre à l'agent sur ce téléphone
 * (nom, routage vers l'agent du serveur, raccourcis…). La connexion est celle du serveur.
 */
@Composable
internal fun AgentLocalEditor(vm: ChatViewModel, initial: Profile, onBack: () -> Unit) {
    val colors = Hermes.colors
    var p by remember(initial.id) { mutableStateOf(initial) }
    Column(Modifier.fillMaxSize().background(colors.canvas).statusBarsPadding().imePadding()) {
        Crumbs(initial.name, "Réglages de l'agent", onBack, onParent = onBack) {
            TextButton(onClick = { vm.saveAgent(p); onBack() }, enabled = p.name.isNotBlank() && p != initial) { Text("Enregistrer") }
        }
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            OutlinedTextField(
                p.name, { p = p.copy(name = it) }, label = { Text("Nom dans l'appli") },
                supportingText = { Text("Affiché dans la liste des agents et les notifications.") },
                singleLine = true, modifier = Modifier.fillMaxWidth(),
            )
            if (p.serverType == ServerType.WEB) {
                OutlinedTextField(
                    p.hermesProfile, { p = p.copy(hermesProfile = it.trim()) },
                    label = { Text("Agent sur le serveur (profil Hermes)") },
                    supportingText = { Text("Vide = agent par défaut du serveur.") },
                    singleLine = true, modifier = Modifier.fillMaxWidth(),
                )
            } else {
                OutlinedTextField(
                    p.hermesProfile, { p = p.copy(hermesProfile = it.trim()) },
                    label = { Text("Profil Hermes (optionnel)") },
                    supportingText = { Text("Profil secondaire multiplexé par la gateway (/p/<profil>). Vide = profil par défaut.") },
                    singleLine = true, modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    p.model, { p = p.copy(model = it.trim()) },
                    label = { Text("Modèle") },
                    supportingText = { Text("« hermes-agent » = modèle configuré sur la gateway") },
                    singleLine = true, modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    p.systemPrompt, { p = p.copy(systemPrompt = it) },
                    label = { Text("Instructions système (optionnel)") }, minLines = 2, modifier = Modifier.fillMaxWidth(),
                )
                SwitchRow("Continuité de session côté serveur", "Envoie X-Hermes-Session-Id : Hermes reprend l'historique depuis sa base au lieu de l'historique local (requêtes plus légères).", p.serverSession) {
                    p = p.copy(serverSession = it)
                }
            }
            SwitchRow("Afficher le raisonnement", "Affiche le raisonnement du modèle quand il est fourni.", p.showReasoning) {
                p = p.copy(showReasoning = it)
            }
            Text("Raccourcis de démarrage", style = MaterialTheme.typography.titleMedium)
            Text(
                "Affichés au début d'une conversation ; un toucher envoie le message à l'agent. " +
                    "Ils supposent que l'agent a les outils correspondants (agenda, mails…).",
                style = MaterialTheme.typography.bodySmall, color = colors.textTertiary,
            )
            SuggestionEditor(p.suggestions) { p = p.copy(suggestions = it) }
            Spacer(Modifier.size(24.dp))
        }
    }
}
@Composable
private fun SwitchRow(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked, onChange)
    }
}

@Composable
private fun TailscalePanel(vm: ChatViewModel, p: Profile) {
    val ctx = LocalContext.current
    val colors = Hermes.colors
    val up by vm.tailscaleUp.collectAsState()
    val installed = remember(up) { Tailscale.installed(ctx) }
    val host = Tailscale.host(p)
    val tailnet = Tailscale.isTailnetHost(host)
    Card(
        colors = CardDefaults.cardColors(containerColor = colors.card),
        border = androidx.compose.foundation.BorderStroke(0.5.dp, colors.border),
        shape = MaterialTheme.shapes.large,
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                "Le trafic passe par l'application Tailscale officielle (tunnel WireGuard chiffré vers votre tailnet). " +
                    "Le serveur Hermes de la maison doit être dans le même tailnet.",
                style = MaterialTheme.typography.bodySmall, color = colors.textSecondary,
            )
            StatusLine(installed, if (installed) "Application Tailscale installée" else "Application Tailscale non installée")
            StatusLine(up, if (up) "VPN actif sur le téléphone" else "VPN Tailscale inactif")
            if (p.baseUrl.isNotBlank()) {
                StatusLine(
                    tailnet,
                    if (tailnet) "Adresse du tailnet ($host)"
                    else "Adresse hors tailnet : n'est joignable que via un « subnet router ». Préférez le nom MagicDNS ou l'IP 100.x.",
                    warnOnly = true,
                )
            }
            Text(
                "Conseils serveur : « tailscale serve --bg --https=443 https+insecure://localhost:<port> » publie Hermes en " +
                    "https://<machine>.<tailnet>.ts.net avec un certificat valide ; déclarez cette adresse comme public_url du dashboard Hermes " +
                    "(contrôle Origin/Host du WebSocket).",
                style = MaterialTheme.typography.bodySmall, color = colors.textTertiary,
            )
            Text(
                "Android n'autorise qu'un VPN à la fois : ne mélangez pas ce profil avec le tunnel WireGuard intégré.",
                style = MaterialTheme.typography.bodySmall, color = colors.textTertiary,
            )
            PortalButton(if (installed) "Ouvrir Tailscale" else "Installer Tailscale", primary = !up) { Tailscale.open(ctx) }
        }
    }
}

@Composable
private fun StatusLine(ok: Boolean, text: String, warnOnly: Boolean = false) {
    val colors = Hermes.colors
    Row(verticalAlignment = Alignment.Top) {
        Text(
            if (ok) "●" else "●",
            color = if (ok) colors.success else if (warnOnly) colors.warning else colors.danger,
            style = MaterialTheme.typography.bodySmall,
        )
        Spacer(Modifier.size(8.dp))
        Text(text, style = MaterialTheme.typography.bodySmall)
    }
}

/** Liste les agents visibles avec l'identifiant saisi et crée un profil par agent coché. */
@Composable
private fun AgentImportSection(vm: ChatViewModel, p: Profile, isNew: Boolean) {
    val state by vm.agentImport.collectAsState()
    DisposableEffect(Unit) { onDispose { vm.clearAgentImport() } }
    var picked by remember(state?.agents) {
        mutableStateOf(state?.agents.orEmpty().filterNot { vm.agentAlreadyAdded(p, it) }.map { it.name }.toSet())
    }
    Text("Agents du serveur", style = MaterialTheme.typography.titleMedium)
    Text(
        "Se connecte avec cet identifiant et propose d'ajouter d'un coup les agents créés sur le serveur " +
            "(un profil par agent, mêmes adresse, identifiants et connexion).",
        style = MaterialTheme.typography.bodySmall, color = Hermes.colors.textTertiary,
    )
    val s = state
    Row(verticalAlignment = Alignment.CenterVertically) {
        OutlinedButton(
            onClick = { vm.fetchAgents(p) },
            enabled = s?.loading != true && p.baseUrl.isNotBlank() && p.username.isNotBlank() && p.password.isNotBlank(),
        ) {
            Icon(Icons.Default.Download, null); Spacer(Modifier.size(8.dp)); Text("Récupérer les agents")
        }
        if (s?.loading == true) { Spacer(Modifier.size(12.dp)); CircularProgressIndicator(Modifier.size(24.dp)) }
    }
    s?.error?.let { Text("❌ $it", style = MaterialTheme.typography.bodyMedium) }
    if (s != null && s.agents.isNotEmpty()) {
        Card(colors = CardDefaults.cardColors(containerColor = Hermes.colors.card)) {
            Column(Modifier.padding(vertical = 4.dp)) {
                s.agents.forEach { a ->
                    val added = vm.agentAlreadyAdded(p, a)
                    Row(
                        Modifier.fillMaxWidth().clickable(enabled = !added) {
                            picked = if (a.name in picked) picked - a.name else picked + a.name
                        }.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Avatar(a.displayName, 32.dp)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(a.displayName + if (a.isDefault) " · par défaut" else "", style = MaterialTheme.typography.bodyLarge)
                            val sub = if (added) "Déjà ajouté" else a.description.ifBlank { a.name }
                            Text(sub, style = MaterialTheme.typography.bodySmall, color = Hermes.colors.textTertiary, maxLines = 2)
                        }
                        Checkbox(checked = added || a.name in picked, onCheckedChange = null, enabled = !added)
                    }
                }
            }
        }
        val chosen = s.agents.filter { it.name in picked && !vm.agentAlreadyAdded(p, it) }
        Button(onClick = { vm.importAgents(p, isNew, chosen) }, enabled = chosen.isNotEmpty(), modifier = Modifier.fillMaxWidth()) {
            Text(if (chosen.size > 1) "Ajouter ${chosen.size} agents" else "Ajouter l'agent")
        }
    }
}
