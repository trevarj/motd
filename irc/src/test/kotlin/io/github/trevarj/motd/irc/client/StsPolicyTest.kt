package io.github.trevarj.motd.irc.client

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StsPolicyTest {
    @Test
    fun `upgrade port ignores unrelated directives and rejects invalid ports`() {
        assertEquals(6697, stsUpgradePort("duration=86400,preload,port=6697"))
        assertEquals(65535, stsUpgradePort("port=65535"))
        for (invalid in listOf("duration=1", "port", "port=", "port=0", "port=-1", "port=65536", "port=6697,port=6698")) {
            assertNull(invalid, stsUpgradePort(invalid))
        }
    }

    @Test
    fun `persistence duration accepts explicit disable but rejects invalid lifetimes`() {
        assertEquals(0L, stsPersistenceDuration("port=6697,unknown=1,duration=0"))
        assertEquals(86400L, stsPersistenceDuration("preload,duration=86400"))
        assertEquals(Long.MAX_VALUE, stsPersistenceDuration("duration=9223372036854775807"))
        for (invalid in listOf("port=6697", "duration", "duration=-1", "duration=1.5", "duration=9223372036854775808", "duration=1,duration=2")) {
            assertNull(invalid, stsPersistenceDuration(invalid))
        }
    }

    @Test
    fun `WebSocket endpoints use URI hosts and preserve raw path and query`() {
        val config = IrcClientConfig("ignored", 6667, false, "motd", "motd", "motd")
        val ipv6 = config.copy(wsUrl = "ws://[2001:DB8::2]/irc%2Fpath?token=x%20y").dialEndpoint()
        assertEquals("2001:DB8::2", ipv6.host)
        assertEquals("2001:db8::2", ipv6.policyHost)
        assertEquals(80, ipv6.port)
        assertEquals("wss://[2001:DB8::2]:443/irc%2Fpath?token=x%20y", ipv6.secured(443).wsUrl)
        val idn = config.copy(wsUrl = "https://bücher.example/irc").dialEndpoint()
        assertEquals("xn--bcher-kva.example", idn.host)
        assertEquals(443, idn.port)
        assertEquals("wss://xn--bcher-kva.example/irc", idn.wsUrl)
    }
}
