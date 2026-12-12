package com.alcabat.hermesconnector.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.alcabat.hermesconnector.net.TrustStore
import java.security.cert.X509Certificate
import java.text.SimpleDateFormat
import java.util.Locale

private val certDate = SimpleDateFormat("d MMM yyyy", Locale.FRANCE)

/** Nom lisible d'un certificat (CN, sinon le nom distinctif complet). */
internal fun certName(c: X509Certificate): String =
    Regex("CN=([^,]+)").find(c.subjectX500Principal.name)?.groupValues?.get(1) ?: c.subjectX500Principal.name

/**
 * Certificats de confiance ajoutés par l'utilisateur : utiles seulement pour un serveur Hermes en
 * HTTPS avec un certificat auto-signé ou une autorité privée. Chaque ajout passe par un
 * avertissement et la vérification de l'empreinte.
 */
@Composable
fun CertificatesScreen(onBack: () -> Unit, onMessage: (String) -> Unit) {
    val colors = Hermes.colors
    val ctx = LocalContext.current
    var certs by remember { mutableStateOf(TrustStore.list()) }
    var pending by remember { mutableStateOf<List<X509Certificate>?>(null) }
    var removing by remember { mutableStateOf<X509Certificate?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        runCatching {
            val bytes = ctx.contentResolver.openInputStream(uri)?.use { input ->
                // Un certificat fait quelques Ko : lecture limitée à 1 Mo.
                val out = java.io.ByteArrayOutputStream(); val buf = ByteArray(8192)
                while (out.size() < 1024 * 1024) { val n = input.read(buf); if (n < 0) break; out.write(buf, 0, n) }
                out.toByteArray()
            } ?: error("Fichier illisible")
            TrustStore.parse(bytes)
        }.onSuccess { pending = it }.onFailure { onMessage(it.message ?: "Certificat illisible") }
    }

    Column(Modifier.fillMaxSize().background(colors.canvas).statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 8.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Retour", tint = colors.textSecondary) }
            Text("Certificats de confiance", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
        }
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                "À n'utiliser que si votre serveur Hermes est en HTTPS avec un certificat auto-signé (ou d'une autorité privée). " +
                    "Inutile avec Tailscale, « tailscale serve » ou un certificat public (Let's Encrypt…).",
                style = MaterialTheme.typography.bodySmall, color = colors.textSecondary,
            )
            Text(
                "Ces certificats ne valent que pour cette appli. Les certificats installés dans les réglages Android ne sont volontairement pas reconnus.",
                style = MaterialTheme.typography.bodySmall, color = colors.textTertiary,
            )
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(colors.card).border(0.5.dp, colors.border, RoundedCornerShape(10.dp)),
            ) {
                if (certs.isEmpty()) {
                    Text("Aucun certificat ajouté", style = MaterialTheme.typography.bodyMedium, color = colors.textTertiary, modifier = Modifier.padding(14.dp))
                }
                certs.forEach { c ->
                    Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 4.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.VerifiedUser, null, tint = colors.brandInk, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(certName(c), style = MaterialTheme.typography.titleSmall)
                            val expired = c.notAfter.time < System.currentTimeMillis()
                            Text(
                                (if (expired) "⚠️ Expiré le " else "Valide jusqu'au ") + certDate.format(c.notAfter),
                                style = MaterialTheme.typography.bodySmall, color = if (expired) colors.danger else colors.textSecondary,
                            )
                            Text(TrustStore.fingerprint(c).take(23) + "…", fontFamily = FontFamily.Monospace, fontSize = 11.sp, color = colors.textTertiary)
                        }
                        IconButton(onClick = { removing = c }) { Icon(Icons.Default.Delete, "Retirer", tint = colors.textSecondary) }
                    }
                }
                Row(
                    Modifier.fillMaxWidth().clickable { picker.launch(arrayOf("*/*")) }.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Default.Add, null, tint = colors.brandInk)
                    Spacer(Modifier.width(12.dp))
                    Text("Ajouter un certificat (.crt, .pem, .cer, .der)", style = MaterialTheme.typography.titleSmall, color = colors.brandInk)
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }

    pending?.let { list ->
        var checked by remember(list) { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { pending = null },
            containerColor = colors.card,
            icon = { Icon(Icons.Default.Warning, null, tint = colors.warning) },
            title = { Text("Faire confiance à ce certificat ?") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Quiconque détient la clé privée de ce certificat pourra se faire passer pour votre serveur et lire vos identifiants " +
                            "et vos conversations. N'ajoutez que le certificat de VOTRE serveur, reçu par un moyen sûr — jamais un certificat envoyé par un tiers.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    list.forEach { c ->
                        Column(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(colors.fill).padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(certName(c), style = MaterialTheme.typography.titleSmall)
                            Text("Émis par : ${c.issuerX500Principal.name}", style = MaterialTheme.typography.bodySmall, color = colors.textSecondary)
                            Text("Valide du ${certDate.format(c.notBefore)} au ${certDate.format(c.notAfter)}", style = MaterialTheme.typography.bodySmall, color = colors.textSecondary)
                            if (c.basicConstraints >= 0) {
                                Text("⚠️ Autorité de certification : elle peut signer des certificats pour n'importe quel site.", style = MaterialTheme.typography.bodySmall, color = colors.warning)
                            }
                            if (c.notAfter.time < System.currentTimeMillis()) {
                                Text("⚠️ Certificat expiré : il sera refusé.", style = MaterialTheme.typography.bodySmall, color = colors.danger)
                            }
                            Text("Empreinte SHA-256 :", style = MaterialTheme.typography.labelSmall, color = colors.textTertiary)
                            Text(TrustStore.fingerprint(c), fontFamily = FontFamily.Monospace, fontSize = 11.sp)
                        }
                    }
                    Text(
                        "Comparez l'empreinte avec celle du serveur : openssl x509 -noout -fingerprint -sha256 -in cert.pem",
                        style = MaterialTheme.typography.bodySmall, color = colors.textTertiary,
                    )
                    Row(Modifier.fillMaxWidth().clickable { checked = !checked }, verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked, { checked = it })
                        Text("J'ai vérifié l'empreinte : c'est bien le certificat de mon serveur.", style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = {
                TextButton(enabled = checked, onClick = {
                    list.forEach(TrustStore::add)
                    certs = TrustStore.list(); pending = null
                    onMessage("Certificat ajouté : reconnexion au prochain échange")
                }) { Text("Faire confiance", color = if (checked) colors.danger else colors.textTertiary) }
            },
            dismissButton = { TextButton(onClick = { pending = null }) { Text("Annuler") } },
        )
    }

    removing?.let { c ->
        AlertDialog(
            onDismissRequest = { removing = null },
            containerColor = colors.card,
            title = { Text("Retirer ce certificat ?") },
            text = { Text("« ${certName(c)} » ne sera plus reconnu : un serveur qui l'utilise sera refusé.") },
            confirmButton = { TextButton(onClick = { TrustStore.remove(c); certs = TrustStore.list(); removing = null }) { Text("Retirer") } },
            dismissButton = { TextButton(onClick = { removing = null }) { Text("Annuler") } },
        )
    }
}
