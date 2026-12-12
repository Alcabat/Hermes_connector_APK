package com.alcabat.hermesconnector

import androidx.test.core.app.ApplicationProvider
import android.content.Context
import com.alcabat.hermesconnector.widget.WConv
import com.alcabat.hermesconnector.widget.WidgetConfig
import com.alcabat.hermesconnector.widget.WidgetStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class WidgetStoreTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()

    @Test fun snapshotRoundTripAndChangeDetection() {
        val conv = WConv("p1", "s1", "c1", "Coffret", 1L, true, "s1")
        assertTrue(WidgetStore.update(ctx) { it.copy(names = mapOf("p1" to "Hermes"), recents = mapOf("p1" to listOf(conv)), status = mapOf("s1" to "running")) })
        // Même contenu : pas de redessin inutile.
        assertFalse(WidgetStore.update(ctx) { it.copy(status = mapOf("s1" to "running")) })
        val s = WidgetStore.snapshot(ctx)
        assertEquals("Coffret", s.recents["p1"]!!.single().title)
        assertEquals("running", s.status["s1"])
    }

    @Test fun configsArePerWidgetAndRemovable() {
        WidgetStore.setConfig(ctx, 7, WidgetConfig(profileId = WidgetStore.ALL, days = 90))
        WidgetStore.setConfig(ctx, 8, WidgetConfig(note = "Acheter du pain"))
        assertEquals(90, WidgetStore.config(ctx, 7).days)
        assertEquals("Acheter du pain", WidgetStore.config(ctx, 8).note)
        WidgetStore.removeConfigs(ctx, intArrayOf(7))
        assertEquals(WidgetConfig(), WidgetStore.config(ctx, 7))
        assertEquals("Acheter du pain", WidgetStore.config(ctx, 8).note)
    }
}
