package com.drex.v2rayvpn

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class XrayConfigBuilderTest {
    @Test
    fun createsSeparateXrayOutboundForEachProtocol() {
        val protocols = mapOf(
            ServerProtocol.VLESS to "\"protocol\":\"vless\"",
            ServerProtocol.VMESS to "\"protocol\":\"vmess\"",
            ServerProtocol.TROJAN to "\"protocol\":\"trojan\"",
            ServerProtocol.SHADOWSOCKS to "\"protocol\":\"shadowsocks\"",
            ServerProtocol.HYSTERIA2 to "\"protocol\":\"hysteria\""
        )

        protocols.forEach { (protocol, expected) ->
            val config = XrayConfigBuilder.build(
                ServerProfile(
                    id = "test",
                    name = "test",
                    protocol = protocol,
                    host = "vpn.example.net",
                    port = 443,
                    credential = "credential",
                    method = "aes-128-gcm"
                )
            )
            assertTrue("$protocol must have its protocol outbound", config.contains(expected))
            assertTrue("$protocol must route the Android tunnel", config.contains("\"drex-tun\""))
            assertTrue("$protocol must provide an IPv6 tunnel gateway", config.contains("fd77::1/126"))
        }
    }

    @Test
    fun rejectsPlaceholderServersInsteadOfStartingAnEmptyTunnel() {
        val sample = ServerProfile(
            id = "sample-vless",
            name = "VLESS example",
            protocol = ServerProtocol.VLESS,
            host = "vpn.example.net",
            port = 443,
            credential = "replace-with-vless-uuid",
            placeholder = true
        )
        assertEquals(false, sample.isReady())
    }

    @Test
    fun bundledAirtelProfileBuildsAsVmess() {
        val profile = ServerList.servers.first()
        assertEquals("AIRTEL ACTIVATED SIMCARD V2RAY", profile.name)
        assertEquals(ServerProtocol.VMESS, profile.protocol)
        assertEquals(true, profile.isReady())

        val config = XrayConfigBuilder.build(profile)
        assertTrue(config.contains("\"address\":\"v2ray.cool\""))
        assertTrue(config.contains("\"port\":10086"))
    }
}
