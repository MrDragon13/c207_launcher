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
    private val onRawCanObservation: (Map<Int, RawCanC207Decoder.Reading>, Long?) -> Unit = { _, _ -> },
    private val onHighRateWheelSpeeds: ((RawCanC207Decoder.Reading.WheelSpeeds, Long) -> Unit)? = null
) {
    @Volatile var highRateWheelEnabled: Boolean = false
    private val main = Handler(Looper.getMainLooper())
    private inner class Session {
        @Volatile var active = true
        @Volatile var process: Process? = null
        val coalescer = CanFrameCoalescer(
            deliver = { batch -> active && onRawCanBatch(batch) },
            observe = { observations, timestampMs -> if (active) onRawCanObservation(observations, timestampMs) },
            schedule = { delayMs, task -> main.postDelayed({ if (active) task() }, delayMs) }
        )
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
                    child = ProcessBuilder("/system/bin/logcat", "-b", "main", "-v", "epoch", "-T", since,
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
                                if (!isSupportedCanId(id)) continue
                                val reading = RawCanC207Decoder.decode(id, payload) ?: continue
                                val timestamp = if (id == 0x203) sourceTimestampMs(line) else null
                                if (id == 0x203 && highRateWheelEnabled && reading is RawCanC207Decoder.Reading.WheelSpeeds) {
                                    if (timestamp != null) main.post { if (current.active && highRateWheelEnabled) onHighRateWheelSpeeds?.invoke(reading, timestamp) }
                                }
                                main.post { if (current.active) current.coalescer.enqueue(id, reading, timestamp) }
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

    @Synchronized fun stop() {
        session?.let { it.active = false; it.process?.destroy() }
        session?.coalescer?.reset()
        session = null
    }

    companion object {
        private val hex = Regex("0x([0-9a-fA-F]{2})(?=\\s|$)")
        fun sourceTimestampMs(line: String): Long? {
            val seconds = line.trimStart().substringBefore(' ').toDoubleOrNull() ?: return null
            if (!seconds.isFinite() || seconds < 1_000_000_000.0) return null
            return kotlin.math.round(seconds * 1000.0).toLong()
        }
        private val SUPPORTED_CAN_IDS = setOf(
            0x001, 0x002, 0x003, 0x004, 0x006, 0x007, 0x02f, 0x045,
            0x069, 0x04b, 0x0bb, 0x0bc, 0x105, 0x10c, 0x10d, 0x10e, 0x12d, 0x19f, 0x203, 0x204, 0x205,
            0x20b, 0x231, 0x2ee, 0x31f, 0x34d, 0x355, 0x369, 0x375, 0x388, 0x3d1, 0x3fc, 0x41f
        )
        internal fun isSupportedCanId(id: Int): Boolean = id in SUPPORTED_CAN_IDS
        /**
         * Multiplexed `0x204` VIN fragments arrive 20–30 ms apart inside one 100 ms batch
         * window; coalescing pending readings by CAN ID would drop b0=0 and b0=1, so each
         * fragment is delivered immediately (like blinker edges).
         */
        internal fun isIndependentReading(reading: RawCanC207Decoder.Reading): Boolean =
            reading is RawCanC207Decoder.Reading.VinFragment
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
