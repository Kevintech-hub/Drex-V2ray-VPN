package com.drex.v2rayvpn

import libv2ray.Libv2ray

object XrayRuntime {
    private var initialized = false

    @Synchronized
    fun initialize(filesPath: String) {
        if (!initialized) {
            Libv2ray.initCoreEnv(filesPath, "")
            initialized = true
        }
    }
}
