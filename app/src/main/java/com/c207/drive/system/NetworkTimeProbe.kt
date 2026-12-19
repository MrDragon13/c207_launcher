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
        val requestBytes = ByteArray(48)
        requestBytes[0] = 0b00_100_011
        // The server echoes the transmit field into its originate field.
        val nonce = ByteArray(8).also { java.security.SecureRandom().nextBytes(it) }
        nonce.copyInto(requestBytes, 40)
        val responseBytes = ByteArray(512)
        val response = DatagramPacket(responseBytes, responseBytes.size)
        val start = System.nanoTime()
        DatagramSocket().use { socket ->
            socket.soTimeout = timeoutMs
            socket.connect(address, NTP_PORT)
            socket.send(DatagramPacket(requestBytes, requestBytes.size))
            socket.receive(response)
        }
        val roundTripMs = (System.nanoTime() - start) / 1_000_000L
        require(roundTripMs <= timeoutMs + 200L) { "Просроченный ответ NTP" }
        return validatedTimestamp(responseBytes, response.length, nonce) + roundTripMs / 2
    }

    internal fun validatedTimestamp(bytes: ByteArray, length: Int, nonce: ByteArray): Long {
        require(length >= 48 && bytes.size >= length && nonce.size == 8) { "Короткий ответ NTP" }
        val header = bytes[0].toInt() and 255
        val version = (header shr 3) and 7
        val stratum = bytes[1].toInt() and 255
        require(header shr 6 != 3 && header and 7 == 4 && version in 3..4 && stratum in 1..15) {
            "Несинхронизированный сервер NTP"
        }
        require(bytes.copyOfRange(24, 32).contentEquals(nonce)) { "Ответ NTP не соответствует запросу" }
        require(readUnsignedInt(bytes, 32) != 0L) { "Нет времени приёма NTP" }
        val seconds = readUnsignedInt(bytes, 40)
        val fraction = readUnsignedInt(bytes, 44)
        val time = (seconds - NTP_EPOCH_OFFSET_SECONDS) * 1000L + ((fraction * 1000L) ushr 32)
        require(time >= MIN_VALID_EPOCH_MS) { "Некорректное время NTP" }
        return time
    }

    private fun readUnsignedInt(bytes: ByteArray, offset: Int): Long =
        ((bytes[offset].toLong() and 0xFF) shl 24) or
            ((bytes[offset + 1].toLong() and 0xFF) shl 16) or
            ((bytes[offset + 2].toLong() and 0xFF) shl 8) or
            (bytes[offset + 3].toLong() and 0xFF)
}
