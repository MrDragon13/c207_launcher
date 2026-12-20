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
    private val onRawCanBatch: (Map<Int, RawCanC207Decoder.Reading>) -> Boolean = { true },
    private val onHighRateWheelSpeeds: ((RawCanC207Decoder.Reading.WheelSpeeds, Long) -> Unit)? = null
) {
    @Volatile var highRateWheelEnabled: Boolean = false
    private val main = Handler(Looper.getMainLooper())
    private class Session {
        @Volatile var active = true
        @Volatile var process: Process? = null
        val pending = LinkedHashMap<Int, RawCanC207Decoder.Reading>()
        val delivered = HashMap<Int, RawCanC207Decoder.Reading>()
        var flushScheduled = false
    }
    private var session: Session? = null

    @Synchronized fun start() {
        if (session?.active == true) return
        val current = Session()
        session = current
        Thread({
            while (current.active) {
                val since = SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US).format(Date())
                var child: Process? = null
                try {
                    child = ProcessBuilder("/system/bin/logcat", "-b", "main", "-v", "brief", "-T", since,
                        "SerialPortData:D", "*:S").redirectErrorStream(true).start()
                    current.process = child
                    if (!current.active) break
                    val lastByCmd = HashMap<Int, ByteArray>()
                    child.inputStream.bufferedReader().useLines { lines ->
                        for (line in lines) {
                            if (!current.active) break
                            val frame = parseReceived(line) ?: continue
                            val cmd = frame[4].toInt() and 255
                            if (cmd == 0x1D) {
                                val (id, payload) = FactoryMcuFrame.rawCan1D(frame) ?: continue
                                if (id !in SUPPORTED_CAN_IDS) continue
                                val reading = RawCanC207Decoder.decode(id, payload) ?: continue
                                if (id == 0x203 && highRateWheelEnabled && reading is RawCanC207Decoder.Reading.WheelSpeeds) {
                                    onHighRateWheelSpeeds?.invoke(reading, System.currentTimeMillis())
                                }
                                enqueue(current, id, reading)
                            } else if (isSupportedFrame(frame)) {
                                if (lastByCmd[cmd]?.contentEquals(frame) == true) continue
                                lastByCmd[cmd] = frame
                                main.post { if (current.active) onFrame(frame) }
                            }
                        }
                    }
                } catch (e: Exception) {
                    if (current.active) Log.w("C207McuRaw", "Passive MCU reader unavailable", e)
                } finally {
                    child?.destroy()
                    current.process = null
                }
                if (current.active) Thread.sleep(1000L)
            }
        }, "C207-MCU-log").apply { isDaemon = true; start() }
    }

    private fun enqueue(current: Session, id: Int, reading: RawCanC207Decoder.Reading) {
        synchronized(current) {
            if (!current.active) return
            current.pending[id] = reading
            if (current.flushScheduled) return
            current.flushScheduled = true
        }
        main.postDelayed({
            val batch = synchronized(current) {
                current.flushScheduled = false
                val changed = current.pending.filter { (key, value) -> current.delivered[key] != value }
                current.pending.clear()
                current.delivered.putAll(changed)
                changed
            }
            if (current.active && batch.isNotEmpty() && !onRawCanBatch(batch)) {
                synchronized(current) { current.delivered.clear() }
            }
        }, 100L)
    }

    @Synchronized fun stop() {
        session?.let { it.active = false; it.process?.destroy() }
        session = null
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
