package com.drex.v2rayvpn

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

data class ConnectionSnapshot(
    val connecting: Boolean = false,
    val connected: Boolean = false,
    val serverId: String? = null,
    val startedAtElapsedMs: Long = 0L,
    val downloadedBytes: Long = 0L,
    val uploadedBytes: Long = 0L,
    val autoSelecting: Boolean = false,
    val errorMessage: String? = null
)

object ConnectionState {
    private val mutable = MutableStateFlow(ConnectionSnapshot())
    val state = mutable.asStateFlow()

    fun update(snapshot: ConnectionSnapshot) {
        mutable.value = snapshot
    }
}
