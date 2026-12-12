package com.alcabat.hermesconnector

import com.alcabat.hermesconnector.data.Profile
import com.alcabat.hermesconnector.data.ServerType
import com.alcabat.hermesconnector.widget.StatsWidget
import com.alcabat.hermesconnector.widget.WidgetStore
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = HermesApp::class)
class StatsRefreshTest {
    @Test fun refreshFetchesAndStores() = runBlocking {
        val server = MockWebServer().apply { dispatcher = FakeHermes(canonical = true); start() }
        val app = androidx.test.core.app.ApplicationProvider.getApplicationContext<HermesApp>()
        val p = Profile(name = "Compta", baseUrl = server.url("/").toString(), username = "u", password = "p", serverType = ServerType.WEB, hermesProfile = "compta")
        StatsWidget.refresh(app, listOf(p), 30, force = true)
        val s = WidgetStore.snapshot(app).stats[WidgetStore.statsKey(p.id, 30)]
        assertEquals(50_400_000L, s?.tokens)
        server.shutdown()
    }

    @Test fun failureIsRecordedForDisplay() = runBlocking {
        val app = androidx.test.core.app.ApplicationProvider.getApplicationContext<HermesApp>()
        val p = Profile(name = "Hors ligne", baseUrl = "http://127.0.0.1:9", username = "u", password = "p", serverType = ServerType.WEB)
        StatsWidget.refresh(app, listOf(p), 7, force = true)
        val err = WidgetStore.snapshot(app).statsError[WidgetStore.statsKey(p.id, 7)]
        org.junit.Assert.assertNotNull(err)
    }
}
