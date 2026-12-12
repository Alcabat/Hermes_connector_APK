package com.alcabat.hermesconnector.widget

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalSize
import androidx.glance.currentState
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.datastore.preferences.core.longPreferencesKey
import kotlinx.coroutines.sync.Mutex
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.NetworkType
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.alcabat.hermesconnector.net.HermesWebException
import kotlinx.coroutines.sync.withLock
import androidx.glance.action.ActionParameters
import androidx.glance.action.clickable
import androidx.glance.appwidget.CircularProgressIndicator
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.lazy.LazyColumn
import androidx.glance.appwidget.lazy.items
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.color.ColorProvider
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxHeight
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
    private const val EXTRA_TOKEN = "widget_token"
    @Volatile private var token: String? = null

    /**
     * Jeton secret propre à l'installation, joint aux boutons des widgets : MainActivity étant
     * exportée, une autre appli pourrait sinon imiter un bouton (changer d'agent, lancer un appel
     * qui ouvre le micro). Les extras d'un PendingIntent ne sont lisibles par aucune autre appli.
     */
    private fun token(ctx: Context): String = token ?: synchronized(this) {
        token ?: ctx.getSharedPreferences("widget_secret", Context.MODE_PRIVATE).let { prefs ->
            prefs.getString("token", null) ?: java.security.SecureRandom().let { r ->
                ByteArray(32).also(r::nextBytes).joinToString("") { "%02x".format(it) }
            }.also { prefs.edit().putString("token", it).apply() }
        }.also { token = it }
    }

    /** Vrai si l'intent vient bien d'un widget de l'appli (comparaison à temps constant). */
    fun verify(ctx: Context, intent: Intent): Boolean {
        val got = intent.getStringExtra(EXTRA_TOKEN) ?: return false
        return java.security.MessageDigest.isEqual(got.toByteArray(), token(ctx).toByteArray())
    }

    fun intent(ctx: Context, kind: String, profileId: String?, key: String? = null): Intent =
        Intent(ctx, MainActivity::class.java)
            // Données distinctes par bouton : sinon Android fusionne les PendingIntent.
            .setData(Uri.parse("hermesconnector://widget/$kind/${profileId.orEmpty()}/${key.orEmpty()}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .putExtra(EXTRA_KIND, kind).putExtra(EXTRA_PROFILE, profileId).putExtra(EXTRA_KEY, key)
            .putExtra(EXTRA_TOKEN, token(ctx))

    /**
     * Redessine tous les widgets. Chaque widget est retrouvé par son récepteur (manifeste) et non par
     * la table interne de Glance, qui peut désigner une autre classe après une mise à jour de l'appli.
     */
    suspend fun refreshAll(ctx: Context) {
        WidgetStore.touch()
        val awm = AppWidgetManager.getInstance(ctx)
        val gm = GlanceAppWidgetManager(ctx)
        // La note ne dépend que de ses propres réglages (redessinée par refreshOne à l'enregistrement).
        kinds().filter { it.first != NoteWidgetReceiver::class.java }.forEach { (receiver, make) ->
            val ids = runCatching { awm.getAppWidgetIds(ComponentName(ctx, receiver)) }.getOrDefault(IntArray(0))
            if (ids.isEmpty()) return@forEach
            val w = make()
            ids.forEach { id -> runCatching { push(ctx, w, gm.getGlanceIdBy(id)) } }
        }
    }

    /** Redessine un widget avec la bonne classe d'après son récepteur. */
    suspend fun refreshOne(ctx: Context, appWidgetId: Int) {
        WidgetStore.touch()
        val cls = AppWidgetManager.getInstance(ctx).getAppWidgetInfo(appWidgetId)?.provider?.className ?: return
        val make = kinds().firstOrNull { it.first.name == cls }?.second ?: return
        runCatching { push(ctx, make(), GlanceAppWidgetManager(ctx).getGlanceIdBy(appWidgetId)) }
    }

    private fun kinds(): List<Pair<Class<*>, () -> GlanceAppWidget>> = listOf(
        QuickWidgetReceiver::class.java to { QuickWidget() },
        RecentsWidgetReceiver::class.java to { RecentsWidget() },
        StatsWidgetReceiver::class.java to { StatsWidget() },
        NoteWidgetReceiver::class.java to { NoteWidget() },
    )
}

/** Version courante des données des widgets (relue à chaque changement). */
@Composable
private fun storeVersion(): Long = WidgetStore.changes.collectAsState().value + (currentState(VERSION_KEY) ?: 0L)

private suspend fun widgetId(ctx: Context, id: GlanceId) = runCatching { GlanceAppWidgetManager(ctx).getAppWidgetId(id) }.getOrDefault(AppWidgetManager.INVALID_APPWIDGET_ID)

private fun profiles(ctx: Context): List<Profile> = (ctx.applicationContext as HermesApp).profiles.profiles.value

/** Agent du widget : celui choisi, sinon l'agent actif de l'appli. */
private fun resolveProfile(ctx: Context, c: WidgetConfig): Profile? {
    val repo = (ctx.applicationContext as HermesApp).profiles
    return repo.get(c.profileId) ?: repo.get(repo.activeId.value) ?: profiles(ctx).firstOrNull()
}

@Composable
private fun Card(modifier: GlanceModifier = GlanceModifier, pad: androidx.compose.ui.unit.Dp = 12.dp, content: @Composable () -> Unit) {
    Box(
        GlanceModifier.fillMaxSize().cornerRadius(18.dp).background(GlanceTheme.colors.widgetBackground).padding(pad).then(modifier),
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

/** Bouton ↻ : relecture forcée pour ce widget (stats), puis redessin de tous les widgets. */
class RefreshAction : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        StatsRefreshWorker.enqueue(context, force = true)
        WidgetActions.refreshAll(context)
    }
}

/** Clés d'état Glance : changer leur valeur garantit le redessin d'une session déjà ouverte. */
private val VERSION_KEY = longPreferencesKey("v")

/** Pousse un changement dans la session Glance du widget (si elle tourne) puis le redessine. */
private suspend fun push(ctx: Context, w: GlanceAppWidget, id: GlanceId) {
    runCatching { updateAppWidgetState(ctx, id) { it[VERSION_KEY] = System.nanoTime() } }
    runCatching { w.update(ctx, id) }
}

// ---------------------------------------------------------------- Accès rapide

/** Deux boutons : appel vocal ou conversation écrite, sur une nouvelle conversation avec l'agent choisi. */
class QuickWidget : GlanceAppWidget() {
    override val sizeMode: SizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val wid = widgetId(context, id)
        provideContent {
            val v = storeVersion()
            val p = remember(v) { resolveProfile(context, WidgetStore.config(context, wid)) }
            val size = LocalSize.current
            val narrow = size.width < 100.dp
            val vertical = size.width < size.height * 1.6f
            val low = size.height < 90.dp
            // Texte sur les boutons seulement s'il y a la place.
            val labels = if (vertical) !narrow else size.width >= 200.dp
            val web = p?.serverType == ServerType.WEB
            GlanceTheme(colors = HermesWidgetColors) {
                Card(pad = if (narrow || low) 6.dp else 12.dp) {
                    Column(GlanceModifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                        if (!narrow && size.height >= 120.dp) {
                            Header(p?.name ?: "Hermes", if (p == null) "Aucun agent configuré" else "Nouvelle conversation")
                            Spacer(GlanceModifier.height(10.dp))
                        } else if (!low) {
                            Text(
                                p?.name ?: "Hermes", maxLines = 1,
                                style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = 11.sp, fontWeight = FontWeight.Medium),
                                modifier = GlanceModifier.padding(bottom = 4.dp),
                            )
                        }
                        val call = actionStartActivity(WidgetActions.intent(context, WidgetActions.CALL, p?.id))
                        val write = actionStartActivity(WidgetActions.intent(context, WidgetActions.NEW, p?.id))
                        if (vertical) {
                            Column(GlanceModifier.fillMaxWidth().defaultWeight()) {
                                if (web) {
                                    QuickButton(R.drawable.ic_w_call, "Appeler".takeIf { labels }, true, GlanceModifier.fillMaxWidth().defaultWeight().clickable(call))
                                    Spacer(GlanceModifier.height(6.dp))
                                }
                                QuickButton(R.drawable.ic_w_chat, "Écrire".takeIf { labels }, !web, GlanceModifier.fillMaxWidth().defaultWeight().clickable(write))
                            }
                        } else {
                            Row(GlanceModifier.fillMaxWidth().defaultWeight(), verticalAlignment = Alignment.CenterVertically) {
                                // Sur une seule rangée, le nom de l'agent se met à gauche s'il y a la place.
                                if (low && size.width >= 250.dp) {
                                    Text(
                                        p?.name ?: "Hermes", maxLines = 2,
                                        style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = 13.sp, fontWeight = FontWeight.Medium),
                                        modifier = GlanceModifier.defaultWeight().padding(horizontal = 6.dp),
                                    )
                                }
                                if (web) {
                                    QuickButton(R.drawable.ic_w_call, "Appeler".takeIf { labels }, true, GlanceModifier.defaultWeight().fillMaxHeight().clickable(call))
                                    Spacer(GlanceModifier.width(6.dp))
                                }
                                QuickButton(R.drawable.ic_w_chat, "Écrire".takeIf { labels }, !web, GlanceModifier.defaultWeight().fillMaxHeight().clickable(write))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun QuickButton(icon: Int, label: String?, primary: Boolean, modifier: GlanceModifier) {
    val bg = if (primary) GlanceTheme.colors.primary else GlanceTheme.colors.secondaryContainer
    val fg = if (primary) GlanceTheme.colors.onPrimary else GlanceTheme.colors.onSecondaryContainer
    Row(
        modifier.cornerRadius(20.dp).background(bg).padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Image(ImageProvider(icon), label ?: "", GlanceModifier.size(20.dp), colorFilter = ColorFilter.tint(fg))
        if (label != null) {
            Spacer(GlanceModifier.width(6.dp))
            Text(label, maxLines = 1, style = TextStyle(color = fg, fontSize = 14.sp, fontWeight = FontWeight.Medium))
        }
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
    override val sizeMode: SizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val wid = widgetId(context, id)
        provideContent {
            val v = storeVersion()
            val cfg = remember(v) { WidgetStore.config(context, wid) }
            val snap = remember(v) { WidgetStore.snapshot(context) }
            val all = cfg.profileId == WidgetStore.ALL
            val p = if (all) null else remember(v) { resolveProfile(context, cfg) }
            val list = (if (all) snap.recents.values.flatten() else snap.recents[p?.id].orEmpty())
                .sortedByDescending { it.updatedAt }.take(12)
            val title = if (all) "Conversations" else p?.name ?: "Hermes"
            val rsize = LocalSize.current
            val small = rsize.height < 100.dp || rsize.width < 150.dp
            GlanceTheme(colors = HermesWidgetColors) {
                Card(pad = if (small) 6.dp else 12.dp) {
                    Column(GlanceModifier.fillMaxSize()) {
                        if (!small) {
                            Header(title, if (all) "Tous les agents" else "Conversations récentes", onRefresh = true)
                            Spacer(GlanceModifier.height(6.dp))
                        }
                        if (list.isEmpty()) {
                            Text(
                                "Ouvrez l'appli pour charger les conversations.",
                                style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = 12.sp),
                                modifier = GlanceModifier.padding(vertical = if (small) 2.dp else 8.dp),
                            )
                        } else LazyColumn(GlanceModifier.fillMaxSize()) {
                            items(list, itemId = { (it.profileId + it.key).hashCode().toLong() }) { c ->
                                RecentRow(context, c, snap.status[c.key], if (all) snap.names[c.profileId] else null, compact = small)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RecentRow(ctx: Context, c: WConv, status: String?, agent: String?, compact: Boolean = false) {
    Row(
        GlanceModifier.fillMaxWidth().padding(vertical = if (compact) 3.dp else 7.dp, horizontal = 2.dp)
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
        private const val FRESH_MS = 30 * 60_000L
        /** Après un échec, pas de nouvel essai automatique avant ce délai (le serveur limite les connexions). */
        private const val RETRY_MS = 5 * 60_000L
        private val lock = Mutex()
        private val lastTry = mutableMapOf<String, Long>()
        /** Une connexion par agent, gardée ouverte : pas de nouvelle authentification à chaque lecture. */
        private val clients = mutableMapOf<String, Pair<String, HermesWebClient>>()

        private fun clientFor(p: Profile): HermesWebClient {
            val fp = listOf(p.baseUrl.trim(), p.username, p.password.hashCode().toString(), p.connectionMode.name, com.alcabat.hermesconnector.net.TrustStore.version).joinToString("|")
            clients[p.id]?.let { (f, c) -> if (f == fp) return c else c.close(logout = true) }
            return HermesWebClient(p.baseUrl, p.username, p.password, tunneled = p.connectionMode != com.alcabat.hermesconnector.data.ConnectionMode.DIRECT).also { clients[p.id] = fp to it }
        }

        /** Vrai pendant une lecture (affiche « Mise à jour… »). */
        val refreshing = kotlinx.coroutines.flow.MutableStateFlow(false)

        /** Agents visés par un widget de stats. */
        fun targetsOf(ctx: Context, cfg: WidgetConfig): List<Profile> =
            (if (cfg.profileId == WidgetStore.ALL) profiles(ctx) else listOfNotNull(resolveProfile(ctx, cfg)))
                .filter { it.serverType == ServerType.WEB }
                .distinctBy { listOf(it.baseUrl.trim().trimEnd('/'), it.username, it.hermesProfile.trim()) }

        fun isStale(s: WStats?) = s == null || System.currentTimeMillis() - s.at > FRESH_MS

        /** Relit sur le serveur les valeurs périmées (une seule lecture à la fois). */
        suspend fun refresh(ctx: Context, targets: List<Profile>, days: Int, force: Boolean) = lock.withLock {
            val snap = WidgetStore.snapshot(ctx)
            targets.forEach { p ->
                val key = WidgetStore.statsKey(p.id, days)
                val now = System.currentTimeMillis()
                val last = lastTry[key] ?: 0L
                val due = if (force) now - last > 3_000 else isStale(snap.stats[key]) && now - last > RETRY_MS
                if (!due) return@forEach
                lastTry[key] = now
                val r = fetch(p, days)
                WidgetStore.update(ctx) { st ->
                    r.fold(
                        { s -> st.copy(stats = st.stats + (key to s), statsError = st.statsError - key) },
                        { e -> st.copy(statsError = st.statsError + (key to (e.message ?: "Erreur inconnue").take(120))) },
                    )
                }
            }
        }

        private suspend fun fetch(p: Profile, days: Int): Result<WStats> = withContext(Dispatchers.IO) {
            val r = withTimeoutOrNull(25_000) {
                runCatching { HermesWebBackend(clientFor(p), p.hermesProfile).usage(days) ?: throw HermesWebException("Statistiques non publiées par ce serveur.") }
            } ?: Result.failure(HermesWebException("Délai dépassé : serveur injoignable ?"))
            r.onFailure { clients.remove(p.id)?.second?.close(logout = false) }
                .map { u -> WStats(u.tokens, u.cost, u.sessions, u.apiCalls, days, System.currentTimeMillis()) }
        }
    }

    override val sizeMode: SizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val wid = widgetId(context, id)
        provideContent {
            val v = storeVersion()
            val cfg = remember(v) { WidgetStore.config(context, wid) }
            val snap = remember(v) { WidgetStore.snapshot(context) }
            val all = cfg.profileId == WidgetStore.ALL
            val targets = remember(v) { targetsOf(context, cfg) }
            val per = targets.associateWith { snap.stats[WidgetStore.statsKey(it.id, cfg.days)] }
            val error = targets.firstNotNullOfOrNull { snap.statsError[WidgetStore.statsKey(it.id, cfg.days)] }
            val loading = refreshing.collectAsState().value
            // La lecture réseau se fait dans une tâche WorkManager (indépendante de la durée de vie
            // de l'affichage) : demandée ici si les valeurs sont périmées, ou par le bouton ↻.
            val targetIds = targets.map { it.id }
            LaunchedEffect(targetIds, cfg.days) {
                if (per.values.any { isStale(it) }) StatsRefreshWorker.enqueue(context, force = false)
            }
            val known = per.values.filterNotNull()
            val tokens = known.sumOf { it.tokens }
            val cost = known.mapNotNull { it.cost }.takeIf { it.isNotEmpty() }?.sum()
            val sessions = known.mapNotNull { it.sessions }.takeIf { it.isNotEmpty() }?.sum()
            val calls = known.mapNotNull { it.apiCalls }.takeIf { it.isNotEmpty() }?.sum()
            val oldest = known.minOfOrNull { it.at }
            val title = if (all) "Tous les agents" else targets.firstOrNull()?.name ?: "Hermes"
            val ranked = if (all) per.entries.filter { it.value != null }.sortedByDescending { it.value!!.tokens }.take(3) else emptyList()
            val size = LocalSize.current
            val compact = size.height < 160.dp || size.width < 160.dp
            GlanceTheme(colors = HermesWidgetColors) {
                Card(
                    GlanceModifier.clickable(actionStartActivity(WidgetActions.intent(context, WidgetActions.NEW, if (all) null else targets.firstOrNull()?.id))),
                    pad = if (compact) 9.dp else 12.dp,
                ) {
                    Column(GlanceModifier.fillMaxSize()) {
                        Header(title, "${cfg.days} derniers jours", onRefresh = true)
                        Spacer(GlanceModifier.height(if (compact) 4.dp else 8.dp))
                        if (known.isEmpty()) {
                            Text(
                                when {
                                    targets.isEmpty() -> "Aucun agent Hermes Web."
                                    loading -> "Chargement…"
                                    error != null -> "Échec : $error"
                                    else -> "En attente du serveur…"
                                },
                                style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = 12.sp),
                            )
                        } else {
                            Text(
                                tokensText(tokens), maxLines = 1,
                                style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = if (compact) 20.sp else 26.sp, fontWeight = FontWeight.Bold),
                            )
                            Text(
                                listOfNotNull(
                                    cost?.let { String.format(java.util.Locale.FRANCE, "%.2f $", it) },
                                    sessions?.let { "$it conversation${if (it > 1) "s" else ""}" },
                                    calls?.takeUnless { compact }?.let { "$it appel${if (it > 1) "s" else ""} au modèle" },
                                ).joinToString(" · "),
                                maxLines = 2, style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = 12.sp),
                            )
                            if (!compact) ranked.forEach { (p, s) ->
                                Row(GlanceModifier.fillMaxWidth().padding(top = 4.dp)) {
                                    Text(p.name, maxLines = 1, modifier = GlanceModifier.defaultWeight(), style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = 12.sp))
                                    Text(tokensText(s!!.tokens), style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = 12.sp))
                                }
                            }
                            Spacer(GlanceModifier.defaultWeight())
                            if (!loading && error != null) {
                                Text("⚠ $error", maxLines = if (compact) 1 else 2, style = TextStyle(color = Warning, fontSize = 10.sp))
                            }
                            (if (loading) "Mise à jour…" else oldest?.let { "Mis à jour " + ago(it) })?.let {
                                Text(it, maxLines = 1, style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = 10.sp))
                            }
                        }
                    }
                }
            }
        }
    }

}

internal fun tokensText(t: Long): String = when {
    t >= 1_000_000_000 -> String.format(java.util.Locale.FRANCE, "%.1f Md jetons", t / 1e9)
    t >= 1_000_000 -> String.format(java.util.Locale.FRANCE, "%.1f M jetons", t / 1e6)
    t >= 1_000 -> String.format(java.util.Locale.FRANCE, "%.1f k jetons", t / 1e3)
    else -> "$t jetons"
}

/** Lecture des stats en tâche de fond, pour tous les widgets de stats posés. */
class StatsRefreshWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val ctx = applicationContext
        val force = inputData.getBoolean(KEY_FORCE, false)
        val ids = runCatching { AppWidgetManager.getInstance(ctx).getAppWidgetIds(ComponentName(ctx, StatsWidgetReceiver::class.java)) }.getOrDefault(IntArray(0))
        StatsWidget.refreshing.value = true
        WidgetStore.touch()
        try {
            // Regroupé par période : chaque agent n'est lu qu'une fois par période.
            ids.map { WidgetStore.config(ctx, it) }.groupBy { it.days }.forEach { (days, cfgs) ->
                val targets = cfgs.flatMap { StatsWidget.targetsOf(ctx, it) }.distinctBy { it.id }
                StatsWidget.refresh(ctx, targets, days, force)
            }
        } finally {
            StatsWidget.refreshing.value = false
        }
        WidgetActions.refreshAll(ctx)
        return Result.success()
    }

    companion object {
        private const val KEY_FORCE = "force"
        fun enqueue(ctx: Context, force: Boolean) {
            // Lecture automatique : seulement avec un réseau (pas de réveil ni d'attente inutile hors
            // connexion). Le bouton ↻ part tout de suite, pour afficher l'erreur le cas échéant.
            val req = OneTimeWorkRequestBuilder<StatsRefreshWorker>().setInputData(workDataOf(KEY_FORCE to force))
                .apply { if (!force) setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()) }
                .build()
            runCatching {
                WorkManager.getInstance(ctx).enqueueUniqueWork(
                    "hermes-stats-refresh", if (force) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP, req,
                )
            }
        }
    }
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
        val edit = Intent(context, WidgetConfigActivity::class.java)
            .setData(Uri.parse("hermesconnector://widget/note/$wid"))
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, wid)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        provideContent {
            val v = storeVersion()
            val cfg = remember(v) { WidgetStore.config(context, wid) }
            val (bg, fg) = NoteColors[cfg.noteColor.coerceIn(0, NoteColors.lastIndex)]
            val size = listOf(13, 16, 20, 26)[cfg.noteSize.coerceIn(0, 3)]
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
