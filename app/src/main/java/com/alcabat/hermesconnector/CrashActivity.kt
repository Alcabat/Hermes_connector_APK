package com.alcabat.hermesconnector

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import kotlin.system.exitProcess

/**
 * Capture des plantages : la trace est écrite dans un fichier privé de l'appli puis affichée par
 * [CrashActivity] (processus séparé), avec Copier / Partager. Rien n'est envoyé automatiquement.
 * La trace ne contient que la pile d'appels, la version de l'appli et le modèle d'Android.
 */
object CrashReporter {
    private const val FILE = "last-crash.txt"
    fun file(ctx: Context) = File(ctx.filesDir, FILE)

    fun install(ctx: Context) {
        if (isCrashProcess()) return
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, e ->
            runCatching {
                file(ctx).writeText(report(ctx, thread, e))
                ctx.startActivity(Intent(ctx, CrashActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
            }
            // Le système affiche sinon « L'appli s'est arrêtée » : on termine proprement.
            if (previous != null && !file(ctx).exists()) previous.uncaughtException(thread, e)
            Process.killProcess(Process.myPid())
            exitProcess(10)
        }
    }

    fun isCrashProcess(): Boolean =
        runCatching { File("/proc/self/cmdline").readText().trim('\u0000', ' ').endsWith(":crash") }.getOrDefault(false)

    private fun report(ctx: Context, thread: Thread, e: Throwable): String {
        val version = runCatching {
            val pi = ctx.packageManager.getPackageInfo(ctx.packageName, 0)
            "${pi.versionName} (${if (Build.VERSION.SDK_INT >= 28) pi.longVersionCode else @Suppress("DEPRECATION") pi.versionCode.toLong()})"
        }.getOrDefault("?")
        val sw = StringWriter()
        e.printStackTrace(PrintWriter(sw))
        return buildString {
            appendLine("Hermes Connector $version")
            appendLine("Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}) · ${Build.MANUFACTURER} ${Build.MODEL}")
            appendLine("Thread : ${thread.name}")
            appendLine("Date : ${java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.FRANCE).format(java.util.Date())}")
            appendLine()
            append(sw.toString().take(60_000))
        }
    }
}

class CrashActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val text = runCatching { CrashReporter.file(this).readText() }.getOrDefault("Aucun rapport.")
        val pad = (16 * resources.displayMetrics.density).toInt()
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(pad, pad, pad, pad) }
        root.addView(TextView(this).apply {
            this.text = "Hermes Connector s'est arrêté"
            textSize = 18f
            setPadding(0, 0, 0, pad / 2)
        })
        root.addView(TextView(this).apply {
            this.text = "Copiez ou partagez ce rapport pour aider à corriger le problème. Il ne contient ni message ni identifiant."
            textSize = 13f
            setPadding(0, 0, 0, pad / 2)
        })
        val scroll = ScrollView(this)
        scroll.addView(TextView(this).apply {
            this.text = text
            textSize = 11f
            typeface = android.graphics.Typeface.MONOSPACE
            setTextIsSelectable(true)
        })
        root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        val buttons = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fun button(label: String, onClick: () -> Unit) = buttons.addView(Button(this).apply {
            this.text = label
            setOnClickListener { onClick() }
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        button("Copier") {
            getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Rapport Hermes Connector", text))
            Toast.makeText(this, "Rapport copié", Toast.LENGTH_SHORT).show()
        }
        button("Partager") {
            startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), "Partager le rapport"))
        }
        button("Fermer") {
            runCatching { CrashReporter.file(this).delete() }
            finishAndRemoveTask()
        }
        root.addView(buttons)
        setContentView(root, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (resources.displayMetrics.heightPixels * 0.8).toInt()))
    }
}
