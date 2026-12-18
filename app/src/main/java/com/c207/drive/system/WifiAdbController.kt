package com.c207.drive.system

/**
 * Mirrors EventCenter.apk (com.core.ex.util.NetworkManager$WifiX.adb) for enabling
 * TCP ADB on port 5555 under UID 1000 without ksu. Returns explicit failure details
 * if sepolicy restricts SystemProperties on the head unit.
 */
object WifiAdbController {
    const val DEFAULT_PORT = "5555"

    fun currentPort(): String = getProp("service.adb.tcp.port")

    fun isTcpEnabled(): Boolean = currentPort() == DEFAULT_PORT

    fun enableTcp5555(): Result<String> = runCatching {
        setProp("service.adb.tcp.port", DEFAULT_PORT)
        setProp("ctl.stop", "adbd")
        setProp("ctl.start", "adbd")
        val observed = currentPort()
        if (observed == DEFAULT_PORT) {
            "Wi-Fi ADB включён (порт $DEFAULT_PORT)"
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

    fun statusLine(): String {
        val port = currentPort().ifEmpty { "off" }
        return "ADB TCP: $port"
    }

    private fun getProp(key: String): String = runCatching {
        val cls = Class.forName("android.os.SystemProperties")
        cls.getMethod("get", String::class.java, String::class.java).invoke(null, key, "") as? String ?: ""
    }.getOrDefault("")

    private fun setProp(key: String, value: String) {
        val cls = Class.forName("android.os.SystemProperties")
        cls.getMethod("set", String::class.java, String::class.java).invoke(null, key, value)
    }
}
