package com.c207.drive.vehicle

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import android.os.Parcel
import java.util.ArrayDeque

data class RawEventRecord(
    val channel: String,
    val param1: Int,
    val param2: Int,
    val param3: Int,
    val hexData: String,
    val extra: String?,
    val elapsedMs: Long
) {
    fun formatLine(): String =
        "$channel p1=$param1 p2=$param2 p3=$param3 data=[$hexData] extra=${extra.orEmpty()}"
}

/**
 * Raw-Binder client for com.szchoiceway.eventcenter.IEventService (exported, UID 1000).
 * Transaction codes extracted directly from GT7HPro-CAR EventCenter.apk via dexdump.
 * All calls are guarded so absence/crash of EventService (e.g. emulator) never breaks C207 Drive.
 */
class IEventServiceBridge(
    private val context: Context,
    private val sysVarAdapter: com.c207.drive.system.SysVarAdapter,
    private val onConnectionChanged: (Boolean) -> Unit = {}
) {
    companion object {
        private const val EVENT_PKG = "com.szchoiceway.eventcenter"
        private const val EVENT_ACTION = "com.szchoiceway.eventcenter.EventService"
        private const val DESCRIPTOR_SERVICE = "com.szchoiceway.eventcenter.IEventService"

        // Verified against GT7HPro-CAR EventCenter.apk Stub$Proxy bytecode:
        private const val TX_SEND_SYSTEM_KEY = 4
        private const val TX_GET_MCU_VER = 32
        private const val TX_PUT_SETTING_INT = 34
        private const val TX_COMMIT_SETTING = 38
        private const val TX_SEND_SYS_RTC_TIME_MCU = 65
        private const val TX_SEND_BL_VAL = 68
        private const val TX_SEND_BLACK_STATE = 72
        private const val TX_IS_BRAKE_CONNECTED = 73
        private const val TX_GET_CURR_DIM = 112
        private const val TX_GET_TFT_VER = 113
        private const val TX_GET_PARK = 117
        private const val TX_GET_GEAR_TYPE = 154
        // Callback setters in this firmware are single-slot. Never claim or clear them.

        const val MAX_RING_SIZE = 120
        private const val ACTION_SEND_MCU_DATA = "ZXW_ACTION_SEND_MCU_DATA"

        fun formatHex(bytes: ByteArray?): String {
            if (bytes == null || bytes.isEmpty()) return ""
            return bytes.take(64).joinToString(" ") { "%02X".format(it) }
        }
    }

    @Volatile
    private var binder: IBinder? = null
    private var bound = false
    private val ringBuffer = ArrayDeque<RawEventRecord>(MAX_RING_SIZE)
    private val lock = Any()

    // Observe selected read-only values only during an explicit diagnostic session.
    private val workerLock = Any()
    @Volatile private var worker: java.util.concurrent.ExecutorService? = null

    private fun submitWorker(block: () -> Unit) {
        synchronized(workerLock) {
            val current = worker ?: return
            if (!current.isShutdown) {
                current.execute(block)
            }
        }
    }
    @Volatile private var monitorGeneration = 0L
    @Volatile var monitoringEnabled = false
        private set

    fun setMonitoringEnabled(enabled: Boolean) {
        monitoringEnabled = enabled
        monitorGeneration++
        main.removeCallbacks(sysVarPoll)
        if (enabled && running) main.post(sysVarPoll)
    }

    private val watchedSysVars = listOf(
        "KESAIWEI_RECORD_BELT",
        "KESAIWEI_RECORD_PARK",
        "KESAIWEI_CUR_SELECT_POSITION",
        "KSW_DATA_SMALL_LIGHT_ON"
    )
    private val sysVarSeen = HashMap<String, Int>()
    private val sysVarPoll = object : Runnable {
        override fun run() {
            if (!running || !monitoringEnabled) return
            val generation = monitorGeneration
            submitWorker {
                if (!monitoringEnabled || generation != monitorGeneration) return@submitWorker
                val values = watchedSysVars.associateWith { sysVarAdapter.readInt(context, it) }
                main.post {
                    if (!running || !monitoringEnabled || generation != monitorGeneration) return@post
                    for ((key, value) in values) {
                        if (value != null && sysVarSeen.put(key, value) != value) {
                            android.util.Log.d("C207SysVar", "$key=$value")
                            recordExternal(RawEventRecord("SYSVAR", 0, 0, 0, "", "$key=$value", android.os.SystemClock.elapsedRealtime()))
                        }
                    }
                    main.postDelayed(this, 1500L)
                }
            }
        }
    }

    private val main = android.os.Handler(android.os.Looper.getMainLooper())
    @Volatile private var running = false
    private var waitMs = 1000L
    @Volatile private var info = "подключение"
    private val retry = Runnable {
        if (running && !isConnected()) {
            if (bound) runCatching { context.unbindService(connection) }
            bound = false
            start()
        }
    }
    private fun reconnect() {
        main.removeCallbacks(retry)
        if (running) main.postDelayed(retry, waitMs)
        waitMs = (waitMs * 2).coerceAtMost(60000L)
    }
    private val connection: ServiceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            binder = service
            if (!running) { binder = null; return }
            if (service != null) {
                main.removeCallbacks(retry)
                waitMs = 1000L
                if (desiredCanBus != 0) {
                    submitWorker {
                        ownedCanBus = 0
                        reconcileCanStream()
                    }
                }
            } else reconnect()
            onConnectionChanged(service != null)
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            binder = null
            ownedCanBus = 0
            onConnectionChanged(false)
            reconnect()
        }
        override fun onBindingDied(name: ComponentName?) = onServiceDisconnected(name)
        override fun onNullBinding(name: ComponentName?) = onServiceDisconnected(name)
    }

    /**
     * Toggles the OEM MCU's read-only CAN1 stream (`sendKSW_0x00_0x70(0x0F, busIndex)`).
     * When `EventService.canGatherPath` is empty, `EventCenter` receives `0x1D` frames
     * over UART and logs them to `SerialPortData` in RAM without writing to eMMC.
     */
    @Volatile private var desiredCanBus = 0
    @Volatile private var ownedCanBus = 0
    fun ownsCan1Stream(): Boolean = running && ownedCanBus == 1 && desiredCanBus == 1 && isConnected()
    private val canStreamPoll = object : Runnable {
        override fun run() {
            if (!running) return
            submitWorker { reconcileCanStream() }
            if (desiredCanBus != 0) main.postDelayed(this, 5000L)
        }
    }

    fun setCanGatherStreamEnabled(enabled: Boolean, busIndex: Int = 1) {
        desiredCanBus = if (enabled) busIndex.coerceIn(1, 3) else 0
        main.removeCallbacks(canStreamPoll)
        if (running) main.post(canStreamPoll)
    }

    private fun reconcileCanStream() {
        val factoryCapture = sysVarAdapter.canCaptureIndex(context)
        if (factoryCapture != 0) {
            ownedCanBus = 0
            return
        }
        val desired = desiredCanBus
        if (desired == ownedCanBus || (desired != 0 && !isConnected())) return
        if (requestCanGatherStream(desired != 0, desired)) ownedCanBus = desired
    }

    private fun requestCanGatherStream(enabled: Boolean, busIndex: Int): Boolean {
        val bus = if (enabled) busIndex.coerceIn(1, 3) else 0
        val flag = if (enabled) 1 else 0
        val cmd = byteArrayOf(
            0xF2.toByte(), 0x00, 0x70, 0x03, 0x0F, flag.toByte(), bus.toByte()
        )
        return runCatching {
            context.sendBroadcast(
                Intent(ACTION_SEND_MCU_DATA)
                    .setPackage(EVENT_PKG)
                    .putExtra("data", cmd)
            )
            android.util.Log.d("C207McuRaw", "CAN gather stream enabled=$enabled bus=$bus")
            true
        }.onFailure {
            android.util.Log.w("C207McuRaw", "CAN gather broadcast failed", it)
        }.getOrDefault(false)
    }

    fun start() {
        running = true
        synchronized(workerLock) {
            if (worker == null || worker?.isShutdown == true) {
                worker = java.util.concurrent.Executors.newSingleThreadExecutor()
            }
        }
        if (bound) return
        val intent = Intent(EVENT_ACTION).setPackage(EVENT_PKG)
        bound = runCatching {
            context.bindService(intent, connection, Context.BIND_AUTO_CREATE)
        }.getOrDefault(false)
        if (!bound) { onConnectionChanged(false); reconnect() } else main.postDelayed(retry, 15000L)
    }

    fun stop() {
        running = false
        main.removeCallbacks(retry)
        setMonitoringEnabled(false)
        main.removeCallbacks(canStreamPoll)
        desiredCanBus = 0
        submitWorker { reconcileCanStream() }
        synchronized(workerLock) {
            val current = worker
            worker = null
            if (current != null && !current.isShutdown) {
                current.shutdown()
            }
        }
        if (bound) {
            runCatching { context.unbindService(connection) }
        }
        bound = false
        binder = null
    }

    fun isConnected(): Boolean = binder?.isBinderAlive == true

    fun readMcuVersion(): String? = transactString(TX_GET_MCU_VER)
    fun readTftVersion(): String? = transactString(TX_GET_TFT_VER)
    fun readParkBrake(): Boolean? = transactBool(TX_GET_PARK)
    fun readGearType(): Int? = transactInt(TX_GET_GEAR_TYPE)
    fun readCurrentDim(): Int? = transactInt(TX_GET_CURR_DIM)

    fun putSettingInt(key: String, value: Int): Boolean {
        val svc = binder ?: return false
        return runCatching {
            val data = Parcel.obtain()
            val reply = Parcel.obtain()
            try {
                data.writeInterfaceToken(DESCRIPTOR_SERVICE)
                data.writeString(key)
                data.writeInt(value)
                check(svc.transact(TX_PUT_SETTING_INT, data, reply, 0))
                reply.readException()
                true
            } finally {
                reply.recycle()
                data.recycle()
            }
        }.getOrDefault(false)
    }

    fun commitSetting(): Boolean {
        val svc = binder ?: return false
        return runCatching {
            val data = Parcel.obtain()
            val reply = Parcel.obtain()
            try {
                data.writeInterfaceToken(DESCRIPTOR_SERVICE)
                check(svc.transact(TX_COMMIT_SETTING, data, reply, 0))
                reply.readException()
                true
            } finally {
                reply.recycle()
                data.recycle()
            }
        }.getOrDefault(false)
    }

    fun setBacklight(day: Int, night: Int): Boolean {
        val svc = binder ?: return false
        val d = day.coerceIn(0, 100).toByte()
        val n = night.coerceIn(0, 100).toByte()
        return runCatching {
            val data = Parcel.obtain()
            val reply = Parcel.obtain()
            try {
                data.writeInterfaceToken(DESCRIPTOR_SERVICE)
                data.writeByte(d)
                data.writeByte(n)
                check(svc.transact(TX_SEND_BL_VAL, data, reply, 0))
                reply.readException()
                true
            } finally {
                reply.recycle()
                data.recycle()
            }
        }.getOrDefault(false)
    }

    fun setBlackScreen(black: Boolean): Boolean {
        val svc = binder ?: return false
        return runCatching {
            val data = Parcel.obtain()
            val reply = Parcel.obtain()
            try {
                data.writeInterfaceToken(DESCRIPTOR_SERVICE)
                data.writeInt(if (black) 1 else 0)
                check(svc.transact(TX_SEND_BLACK_STATE, data, reply, 0))
                reply.readException()
                true
            } finally {
                reply.recycle()
                data.recycle()
            }
        }.getOrDefault(false)
    }

    fun sendRtcTime(year: Int, month: Int, day: Int, hour: Int, minute: Int, second: Int): Boolean {
        val svc = binder ?: return false
        if (year < 2026 || month !in 1..12 || day !in 1..31 || hour !in 0..23 || minute !in 0..59 || second !in 0..59) {
            return false
        }
        return runCatching {
            val data = Parcel.obtain()
            val reply = Parcel.obtain()
            try {
                data.writeInterfaceToken(DESCRIPTOR_SERVICE)
                data.writeInt(year)
                data.writeInt(month)
                data.writeInt(day)
                data.writeInt(hour)
                data.writeInt(minute)
                data.writeInt(second)
                check(svc.transact(TX_SEND_SYS_RTC_TIME_MCU, data, reply, 0))
                reply.readException()
                true
            } finally {
                reply.recycle()
                data.recycle()
            }
        }.getOrDefault(false)
    }

    fun sendSystemKey(keyCode: Int): Boolean {
        val svc = binder ?: return false
        return runCatching {
            val data = Parcel.obtain()
            val reply = Parcel.obtain()
            try {
                data.writeInterfaceToken(DESCRIPTOR_SERVICE)
                data.writeInt(keyCode)
                check(svc.transact(TX_SEND_SYSTEM_KEY, data, reply, 0))
                reply.readException()
                true
            } finally {
                reply.recycle()
                data.recycle()
            }
        }.getOrDefault(false)
    }

    fun recordExternal(record: RawEventRecord) {
        synchronized(lock) {
            if (ringBuffer.size >= MAX_RING_SIZE) ringBuffer.removeFirst()
            ringBuffer.addLast(record)
        }
    }

    fun recentEventsDump(limit: Int = 80): String {
        val items = synchronized(lock) {
            ringBuffer.toList().takeLast(limit.coerceAtLeast(1))
        }
        if (items.isEmpty()) return "no_events"
        return items.joinToString("\n") { "[" + it.elapsedMs + "] " + it.formatLine() }
    }

    fun refreshInfo() {
        info = "MCU=" + (readMcuVersion() ?: "—") + " · TFT=" + (readTftVersion() ?: "—") +
            " · gearType=" + (readGearType()?.toString() ?: "—")
    }

    fun summaryStatus(): String =
        if (isConnected()) "IEventService (Binder+колбэки) · подключён · $info" else "IEventService · нет связи"

    private fun transactString(txCode: Int): String? {
        val svc = binder ?: return null
        return runCatching {
            val data = Parcel.obtain()
            val reply = Parcel.obtain()
            try {
                data.writeInterfaceToken(DESCRIPTOR_SERVICE)
                check(svc.transact(txCode, data, reply, 0))
                reply.readException()
                reply.readString()?.takeIf { it.isNotBlank() }
            } finally {
                reply.recycle()
                data.recycle()
            }
        }.getOrNull()
    }

    private fun transactInt(txCode: Int): Int? {
        val svc = binder ?: return null
        return runCatching {
            val data = Parcel.obtain()
            val reply = Parcel.obtain()
            try {
                data.writeInterfaceToken(DESCRIPTOR_SERVICE)
                check(svc.transact(txCode, data, reply, 0))
                reply.readException()
                reply.readInt()
            } finally {
                reply.recycle()
                data.recycle()
            }
        }.getOrNull()
    }

    private fun transactBool(txCode: Int): Boolean? {
        val svc = binder ?: return null
        return runCatching {
            val data = Parcel.obtain()
            val reply = Parcel.obtain()
            try {
                data.writeInterfaceToken(DESCRIPTOR_SERVICE)
                check(svc.transact(txCode, data, reply, 0))
                reply.readException()
                reply.readInt() != 0
            } finally {
                reply.recycle()
                data.recycle()
            }
        }.getOrNull()
    }
}

