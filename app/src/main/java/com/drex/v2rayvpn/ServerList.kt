package com.drex.v2rayvpn

/**
 * Developer-managed servers bundled into the APK. Replace the sample values before building.
 * The UI intentionally has no add, paste, or import action.
 */
object ServerList {
    val servers = listOf(
        ServerProfile(
            id = "sample-vless",
            name = "VLESS example",
            protocol = ServerProtocol.VLESS,
            host = "replace-with-vless-host.example",
            port = 443,
            credential = "replace-with-vless-uuid",
            network = "ws",
            serverName = "replace-with-server-name.example",
            transportHost = "replace-with-server-name.example",
            path = "/vless",
            placeholder = true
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
