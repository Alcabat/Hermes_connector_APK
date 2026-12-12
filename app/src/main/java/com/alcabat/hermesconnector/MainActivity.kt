package com.alcabat.hermesconnector

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import com.alcabat.hermesconnector.ui.ChatScreen
import com.alcabat.hermesconnector.ui.ChatViewModel
import com.alcabat.hermesconnector.ui.FileActions
import com.alcabat.hermesconnector.ui.HermesTheme
import com.alcabat.hermesconnector.ui.AgentSettingsScreen
import com.alcabat.hermesconnector.ui.ProfileEditScreen
import com.alcabat.hermesconnector.ui.ProfilesScreen
import com.alcabat.hermesconnector.ui.Screen
import com.alcabat.hermesconnector.util.Files
import com.alcabat.hermesconnector.util.Notifier

class MainActivity : ComponentActivity() {
    private val vm: ChatViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Plantage précédent non consulté (ex. dans un widget en arrière-plan) : on affiche le rapport.
        if (savedInstanceState == null && CrashReporter.file(this).exists()) startActivity(Intent(this, CrashActivity::class.java))
        enableEdgeToEdge()
        // Option « bloquer les captures d'écran » : appliquée avant le premier affichage, puis suivie.
        val appSettings = (application as HermesApp).settings.settings
        secure(appSettings.value.blockScreenshots)
        lifecycleScope.launch {
            appSettings.collect { secure(it.blockScreenshots) }
        }
        if (savedInstanceState == null) { handleShare(intent); handleWidget(intent) }

        setContent {
            val settings by vm.settings.collectAsState()
            // Barres système (icônes claires ou foncées) accordées au thème choisi, pas seulement au téléphone.
            val systemDark = androidx.compose.foundation.isSystemInDarkTheme()
            val dark = when (settings.theme) {
                com.alcabat.hermesconnector.data.ThemeMode.AUTO -> systemDark
                com.alcabat.hermesconnector.data.ThemeMode.LIGHT -> false
                com.alcabat.hermesconnector.data.ThemeMode.DARK -> true
            }
            LaunchedEffect(dark) {
                val t = android.graphics.Color.TRANSPARENT
                val style = if (dark) androidx.activity.SystemBarStyle.dark(t) else androidx.activity.SystemBarStyle.light(t, t)
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
            }
            HermesTheme(settings) {
                val screen by vm.screen.collectAsState()
                val toast by vm.toast.collectAsState()
                val needVpn by vm.needVpnPermission.collectAsState()
                // Notifications (Android 13+) : demandées une seule fois, au premier lancement.
                val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
                LaunchedEffect(Unit) {
                    val prefs = getSharedPreferences("ui", MODE_PRIVATE)
                    if (Build.VERSION.SDK_INT >= 33 && !Notifier.permitted(this@MainActivity) && !prefs.getBoolean("notif_asked", false)) {
                        prefs.edit().putBoolean("notif_asked", true).apply()
                        notifLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                    }
                }
                val needLocal by vm.needLocalNetwork.collectAsState()
                val localLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
                    vm.onLocalNetworkPermissionResult(ok)
                }
                LaunchedEffect(needLocal) {
                    if (needLocal) localLauncher.launch(com.alcabat.hermesconnector.util.LocalNetwork.PERMISSION)
                }

                val vpnLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
                    vm.onVpnPermissionResult(r.resultCode == RESULT_OK)
                }
                LaunchedEffect(needVpn) {
                    if (needVpn) {
                        val i = vm.wireGuard.permissionIntent()
                        if (i != null) vpnLauncher.launch(i) else vm.onVpnPermissionResult(true)
                    }
                }
                LaunchedEffect(toast) {
                    toast?.let { Toast.makeText(this@MainActivity, it, Toast.LENGTH_LONG).show(); vm.consumeToast() }
                }

                val actions = remember {
                    FileActions(
                        save = { name, mime, data ->
                            runCatching { Files.saveToDownloads(this, name, mime, data) }
                                .onSuccess { vm.showToast("Enregistré dans Téléchargements/Hermes/$name") }
                                .onFailure { vm.showToast("Échec de l'enregistrement : ${it.message}") }
                        },
                        share = { name, mime, data ->
                            runCatching { Files.share(this, name, mime, data) }.onFailure { vm.showToast("Partage impossible : ${it.message}") }
                        },
                        open = { name, mime, data ->
                            runCatching { Files.open(this, name, mime, data) }.onFailure { vm.showToast("Aucune application pour ouvrir ce fichier") }
                        },
                        loadRemote = { path -> vm.downloadServerFile(path) },
                    )
                }

                BackHandler(enabled = screen != Screen.Chat) { vm.back() }
                when (val s = screen) {
                    Screen.Chat -> ChatScreen(vm, actions)
                    Screen.Profiles -> ProfilesScreen(vm)
                    is Screen.EditProfile -> ProfileEditScreen(vm, s.profile, s.isNew)
                    Screen.AgentSettings -> AgentSettingsScreen(vm)
                    Screen.AppSettings -> com.alcabat.hermesconnector.ui.AppSettingsScreen(vm)
                }
            }
        }
    }

    /** Écran noir en capture / enregistrement et dans les applis récentes. */
    private fun secure(on: Boolean) {
        if (on) window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        else window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
    }

    override fun onStart() {
        super.onStart()
        (application as HermesApp).foreground = true
        Notifier.clear(this)
        vm.onForeground()
    }

    override fun onStop() {
        (application as HermesApp).foreground = false
        vm.stopVoice(send = false)
        super.onStop()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleShare(intent)
        handleWidget(intent)
    }

    /** Bouton d'un widget : appel, nouvelle conversation ou ouverture d'une conversation. */
    private fun handleWidget(intent: Intent?) {
        val kind = intent?.getStringExtra(com.alcabat.hermesconnector.widget.WidgetActions.EXTRA_KIND) ?: return
        intent.removeExtra(com.alcabat.hermesconnector.widget.WidgetActions.EXTRA_KIND)
        // Une autre appli peut viser MainActivity avec ces extras : seuls nos widgets ont le jeton.
        if (!com.alcabat.hermesconnector.widget.WidgetActions.verify(this, intent)) return
        vm.openFromWidget(
            kind,
            intent.getStringExtra(com.alcabat.hermesconnector.widget.WidgetActions.EXTRA_PROFILE),
            intent.getStringExtra(com.alcabat.hermesconnector.widget.WidgetActions.EXTRA_KEY),
        )
    }

    /** Fichiers partagés depuis une autre application → ajoutés en pièces jointes. */
    private fun handleShare(intent: Intent?) {
        intent ?: return
        val uris: List<Uri> = when (intent.action) {
            Intent.ACTION_SEND -> listOfNotNull(
                if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                else @Suppress("DEPRECATION") intent.getParcelableExtra(Intent.EXTRA_STREAM)
            )
            Intent.ACTION_SEND_MULTIPLE ->
                if (Build.VERSION.SDK_INT >= 33) intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
                else @Suppress("DEPRECATION") intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM).orEmpty()
            else -> emptyList()
        }
        // Seuls les contenus fournis par une autre appli sont acceptés : un « partage » de
        // file:///data/… ou de notre propre FileProvider ferait lire à l'appli ses fichiers privés.
        val safe = uris.filter { it.scheme == "content" && it.authority != "$packageName.files" }
        if (safe.size < uris.size) vm.showToast("Fichier refusé : source non autorisée")
        if (safe.isNotEmpty()) vm.addAttachments(safe)
    }
}
