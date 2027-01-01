package com.drex.v2rayvpn

enum class ServerProtocol(val label: String) {
    VLESS("VLESS"),
    VMESS("VMess"),
    TROJAN("Trojan"),
    SHADOWSOCKS("Shadowsocks"),
    HYSTERIA2("Hysteria 2 (UDP)")
}

data class ServerProfile(
    val id: String,
    val name: String,
    val protocol: ServerProtocol,
    val host: String,
    val port: Int,
    val credential: String,
    val method: String = "",
    val network: String = "tcp",
    val tls: Boolean = true,
    val serverName: String = "",
    val transportHost: String = "",
    val path: String = "",
    val flow: String = "",
    val country: String = "",
    val placeholder: Boolean = false
) {
    fun isReady(): Boolean {
        if (placeholder || host.isBlank() || host.contains("replace", ignoreCase = true)) return false
        if (port !in 1..65535 || credential.isBlank() || credential.contains("replace", ignoreCase = true)) {
            return false
        }
        return protocol != ServerProtocol.SHADOWSOCKS || method.isNotBlank()
    }

    val subtitle: String
        get() = listOf(country, protocol.label).filter(String::isNotBlank).joinToString("  •  ")
}
