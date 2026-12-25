package com.c207.drive.system

import java.net.InetSocketAddress
import java.net.Socket
import javax.inject.Inject

data class AdbProbeStatus(
    val requestedPort: String,
    val daemonRunning: Boolean?,
    val localPortReachable: Boolean?,
    val externalVerified: Boolean = false
) {
    fun formatLine(): String {
        val req = requestedPort.ifEmpty { "off" }
        val svc = when (daemonRunning) {
            true -> "�������?�%��?��"
            false -> "�?�?�'���?�?�?�>��?��"
            null -> "�?�����?��?�'�?�?"
        }
        val local = when (localPortReachable) {
            true -> "�?�?�?�'�?����?"
            false -> "�?��?�?�?�'�?����?"
            null -> "�?�� ���?�?�?��?��?"
        }
        val ext = if (externalVerified) "�?�?�?�'�?����?" else "�?�� ���?�?�?��?��? ����?�?��"
        return "ADB TCP: �������?�?�?=$req �� �?�>�?��+��=$svc �� 127.0.0.1:$req=$local �� �?�?��?�?.=$ext"
    }
}

/**
 * Mirrors EventCenter.apk (com.core.ex.util.NetworkManager$WifiX.adb) for enabling
 * TCP ADB on port 5555 under UID 1000 without ksu. Strictly separates:
 * 1) requested property (service.adb.tcp.port),
 * 2) daemon state (init.svc.adbd),
 * 3) loopback TCP reachability (127.0.0.1:5555),
 * 4) external reachability (never assumed from loopback).
 * Never runs socket I/O on the UI thread and never restarts adbd just to probe.
 */
class WifiAdbAdapter @Inject constructor() {
    companion object {
        const val DEFAULT_PORT = "5555"
    }

    fun currentPort(): String = getProp("service.adb.tcp.port")

    fun isTcpEnabled(): Boolean = currentPort() == DEFAULT_PORT

    fun isDaemonRunning(): Boolean? = when (getProp("init.svc.adbd").lowercase()) {
        "running" -> true
        "stopped", "stopping" -> false
        else -> null
    }

    fun isPortReachable(host: String = "127.0.0.1", port: Int = 5555, timeoutMs: Int = 400): Boolean =
        runCatching {
            Socket().use { socket ->
                socket.connect(InetSocketAddress(host, port), timeoutMs)
                true
            }
        }.getOrDefault(false)

    fun probeStatus(checkSocket: Boolean = false): AdbProbeStatus {
        val port = currentPort()
        val daemon = isDaemonRunning()
        val enabled = port == DEFAULT_PORT
        val local = if (checkSocket && enabled) isPortReachable(port = DEFAULT_PORT.toInt()) else null
        return AdbProbeStatus(
            requestedPort = port,
            daemonRunning = daemon,
            localPortReachable = local,
            externalVerified = false
        )
    }

    fun enableTcp5555(): Result<String> = runCatching {
        val existing = probeStatus(checkSocket = true)
        if (existing.requestedPort == DEFAULT_PORT && existing.localPortReachable == true) {
            return@runCatching "�?��� ����'��?�?�?: ${existing.formatLine()}"
        }
        setProp("service.adb.tcp.port", DEFAULT_PORT)
        setProp("ctl.stop", "adbd")
        setProp("ctl.start", "adbd")
        var after = probeStatus(checkSocket = true)
        repeat(5) {
            if (after.localPortReachable != true && after.requestedPort == DEFAULT_PORT) {
                Thread.sleep(250L)
                after = probeStatus(checkSocket = true)
            }
        }
        if (after.requestedPort != DEFAULT_PORT) {
            error("���?�?���?�'�?�? �?�� ���?��?��?��?�? (${after.formatLine()}; �?��?�?�?�'�?�? �?�?�?���?��ؐ�?��� sepolicy)")
        }
        if (after.localPortReachable != true) {
            error("���?�?���?�'�?�? ��������?���?�?, �?�? �>�?����>�?�?�<�� ���?�?�' �?�� �?�'�?��ؐ���' (${after.formatLine()})")
        }
        "�>�?����>�?�?�? �?�?�?�'�?���?�? (���?�?�?��?�?�'�� ��� �?�?��?�?��� �?��'��): ${after.formatLine()}"
    }

    fun disableTcp(): Result<String> = runCatching {
        setProp("service.adb.tcp.port", "-1")
        setProp("ctl.stop", "adbd")
        setProp("ctl.start", "adbd")
        val after = probeStatus(checkSocket = false)
        require(after.requestedPort != DEFAULT_PORT && !isPortReachable()) { "�?�?�?�' �?�?�' ��%�' �?�?�?�'�?����?" }
        "�'�<��>�?�ؐ�?�?: ${after.formatLine()}"
    }

    fun statusLine(cached: AdbProbeStatus? = null): String =
        (cached ?: probeStatus(checkSocket = false)).formatLine()

    private fun getProp(key: String): String = runCatching {
        val cls = Class.forName("android.os.SystemProperties")
        cls.getMethod("get", String::class.java, String::class.java).invoke(null, key, "") as? String ?: ""
    }.getOrDefault("")

    private fun setProp(key: String, value: String) {
        val cls = Class.forName("android.os.SystemProperties")
        cls.getMethod("set", String::class.java, String::class.java).invoke(null, key, value)
    }
}
