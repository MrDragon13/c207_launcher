package com.c207.drive.vehicle

import android.os.Handler
import android.os.Looper
import android.util.Log
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Passive view of the OEM MCU's received serial envelopes. The OEM retains
 * exclusive ownership of the UART; we only consume its existing log records. */
internal class McuLogObserver(
    private val onFrame: (ByteArray) -> Unit,
    private val onRawCan: (Int, ByteArray) -> Unit = { _, _ -> }
) {
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var running = false
    @Volatile private var process: Process? = null

    @Synchronized fun start() {
        if (running) return
        running = true
        Thread({
            // Start at the current time, never replay a previous ACC session.
            val since = SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US).format(Date())
            try {
                val child = ProcessBuilder("/system/bin/logcat", "-b", "main", "-v", "brief", "-T", since,
                    "SerialPortData:D", "*:S").redirectErrorStream(true).start()
                synchronized(this) {
                    if (!running) { child.destroy(); return@Thread }
                    process = child
                }
                Log.d("C207McuRaw", "Passive MCU log reader started")
                val lastByCmd = HashMap<Int, ByteArray>()
                val lastCanPayload = HashMap<Int, ByteArray>()
                val lastCanPostMs = HashMap<Int, Long>()
                var rawCanSeenCount = 0L
                child.inputStream.bufferedReader().useLines { lines ->
                    for (line in lines) {
                        if (!running) break
                        val frame = parseReceived(line) ?: continue
                        val cmd = frame[4].toInt() and 0xFF
                        if (cmd == 0x1D) {
                            val (canId, payload) = FactoryMcuFrame.rawCan1D(frame) ?: continue
                            if (canId !in SUPPORTED_CAN_IDS) continue
                            val prevCan = lastCanPayload[canId]
                            if (prevCan != null && prevCan.contentEquals(payload)) continue
                            val nowMs = android.os.SystemClock.elapsedRealtime()
                            val prevMs = lastCanPostMs[canId] ?: 0L
                            if (nowMs - prevMs < 100L) continue
                            lastCanPayload[canId] = payload
                            lastCanPostMs[canId] = nowMs
                            rawCanSeenCount++
                            if (rawCanSeenCount == 1L || rawCanSeenCount % 100L == 0L) {
                                Log.d("C207McuRaw", "live 0x1D canId=0x${canId.toString(16)} count=$rawCanSeenCount")
                            }
                            main.post { if (running) onRawCan(canId, payload) }
                            continue
                        }
                        if (!isSupportedFrame(frame)) continue
                        val prev = lastByCmd[cmd]
                        if (prev != null && prev.contentEquals(frame)) continue
                        lastByCmd[cmd] = frame
                        main.post { if (running) onFrame(frame) }
                    }
                }
            } catch (e: Exception) {
                if (running) Log.w("C207McuRaw", "Passive MCU reader unavailable", e)
            } finally {
                synchronized(this) {
                    process?.destroy()
                    process = null
                    running = false
                }
            }
        }, "C207-MCU-log").apply { isDaemon = true; start() }
    }

    @Synchronized fun stop() {
        running = false
        process?.destroy()
        process = null
        main.removeCallbacksAndMessages(null)
    }

    companion object {
        private val hex = Regex("0x([0-9a-fA-F]{2})(?=\\s|$)")
        private val SUPPORTED_CAN_IDS = setOf(
            0x001, 0x002, 0x003, 0x006, 0x02f, 0x045,
            0x069, 0x105, 0x10c, 0x19f, 0x203, 0x205, 0x375
        )
        fun isSupportedFrame(frame: ByteArray): Boolean =
            FactoryMcuFrame.driverDoor(frame) != null ||
                FactoryMcuFrame.controls(frame) != null ||
                FactoryMcuFrame.dashboard(frame) != null ||
                FactoryClimate.decode(frame) != null
        fun parseReceived(line: String): ByteArray? {
            if (!line.contains("SerialPortData") || !line.contains("receiveData:")) return null
            val payload = line.substringAfter("receiveData:").trim()
            if (payload.length > 1280) return null
            val tokens = payload.split(Regex("\\s+"))
            if (tokens.size !in 6..256) return null
            val bytes = ByteArray(tokens.size)
            for (index in tokens.indices) {
                val match = hex.matchEntire(tokens[index]) ?: return null
                bytes[index] = match.groupValues[1].toInt(16).toByte()
            }
            return bytes.takeIf { FactoryMcuFrame.isValid(it, it[4].toInt() and 255) }
        }
    }
}
