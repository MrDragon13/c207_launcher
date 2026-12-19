package com.c207.drive.system

import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress

data class NetworkTimeResult(
    val epochMillis: Long,
    val source: String
)

/**
 * Minimal SNTP (UDP port 123) read-only probe used ONLY on explicit manual RTC sync.
 * Verifies real fresh network time instead of trusting the local device Calendar.
 * Never sets system time or MCU time automatically.
 */
object NetworkTimeProbe {
    private const val NTP_PORT = 123
    private const val NTP_EPOCH_OFFSET_SECONDS = 2_208_988_800L
    private const val MIN_VALID_EPOCH_MS = 1_767_225_600_000L // 2026-01-01T00:00:00Z
    private val SERVERS = listOf("time.google.com", "pool.ntp.org")

    fun queryNtp(timeoutMs: Int = 1500): Result<NetworkTimeResult> = runCatching {
        var lastError: Throwable? = null
        for (host in SERVERS) {
            try {
                val epoch = queryServer(host, timeoutMs)
                if (epoch >= MIN_VALID_EPOCH_MS) {
                    return@runCatching NetworkTimeResult(epochMillis = epoch, source = host)
                }
            } catch (err: Throwable) {
                lastError = err
            }
        }
        error("Сетевое время недоступно: ${lastError?.message ?: "нет ответа NTP"}")
    }

    private fun queryServer(host: String, timeoutMs: Int): Long {
        val address = InetAddress.getByName(host)
        val buffer = ByteArray(48)
        buffer[0] = 0b00_100_011 // LI=0, VN=4, Mode=3 (client)
        DatagramSocket().use { socket ->
            socket.soTimeout = timeoutMs
            val request = DatagramPacket(buffer, buffer.size, address, NTP_PORT)
            socket.send(request)
            val response = DatagramPacket(buffer, buffer.size)
            socket.receive(response)
        }
        val seconds = readUnsignedInt(buffer, 40)
        val fraction = readUnsignedInt(buffer, 44)
        require(seconds > NTP_EPOCH_OFFSET_SECONDS) { "Некорректный ответ NTP от $host" }
        val unixSeconds = seconds - NTP_EPOCH_OFFSET_SECONDS
        val millis = (fraction * 1000L) ushr 32
        return unixSeconds * 1000L + millis
    }

    private fun readUnsignedInt(bytes: ByteArray, offset: Int): Long =
        ((bytes[offset].toLong() and 0xFF) shl 24) or
            ((bytes[offset + 1].toLong() and 0xFF) shl 16) or
            ((bytes[offset + 2].toLong() and 0xFF) shl 8) or
            (bytes[offset + 3].toLong() and 0xFF)
}
