package com.c207.drive.vehicle

import android.os.Handler
import android.os.Looper
import android.util.Log
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Passive view of the OEM MCU's received serial envelopes. The OEM retains
 * exclusive ownership of the UART; we only consume its existing log records. */
internal class McuLogObserver(private val onFrame: (ByteArray) -> Unit) {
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
                child.inputStream.bufferedReader().useLines { lines ->
                    for (line in lines) {
                        if (!running) break
                        val frame = parseReceived(line) ?: continue
                        val cmd = frame[4].toInt() and 0xFF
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
