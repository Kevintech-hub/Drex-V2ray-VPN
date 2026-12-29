package com.drex.v2rayvpn

import com.google.gson.Gson

object XrayConfigBuilder {
    private val gson = Gson()

    fun build(profile: ServerProfile): String {
        require(profile.isReady()) { "Server details are incomplete." }

        val outbound = when (profile.protocol) {
            ServerProtocol.VLESS -> vless(profile)
            ServerProtocol.VMESS -> vmess(profile)
            ServerProtocol.TROJAN -> trojan(profile)
            ServerProtocol.SHADOWSOCKS -> shadowsocks(profile)
            ServerProtocol.HYSTERIA2 -> hysteria2(profile)
        }
        outbound["tag"] = "proxy"

        return gson.toJson(
            mapOf(
                "log" to mapOf("loglevel" to "warning"),
                "inbounds" to listOf(
                    mapOf(
                        "tag" to "drex-tun",
                        "port" to 0,
                        "protocol" to "tun",
                        "settings" to mapOf(
                            "name" to "drex-vpn",
                            "mtu" to 1500,
                            "gateway" to listOf("10.77.0.1/30", "fd77::1/126"),
                            "dns" to listOf("1.1.1.1")
                        )
                    )
                ),
                "outbounds" to listOf(
                    outbound,
                    mapOf("tag" to "direct", "protocol" to "freedom"),
                    mapOf("tag" to "block", "protocol" to "blackhole")
                ),
                "routing" to mapOf(
                    "domainStrategy" to "AsIs",
                    "rules" to listOf(
                        mapOf(
                            "type" to "field",
                            "inboundTag" to listOf("drex-tun"),
                            "outboundTag" to "proxy"
                        )
                    )
                )
            )
        )
    }

    private fun vless(profile: ServerProfile): MutableMap<String, Any> =
        mutableMapOf<String, Any>(
            "protocol" to "vless",
            "settings" to mapOf(
                "vnext" to listOf(
                    mapOf(
                        "address" to profile.host,
                        "port" to profile.port,
                        "users" to listOf(
                            mapOf(
                                "id" to profile.credential,
                                "encryption" to "none",
                                "flow" to profile.flow
                            )
                        )
                    )
                )
            )
        ).apply { addStreamSettings(this, profile) }

    private fun vmess(profile: ServerProfile): MutableMap<String, Any> =
        mutableMapOf<String, Any>(
            "protocol" to "vmess",
            "settings" to mapOf(
                "vnext" to listOf(
                    mapOf(
                        "address" to profile.host,
                        "port" to profile.port,
                        "users" to listOf(
                            mapOf(
                                "id" to profile.credential,
                                "alterId" to 0,
                                "security" to "auto"
                            )
                        )
                    )
                )
            )
        ).apply { addStreamSettings(this, profile) }

    private fun trojan(profile: ServerProfile): MutableMap<String, Any> =
        mutableMapOf<String, Any>(
            "protocol" to "trojan",
            "settings" to mapOf(
                "servers" to listOf(
                    mapOf(
                        "address" to profile.host,
                        "port" to profile.port,
                        "password" to profile.credential
                    )
                )
            )
        ).apply { addStreamSettings(this, profile) }

    private fun shadowsocks(profile: ServerProfile): MutableMap<String, Any> =
        mutableMapOf(
            "protocol" to "shadowsocks",
            "settings" to mapOf(
                "servers" to listOf(
                    mapOf(
                        "address" to profile.host,
                        "port" to profile.port,
                        "method" to profile.method,
                        "password" to profile.credential
                    )
                )
            )
        )

    private fun hysteria2(profile: ServerProfile): MutableMap<String, Any> =
        mutableMapOf(
            "protocol" to "hysteria",
            "settings" to mapOf(
                "version" to 2,
                "address" to profile.host,
                "port" to profile.port
            ),
            "streamSettings" to mapOf(
                "network" to "hysteria",
                "security" to "tls",
                "tlsSettings" to tlsSettings(profile),
                "hysteriaSettings" to mapOf(
                    "version" to 2,
                    "auth" to profile.credential,
                    "udpIdleTimeout" to 60
                )
            )
        )

    private fun addStreamSettings(outbound: MutableMap<String, Any>, profile: ServerProfile) {
        if (profile.protocol == ServerProtocol.SHADOWSOCKS) return
        val stream = mutableMapOf<String, Any>(
            "network" to profile.network,
            "security" to if (profile.tls) "tls" else "none"
        )
        if (profile.tls) stream["tlsSettings"] = tlsSettings(profile)
        when (profile.network.lowercase()) {
            "ws" -> stream["wsSettings"] = mapOf(
                "path" to profile.path.ifBlank { "/" },
                "headers" to mapOf("Host" to profile.transportHost.ifBlank { profile.host })
            )

            "grpc" -> stream["grpcSettings"] = mapOf(
                "serviceName" to profile.path,
                "authority" to profile.transportHost
            )
        }
        outbound["streamSettings"] = stream
    }

    private fun tlsSettings(profile: ServerProfile): Map<String, Any> =
        mapOf(
            "serverName" to profile.serverName.ifBlank { profile.host },
            "allowInsecure" to false
        )
}
