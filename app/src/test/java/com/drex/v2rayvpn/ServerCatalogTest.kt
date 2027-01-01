package com.drex.v2rayvpn

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ServerCatalogTest {
    @Test
    fun parsesDeveloperPublishedCatalogWithVmessAndHysteriaServers() {
        val catalog = ServerCatalog.parse(
            """
            {
              "version": 7,
              "servers": [
                {
                  "id": "vmess-us",
                  "name": "United States V2Ray",
                  "country": "United States",
                  "protocol": "VMESS",
                  "host": "vpn.example.net",
                  "port": 443,
                  "credential": "vmess-id",
                  "network": "tcp",
                  "tls": false
                },
                {
                  "id": "hysteria-jp",
                  "name": "Japan UDP",
                  "country": "Japan",
                  "protocol": "HYSTERIA2",
                  "host": "udp.example.net",
                  "port": 8443,
                  "credential": "hysteria-auth",
                  "tls": true
                }
              ]
            }
            """.trimIndent()
        )

        assertEquals(7, catalog.version)
        assertEquals(2, catalog.servers.size)
        assertEquals(ServerProtocol.VMESS, catalog.servers[0].protocol)
        assertEquals("United States", catalog.servers[0].country)
        assertEquals(ServerProtocol.HYSTERIA2, catalog.servers[1].protocol)
        assertTrue(catalog.servers.all(ServerProfile::isReady))
    }

    @Test
    fun rejectsUnsupportedProtocolAndDuplicateServerIds() {
        val invalidProtocol = catalogJson(protocol = "UNKNOWN")
        val duplicateIds = """
            {
              "version": 1,
              "servers": [
                ${serverJson("same")},
                ${serverJson("same")}
              ]
            }
        """.trimIndent()

        assertThrows(IllegalStateException::class.java) {
            ServerCatalog.parse(invalidProtocol)
        }
        assertThrows(IllegalArgumentException::class.java) {
            ServerCatalog.parse(duplicateIds)
        }
    }

    @Test
    fun rejectsOlderOrIncompleteCatalogVersions() {
        assertThrows(IllegalArgumentException::class.java) {
            ServerCatalog.parse(catalogJson(version = 0))
        }
        assertThrows(IllegalArgumentException::class.java) {
            ServerCatalog.parse("""{"version":1,"servers":[]}""")
        }
    }

    @Test
    fun rejectsHostValuesThatAreNotHostNamesOrIpAddresses() {
        val badHost = catalogJson().replace("vpn.example.net", "https://untrusted.example")
        assertThrows(IllegalArgumentException::class.java) {
            ServerCatalog.parse(badHost)
        }
    }

    private fun catalogJson(
        version: Int = 1,
        protocol: String = "VMESS"
    ): String = """
        {
          "version": $version,
          "servers": [${serverJson("one", protocol)}]
        }
    """.trimIndent()

    private fun serverJson(id: String, protocol: String = "VMESS"): String = """
        {
          "id": "$id",
          "name": "Test server",
          "country": "Test",
          "protocol": "$protocol",
          "host": "vpn.example.net",
          "port": 443,
          "credential": "credential",
          "network": "tcp",
          "tls": false
        }
    """.trimIndent()
}
