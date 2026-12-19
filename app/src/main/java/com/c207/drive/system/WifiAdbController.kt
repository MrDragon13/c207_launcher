package com.c207.drive.system

import java.net.InetSocketAddress
import java.net.Socket

data class AdbProbeStatus(
    val configuredPort: String,
    val propEnabled: Boolean,
    val portReachable: Boolean?
) {
    fun formatLine(): String {
        val cfg = configuredPort.ifEmpty { "off" }
        val reach = when (portReachable) {
            true -> "порт доступен"
            false -> "порт недоступен"
            null -> "не проверен"
        }
        return "ADB TCP: $cfg ($reach)"
    }
}

/**
 * Mirrors EventCenter.apk (com.core.ex.util.NetworkManager$WifiX.adb) for enabling
 * TCP ADB on port 5555 under UID 1000 without ksu. Reports property configuration
 * and actual TCP socket reachability separately. Never runs socket I/O on UI thread.
 */
object WifiAdbController {
    const val DEFAULT_PORT = "5555"

    fun currentPort(): String = getProp("service.adb.tcp.port")

    fun isTcpEnabled(): Boolean = currentPort() == DEFAULT_PORT

    fun isPortReachable(host: String = "127.0.0.1", port: Int = 5555, timeoutMs: Int = 400): Boolean =
        runCatching {
            Socket().use { socket ->
                socket.connect(InetSocketAddress(host, port), timeoutMs)
                true
            }
        }.getOrDefault(false)

    fun probeStatus(checkSocket: Boolean = false): AdbProbeStatus {
        val port = currentPort()
        val enabled = port == DEFAULT_PORT
        val reachable = if (checkSocket && enabled) isPortReachable(port = DEFAULT_PORT.toInt()) else null
        return AdbProbeStatus(configuredPort = port, propEnabled = enabled, portReachable = reachable)
    }

    fun enableTcp5555(): Result<String> = runCatching {
        // Avoid unnecessary adbd restart if already configured and reachable.
        if (currentPort() == DEFAULT_PORT && isPortReachable(port = DEFAULT_PORT.toInt())) {
            return@runCatching "Wi-Fi ADB уже активен (порт $DEFAULT_PORT)"
        }
        setProp("service.adb.tcp.port", DEFAULT_PORT)
        setProp("ctl.stop", "adbd")
        setProp("ctl.start", "adbd")
        val observed = currentPort()
        if (observed == DEFAULT_PORT) {
            "Wi-Fi ADB включён (свойство $DEFAULT_PORT; проверка порта…)"
        } else {
            error("port=${observed.ifEmpty { "empty" }} (возможно заблокировано sepolicy)")
        }
    }

    fun disableTcp(): Result<String> = runCatching {
        setProp("service.adb.tcp.port", "-1")
        setProp("ctl.stop", "adbd")
        setProp("ctl.start", "adbd")
        "Wi-Fi ADB выключен"
    }

    fun statusLine(portReachable: Boolean? = null): String =
        AdbProbeStatus(currentPort(), isTcpEnabled(), portReachable).formatLine()

    private fun getProp(key: String): String = runCatching {
        val cls = Class.forName("android.os.SystemProperties")
        cls.getMethod("get", String::class.java, String::class.java).invoke(null, key, "") as? String ?: ""
    }.getOrDefault("")

    private fun setProp(key: String, value: String) {
        val cls = Class.forName("android.os.SystemProperties")
        cls.getMethod("set", String::class.java, String::class.java).invoke(null, key, value)
    }
}
