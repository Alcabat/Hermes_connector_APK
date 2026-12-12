package com.alcabat.hermesconnector

import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import android.os.Looper

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = HermesApp::class)
class LaunchTest {
    @Test fun appStarts() {
        val app = androidx.test.core.app.ApplicationProvider.getApplicationContext<HermesApp>()
        val p = com.alcabat.hermesconnector.data.Profile(name = "Test", baseUrl = "http://127.0.0.1:9", serverType = com.alcabat.hermesconnector.data.ServerType.WEB)
        app.profiles.upsert(p); app.profiles.setActive(p.id)
        com.alcabat.hermesconnector.widget.WidgetStore.setConfig(app, 1, com.alcabat.hermesconnector.widget.WidgetConfig())
        val c = Robolectric.buildActivity(MainActivity::class.java).setup()
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(3))
        c.pause().stop().destroy()
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = HermesApp::class)
class CrashReportTest {
    @Test fun crashScreenShowsReport() {
        val app = androidx.test.core.app.ApplicationProvider.getApplicationContext<HermesApp>()
        CrashReporter.file(app).writeText("Hermes Connector 1.14.1\njava.lang.IllegalStateException: test")
        val a = Robolectric.buildActivity(CrashActivity::class.java).setup().get()
        org.junit.Assert.assertFalse(a.isFinishing)
    }
}
