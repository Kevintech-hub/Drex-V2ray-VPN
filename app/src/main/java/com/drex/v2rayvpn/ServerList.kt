package com.drex.v2rayvpn

/**
 * Developer-managed servers bundled into the APK.
 * The UI intentionally has no add, paste, or import action.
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
            tls = false
        ),
        ServerProfile(
            id = "sample-trojan",
            name = "Trojan example",
            protocol = ServerProtocol.TROJAN,
            host = "replace-with-trojan-host.example",
            port = 443,
            credential = "replace-with-trojan-password",
            serverName = "replace-with-server-name.example",
            placeholder = true
        ),
        ServerProfile(
            id = "sample-hysteria2",
            name = "Hysteria 2 example",
            protocol = ServerProtocol.HYSTERIA2,
            host = "replace-with-hysteria-host.example",
            port = 443,
            credential = "replace-with-hysteria-password",
            serverName = "replace-with-server-name.example",
            placeholder = true
        )
    )
}
