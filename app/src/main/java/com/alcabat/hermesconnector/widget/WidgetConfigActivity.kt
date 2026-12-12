package com.alcabat.hermesconnector.widget

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.alcabat.hermesconnector.HermesApp
import com.alcabat.hermesconnector.data.ServerType
import com.alcabat.hermesconnector.ui.Avatar
import com.alcabat.hermesconnector.ui.Hermes
import com.alcabat.hermesconnector.ui.HermesTheme
import kotlinx.coroutines.launch

/** Réglages d'un widget : à la pose, puis en le reconfigurant (ou en touchant une note). */
class WidgetConfigActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val wid = intent?.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID) ?: AppWidgetManager.INVALID_APPWIDGET_ID
        // Fermer sans valider ne pose pas le widget.
        setResult(RESULT_CANCELED, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, wid))
        if (wid == AppWidgetManager.INVALID_APPWIDGET_ID) { finish(); return }
        // Activité exportée (exigé par Android) : seuls les widgets de cette appli sont configurables.
        val info = AppWidgetManager.getInstance(this).getAppWidgetInfo(wid)
        if (info?.provider?.packageName != packageName) { finish(); return }
        val provider = info.provider.className.orEmpty()
        val kind = when {
            provider.endsWith("NoteWidgetReceiver") -> Kind.NOTE
            provider.endsWith("StatsWidgetReceiver") -> Kind.STATS
            provider.endsWith("RecentsWidgetReceiver") -> Kind.RECENTS
            else -> Kind.QUICK
        }
        val app = application as HermesApp
        if (app.settings.settings.value.blockScreenshots) window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        setContent {
            val settings by app.settings.settings.collectAsState()
            HermesTheme(settings) {
                val scope = rememberCoroutineScope()
                ConfigScreen(kind, WidgetStore.config(this, wid)) { cfg ->
                    WidgetStore.setConfig(this, wid, cfg)
                    scope.launch {
                        WidgetActions.refreshOne(this@WidgetConfigActivity, wid)
                        setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, wid))
                        finish()
                    }
                }
            }
        }
    }

    enum class Kind(val title: String) {
        QUICK("Accès rapide"), RECENTS("Conversations récentes"), STATS("Consommation"), NOTE("Note")
    }

    @Composable
    private fun ConfigScreen(kind: Kind, initial: WidgetConfig, onSave: (WidgetConfig) -> Unit) {
        val colors = Hermes.colors
        val app = application as HermesApp
        val profiles by app.profiles.profiles.collectAsState()
        var cfg by remember { mutableStateOf(initial) }
        Column(Modifier.fillMaxSize().background(colors.canvas).statusBarsPadding().navigationBarsPadding().imePadding()) {
            Text(
                "Widget · ${kind.title}", style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 6.dp),
            )
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (kind != Kind.NOTE) {
                    Label("Agent")
                    val eligible = if (kind == Kind.STATS) profiles.filter { it.serverType == ServerType.WEB } else profiles
                    if (kind != Kind.QUICK) Choice("Tous les agents", null, cfg.profileId == WidgetStore.ALL) { cfg = cfg.copy(profileId = WidgetStore.ALL) }
                    Choice("Agent actif de l'appli", null, cfg.profileId == null) { cfg = cfg.copy(profileId = null) }
                    eligible.forEach { p ->
                        Choice(p.name, p.name, cfg.profileId == p.id) { cfg = cfg.copy(profileId = p.id) }
                    }
                }
                if (kind == Kind.STATS) {
                    Label("Période")
                    Segmented(listOf(7 to "7 jours", 30 to "30 jours", 90 to "90 jours"), cfg.days) { cfg = cfg.copy(days = it) }
                }
                if (kind == Kind.NOTE) {
                    Label("Titre (facultatif)")
                    OutlinedTextField(
                        cfg.noteTitle, { cfg = cfg.copy(noteTitle = it.take(60)) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    )
                    Label("Note")
                    OutlinedTextField(
                        cfg.note, { cfg = cfg.copy(note = it.take(1_000)) }, modifier = Modifier.fillMaxWidth().heightIn(min = 140.dp),
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, autoCorrectEnabled = true),
                    )
                    Label("Couleur")
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        NoteColors.forEachIndexed { i, (bg, fg) ->
                            Box(
                                Modifier.size(40.dp).clip(CircleShape).background(bg)
                                    .border(if (cfg.noteColor == i) 3.dp else 1.dp, if (cfg.noteColor == i) colors.brandInk else colors.border, CircleShape)
                                    .clickable { cfg = cfg.copy(noteColor = i) },
                                contentAlignment = Alignment.Center,
                            ) { if (cfg.noteColor == i) Icon(Icons.Default.Check, null, tint = fg, modifier = Modifier.size(18.dp)) }
                        }
                    }
                    Label("Taille du texte")
                    Segmented(listOf(0 to "Petit", 1 to "Normal", 2 to "Grand", 3 to "Très grand"), cfg.noteSize) { cfg = cfg.copy(noteSize = it) }
                }
                Spacer(Modifier.size(12.dp))
            }
            Button(
                onClick = { onSave(cfg) },
                colors = ButtonDefaults.buttonColors(containerColor = colors.ctaFill, contentColor = colors.ctaInk),
                shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth().padding(18.dp),
            ) { Text("Enregistrer") }
        }
    }

    @Composable
    private fun Label(text: String) {
        Text(
            text.uppercase(), style = MaterialTheme.typography.labelSmall, color = Hermes.colors.textTertiary,
            letterSpacing = 1.2.sp, modifier = Modifier.padding(top = 14.dp, bottom = 2.dp, start = 2.dp),
        )
    }

    @Composable
    private fun Choice(label: String, avatar: String?, selected: Boolean, onClick: () -> Unit) {
        val colors = Hermes.colors
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(if (selected) colors.brandSelected else colors.card)
                .clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (avatar != null) { Avatar(avatar, 26.dp); Spacer(Modifier.width(10.dp)) }
            Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            if (selected) Icon(Icons.Default.Check, null, tint = colors.brandInk, modifier = Modifier.size(18.dp))
        }
    }

    @Composable
    private fun <T> Segmented(options: List<Pair<T, String>>, selected: T, onPick: (T) -> Unit) {
        val colors = Hermes.colors
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).border(1.dp, colors.border, RoundedCornerShape(8.dp)).background(colors.card).padding(3.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            options.forEach { (v, l) ->
                val on = v == selected
                Box(
                    Modifier.weight(1f).clip(RoundedCornerShape(6.dp)).background(if (on) colors.ctaFill else androidx.compose.ui.graphics.Color.Transparent)
                        .clickable { onPick(v) }.padding(vertical = 9.dp),
                    contentAlignment = Alignment.Center,
                ) { Text(l, style = MaterialTheme.typography.labelLarge, color = if (on) colors.ctaInk else colors.textSecondary) }
            }
        }
    }
}
