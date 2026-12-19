package com.c207.drive.system

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.Handler
import android.os.Looper
import java.util.concurrent.Executors

/** Attempts the saved hotspot after wake, leaving another working Wi-Fi network alone. */
class PreferredWifiController(
    context: Context,
    private val onStatus: (String) -> Unit
) {
    private val wifi = context.applicationContext.getSystemService(WifiManager::class.java)
    private val connectivity = context.getSystemService(ConnectivityManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    @Volatile private var generation = 0L
    @Volatile private var closed = false
    private val target = "iPhone 16 pro"

    fun start() {
        stop()
        val token = generation
        for (delay in listOf(0L, 5000L, 15000L, 35000L, 60000L)) {
            handler.postDelayed({ attempt(token, false, delay == 60000L) }, delay)
        }
    }

    fun connect() {
        stop()
        attempt(generation, true, false)
        val token = generation
        handler.postDelayed({ attempt(token, false, true) }, 8000)
    }

    fun stop() {
        generation++
        handler.removeCallbacksAndMessages(null)
    }

    fun close() {
        stop()
        closed = true
        worker.shutdownNow()
    }

    @Suppress("DEPRECATION")
    private fun attempt(token: Long, manual: Boolean, last: Boolean) {
        if (closed || token != generation) return
        worker.execute {
            if (closed || token != generation) return@execute
            val result = runCatching {
                if (!wifi.isWifiEnabled) return@runCatching "Wi-Fi выключен" to true
                val info = wifi.connectionInfo
                val ssid = info.ssid?.removeSurrounding("\"")
                val wifiNetwork = connectivity.allNetworks.firstOrNull { network ->
                    connectivity.getNetworkCapabilities(network)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
                }
                val connected = wifiNetwork != null
                if (connected && ssid == target) {
                    val validated = connectivity.getNetworkCapabilities(wifiNetwork)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
                    return@runCatching (if (validated) "Подключено" else "Без интернета") to true
                }
                if (connected && !manual) return@runCatching "Другая сеть" to true
                val saved = wifi.configuredNetworks?.firstOrNull { it.SSID?.removeSurrounding("\"") == target }
                    ?: return@runCatching "Открыть Wi-Fi" to true
                val visible = wifi.scanResults.any { it.SSID == target }
                if (!visible && !manual) return@runCatching "Точка не видна" to last
                if (closed || token != generation) return@execute
                if (!wifi.enableNetwork(saved.networkId, true)) return@runCatching "Открыть Wi-Fi" to true
                "Подключение…" to last
            }.getOrElse { "Открыть Wi-Fi" to true }
            handler.post {
                if (closed || token != generation) return@post
                onStatus(result.first)
                if (result.second) stop()
            }
        }
    }
}
