package com.drex.v2rayvpn.vpn

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.util.Log
import androidx.core.app.NotificationCompat
import com.drex.v2rayvpn.ConnectionSnapshot
import com.drex.v2rayvpn.ConnectionState
import com.drex.v2rayvpn.MainActivity
import com.drex.v2rayvpn.R
import com.drex.v2rayvpn.ServerCatalog
import com.drex.v2rayvpn.XrayRuntime
import com.drex.v2rayvpn.XrayConfigBuilder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import libv2ray.CoreCallbackHandler
import libv2ray.CoreController
import libv2ray.Libv2ray

class DrexVpnService : VpnService() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val operationMutex = Mutex()
    private var coreController: CoreController? = null
    private var vpnInterface: ParcelFileDescriptor? = null
    private var trafficJob: Job? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ServerCatalog.initialize(applicationContext)
        ensureNotificationChannel()
        startForeground(NOTIFICATION_ID, buildNotification(getString(R.string.status_connecting)))

        when (intent?.action) {
            ACTION_STOP -> serviceScope.launch {
                operationMutex.withLock { stopTunnel() }
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf(startId)
            }

            ACTION_START -> {
                val serverId = intent.getStringExtra(EXTRA_SERVER_ID)
                serviceScope.launch {
                    operationMutex.withLock {
                        stopTunnel()
                        startTunnel(serverId)
                    }
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun startTunnel(serverId: String?) {
        val profile = ServerCatalog.state.value.servers.firstOrNull { it.id == serverId }
        if (profile == null || !profile.isReady()) {
            ConnectionState.update(ConnectionSnapshot())
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return
        }

        ConnectionState.update(ConnectionSnapshot(connecting = true, serverId = profile.id))
        var pendingTun: ParcelFileDescriptor? = null
        var pendingCore: CoreController? = null
        try {
            XrayRuntime.initialize(filesDir.absolutePath)
            val tun = Builder()
                .setSession(profile.name)
                .setMtu(TUN_MTU)
                .addAddress(TUN_ADDRESS, TUN_PREFIX)
                .addAddress(TUN_IPV6_ADDRESS, TUN_IPV6_PREFIX)
                .addRoute("0.0.0.0", 0)
                .addRoute("::", 0)
                .addDnsServer(DNS_SERVER)
                .addDisallowedApplication(packageName)
                .establish() ?: error("Android did not create the VPN interface.")
            pendingTun = tun

            val core = Libv2ray.newCoreController(object : CoreCallbackHandler {
                override fun startup(): Long {
                    ConnectionState.update(
                        ConnectionSnapshot(
                            connected = true,
                            serverId = profile.id,
                            startedAtElapsedMs = SystemClock.elapsedRealtime()
                        )
                    )
                    return 0
                }

                override fun shutdown(): Long {
                    if (ConnectionState.state.value.serverId == profile.id) {
                        ConnectionState.update(ConnectionSnapshot())
                    }
                    return 0
                }

                override fun onEmitStatus(status: Long, message: String?): Long = 0
            })
            pendingCore = core

            core.startLoop(XrayConfigBuilder.build(profile), tun.fd)
            coreController = core
            vpnInterface = tun
            pendingCore = null
            pendingTun = null
            ConnectionState.update(
                ConnectionSnapshot(
                    connected = true,
                    serverId = profile.id,
                    startedAtElapsedMs = SystemClock.elapsedRealtime()
                )
            )
            updateNotification(profile.name)
            startTrafficUpdates(profile.id)
        } catch (error: Exception) {
            Log.e(TAG, "VPN start failed for ${profile.id}: ${error.javaClass.simpleName}")
            pendingCore?.let { runCatching { it.stopLoop() } }
            coreController = null
            pendingTun?.closeQuietly()
            vpnInterface = null
            ConnectionState.update(
                ConnectionSnapshot(errorMessage = getString(R.string.connection_failed))
            )
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private suspend fun stopTunnel(preserveError: Boolean = false) {
        val errorMessage = if (preserveError) ConnectionState.state.value.errorMessage else null
        trafficJob?.cancelAndJoin()
        trafficJob = null
        coreController?.let { controller ->
            runCatching { controller.stopLoop() }
                .onFailure { Log.e(TAG, "VPN stop failed: ${it.javaClass.simpleName}") }
        }
        coreController = null
        vpnInterface?.closeQuietly()
        vpnInterface = null
        ConnectionState.update(ConnectionSnapshot(errorMessage = errorMessage))
    }

    private fun startTrafficUpdates(serverId: String) {
        trafficJob?.cancel()
        trafficJob = serviceScope.launch {
            var downloaded = 0L
            var uploaded = 0L
            while (isActive) {
                delay(1_000)
                val stats = coreController?.queryAllOutboundTrafficStats().orEmpty()
                stats.split(';').forEach { entry ->
                    val parts = entry.split(',', limit = 3)
                    if (parts.size == 3) {
                        val bytes = parts[2].toLongOrNull() ?: return@forEach
                        when (parts[1]) {
                            "downlink" -> downloaded += bytes
                            "uplink" -> uploaded += bytes
                        }
                    }
                }
                if (ConnectionState.state.value.serverId == serverId) {
                    ConnectionState.update(
                        ConnectionState.state.value.copy(
                            downloadedBytes = downloaded,
                            uploadedBytes = uploaded
                        )
                    )
                }
            }
        }
    }

    private fun updateNotification(serverName: String) {
        val manager = getSystemService(NotificationManager::class.java)
        manager.notify(NOTIFICATION_ID, buildNotification(serverName))
    }

    private fun buildNotification(title: String): Notification {
        val openApp = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.drex_logo)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(title)
            .setContentIntent(openApp)
            .setOngoing(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .build()
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    getString(R.string.app_name),
                    NotificationManager.IMPORTANCE_LOW
                )
            )
        }
    }

    override fun onRevoke() {
        serviceScope.launch {
            operationMutex.withLock { stopTunnel() }
            stopSelf()
        }
        super.onRevoke()
    }

    override fun onDestroy() {
        serviceScope.launch {
            operationMutex.withLock { stopTunnel(preserveError = true) }
        }.invokeOnCompletion { serviceScope.cancel() }
        super.onDestroy()
    }

    private fun ParcelFileDescriptor.closeQuietly() {
        runCatching { close() }
            .onFailure { Log.e(TAG, "VPN descriptor close failed: ${it.javaClass.simpleName}") }
    }

    companion object {
        const val ACTION_START = "com.drex.v2rayvpn.action.START"
        const val ACTION_STOP = "com.drex.v2rayvpn.action.STOP"
        const val EXTRA_SERVER_ID = "server_id"

        private const val TAG = "DrexVpnService"
        private const val CHANNEL_ID = "drex_vpn"
        private const val NOTIFICATION_ID = 101
        private const val TUN_ADDRESS = "10.77.0.1"
        private const val TUN_PREFIX = 30
        private const val TUN_IPV6_ADDRESS = "fd77::1"
        private const val TUN_IPV6_PREFIX = 126
        private const val TUN_MTU = 1500
        private const val DNS_SERVER = "1.1.1.1"
    }
}
