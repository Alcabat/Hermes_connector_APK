package com.alcabat.hermesconnector

import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.glance.appwidget.ExperimentalGlanceRemoteViewsApi
import androidx.glance.appwidget.compose
import com.alcabat.hermesconnector.widget.*
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Chaque widget doit se composer sans erreur (avec et sans agent configuré). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = HermesApp::class)
class WidgetRenderTest {
    private fun renderAll() = runBlocking {
        val app = androidx.test.core.app.ApplicationProvider.getApplicationContext<HermesApp>()
        // Tailles mini (hauteur×largeur : 1×2, 2×1, 2×2) et confortables.
        val sizes = listOf(DpSize(120.dp, 50.dp), DpSize(57.dp, 120.dp), DpSize(120.dp, 120.dp), DpSize(300.dp, 200.dp))
        listOf(QuickWidget(), RecentsWidget(), StatsWidget(), NoteWidget()).forEach { w ->
            sizes.forEach { s -> w.compose(app, size = s) }
        }
    }

    @Test fun rendersWithoutAgent() = renderAll()

    @Test fun rendersWithAgentAndData() {
        val app = androidx.test.core.app.ApplicationProvider.getApplicationContext<HermesApp>()
        val p = com.alcabat.hermesconnector.data.Profile(name = "Test", baseUrl = "http://127.0.0.1:9", serverType = com.alcabat.hermesconnector.data.ServerType.WEB)
        app.profiles.upsert(p); app.profiles.setActive(p.id)
        WidgetStore.update(app) { it.copy(
            names = mapOf(p.id to "Test"),
            recents = mapOf(p.id to listOf(WConv(p.id, "a", "a", "Un", 1L, true, "a"), WConv(p.id, "b", "b", "Deux", 2L, true, "b"), WConv(p.id, "c", "c", "Trois", 3L, true, "c"))),
            status = mapOf("a" to "running", "b" to "waiting", "c" to "done"),
            stats = mapOf(WidgetStore.statsKey(p.id, 30) to WStats(12345, 1.2, 3, 40, 30, System.currentTimeMillis())),
        ) }
        renderAll()
    }
}
