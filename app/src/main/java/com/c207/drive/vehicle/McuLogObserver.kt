package com.c207.drive.vehicle

import android.util.Log
import com.c207.drive.domain.LifecycleBound
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** Passive view of the OEM MCU's received serial envelopes. The OEM retains
 * exclusive ownership of the UART; we only consume its existing log records. */
internal class McuLogObserver(
    private val onFrame: (ByteArray) -> Unit,
    private val onRawCanBatch: (Map<Int, RawCanC207Decoder.Reading>) -> Boolean = { true },
    private val onRawCanObservation: (Map<Int, RawCanC207Decoder.Reading>, Long?) -> Unit = { _, _ -> },
    private val onHighRateWheelSpeeds: ((RawCanC207Decoder.Reading.WheelSpeeds, Long) -> Unit)? = null,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val mainDispatcher: CoroutineDispatcher = Dispatchers.Main.immediate,
) : LifecycleBound {
    @Volatile var highRateWheelEnabled: Boolean = false

    /** Latest payload per CAN id for the Signals tab; filled before any decoder filtering. */
    @Volatile var rawFrameCache: LiveFrameCache? = null

    private var scope: CoroutineScope = newScope()

    private inner class Session(val scope: CoroutineScope) {
        @Volatile var active = true
        @Volatile var process: Process? = null
        val coalescer = CanFrameCoalescer(
            deliver = { batch -> active && onRawCanBatch(batch) },
            observe = { observations, timestampMs -> if (active) onRawCanObservation(observations, timestampMs) },
            schedule = { delayMs, task ->
                scope.launch(mainDispatcher) {
                    delay(delayMs)
                    if (active) task()
                }
            }
        )
    }

    private var session: Session? = null

    @Synchronized override fun start() {
        if (session?.active == true) return
        if (!scope.isActive) scope = newScope()
        val current = Session(scope)
        session = current
        current.scope.launch(ioDispatcher) {
            while (isActive && current.active) {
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
                                rawFrameCache?.onCanFrame(id, payload, android.os.SystemClock.elapsedRealtime())
                                if (!isSupportedCanId(id)) continue
                                val reading = RawCanC207Decoder.decode(id, payload) ?: continue
                                val timestamp = if (id == 0x203) sourceTimestampMs(line) else null
                                if (id == 0x203 && highRateWheelEnabled && reading is RawCanC207Decoder.Reading.WheelSpeeds) {
                                    if (timestamp != null) current.scope.launch(mainDispatcher) {
                                        if (current.active && highRateWheelEnabled) onHighRateWheelSpeeds?.invoke(reading, timestamp)
                                    }
                                }
                                current.scope.launch(mainDispatcher) {
                                    if (current.active) current.coalescer.enqueue(id, reading, timestamp)
                                }
                            } else if (isSupportedFrame(frame)) {
                                if (lastByCmd[cmd]?.contentEquals(frame) == true && FactoryMcuFrame.dashboard(frame) == null) continue
                                lastByCmd[cmd] = frame
                                current.scope.launch(mainDispatcher) {
                                    if (current.active) onFrame(frame)
                                }
                            }
                        }
                    }
                } catch (e: Exception) {
                    if (current.active) Log.w("C207McuRaw", "Passive MCU reader unavailable", e)
                } finally {
                    child?.destroy()
                    current.process = null
                }
                if (current.active) {
                    try {
                        delay(1000L)
                    } catch (_: Exception) {
                        break
                    }
                }
            }
        }
    }

    @Synchronized override fun stop() {
        val current = session ?: return
        current.active = false
        current.process?.destroy()
        current.coalescer.reset()
        session = null
        scope.cancel()
    }

    private fun newScope(): CoroutineScope = CoroutineScope(SupervisorJob() + ioDispatcher)

    companion object {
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
        fun parseReceived(line: String): ByteArray? = McuLogLineParser.parse(line)
    }
}
