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
import com.alcabat.hermesconnector.data.ConnectionMode
import com.alcabat.hermesconnector.data.Profile
import com.alcabat.hermesconnector.data.ServerType
import com.alcabat.hermesconnector.util.Files
import com.alcabat.hermesconnector.util.Tailscale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfilesScreen(vm: ChatViewModel) {
    val profiles by vm.profiles.collectAsState()
    val active by vm.activeProfile.collectAsState()
    var confirmDelete by remember { mutableStateOf<Profile?>(null) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Profils Hermes") },
                navigationIcon = { IconButton(onClick = { vm.back() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Retour") } },
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { vm.navigate(Screen.EditProfile(Profile(name = "Profil ${profiles.size + 1}"), true)) },
                icon = { Icon(Icons.Default.Add, null) }, text = { Text("Ajouter") },
            )
        },
    ) { pad ->
        LazyColumn(Modifier.fillMaxSize().padding(pad).padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(profiles, key = { it.id }) { p ->
                val selected = p.id == active?.id
                Card(
                    onClick = { vm.selectProfile(p.id); vm.navigate(Screen.Chat) },
                    colors = CardDefaults.cardColors(containerColor = Hermes.colors.card),
                    border = androidx.compose.foundation.BorderStroke(if (selected) 1.dp else 0.5.dp, if (selected) Hermes.colors.brandInk else Hermes.colors.border),
                    shape = MaterialTheme.shapes.large,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Avatar(p.name, 36.dp)
                        Spacer(Modifier.size(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(p.name, style = MaterialTheme.typography.titleMedium)
                            Text(
                                if (p.serverType == ServerType.WEB) p.baseUrl else p.apiRoot(),
                                style = MaterialTheme.typography.bodySmall, color = Hermes.colors.textTertiary, maxLines = 1,
                            )
                            Text(
                                modeLabel(p) + (if (p.serverType == ServerType.OPENAI && p.hermesProfile.isNotBlank()) " · profil « ${p.hermesProfile} »" else ""),
                                style = MaterialTheme.typography.labelSmall, color = Hermes.colors.brandInk,
                            )
                        }
                        IconButton(onClick = { vm.navigate(Screen.EditProfile(p, false)) }) { Icon(Icons.Default.Edit, "Modifier") }
                        IconButton(onClick = { confirmDelete = p }) { Icon(Icons.Default.Delete, "Supprimer") }
                    }
                }
            }
        }
    }
    confirmDelete?.let { p ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text("Supprimer « ${p.name} » ?") },
            text = { Text("Le profil et ses conversations locales seront supprimés.") },
            confirmButton = { TextButton(onClick = { vm.deleteProfile(p); confirmDelete = null }) { Text("Supprimer") } },
            dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text("Annuler") } },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileEditScreen(vm: ChatViewModel, initial: Profile, isNew: Boolean) {
    val ctx = LocalContext.current
    var p by remember(initial.id) { mutableStateOf(initial) }
    var showKey by remember { mutableStateOf(false) }
    val testing by vm.testing.collectAsState()
    val test by vm.testResult.collectAsState()
    val hasOthers = vm.profiles.collectAsState().value.isNotEmpty()
    val globalHide = vm.settings.collectAsState().value.hideNotificationContent
    // HTTP en clair : confirmation avant d'enregistrer (nouveau profil, ou adresse / mode modifiés).
    var confirmCleartext by remember { mutableStateOf(false) }
    val save = {
        if (p.cleartext && (isNew || !initial.cleartext || initial.baseUrl != p.baseUrl)) confirmCleartext = true
        else vm.saveProfile(p)
    }
    if (confirmCleartext) {
        androidx.compose.material3.AlertDialog(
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
            confirmButton = { TextButton(onClick = { confirmCleartext = false; vm.saveProfile(p) }) { Text("Enregistrer quand même") } },
            dismissButton = { TextButton(onClick = { confirmCleartext = false }) { Text("Modifier") } },
        )
    }

    val confPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val text = runCatching { Files.readText(ctx, uri) }.getOrDefault("")
            p = p.copy(wireGuardConfig = text)
            vm.wireGuard.validate(text)?.let { vm.showToast("Config invalide : $it") }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (isNew) "Nouveau profil" else "Modifier le profil") },
                navigationIcon = {
                    if (hasOthers) IconButton(onClick = { vm.back() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Retour") }
                },
                actions = { TextButton(onClick = save, enabled = p.name.isNotBlank() && p.baseUrl.isNotBlank()) { Text("Enregistrer") } },
            )
        },
    ) { pad ->
        Column(
            Modifier.fillMaxSize().padding(pad).imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            OutlinedTextField(p.name, { p = p.copy(name = it) }, label = { Text("Nom du profil") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Text("Type de serveur", style = MaterialTheme.typography.titleMedium)
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                SegmentedButton(
                    selected = p.serverType == ServerType.WEB,
                    onClick = { p = p.copy(serverType = ServerType.WEB) },
                    shape = SegmentedButtonDefaults.itemShape(0, 2),
                ) { Text("Hermes Web") }
                SegmentedButton(
                    selected = p.serverType == ServerType.OPENAI,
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
                OutlinedTextField(
                    p.hermesProfile, { p = p.copy(hermesProfile = it.trim()) },
                    label = { Text("Agent (profil Hermes, optionnel)") },
                    supportingText = { Text("Vide = agent par défaut du serveur. Ou utilisez « Récupérer les agents » plus bas.") },
                    singleLine = true, modifier = Modifier.fillMaxWidth(),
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
                style = MaterialTheme.typography.bodySmall, color = Hermes.colors.textTertiary,
            )
            SuggestionEditor(p.suggestions) { p = p.copy(suggestions = it) }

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
                        "Le tunnel s'ouvre automatiquement à l'utilisation du profil.",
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

            if (p.serverType == ServerType.WEB) AgentImportSection(vm, p, isNew)

            SwitchRow(
                "Masquer le contenu des notifications",
                if (globalHide) "Déjà masqué pour tous les agents (Paramètres de l'appli)" else "Seul « Nouveau message » s'affiche, sans le texte",
                checked = p.hideNotifications || globalHide,
                onChange = { if (!globalHide) p = p.copy(hideNotifications = it) },
            )

            Row(verticalAlignment = Alignment.CenterVertically) {
                Button(onClick = { vm.testConnection(p) }, enabled = !testing) { Text("Tester la connexion") }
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
            Button(onClick = save, enabled = p.name.isNotBlank() && p.baseUrl.isNotBlank(), modifier = Modifier.fillMaxWidth()) {
                Text("Enregistrer")
            }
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
