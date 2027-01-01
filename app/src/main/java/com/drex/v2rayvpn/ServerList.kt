package com.drex.v2rayvpn

/**
 * Bundled fallback catalog used if this install has never loaded its remote catalog.
 * Edit config/servers.json in the repository to publish server-list changes.
 */
object ServerList {
    val servers = listOf(
        ServerProfile(
            id = "airtel-vmess",
            name = "AIRTEL ACTIVATED SIMCARD V2RAY",
            protocol = ServerProtocol.VMESS,
            host = "v2ray.cool",
            port = 10086,
            credential = "a3482e88-686a-4a58-8126-99c9df64b7bf",
            network = "tcp",
            tls = false,
            country = "Airtel"
        )
    )
}
