package com.drex.v2rayvpn

import android.content.Intent
import android.net.VpnService
import android.os.Bundle
import android.os.SystemClock
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.lifecycleScope
import com.drex.v2rayvpn.vpn.DrexVpnService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import libv2ray.Libv2ray

class MainActivity : ComponentActivity() {
    private var pendingServerId: String? = null

    private val vpnPermission = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val serverId = pendingServerId
        pendingServerId = null
        if (result.resultCode == RESULT_OK && serverId != null) {
            startVpn(serverId)
        } else {
            Toast.makeText(this, R.string.connection_failed, Toast.LENGTH_SHORT).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ServerCatalog.initialize(applicationContext)
        setContent {
            val snapshot by ConnectionState.state.collectAsState()
            val catalog by ServerCatalog.state.collectAsState()
            var darkTheme by remember { mutableStateOf(true) }

            LaunchedEffect(snapshot.connected) {
                if (snapshot.connected) {
                    Toast.makeText(this@MainActivity, R.string.connected_successfully, Toast.LENGTH_SHORT).show()
                }
            }
            LaunchedEffect(snapshot.errorMessage) {
                if (snapshot.errorMessage != null) {
                    Toast.makeText(this@MainActivity, snapshot.errorMessage, Toast.LENGTH_SHORT).show()
                }
            }

            DrexTheme(darkTheme) {
                DrexHomeScreen(
                    snapshot = snapshot,
                    serverProfiles = catalog.servers,
                    catalogVersion = catalog.version,
                    catalogRefreshing = catalog.refreshing,
                    isDarkTheme = darkTheme,
                    onThemeToggle = { darkTheme = !darkTheme },
                    onStartSelected = { profile ->
                        if (!profile.isReady()) {
                            Toast.makeText(this, R.string.server_not_configured, Toast.LENGTH_SHORT).show()
                        } else if (snapshot.connected && snapshot.serverId == profile.id) {
                            stopVpn()
                        } else {
                            pendingServerId = profile.id
                            val prepare = VpnService.prepare(this)
                            if (prepare == null) startVpn(profile.id) else vpnPermission.launch(prepare)
                        }
                    },
                    onDisconnect = { stopVpn() },
                    onAutoSelect = { runAutoSelect() }
                )
            }
        }
    }

    override fun onStart() {
        super.onStart()
        ServerCatalog.refresh(applicationContext)
    }

    private fun startVpn(serverId: String) {
        val intent = Intent(this, DrexVpnService::class.java).apply {
            action = DrexVpnService.ACTION_START
            putExtra(DrexVpnService.EXTRA_SERVER_ID, serverId)
        }
        androidx.core.content.ContextCompat.startForegroundService(this, intent)
    }

    private fun stopVpn() {
        startService(
            Intent(this, DrexVpnService::class.java).apply {
                action = DrexVpnService.ACTION_STOP
            }
        )
    }

    private fun runAutoSelect() {
        val readyServers = ServerCatalog.state.value.servers.filter(ServerProfile::isReady)
        if (readyServers.isEmpty()) {
            Toast.makeText(this, R.string.no_ready_servers, Toast.LENGTH_LONG).show()
            return
        }
        lifecycleScope.launch {
            ConnectionState.update(ConnectionState.state.value.copy(autoSelecting = true))
            val fastest = try {
                withContext(Dispatchers.IO) {
                    XrayRuntime.initialize(filesDir.absolutePath)
                    readyServers.mapNotNull { profile ->
                        runCatching {
                            profile to Libv2ray.measureOutboundDelay(
                                XrayConfigBuilder.build(profile),
                                PING_URL
                            )
                        }.getOrNull()
                    }.filter { it.second >= 0L }.minByOrNull { it.second }?.first
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            } finally {
                ConnectionState.update(ConnectionState.state.value.copy(autoSelecting = false))
            }
            if (fastest == null) {
                Toast.makeText(this@MainActivity, R.string.auto_select_failed, Toast.LENGTH_LONG).show()
                return@launch
            }
            pendingServerId = fastest.id
            val prepare = VpnService.prepare(this@MainActivity)
            if (prepare == null) startVpn(fastest.id) else vpnPermission.launch(prepare)
        }
    }

    companion object {
        private const val PING_URL = "https://connectivitycheck.gstatic.com/generate_204"
    }
}

@Composable
private fun DrexTheme(darkTheme: Boolean, content: @Composable () -> Unit) {
    val colors = if (darkTheme) {
        darkColorScheme(
            primary = ElectricBlue,
            onPrimary = Color.White,
            background = Navy,
            surface = NavySurface,
            onSurface = Color(0xFFF2F5FF),
            onSurfaceVariant = MutedText,
            secondary = Color(0xFF8A65FF),
            tertiary = ConnectedGreen,
            error = DisconnectedRed
        )
    } else {
        lightColorScheme(
            primary = ElectricBlue,
            onPrimary = Color.White,
            background = Color(0xFFF4F7FF),
            surface = Color.White,
            onSurface = Color(0xFF101A2D),
            onSurfaceVariant = Color(0xFF52617A),
            secondary = Color(0xFF7851DB),
            tertiary = Color(0xFF0A9B6B),
            error = Color(0xFFC63850)
        )
    }
    MaterialTheme(colorScheme = colors, content = content)
}

@Composable
private fun DrexHomeScreen(
    snapshot: ConnectionSnapshot,
    serverProfiles: List<ServerProfile>,
    catalogVersion: Int,
    catalogRefreshing: Boolean,
    isDarkTheme: Boolean,
    onThemeToggle: () -> Unit,
    onStartSelected: (ServerProfile) -> Unit,
    onDisconnect: () -> Unit,
    onAutoSelect: () -> Unit
) {
    var showAbout by remember { mutableStateOf(false) }
    var showServerPicker by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var selectedServerId by remember {
        mutableStateOf(snapshot.serverId ?: serverProfiles.firstOrNull(ServerProfile::isReady)?.id)
    }
    var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()

    LaunchedEffect(snapshot.connected, snapshot.startedAtElapsedMs) {
        while (snapshot.connected) {
            now = SystemClock.elapsedRealtime()
            kotlinx.coroutines.delay(1_000)
        }
    }
    LaunchedEffect(serverProfiles) {
        if (serverProfiles.none { it.id == selectedServerId }) {
            selectedServerId = serverProfiles.firstOrNull(ServerProfile::isReady)?.id
        }
    }
    LaunchedEffect(snapshot.serverId) {
        if (snapshot.serverId != null) selectedServerId = snapshot.serverId
    }

    if (showAbout) {
        AlertDialog(
            onDismissRequest = { showAbout = false },
            title = { Text(stringResource(R.string.menu_title)) },
            text = { Text(stringResource(R.string.about_body)) },
            confirmButton = {
                TextButton(onClick = { showAbout = false }) {
                    Text(stringResource(R.string.dialog_ok))
                }
            }
        )
    }
    if (showServerPicker) {
        val visibleServers = serverProfiles.filter {
            it.name.contains(searchQuery, ignoreCase = true) ||
                it.country.contains(searchQuery, ignoreCase = true) ||
                it.protocol.label.contains(searchQuery, ignoreCase = true)
        }
        AlertDialog(
            onDismissRequest = {
                showServerPicker = false
                searchQuery = ""
            },
            title = { Text(stringResource(R.string.choose_server)) },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 420.dp)
                ) {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        label = { Text(stringResource(R.string.search_servers)) }
                    )
                    Spacer(Modifier.height(12.dp))
                    if (visibleServers.isEmpty()) {
                        Text(
                            stringResource(R.string.no_matching_servers),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 14.dp)
                        )
                    } else {
                        Column(
                            modifier = Modifier
                                .heightIn(max = 320.dp)
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            visibleServers.forEach { profile ->
                                ServerRow(
                                    profile = profile,
                                    selected = profile.id == selectedServerId,
                                    onClick = {
                                        selectedServerId = profile.id
                                        showServerPicker = false
                                        searchQuery = ""
                                    }
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    showServerPicker = false
                    searchQuery = ""
                }) {
                    Text(stringResource(R.string.dialog_close))
                }
            }
        )
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet {
                Column(Modifier.padding(20.dp)) {
                    Image(
                        painter = painterResource(R.drawable.drex_logo),
                        contentDescription = null,
                        modifier = Modifier.size(72.dp)
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(stringResource(R.string.menu_title), fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(24.dp))
                    Text(
                        stringResource(R.string.menu_home),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .clickable { scope.launch { drawerState.close() } }
                            .padding(14.dp),
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        stringResource(R.string.menu_about),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .clickable {
                                showAbout = true
                                scope.launch { drawerState.close() }
                            }
                            .padding(14.dp)
                    )
                }
            }
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                HeaderIconButton(
                    symbol = "☰",
                    description = stringResource(R.string.open_menu),
                    onClick = { scope.launch { drawerState.open() } }
                )
                HeaderIconButton(
                    symbol = if (isDarkTheme) "☼" else "☾",
                    description = stringResource(R.string.toggle_theme),
                    onClick = onThemeToggle
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp, bottom = 24.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Image(
                    painter = painterResource(R.drawable.drex_logo),
                    contentDescription = null,
                    modifier = Modifier
                        .size(58.dp)
                        .shadow(14.dp, CircleShape)
                )
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = 12.dp)
                ) {
                    Text(
                        stringResource(R.string.app_name),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        stringResource(R.string.version_label),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                StatusBadge(snapshot)
            }

            AutoSelectCard(
                isChecking = snapshot.autoSelecting,
                isRefreshingCatalog = catalogRefreshing,
                onClick = onAutoSelect
            )
            Spacer(Modifier.height(14.dp))

            val selectedProfile = serverProfiles.firstOrNull { it.id == selectedServerId }
            ServerPickerCard(
                profile = selectedProfile,
                catalogVersion = catalogVersion,
                onClick = { showServerPicker = true }
            )

            TrafficSummary(snapshot)
            Spacer(Modifier.height(22.dp))

            Text(
                if (snapshot.connected) elapsedTime(now - snapshot.startedAtElapsedMs)
                else "00h 00m 00s",
                modifier = Modifier.fillMaxWidth(),
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Light,
                letterSpacing = 1.2.sp,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(Modifier.height(14.dp))
            ConnectButton(
                connected = snapshot.connected,
                connecting = snapshot.connecting,
                onClick = {
                    if (snapshot.connected) {
                        onDisconnect()
                    } else {
                        val selected = serverProfiles.firstOrNull { it.id == selectedServerId }
                        if (selected == null) onAutoSelect() else onStartSelected(selected)
                    }
                }
            )
            Text(
                stringResource(R.string.footer_tagline),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 18.dp, bottom = 26.dp),
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun HeaderIconButton(symbol: String, description: String, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.22f))
    ) {
        Text(
            symbol,
            modifier = Modifier
                .semantics { contentDescription = description }
                .padding(horizontal = 15.dp, vertical = 9.dp),
            color = MaterialTheme.colorScheme.primary,
            fontSize = 23.sp,
            lineHeight = 24.sp
        )
    }
}

@Composable
private fun StatusBadge(snapshot: ConnectionSnapshot) {
    val connected = snapshot.connected
    val color = when {
        connected -> MaterialTheme.colorScheme.tertiary
        snapshot.connecting -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.error
    }
    Surface(
        shape = CircleShape,
        color = color.copy(alpha = 0.14f),
        border = BorderStroke(1.dp, color.copy(alpha = 0.55f))
    ) {
        Text(
            stringResource(
                when {
                    connected -> R.string.status_connected
                    snapshot.connecting -> R.string.status_connecting
                    else -> R.string.status_disconnected
                }
            ),
            modifier = Modifier.padding(horizontal = 13.dp, vertical = 7.dp),
            color = color,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.7.sp
        )
    }
}

@Composable
private fun AutoSelectCard(
    isChecking: Boolean,
    isRefreshingCatalog: Boolean,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.13f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.65f)),
        modifier = Modifier
            .fillMaxWidth()
            .shadow(10.dp, RoundedCornerShape(24.dp), ambientColor = ElectricBlue.copy(alpha = 0.18f))
    ) {
        ServerCardContents(
            glyph = "✦",
            name = stringResource(R.string.auto_select),
            subtitle = stringResource(
                when {
                    isChecking -> R.string.connecting_server
                    isRefreshingCatalog -> R.string.updating_catalog
                    else -> R.string.auto_select_subtitle
                }
            ),
            trailing = when {
                isChecking -> "…"
                isRefreshingCatalog -> "SYNC"
                else -> "FASTEST"
            },
            enabled = true
        )
    }
}

@Composable
private fun ServerPickerCard(
    profile: ServerProfile?,
    catalogVersion: Int,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.78f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.38f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        ServerCardContents(
            glyph = profile?.let { protocolGlyph(it.protocol) } ?: "⌕",
            name = profile?.name ?: stringResource(R.string.choose_server),
            subtitle = profile?.let {
                "${it.subtitle}  •  ${stringResource(R.string.catalog_version, catalogVersion)}"
            } ?: stringResource(R.string.no_servers_available),
            trailing = stringResource(R.string.change_server),
            enabled = profile != null
        )
    }
}

@Composable
private fun ServerRow(profile: ServerProfile, selected: Boolean, onClick: () -> Unit) {
    val activeColor = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.78f),
        border = BorderStroke(
            if (selected) 1.5.dp else 1.dp,
            activeColor.copy(alpha = if (selected) 0.75f else 0.28f)
        ),
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (selected) Modifier.shadow(
                    9.dp,
                    RoundedCornerShape(24.dp),
                    ambientColor = ElectricBlue.copy(alpha = 0.14f)
                ) else Modifier
            )
    ) {
        ServerCardContents(
            glyph = protocolGlyph(profile.protocol),
            name = profile.name,
            subtitle = profile.subtitle,
            trailing = if (selected) "SELECTED" else "›",
            enabled = profile.isReady()
        )
    }
}

@Composable
private fun ServerCardContents(glyph: String, name: String, subtitle: String, trailing: String, enabled: Boolean) {
    Row(
        modifier = Modifier.padding(horizontal = 15.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center
        ) {
            Text(glyph, color = MaterialTheme.colorScheme.primary, fontSize = 21.sp)
        }
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(start = 12.dp, end = 8.dp)
        ) {
            Text(
                name,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Text(
            trailing,
            color = if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = if (trailing == "›") 25.sp else 10.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.3.sp
        )
    }
}

@Composable
private fun TrafficSummary(snapshot: ConnectionSnapshot) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.84f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.2f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 17.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            TrafficValue(
                glyph = "↓",
                label = stringResource(R.string.download_total),
                value = formatBytes(snapshot.downloadedBytes)
            )
            Box(
                Modifier
                    .height(34.dp)
                    .width(1.dp)
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.24f))
            )
            TrafficValue(
                glyph = "↑",
                label = stringResource(R.string.upload_total),
                value = formatBytes(snapshot.uploadedBytes)
            )
        }
    }
}

@Composable
private fun TrafficValue(glyph: String, label: String, value: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(glyph, color = MaterialTheme.colorScheme.primary, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Column(Modifier.padding(start = 8.dp)) {
            Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
            Text(value, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun ConnectButton(connected: Boolean, connecting: Boolean, onClick: () -> Unit) {
    val color = if (connected) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            onClick = onClick,
            shape = CircleShape,
            color = color.copy(alpha = 0.1f),
            border = BorderStroke(2.dp, color.copy(alpha = 0.75f)),
            modifier = Modifier
                .size(184.dp)
                .shadow(24.dp, CircleShape, ambientColor = color.copy(alpha = 0.48f))
                .padding(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(CircleShape)
                    .background(
                        androidx.compose.ui.graphics.Brush.linearGradient(
                            listOf(
                                color.copy(alpha = 0.28f),
                                MaterialTheme.colorScheme.surface
                            )
                        )
                    )
                    .border(1.dp, color.copy(alpha = 0.45f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Image(
                        painter = painterResource(R.drawable.drex_logo),
                        contentDescription = null,
                        modifier = Modifier.size(74.dp)
                    )
                    Text(
                        stringResource(
                            when {
                                connecting -> R.string.status_connecting
                                connected -> R.string.disconnect
                                else -> R.string.connect
                            }
                        ),
                        color = color,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.sp
                    )
                }
            }
        }
    }
}

private fun protocolGlyph(protocol: ServerProtocol): String = when (protocol) {
    ServerProtocol.VLESS -> "V"
    ServerProtocol.VMESS -> "M"
    ServerProtocol.TROJAN -> "T"
    ServerProtocol.SHADOWSOCKS -> "S"
    ServerProtocol.HYSTERIA2 -> "H"
}

private fun elapsedTime(milliseconds: Long): String {
    val totalSeconds = (milliseconds / 1_000).coerceAtLeast(0)
    val hours = totalSeconds / 3_600
    val minutes = (totalSeconds % 3_600) / 60
    val seconds = totalSeconds % 60
    return "%02dh %02dm %02ds".format(hours, minutes, seconds)
}

private fun formatBytes(bytes: Long): String {
    if (bytes < 1_000) return "$bytes B"
    val units = listOf("kB", "MB", "GB", "TB")
    var value = bytes.toDouble()
    var unit = -1
    while (value >= 1_000 && unit < units.lastIndex) {
        value /= 1_000
        unit++
    }
    return "%.1f %s".format(value, units[unit])
}

private val Navy = Color(0xFF0D1321)
private val NavySurface = Color(0xFF151E31)
private val ElectricBlue = Color(0xFF2F6FED)
private val ConnectedGreen = Color(0xFF30D99A)
private val DisconnectedRed = Color(0xFFFF596B)
private val MutedText = Color(0xFF9AA9C4)
