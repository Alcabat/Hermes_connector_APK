package com.alcabat.hermesconnector.ui

import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.AccessTime
import androidx.compose.material.icons.filled.Contrast
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardReturn
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.alcabat.hermesconnector.data.AppSettings
import com.alcabat.hermesconnector.data.ThemeMode

@Composable
fun AppSettingsScreen(vm: ChatViewModel) {
    val settings by vm.settings.collectAsState()
    val ctx = LocalContext.current
    val version = remember {
        runCatching {
            val info = ctx.packageManager.getPackageInfo(ctx.packageName, 0)
            val code = if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else @Suppress("DEPRECATION") info.versionCode.toLong()
            "${info.versionName} (build $code)"
        }.getOrDefault("?")
    }
    var page by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf("main") }
    if (page == "certs") {
        androidx.activity.compose.BackHandler { page = "main" }
        CertificatesScreen(onBack = { page = "main" }, onMessage = { vm.showToast(it) })
        return
    }
    val profiles by vm.profiles.collectAsState()
    AppSettingsContent(
        settings, version,
        cleartextAgents = profiles.filter { it.cleartext }.map { it.name },
        certCount = remember(page) { com.alcabat.hermesconnector.net.TrustStore.list().size },
        onCertificates = { page = "certs" },
        onBack = { vm.back() },
        onChange = { f -> vm.updateSettings(f) },
        onProfiles = { vm.navigate(Screen.Servers) },
        onNotifications = {
            runCatching {
                ctx.startActivity(
                    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            }
        },
    )
}

@Composable
internal fun AppSettingsContent(
    s: AppSettings, version: String,
    onBack: () -> Unit, onChange: ((AppSettings) -> AppSettings) -> Unit, onProfiles: () -> Unit, onNotifications: () -> Unit,
    cleartextAgents: List<String> = emptyList(), certCount: Int = 0, onCertificates: () -> Unit = {},
) {
    val colors = Hermes.colors
    Column(Modifier.fillMaxSize().background(colors.canvas).statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 8.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Retour", tint = colors.textSecondary) }
            Text("Paramètres", style = MaterialTheme.typography.titleMedium)
        }
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Label("Agents")
            Group {
                NavRow(Icons.Default.Dns, "Serveurs et agents", "Connexions, tunnels, ajout de serveurs et d'agents", onProfiles)
            }

            Label("Apparence")
            Group {
                ChoiceRow(
                    Icons.Default.Contrast, "Thème",
                    listOf(ThemeMode.AUTO to "Auto", ThemeMode.LIGHT to "Clair", ThemeMode.DARK to "Sombre"), s.theme,
                ) { v -> onChange { it.copy(theme = v) } }
                ChoiceRow(
                    Icons.Default.ZoomIn, "Taille de l'interface",
                    listOf(0.9f to "Compacte", 1f to "Normale", 1.1f to "Grande", 1.2f to "Très grande"), s.uiScale,
                ) { v -> onChange { it.copy(uiScale = v) } }
                ChoiceRow(
                    Icons.Default.TextFields, "Taille du texte",
                    listOf(0.9f to "Petit", 1f to "Normal", 1.15f to "Grand", 1.3f to "Très grand"), s.textScale,
                ) { v -> onChange { it.copy(textScale = v) } }
            }

            Label("Conversation")
            Group {
                SwitchRow(Icons.Default.AccessTime, "Heure des messages", "Affichée au-dessus de chaque message", s.showTimestamps) { v ->
                    onChange { it.copy(showTimestamps = v) }
                }
                SwitchRow(
                    Icons.Default.KeyboardReturn, "Entrée pour envoyer",
                    if (s.enterToSend) "La touche Entrée envoie le message" else "La touche Entrée va à la ligne", s.enterToSend,
                ) { v -> onChange { it.copy(enterToSend = v) } }
            }

            Label("Appel vocal")
            Group {
                SwitchRow(
                    Icons.AutoMirrored.Filled.VolumeUp, "Démarrer sur le haut-parleur",
                    if (s.callSpeaker) "Mains libres au début de l'appel" else "Écouteur au début de l'appel (écran coupé à l'oreille)", s.callSpeaker,
                ) { v -> onChange { it.copy(callSpeaker = v) } }
            }

            Label("Sécurité")
            Group {
                if (cleartextAgents.isEmpty()) {
                    NavRow(Icons.Default.Lock, "Connexions chiffrées", "Tous les agents passent par HTTPS, Tailscale ou WireGuard", onProfiles)
                } else {
                    NavRow(
                        Icons.Default.Warning, "Connexion non chiffrée",
                        "HTTP en clair : ${cleartextAgents.joinToString()}. Passez par Tailscale, WireGuard ou HTTPS.", onProfiles,
                        tint = colors.danger,
                    )
                }
                NavRow(
                    Icons.Default.VerifiedUser, "Certificats de confiance",
                    if (certCount == 0) "Aucun — utile seulement pour un serveur HTTPS auto-signé" else "$certCount certificat${if (certCount > 1) "s" else ""} ajouté${if (certCount > 1) "s" else ""}",
                    onCertificates,
                )
                SwitchRow(
                    Icons.Default.VisibilityOff, "Bloquer les captures d'écran",
                    if (s.blockScreenshots) "Captures et enregistrements bloqués, aperçu masqué dans les applis récentes" else "Captures d'écran autorisées",
                    s.blockScreenshots,
                ) { v -> onChange { it.copy(blockScreenshots = v) } }
            }

            Label("Notifications")
            Group {
                SwitchRow(
                    Icons.Default.Lock, "Masquer le contenu",
                    if (s.hideNotificationContent) "Pour tous les agents : seul « Nouveau message » s'affiche" else "Le texte des réponses s'affiche (réglable aussi par agent)",
                    s.hideNotificationContent,
                ) { v -> onChange { it.copy(hideNotificationContent = v) } }
                NavRow(Icons.Default.Notifications, "Notifications", "Réponses, autorisations, appels : réglages Android", onNotifications)
            }

            Label("À propos")
            Group {
                Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    RowIcon(Icons.Default.Info)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Hermes Connector", style = MaterialTheme.typography.titleSmall)
                        Text("Version $version", style = MaterialTheme.typography.bodySmall, color = colors.textSecondary)
                    }
                }
            }
            Text(
                "Client Android non officiel pour Hermes Agent. Ces réglages restent sur ce téléphone.",
                style = MaterialTheme.typography.bodySmall, color = colors.textTertiary, modifier = Modifier.padding(top = 8.dp, bottom = 24.dp),
            )
        }
    }
}

@Composable
private fun Label(text: String) {
    Text(
        text.uppercase(), style = MaterialTheme.typography.labelSmall, color = Hermes.colors.textTertiary,
        letterSpacing = 1.2.sp, modifier = Modifier.padding(top = 16.dp, bottom = 4.dp, start = 2.dp),
    )
}

@Composable
private fun Group(content: @Composable () -> Unit) {
    val colors = Hermes.colors
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(colors.card)
            .border(0.5.dp, colors.border, RoundedCornerShape(10.dp)),
    ) { content() }
}

@Composable
private fun RowIcon(icon: ImageVector, tint: Color? = null) {
    val colors = Hermes.colors
    Box(Modifier.size(32.dp).clip(RoundedCornerShape(8.dp)).background(colors.fill), contentAlignment = Alignment.Center) {
        Icon(icon, null, Modifier.size(18.dp), tint = tint ?: colors.brandInk)
    }
}

@Composable
private fun NavRow(icon: ImageVector, title: String, subtitle: String, onClick: () -> Unit, tint: Color? = null) {
    val colors = Hermes.colors
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RowIcon(icon, tint)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = tint ?: Color.Unspecified)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = colors.textSecondary, maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = colors.textTertiary)
    }
}

@Composable
private fun SwitchRow(icon: ImageVector, title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    val colors = Hermes.colors
    Row(
        Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RowIcon(icon)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = colors.textSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.width(10.dp))
        Switch(
            checked = checked, onCheckedChange = onChange,
            colors = SwitchDefaults.colors(checkedTrackColor = colors.brand, checkedThumbColor = Color.White),
        )
    }
}

/** Ligne avec un choix segmenté (thème, tailles). */
@Composable
private fun <T> ChoiceRow(icon: ImageVector, title: String, options: List<Pair<T, String>>, selected: T, onPick: (T) -> Unit) {
    val colors = Hermes.colors
    Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            RowIcon(icon)
            Spacer(Modifier.width(12.dp))
            Text(title, style = MaterialTheme.typography.titleSmall)
        }
        Spacer(Modifier.height(10.dp))
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(colors.fill).padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            options.forEach { (v, label) ->
                val on = v == selected
                Box(
                    Modifier.weight(1f).clip(RoundedCornerShape(6.dp))
                        .background(if (on) colors.card else Color.Transparent)
                        .then(if (on) Modifier.border(0.5.dp, colors.border, RoundedCornerShape(6.dp)) else Modifier)
                        .clickable { onPick(v) }.padding(vertical = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        label, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        color = if (on) MaterialTheme.colorScheme.onSurface else colors.textSecondary,
                        fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                    )
                }
            }
        }
    }
}
