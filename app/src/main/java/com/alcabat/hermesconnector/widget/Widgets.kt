package com.alcabat.hermesconnector.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.action.ActionParameters
import androidx.glance.action.clickable
import androidx.glance.appwidget.CircularProgressIndicator
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.lazy.LazyColumn
import androidx.glance.appwidget.lazy.items
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.color.ColorProvider
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.material3.ColorProviders
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import com.alcabat.hermesconnector.HermesApp
import com.alcabat.hermesconnector.MainActivity
import com.alcabat.hermesconnector.R
import com.alcabat.hermesconnector.data.Profile
import com.alcabat.hermesconnector.data.ServerType
import com.alcabat.hermesconnector.net.HermesWebBackend
import com.alcabat.hermesconnector.net.HermesWebClient
import com.alcabat.hermesconnector.ui.Dark
import com.alcabat.hermesconnector.ui.Light
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Couleurs Portal (clair / sombre selon le téléphone). */
private val HermesWidgetColors = ColorProviders(light = Light, dark = Dark)
private val Brand = ColorProvider(day = Color(0xFF0000F2), night = Color(0xFF8585FF))
private val Warning = ColorProvider(day = Color(0xFFB25E00), night = Color(0xFFFFB84D))

/** Actions envoyées à l'appli par les widgets (lues par MainActivity). */
object WidgetActions {
    const val EXTRA_KIND = "widget_kind"
    const val EXTRA_PROFILE = "widget_profile"
    const val EXTRA_KEY = "widget_key"
    const val CALL = "call"
    const val NEW = "new"
    const val OPEN = "open"

    fun intent(ctx: Context, kind: String, profileId: String?, key: String? = null): Intent =
        Intent(ctx, MainActivity::class.java)
            // Données distinctes par bouton : sinon Android fusionne les PendingIntent.
            .setData(Uri.parse("hermesconnector://widget/$kind/${profileId.orEmpty()}/${key.orEmpty()}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .putExtra(EXTRA_KIND, kind).putExtra(EXTRA_PROFILE, profileId).putExtra(EXTRA_KEY, key)

    /** Redessine tous les widgets (après une publication de l'appli). */
    suspend fun refreshAll(ctx: Context) {
        runCatching { RecentsWidget().updateAll(ctx) }
        runCatching { QuickWidget().updateAll(ctx) }
        runCatching { StatsWidget().updateAll(ctx) }
    }
}

private suspend fun widgetId(ctx: Context, id: GlanceId) = runCatching { GlanceAppWidgetManager(ctx).getAppWidgetId(id) }.getOrDefault(AppWidgetManager.INVALID_APPWIDGET_ID)

private fun profiles(ctx: Context): List<Profile> = (ctx.applicationContext as HermesApp).profiles.profiles.value

/** Agent du widget : celui choisi, sinon l'agent actif de l'appli. */
private fun resolveProfile(ctx: Context, c: WidgetConfig): Profile? {
    val repo = (ctx.applicationContext as HermesApp).profiles
    return repo.get(c.profileId) ?: repo.get(repo.activeId.value) ?: profiles(ctx).firstOrNull()
}

@Composable
private fun Card(modifier: GlanceModifier = GlanceModifier, content: @Composable () -> Unit) {
    Box(
        GlanceModifier.fillMaxSize().cornerRadius(18.dp).background(GlanceTheme.colors.widgetBackground).padding(12.dp).then(modifier),
    ) { content() }
}

@Composable
private fun Header(title: String, subtitle: String?, onRefresh: Boolean = false) {
    Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Image(ImageProvider(R.drawable.ic_launcher_art), null, GlanceModifier.size(26.dp).cornerRadius(13.dp))
        Spacer(GlanceModifier.width(8.dp))
        Column(GlanceModifier.defaultWeight()) {
            Text(title, maxLines = 1, style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = 14.sp, fontWeight = FontWeight.Medium))
            if (subtitle != null) Text(subtitle, maxLines = 1, style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = 11.sp))
        }
        if (onRefresh) {
            Image(
                ImageProvider(R.drawable.ic_w_refresh), "Actualiser",
                GlanceModifier.size(30.dp).padding(5.dp).clickable(actionRunCallback<RefreshAction>()),
                colorFilter = ColorFilter.tint(GlanceTheme.colors.onSurfaceVariant),
            )
        }
    }
}

class RefreshAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        StatsWidget.forceNext = true
        WidgetActions.refreshAll(context)
    }
}

// ---------------------------------------------------------------- Accès rapide

/** Deux boutons : appel vocal ou conversation écrite, sur une nouvelle conversation avec l'agent choisi. */
class QuickWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val p = resolveProfile(context, WidgetStore.config(context, widgetId(context, id)))
        provideContent {
            GlanceTheme(colors = HermesWidgetColors) {
                Card {
                    Column(GlanceModifier.fillMaxSize()) {
                        Header(p?.name ?: "Hermes", if (p == null) "Aucun agent configuré" else "Nouvelle conversation")
                        Spacer(GlanceModifier.height(10.dp))
                        Row(GlanceModifier.fillMaxWidth().defaultWeight(), verticalAlignment = Alignment.CenterVertically) {
                            val web = p?.serverType == ServerType.WEB
                            if (web) {
                                QuickButton(R.drawable.ic_w_call, "Appeler", primary = true, GlanceModifier.defaultWeight()
                                    .clickable(actionStartActivity(WidgetActions.intent(context, WidgetActions.CALL, p?.id))))
                                Spacer(GlanceModifier.width(8.dp))
                            }
                            QuickButton(R.drawable.ic_w_chat, "Écrire", primary = !web, GlanceModifier.defaultWeight()
                                .clickable(actionStartActivity(WidgetActions.intent(context, WidgetActions.NEW, p?.id))))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun QuickButton(icon: Int, label: String, primary: Boolean, modifier: GlanceModifier) {
    val bg = if (primary) GlanceTheme.colors.primary else GlanceTheme.colors.secondaryContainer
    val fg = if (primary) GlanceTheme.colors.onPrimary else GlanceTheme.colors.onSecondaryContainer
    Row(
        modifier.height(48.dp).cornerRadius(24.dp).background(bg).padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Image(ImageProvider(icon), null, GlanceModifier.size(18.dp), colorFilter = ColorFilter.tint(fg))
        Spacer(GlanceModifier.width(6.dp))
        Text(label, maxLines = 1, style = TextStyle(color = fg, fontSize = 14.sp, fontWeight = FontWeight.Medium))
    }
}

class QuickWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = QuickWidget()
    override fun onDeleted(context: Context, appWidgetIds: IntArray) { super.onDeleted(context, appWidgetIds); WidgetStore.removeConfigs(context, appWidgetIds) }
}

// ---------------------------------------------------------------- Conversations récentes

/**
 * Dernières conversations d'un agent (ou de tous), avec l'état du tour en bout de ligne :
 * roue = l'agent travaille, « ! » = il attend une réponse, point = réponse non vue.
 */
class RecentsWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val cfg = WidgetStore.config(context, widgetId(context, id))
        val snap = WidgetStore.snapshot(context)
        val all = cfg.profileId == WidgetStore.ALL
        val p = if (all) null else resolveProfile(context, cfg)
        val list = (if (all) snap.recents.values.flatten() else snap.recents[p?.id].orEmpty())
            .sortedByDescending { it.updatedAt }.take(12)
        val title = if (all) "Conversations" else p?.name ?: "Hermes"
        provideContent {
            GlanceTheme(colors = HermesWidgetColors) {
                Card {
                    Column(GlanceModifier.fillMaxSize()) {
                        Header(title, if (all) "Tous les agents" else "Conversations récentes", onRefresh = true)
                        Spacer(GlanceModifier.height(6.dp))
                        if (list.isEmpty()) {
                            Text(
                                "Ouvrez l'appli pour charger les conversations.",
                                style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = 12.sp),
                                modifier = GlanceModifier.padding(vertical = 8.dp),
                            )
                        } else LazyColumn(GlanceModifier.fillMaxSize()) {
                            items(list, itemId = { (it.profileId + it.key).hashCode().toLong() }) { c ->
                                RecentRow(context, c, snap.status[c.key], if (all) snap.names[c.profileId] else null)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RecentRow(ctx: Context, c: WConv, status: String?, agent: String?) {
    Row(
        GlanceModifier.fillMaxWidth().padding(vertical = 7.dp, horizontal = 2.dp)
            .clickable(actionStartActivity(WidgetActions.intent(ctx, WidgetActions.OPEN, c.profileId, c.key))),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(GlanceModifier.defaultWeight()) {
            Text(
                c.title.ifBlank { "Conversation" }, maxLines = 1,
                style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = 13.sp, fontWeight = if (status != null) FontWeight.Medium else FontWeight.Normal),
            )
            Text(
                listOfNotNull(agent, ago(c.updatedAt)).joinToString(" · "), maxLines = 1,
                style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = 11.sp),
            )
        }
        Spacer(GlanceModifier.width(8.dp))
        Box(GlanceModifier.size(18.dp), contentAlignment = Alignment.Center) {
            when (status) {
                "running" -> CircularProgressIndicator(GlanceModifier.size(14.dp), color = Brand)
                "waiting" -> Text("!", style = TextStyle(color = Warning, fontSize = 16.sp, fontWeight = FontWeight.Bold))
                "done" -> Box(GlanceModifier.size(8.dp).cornerRadius(4.dp).background(Brand)) {}
                else -> {}
            }
        }
    }
}

private fun ago(ts: Long): String {
    val m = (System.currentTimeMillis() - ts) / 60_000
    return when {
        ts <= 0 -> ""
        m < 1 -> "à l'instant"
        m < 60 -> "il y a $m min"
        m < 24 * 60 -> "il y a ${m / 60} h"
        m < 7 * 24 * 60 -> "il y a ${m / (24 * 60)} j"
        else -> java.text.SimpleDateFormat("d MMM", java.util.Locale.FRANCE).format(java.util.Date(ts))
    }
}

class RecentsWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = RecentsWidget()
    override fun onDeleted(context: Context, appWidgetIds: IntArray) { super.onDeleted(context, appWidgetIds); WidgetStore.removeConfigs(context, appWidgetIds) }
}

// ---------------------------------------------------------------- Statistiques

/**
 * Consommation d'un agent (ou de tous) sur 7, 30 ou 90 jours : jetons, coût, conversations et
 * appels au modèle (GET /api/analytics/usage). Rafraîchie toutes les 3 h si le serveur est
 * joignable ; sinon, les dernières valeurs connues restent affichées avec leur date.
 */
class StatsWidget : GlanceAppWidget() {
    companion object {
        @Volatile var forceNext = false
        private const val FRESH_MS = 30 * 60_000L
    }

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val cfg = WidgetStore.config(context, widgetId(context, id))
        val all = cfg.profileId == WidgetStore.ALL
        val targets = (if (all) profiles(context) else listOfNotNull(resolveProfile(context, cfg)))
            .filter { it.serverType == ServerType.WEB }
            .distinctBy { listOf(it.baseUrl.trim().trimEnd('/'), it.username, it.hermesProfile.trim()) }
        val force = forceNext.also { forceNext = false }
        val now = System.currentTimeMillis()
        val per = targets.associateWith { p ->
            val key = WidgetStore.statsKey(p.id, cfg.days)
            val cached = WidgetStore.snapshot(context).stats[key]
            if (!force && cached != null && now - cached.at < FRESH_MS) cached
            else fetch(context, p, cfg.days)?.also { s -> WidgetStore.update(context) { it.copy(stats = it.stats + (key to s)) } } ?: cached
        }
        val known = per.values.filterNotNull()
        val tokens = known.sumOf { it.tokens }
        val cost = known.mapNotNull { it.cost }.takeIf { it.isNotEmpty() }?.sum()
        val sessions = known.mapNotNull { it.sessions }.takeIf { it.isNotEmpty() }?.sum()
        val calls = known.mapNotNull { it.apiCalls }.takeIf { it.isNotEmpty() }?.sum()
        val oldest = known.minOfOrNull { it.at }
        val title = if (all) "Tous les agents" else targets.firstOrNull()?.name ?: "Hermes"
        val ranked = if (all) per.entries.filter { it.value != null }.sortedByDescending { it.value!!.tokens }.take(3) else emptyList()
        provideContent {
            GlanceTheme(colors = HermesWidgetColors) {
                Card(GlanceModifier.clickable(actionStartActivity(WidgetActions.intent(context, WidgetActions.NEW, if (all) null else targets.firstOrNull()?.id)))) {
                    Column(GlanceModifier.fillMaxSize()) {
                        Header(title, "Consommation · ${cfg.days} derniers jours", onRefresh = true)
                        Spacer(GlanceModifier.height(8.dp))
                        if (known.isEmpty()) {
                            Text(
                                if (targets.isEmpty()) "Aucun agent Hermes Web." else "Serveur injoignable pour l'instant.",
                                style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = 12.sp),
                            )
                        } else {
                            Text(tokensText(tokens), style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = 26.sp, fontWeight = FontWeight.Bold))
                            Text(
                                listOfNotNull(
                                    cost?.let { String.format(java.util.Locale.FRANCE, "%.2f $", it) },
                                    sessions?.let { "$it conversation${if (it > 1) "s" else ""}" },
                                    calls?.let { "$it appel${if (it > 1) "s" else ""} au modèle" },
                                ).joinToString(" · "),
                                maxLines = 2, style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = 12.sp),
                            )
                            ranked.forEach { (p, s) ->
                                Row(GlanceModifier.fillMaxWidth().padding(top = 4.dp)) {
                                    Text(p.name, maxLines = 1, modifier = GlanceModifier.defaultWeight(), style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = 12.sp))
                                    Text(tokensText(s!!.tokens), style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = 12.sp))
                                }
                            }
                            Spacer(GlanceModifier.defaultWeight())
                            oldest?.let {
                                Text(
                                    "Mis à jour " + ago(it), maxLines = 1,
                                    style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = 10.sp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    /** Lecture directe sur le serveur (connexion dédiée, fermée aussitôt) ; null si injoignable. */
    private suspend fun fetch(ctx: Context, p: Profile, days: Int): WStats? = withContext(Dispatchers.IO) {
        withTimeoutOrNull(20_000) {
            runCatching {
                val client = HermesWebClient(p.baseUrl, p.username, p.password)
                try {
                    HermesWebBackend(client, p.hermesProfile).usage(days)
                } finally {
                    client.close(logout = true)
                }
            }.getOrNull()
        }?.let { u -> WStats(u.tokens, u.cost, u.sessions, u.apiCalls, days, System.currentTimeMillis()) }
    }
}

internal fun tokensText(t: Long): String = when {
    t >= 1_000_000_000 -> String.format(java.util.Locale.FRANCE, "%.1f Md jetons", t / 1e9)
    t >= 1_000_000 -> String.format(java.util.Locale.FRANCE, "%.1f M jetons", t / 1e6)
    t >= 1_000 -> String.format(java.util.Locale.FRANCE, "%.1f k jetons", t / 1e3)
    else -> "$t jetons"
}

class StatsWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = StatsWidget()
    override fun onDeleted(context: Context, appWidgetIds: IntArray) { super.onDeleted(context, appWidgetIds); WidgetStore.removeConfigs(context, appWidgetIds) }
}

// ---------------------------------------------------------------- Note

/** Couleurs proposées pour la note (fond, texte). */
internal val NoteColors = listOf(
    Color(0xFFFFF4B8) to Color(0xFF3A3000),
    Color(0xFFDDE3FF) to Color(0xFF0B1660),
    Color(0xFFD8F5E3) to Color(0xFF0D3B22),
    Color(0xFFFFDCDC) to Color(0xFF5A1010),
    Color(0xFF14142B) to Color(0xFFF2F2F2),
)

/** Petite note personnelle ; un appui l'ouvre pour la modifier. */
class NoteWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val wid = widgetId(context, id)
        val cfg = WidgetStore.config(context, wid)
        val (bg, fg) = NoteColors[cfg.noteColor.coerceIn(0, NoteColors.lastIndex)]
        val size = listOf(13, 16, 20, 26)[cfg.noteSize.coerceIn(0, 3)]
        val edit = Intent(context, WidgetConfigActivity::class.java)
            .setData(Uri.parse("hermesconnector://widget/note/$wid"))
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, wid)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        provideContent {
            Box(
                GlanceModifier.fillMaxSize().cornerRadius(18.dp).background(bg).padding(14.dp).clickable(actionStartActivity(edit)),
            ) {
                Column(GlanceModifier.fillMaxSize()) {
                    if (cfg.noteTitle.isNotBlank()) {
                        Text(cfg.noteTitle, maxLines = 1, style = TextStyle(color = androidx.glance.unit.ColorProvider(fg), fontSize = (size - 1).sp, fontWeight = FontWeight.Bold))
                        Spacer(GlanceModifier.height(4.dp))
                    }
                    Text(
                        cfg.note.ifBlank { "Touchez pour écrire une note." },
                        style = TextStyle(color = androidx.glance.unit.ColorProvider(fg.copy(alpha = if (cfg.note.isBlank()) 0.6f else 1f)), fontSize = size.sp),
                    )
                }
            }
        }
    }
}

class NoteWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = NoteWidget()
    override fun onDeleted(context: Context, appWidgetIds: IntArray) { super.onDeleted(context, appWidgetIds); WidgetStore.removeConfigs(context, appWidgetIds) }
}
