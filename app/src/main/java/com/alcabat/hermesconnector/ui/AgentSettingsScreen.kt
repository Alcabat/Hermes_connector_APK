package com.alcabat.hermesconnector.ui

import androidx.compose.material.icons.filled.Notifications

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Badge
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Insights
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.alcabat.hermesconnector.data.Profile
import com.alcabat.hermesconnector.net.AgentUsage
import com.alcabat.hermesconnector.net.AgentCapability
import com.alcabat.hermesconnector.net.RemoteAgent

/**
 * Paramètres de l'agent du profil actif, sur le modèle de la page « Agents › <nom> » de
 * Hermes Desktop : qui il est (description, instructions), comment il réfléchit (modèle,
 * consommation) et ce qu'il peut utiliser. Les réglages de connexion restent dans le profil local.
 */
@Composable
fun AgentSettingsScreen(vm: ChatViewModel, profileId: String) {
    val profiles by vm.profiles.collectAsState()
    val state by vm.agentSettings.collectAsState()
    val p = profiles.firstOrNull { it.id == profileId } ?: return
    val s = state?.takeIf { it.profileId == p.id }
    var editing by rememberSaveable { mutableStateOf<String?>(null) }

    BackHandler(enabled = editing != null) { editing = null }
    when (editing) {
        "description" -> TextEditor(
            title = "Description",
            hint = "Son rôle en une phrase. Hermes s'en sert pour choisir à quel agent confier une tâche.",
            initial = s?.agent?.description.orEmpty(), singleLine = false, minHeight = 120,
            saving = s?.saving == "description",
            onBack = { editing = null },
            onSave = { vm.saveAgentDescription(it); editing = null },
        )
        "soul" -> TextEditor(
            title = "Instructions",
            hint = "Le fichier SOUL.md de l'agent : sa personnalité et ses consignes permanentes, lues à chaque conversation.",
            initial = s?.soul?.content.orEmpty(), singleLine = false, minHeight = 320,
            saving = s?.saving == "soul",
            onBack = { editing = null },
            onSave = { vm.saveAgentSoul(it); editing = null },
        )
        "model" -> ModelPicker(vm, s, onBack = { editing = null })
        "call" -> CallLengthPicker(p.callMaxChars, onBack = { editing = null }, onPick = { vm.setCallMaxChars(p.id, it); editing = null })
        "local" -> AgentLocalEditor(vm, p, onBack = { editing = null })
        "skills", "apps", "tools" -> CapabilityList(
            kind = editing!!, s = s, onBack = { editing = null },
            onRefresh = { vm.loadAgentSettings() }, onToggle = { c, on -> vm.setCapability(c, on) },
        )
        else -> AgentOverview(
            p, s, onBack = { vm.back() }, onRefresh = { vm.loadAgentSettings() },
            onEdit = { editing = it; if (it == "model") vm.loadModelOptions() },
            onConnection = { vm.navigate(Screen.EditServer(p, isNew = false, from = Screen.AgentSettings(p.id, (vm.screen.value as? Screen.AgentSettings)?.from ?: Screen.Chat))) },
            hideGlobal = vm.settings.collectAsState().value.hideNotificationContent,
            onHideNotifications = { vm.setHideNotifications(p.id, it) },
            onChat = { vm.selectProfile(p.id); vm.navigate(Screen.Chat) },
            onServers = { vm.navigate(Screen.Servers) },
            onDelete = { vm.deleteAgent(p) },
        )
    }
}

@Composable
internal fun AgentOverview(
    p: Profile, s: ChatViewModel.AgentSettingsState?,
    onBack: () -> Unit, onRefresh: () -> Unit, onEdit: (String) -> Unit, onConnection: () -> Unit,
    hideGlobal: Boolean = false, onHideNotifications: (Boolean) -> Unit = {},
    onChat: () -> Unit = onBack, onServers: (() -> Unit)? = null, onDelete: () -> Unit = {},
) {
    val colors = Hermes.colors
    val agent = s?.agent
    val web = p.serverType == com.alcabat.hermesconnector.data.ServerType.WEB
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    if (confirmDelete) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Retirer ${p.name} de l'appli ?") },
            text = { Text("Ses conversations locales sont supprimées du téléphone. L'agent reste sur le serveur : « Actualiser » dans Serveurs et agents permet de le rajouter.") },
            confirmButton = { TextButton(onClick = { confirmDelete = false; onDelete() }) { Text("Retirer", color = colors.danger) } },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Annuler") } },
        )
    }
    Column(Modifier.fillMaxSize().background(colors.canvas).statusBarsPadding()) {
        Crumbs("Serveurs et agents", agent?.displayName ?: p.name, onBack, onParent = onServers) {
            if (web) {
                if (s?.loading == true) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = colors.brandInk)
                else IconButton(onClick = onRefresh) { Icon(Icons.Default.Refresh, "Actualiser", tint = colors.textSecondary) }
            }
        }
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Avatar(agent?.displayName ?: p.name, 56.dp)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        agent?.displayName ?: p.name, fontFamily = Oswald, fontWeight = FontWeight.Medium, fontSize = 28.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Pill(hostOf(p.baseUrl))
                        if (agent?.isDefault == true) Pill("Agent par défaut")
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Button(
                onClick = onChat,
                colors = ButtonDefaults.buttonColors(containerColor = colors.ctaFill, contentColor = colors.ctaInk),
                shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(Icons.AutoMirrored.Filled.Chat, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Discuter avec ${agent?.displayName ?: p.name}")
            }
            s?.error?.let {
                Text("⚠️ $it", style = MaterialTheme.typography.bodySmall, color = colors.danger, modifier = Modifier.padding(vertical = 8.dp))
            }

            val ready = agent != null
            if (!web) {
                SectionLabel("Sur le serveur")
                SettingsGroup {
                    SettingRow(Icons.Default.Psychology, "Modèle", p.model.ifBlank { "—" }, onClick = { onEdit("local") })
                    SettingRow(Icons.Default.Badge, "Profil Hermes", p.hermesProfile.ifBlank { "Profil par défaut" }, onClick = { onEdit("local") })
                    SettingRow(
                        Icons.Default.AutoAwesome, "Instructions système",
                        p.systemPrompt.lineSequence().firstOrNull { it.isNotBlank() } ?: "Aucune — touchez pour en écrire", onClick = { onEdit("local") },
                    )
                }
                Text(
                    "Serveur API OpenAI : compétences, outils et consommation ne sont visibles qu'avec un serveur Hermes Web.",
                    style = MaterialTheme.typography.bodySmall, color = colors.textTertiary, modifier = Modifier.padding(top = 6.dp),
                )
            }
            if (web) {
            SectionLabel("Qui c'est")
            SettingsGroup {
                SettingRow(Icons.Default.Badge, "Nom", agent?.let { if (it.displayName != it.name) "${it.displayName} · ${it.name}" else it.name } ?: "—")
                SettingRow(
                    Icons.Default.Description, "Description",
                    agent?.description?.takeIf { it.isNotBlank() } ?: "Aucune — touchez pour en ajouter une",
                    onClick = if (ready) ({ onEdit("description") }) else null, busy = s?.saving == "description",
                )
                SettingRow(
                    Icons.Default.AutoAwesome, "Instructions",
                    when {
                        s?.soul == null -> if (s?.loading == true) "…" else "Indisponible sur ce serveur"
                        s.soul.content.isBlank() -> "Aucune — touchez pour en écrire"
                        else -> s.soul.content.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.let { l ->
                            l.firstOrNull { !it.startsWith("#") } ?: l.first().trimStart('#', ' ')
                        }
                    },
                    onClick = if (ready && s?.soul != null) ({ onEdit("soul") }) else null, busy = s?.saving == "soul",
                )
            }

            SectionLabel("Comment il réfléchit")
            SettingsGroup {
                SettingRow(
                    Icons.Default.Psychology, "Modèle IA",
                    agent?.takeIf { it.model.isNotBlank() }?.let { a -> if (a.provider.isNotBlank()) "${a.model} · ${a.provider}" else a.model } ?: "—",
                    onClick = if (ready) ({ onEdit("model") }) else null, busy = s?.saving == "model",
                )
                SettingRow(Icons.Default.Insights, "Consommation", s?.usage?.let { usageText(it) } ?: if (s?.loading == true) "…" else "—")
            }

            SectionLabel("Ce qu'il peut utiliser")
            SettingsGroup {
                SettingRow(
                    Icons.Default.Apps, "Applis connectées", capsSummary(s?.apps, s?.capsLoading == true, "appli", "applis"),
                    onClick = if (s?.apps != null) ({ onEdit("apps") }) else null,
                )
                SettingRow(
                    Icons.Default.Extension, "Compétences",
                    s?.skills?.let { capsSummary(it, false, "compétence", "compétences") }
                        ?: agent?.skillCount?.let { "$it compétence${if (it > 1) "s" else ""} installée${if (it > 1) "s" else ""}" }
                        ?: if (s?.capsLoading == true) "…" else "—",
                    onClick = if (s?.skills != null) ({ onEdit("skills") }) else null,
                )
                SettingRow(
                    Icons.Default.Build, "Outils", capsSummary(s?.toolsets, s?.capsLoading == true, "outil", "outils"),
                    onClick = if (s?.toolsets != null) ({ onEdit("tools") }) else null,
                )
            }

            }

            SectionLabel("Sur ce téléphone")
            SettingsGroup {
                SettingRow(
                    Icons.Default.Dns, "Serveur",
                    "${hostOf(p.baseUrl)} · ${modeLabel(p).substringAfter(" · ")}" + if (p.cleartext) "\n⚠️ HTTP non chiffré" else "",
                    onClick = onConnection,
                )
                SettingRow(
                    Icons.Default.Tune, "Réglages de l'agent",
                    "Nom dans l'appli, raccourcis, raisonnement" + if (web) "" else ", modèle",
                    onClick = { onEdit("local") },
                )
                val hidden = hideGlobal || p.hideNotifications
                Row(
                    Modifier.fillMaxWidth().then(if (!hideGlobal) Modifier.clickable { onHideNotifications(!p.hideNotifications) } else Modifier)
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(32.dp).clip(RoundedCornerShape(8.dp)).background(colors.fill), contentAlignment = Alignment.Center) {
                        Icon(Icons.Default.Notifications, null, Modifier.size(18.dp), tint = colors.brandInk)
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Masquer le contenu des notifications", style = MaterialTheme.typography.titleSmall)
                        Text(
                            when {
                                hideGlobal -> "Masqué pour tous les agents (Paramètres de l'appli)"
                                hidden -> "Seul « Nouveau message » s'affiche"
                                else -> "Le début de la réponse s'affiche"
                            },
                            style = MaterialTheme.typography.bodySmall, color = colors.textSecondary,
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    androidx.compose.material3.Switch(
                        checked = hidden, enabled = !hideGlobal, onCheckedChange = { onHideNotifications(it) },
                        colors = androidx.compose.material3.SwitchDefaults.colors(checkedTrackColor = colors.brand, checkedThumbColor = androidx.compose.ui.graphics.Color.White),
                    )
                }
                SettingRow(
                    Icons.Default.Call, "Appel vocal", "Lecture des réponses : ${callLengthLabel(p.callMaxChars)}",
                    onClick = { onEdit("call") },
                )
            }
            TextButton(onClick = { confirmDelete = true }, modifier = Modifier.padding(top = 6.dp)) {
                Text("Retirer cet agent de l'appli", color = colors.danger)
            }
            if (web) Text(
                "Les fournisseurs, clés d'API, l'ajout d'applis connectées et la mémoire se règlent depuis Hermes Desktop ou le dashboard.",
                style = MaterialTheme.typography.bodySmall, color = colors.textTertiary, modifier = Modifier.padding(top = 4.dp, bottom = 24.dp),
            ) else Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
internal fun SectionLabel(text: String) {
    Text(
        text.uppercase(), style = MaterialTheme.typography.labelSmall, color = Hermes.colors.textTertiary,
        letterSpacing = 1.2.sp, modifier = Modifier.padding(top = 18.dp, bottom = 4.dp, start = 2.dp),
    )
}

@Composable
internal fun SettingsGroup(content: @Composable () -> Unit) {
    val colors = Hermes.colors
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(colors.card)
            .border(0.5.dp, colors.border, RoundedCornerShape(10.dp)),
    ) { content() }
}

@Composable
internal fun SettingRow(icon: ImageVector, title: String, value: String, onClick: (() -> Unit)? = null, busy: Boolean = false) {
    val colors = Hermes.colors
    Row(
        Modifier.fillMaxWidth().then(if (onClick != null && !busy) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(32.dp).clip(RoundedCornerShape(8.dp)).background(colors.fill), contentAlignment = Alignment.Center) {
            Icon(icon, null, Modifier.size(18.dp), tint = colors.brandInk)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(value, style = MaterialTheme.typography.bodySmall, color = colors.textSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        when {
            busy -> CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = colors.brandInk)
            onClick != null -> Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = colors.textTertiary)
        }
    }
}

@Composable
internal fun Pill(text: String) {
    val colors = Hermes.colors
    Text(
        text, style = MaterialTheme.typography.labelSmall, color = colors.textSecondary, maxLines = 1,
        modifier = Modifier.clip(RoundedCornerShape(5.dp)).background(colors.fill).padding(horizontal = 7.dp, vertical = 2.dp),
    )
}

@Composable
internal fun EditorTopBar(title: String, onBack: () -> Unit, action: @Composable () -> Unit = {}) {
    val colors = Hermes.colors
    Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 8.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Retour", tint = colors.textSecondary) }
        Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
        action()
    }
}

@Composable
private fun TextEditor(
    title: String, hint: String, initial: String, singleLine: Boolean, minHeight: Int, saving: Boolean,
    onBack: () -> Unit, onSave: (String) -> Unit,
) {
    val colors = Hermes.colors
    var text by rememberSaveable(initial) { mutableStateOf(initial) }
    Column(Modifier.fillMaxSize().background(colors.canvas).statusBarsPadding().imePadding()) {
        EditorTopBar(title, onBack) {
            TextButton(onClick = { onSave(text) }, enabled = !saving && text != initial) { Text("Enregistrer") }
        }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp)) {
            Text(hint, style = MaterialTheme.typography.bodySmall, color = colors.textTertiary, modifier = Modifier.padding(bottom = 10.dp))
            OutlinedTextField(
                text, { text = it }, singleLine = singleLine,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, autoCorrectEnabled = true),
                textStyle = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.fillMaxWidth().heightIn(min = minHeight.dp),
            )
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun ModelPicker(vm: ChatViewModel, s: ChatViewModel.AgentSettingsState?, onBack: () -> Unit) {
    val colors = Hermes.colors
    val agent = s?.agent
    Column(Modifier.fillMaxSize().background(colors.canvas).statusBarsPadding()) {
        EditorTopBar("Modèle IA", onBack) {
            if (s?.providersLoading == true) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = colors.brandInk)
        }
        Text(
            "Le modèle principal de ${agent?.displayName ?: "l'agent"}. Seuls les fournisseurs déjà configurés sur le serveur sont proposés.",
            style = MaterialTheme.typography.bodySmall, color = colors.textTertiary, modifier = Modifier.padding(horizontal = 18.dp),
        )
        s?.providersError?.let { Text("⚠️ $it", style = MaterialTheme.typography.bodySmall, color = colors.danger, modifier = Modifier.padding(18.dp)) }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp)) {
            s?.providers.orEmpty().forEach { prov ->
                item(key = "h-${prov.slug}") { SectionLabel(prov.name) }
                items(prov.models, key = { "${prov.slug}/$it" }) { m ->
                    val selected = agent?.model == m && agent.provider == prov.slug
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
                            .background(if (selected) colors.brandSelected else colors.canvas)
                            .clickable(enabled = s?.saving == null && !selected) { vm.saveAgentModel(prov.slug, m); onBack() }
                            .padding(horizontal = 12.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(m, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (selected) Icon(Icons.Default.Check, "Actuel", Modifier.size(18.dp), tint = colors.brandInk)
                    }
                }
            }
        }
    }
}

private fun capsSummary(list: List<AgentCapability>?, loading: Boolean, one: String, many: String): String {
    val fem = one != "outil"
    return when {
        list == null -> if (loading) "…" else "Indisponible sur ce serveur"
        list.isEmpty() -> (if (fem) "Aucune " else "Aucun ") + one
        else -> {
            val on = list.count { it.enabled }
            "$on ${if (on > 1) many else one} ${if (fem) "active" else "actif"}${if (on > 1) "s" else ""} sur ${list.size}"
        }
    }
}

/**
 * Liste de compétences, d'outils ou d'applis connectées, avec recherche et un interrupteur
 * par ligne : c'est la configuration de l'agent sur le serveur qui change.
 */
@Composable
internal fun CapabilityList(
    kind: String, s: ChatViewModel.AgentSettingsState?, onBack: () -> Unit, onRefresh: () -> Unit,
    onToggle: (AgentCapability, Boolean) -> Unit,
) {
    val colors = Hermes.colors
    val (title, hint, list) = when (kind) {
        "skills" -> Triple("Compétences", "Savoir-faire que l'agent peut charger quand une tâche s'y prête. Une compétence désactivée ne lui est plus proposée.", s?.skills)
        "apps" -> Triple("Applis connectées", "Serveurs MCP branchés sur l'agent (mail, agenda, domotique…). L'ajout et l'authentification se font depuis Hermes Desktop.", s?.apps)
        else -> Triple("Outils", "Familles d'outils intégrés (terminal, web, fichiers…). Un outil désactivé n'est plus proposé au modèle.", s?.toolsets)
    }
    var query by rememberSaveable(kind) { mutableStateOf("") }
    val shown = list.orEmpty().filter {
        query.isBlank() || it.label.contains(query, true) || it.description.contains(query, true) || it.group.contains(query, true)
    }
    Column(Modifier.fillMaxSize().background(colors.canvas).statusBarsPadding().imePadding()) {
        EditorTopBar(title, onBack) {
            if (s?.capsLoading == true) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = colors.brandInk)
            else IconButton(onClick = onRefresh) { Icon(Icons.Default.Refresh, "Actualiser", tint = colors.textSecondary) }
        }
        Text(hint, style = MaterialTheme.typography.bodySmall, color = colors.textTertiary, modifier = Modifier.padding(horizontal = 18.dp))
        if (list.orEmpty().size > 8) {
            OutlinedTextField(
                query, { query = it }, singleLine = true, placeholder = { Text("Rechercher") },
                leadingIcon = { Icon(Icons.Default.Search, null, tint = colors.textTertiary) },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 8.dp),
            )
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 6.dp, bottom = 24.dp)) {
            if (shown.isEmpty()) item {
                Text(
                    if (list == null) "Indisponible sur ce serveur." else "Rien à afficher.",
                    style = MaterialTheme.typography.bodySmall, color = colors.textTertiary, modifier = Modifier.padding(vertical = 16.dp),
                )
            }
            var lastGroup: String? = null
            shown.forEach { c ->
                if (kind == "skills" && c.group != lastGroup) {
                    lastGroup = c.group
                    item(key = "g-${c.group}") { SectionLabel(c.group.ifBlank { "Autres" }) }
                }
                item(key = "${c.kind}/${c.name}") {
                    val busy = s?.toggling?.contains("${c.kind.name}/${c.name}") == true
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable(enabled = !busy) { onToggle(c, !c.enabled) }
                            .padding(horizontal = 4.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(c.label, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            val sub = listOf(c.description, c.detail).filter { it.isNotBlank() }.joinToString(" · ")
                            if (sub.isNotBlank()) Text(sub, style = MaterialTheme.typography.bodySmall, color = colors.textSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                        Spacer(Modifier.width(10.dp))
                        Switch(
                            checked = c.enabled, onCheckedChange = { onToggle(c, it) }, enabled = !busy,
                            colors = SwitchDefaults.colors(checkedTrackColor = colors.brand, checkedThumbColor = androidx.compose.ui.graphics.Color.White),
                        )
                    }
                }
            }
        }
    }
}

private val callLengths = listOf(1_500, 3_000, 5_000, 10_000, 0)

internal fun callLengthLabel(n: Int): String = when {
    n <= 0 -> "toute la réponse"
    else -> "jusqu'à ${String.format(java.util.Locale.FRANCE, "%,d", n).replace('\u202F', ' ').replace('\u00A0', ' ')} caractères"
}

/** Longueur lue à voix haute pendant un appel ; au-delà, l'appli dit que la suite est à l'écran. */
@Composable
private fun CallLengthPicker(current: Int, onBack: () -> Unit, onPick: (Int) -> Unit) {
    val colors = Hermes.colors
    Column(Modifier.fillMaxSize().background(colors.canvas).statusBarsPadding()) {
        EditorTopBar("Appel vocal", onBack)
        Text(
            "Pendant un appel, la réponse de l'agent est lue jusqu'à cette longueur ; la suite reste affichée dans la conversation. " +
                "500 mots font environ 3 000 caractères.",
            style = MaterialTheme.typography.bodySmall, color = colors.textTertiary, modifier = Modifier.padding(horizontal = 18.dp),
        )
        Spacer(Modifier.height(10.dp))
        Column(Modifier.padding(horizontal = 18.dp)) {
            val options = (callLengths + current).distinct().sortedBy { if (it <= 0) Int.MAX_VALUE else it }
            options.forEach { n ->
                val selected = n == current
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
                        .background(if (selected) colors.brandSelected else colors.canvas)
                        .clickable { onPick(n) }.padding(horizontal = 12.dp, vertical = 13.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(callLengthLabel(n).replaceFirstChar { it.uppercase() }, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    if (selected) Icon(Icons.Default.Check, "Actuel", Modifier.size(18.dp), tint = colors.brandInk)
                }
            }
        }
    }
}

internal fun hostOf(url: String): String =
    url.trim().substringAfter("://").substringBefore('/').ifBlank { "serveur" }

internal fun usageText(u: AgentUsage): String {
    val t = u.tokens
    val tokens = when {
        t >= 1_000_000_000 -> String.format(java.util.Locale.FRANCE, "%.1f Md", t / 1e9)
        t >= 1_000_000 -> String.format(java.util.Locale.FRANCE, "%.1f M", t / 1e6)
        t >= 1_000 -> String.format(java.util.Locale.FRANCE, "%.1f k", t / 1e3)
        else -> t.toString()
    }
    val parts = mutableListOf("$tokens jetons")
    u.cost?.takeIf { it > 0 }?.let { parts += String.format(java.util.Locale.FRANCE, "%.2f $", it) }
    u.sessions?.let { parts += "$it conversation${if (it > 1) "s" else ""}" }
    return parts.joinToString(" · ") + " — ${u.days} derniers jours"
}

/** Utilisé par les tests d'écran. */
internal fun previewAgent() = RemoteAgent("hermes", "Hermes", "Assistant généraliste", true, "gpt-6.2-sol", "openai", 42)
