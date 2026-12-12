package com.alcabat.hermesconnector

import com.alcabat.hermesconnector.data.Profile
import com.alcabat.hermesconnector.net.NetErrors
import com.alcabat.hermesconnector.util.LocalNetwork
import com.alcabat.hermesconnector.util.Tailscale
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.SocketTimeoutException

class TailscaleTest {
    private fun p(url: String) = Profile(baseUrl = url)

    @Test
    fun detectsTailnetHosts() {
        assertTrue(Tailscale.isTailnet(p("https://maison.tail1234.ts.net")))
        assertTrue(Tailscale.isTailnet(p("http://100.101.102.103:9119")))
        assertTrue(Tailscale.isTailnet(p("http://[fd7a:115c:a1e0::1]:9119")))
        assertFalse(Tailscale.isTailnet(p("https://192.168.1.50:9120")))
        assertFalse(Tailscale.isTailnet(p("http://100.200.1.1")))
        assertFalse(Tailscale.isTailnet(p("https://hermes.exemple.fr")))
    }

    @Test
    fun cgnatCountsAsLocalNetworkForAndroid17() {
        assertTrue(LocalNetwork.isLocal(p("http://100.64.0.1:9119")))
        assertTrue(LocalNetwork.isLocal(p("https://192.168.1.50:9120")))
        assertFalse(LocalNetwork.isLocal(p("https://hermes.exemple.fr")))
    }

    @Test
    fun timeoutOnTailnetGivesTailscaleHint() {
        val e = SocketTimeoutException("failed to connect to /100.101.102.103 (port 9119) from /100.80.1.2 (port 4000) after 15000ms")
        assertTrue(NetErrors.describe(e).contains("Tailscale"))
        val lan = SocketTimeoutException("failed to connect to /192.168.1.50 (port 9119) from /192.168.1.60 (port 4000) after 15000ms")
        assertFalse(NetErrors.describe(lan).contains("Tailscale"))
    }
}
