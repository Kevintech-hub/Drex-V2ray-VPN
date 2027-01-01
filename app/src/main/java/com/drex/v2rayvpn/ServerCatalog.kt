package com.drex.v2rayvpn

import android.content.Context
import android.util.Log
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

data class ServerCatalogSnapshot(
    val version: Int = 0,
    val servers: List<ServerProfile> = ServerList.servers,
    val refreshing: Boolean = false,
    val usingCachedCatalog: Boolean = false
)

object ServerCatalog {
    private const val TAG = "ServerCatalog"
    private const val PREFS_NAME = "server_catalog"
    private const val PREF_CATALOG_JSON = "catalog_json"
    private const val MAX_CATALOG_BYTES = 512 * 1024
    private const val MAX_SERVER_COUNT = 100
    private const val CATALOG_URL =
        "https://raw.githubusercontent.com/Kevintech-hub/Drex-V2ray-VPN/main/config/servers.json"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutableState = MutableStateFlow(ServerCatalogSnapshot())
    val state = mutableState.asStateFlow()
    private var initialized = false

    @Synchronized
    fun initialize(context: Context) {
        if (initialized) return
        initialized = true
        val preferences = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val cachedJson = preferences.getString(PREF_CATALOG_JSON, null)
        if (!cachedJson.isNullOrBlank()) {
            runCatching { parse(cachedJson) }
                .onSuccess { document ->
                    mutableState.value = ServerCatalogSnapshot(
                        version = document.version,
                        servers = document.servers,
                        usingCachedCatalog = true
                    )
                }
                .onFailure { Log.w(TAG, "Ignoring invalid cached server catalog") }
        }
    }

    fun refresh(context: Context) {
        initialize(context)
        synchronized(this) {
            if (mutableState.value.refreshing) return
            mutableState.value = mutableState.value.copy(refreshing = true)
        }
        scope.launch {
            try {
                val json = withContext(Dispatchers.IO) { downloadCatalog() }
                val document = parse(json)
                val currentVersion = mutableState.value.version
                require(document.version >= currentVersion) {
                    "Refusing to replace the current catalog with an older version."
                }
                context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .edit()
                    .putString(PREF_CATALOG_JSON, json)
                    .apply()
                mutableState.value = ServerCatalogSnapshot(
                    version = document.version,
                    servers = document.servers
                )
            } catch (error: Exception) {
                Log.w(TAG, "Unable to update server catalog; retaining last available list", error)
                mutableState.value = mutableState.value.copy(refreshing = false)
            }
        }
    }

    internal fun parse(json: String): ServerCatalogDocument {
        require(json.toByteArray(Charsets.UTF_8).size <= MAX_CATALOG_BYTES) {
            "Catalog exceeds the maximum allowed size."
        }
        val root = JsonParser.parseString(json).asJsonObject
        val version = root.get("version")?.asInt ?: error("Catalog version is missing.")
        require(version > 0) { "Catalog version must be positive." }
        val entries = root.getAsJsonArray("servers") ?: error("Catalog servers are missing.")
        require(entries.size() <= MAX_SERVER_COUNT) { "Catalog contains too many servers." }
        require(entries.size() > 0) { "Catalog must contain at least one server." }

        val servers = entries.map { element ->
            val item = element.asJsonObject
            ServerProfile(
                id = item.requiredString("id"),
                name = item.requiredString("name"),
                protocol = ServerProtocol.entries.firstOrNull {
                    it.name == item.requiredString("protocol").uppercase(Locale.ROOT)
                } ?: error("Unsupported server protocol."),
                host = item.requiredString("host"),
                port = item.requiredInt("port"),
                credential = item.requiredString("credential"),
                method = item.optionalString("method"),
                network = item.optionalString("network").ifBlank { "tcp" },
                tls = item.optionalBoolean("tls", default = true),
                serverName = item.optionalString("serverName"),
                transportHost = item.optionalString("transportHost"),
                path = item.optionalString("path"),
                flow = item.optionalString("flow"),
                country = item.requiredString("country")
            )
        }

        require(servers.map(ServerProfile::id).toSet().size == servers.size) {
            "Catalog server IDs must be unique."
        }
        require(servers.all(ServerProfile::isReady)) { "Catalog contains an incomplete server." }
        require(servers.all { it.id.matches(Regex("[a-zA-Z0-9._-]{1,80}")) }) {
            "Catalog contains an invalid server ID."
        }
        require(servers.all { it.host.isValidServerHost() }) {
            "Catalog contains an invalid server address."
        }
        require(servers.all { it.name.length <= 100 && it.country.length <= 60 }) {
            "Catalog contains an overlong display name."
        }
        require(servers.all { it.credential.length <= 2_048 && it.path.length <= 2_048 }) {
            "Catalog contains an overlong connection field."
        }
        require(
            servers.all {
                it.protocol == ServerProtocol.HYSTERIA2 ||
                    it.protocol == ServerProtocol.SHADOWSOCKS ||
                    it.network.lowercase() in setOf("tcp", "ws", "grpc")
            }
        ) { "Catalog contains an unsupported transport network." }
        return ServerCatalogDocument(version, servers)
    }

    private fun downloadCatalog(): String {
        val connection = URL(CATALOG_URL).openConnection() as HttpURLConnection
        connection.connectTimeout = 8_000
        connection.readTimeout = 8_000
        connection.requestMethod = "GET"
        connection.instanceFollowRedirects = false
        connection.setRequestProperty("Accept", "application/json")
        connection.setRequestProperty("Cache-Control", "no-cache, no-store")
        return try {
            require(connection.responseCode in 200..299) {
                "Catalog request failed with HTTP ${connection.responseCode}."
            }
            val bytes = connection.inputStream.use { input ->
                val output = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(8_192)
                var total = 0
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    total += read
                    require(total <= MAX_CATALOG_BYTES) { "Catalog exceeds the maximum allowed size." }
                    output.write(buffer, 0, read)
                }
                output.toByteArray()
            }
            bytes.toString(Charsets.UTF_8)
        } finally {
            connection.disconnect()
        }
    }

    private fun JsonObject.requiredString(name: String): String {
        val value = get(name)
        require(value != null && !value.isJsonNull) { "Required field '$name' is missing." }
        return value.asString.trim().also {
            require(it.isNotBlank()) { "Required field '$name' is empty." }
        }
    }

    private fun JsonObject.requiredInt(name: String): Int {
        val value = get(name)
        require(value != null && !value.isJsonNull) { "Required field '$name' is missing." }
        return value.asInt
    }

    private fun JsonObject.optionalString(name: String): String =
        get(name)?.takeUnless { it.isJsonNull }?.asString?.trim().orEmpty()

    private fun JsonObject.optionalBoolean(name: String, default: Boolean): Boolean =
        get(name)?.takeUnless { it.isJsonNull }?.asBoolean ?: default

    private fun String.isValidServerHost(): Boolean =
        length <= 253 && isNotBlank() &&
            all { it.code < 128 && (it.isLetterOrDigit() || it in ".:-[]") }
}

internal data class ServerCatalogDocument(
    val version: Int,
    val servers: List<ServerProfile>
)
