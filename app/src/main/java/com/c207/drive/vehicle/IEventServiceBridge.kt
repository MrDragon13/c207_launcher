package com.c207.drive.vehicle

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Binder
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
        // Also verified against EventCenter.apk IEventService$Stub$Proxy bytecode.
        // These replace the previous holder (single-slot), so registration runs
        // once per Binder connection; stock UI re-registers when it starts.
        private const val TX_SET_DASHBOARD_CALLBACK = 120
        private const val TX_SET_AIR_DATA_CALLBACK = 153
        private const val TX_SET_CAR_MEDIA_CALLBACK = 98
        private const val TX_SET_KNOB_CALLBACK = 156
        private const val DESCRIPTOR_CALLBACK = "com.szchoiceway.eventcenter.ICallbackfn"
        private const val TX_NOTIFY_EVT = 1

        const val MAX_RING_SIZE = 120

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

    /**
     * Receives ICallbackfn.notifyEvt(p1,p2,p3,data,extra) pushes from EventCenter.
     * One binder instance is registered per channel; the channel tag is bound by
     * using a separate binder instance per registration.
     */
    private inner class CallbackBinder(private val channel: String) : Binder() {
        override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
            if (code == INTERFACE_TRANSACTION) {
                reply?.writeString(DESCRIPTOR_CALLBACK)
                return true
            }
            if (code != TX_NOTIFY_EVT) return super.onTransact(code, data, reply, flags)
            return runCatching {
                data.enforceInterface(DESCRIPTOR_CALLBACK)
                val p1 = data.readInt()
                val p2 = data.readInt()
                val p3 = data.readInt()
                val payload = data.createByteArray()
                val extra = data.readString()
                android.util.Log.d(
                    "C207EvtCb",
                    "$channel p1=$p1 p2=$p2 p3=$p3 data=[${formatHex(payload)}] extra=${extra.orEmpty()}"
                )
                recordExternal(RawEventRecord(channel, p1, p2, p3, formatHex(payload), extra, android.os.SystemClock.elapsedRealtime()))
                reply?.writeNoException()
                true
            }.getOrDefault(false)
        }
    }

    private val dashboardCallback = CallbackBinder("DASH")
    private val airDataCallback = CallbackBinder("AIRCB")
    private val carMediaCallback = CallbackBinder("CARMEDIA")
    private val knobCallback = CallbackBinder("KNOB")
    private var callbacksRegisteredFor: IBinder? = null

    /**
     * Registration is opt-in (Diagnostics toggle, off by default): the setters
     * are single-slot, so enabling them displaces the stock holder until the
     * stock UI re-registers. The shipped default behavior stays untouched.
     */
    @Volatile
    var pushCallbacksEnabled: Boolean = false
        private set

    fun setPushCallbacksEnabled(enabled: Boolean) {
        pushCallbacksEnabled = enabled
        if (enabled) registerPushCallbacks() else unregisterPushCallbacks()
    }

    private fun unregisterPushCallbacks() {
        val svc = binder ?: return
        callbacksRegisteredFor = null
        for (tx in intArrayOf(
            TX_SET_DASHBOARD_CALLBACK, TX_SET_AIR_DATA_CALLBACK,
            TX_SET_CAR_MEDIA_CALLBACK, TX_SET_KNOB_CALLBACK
        )) {
            val data = Parcel.obtain()
            val reply = Parcel.obtain()
            try {
                data.writeInterfaceToken(DESCRIPTOR_SERVICE)
                data.writeStrongBinder(null)
                svc.transact(tx, data, reply, 0)
                reply.readException()
            } catch (t: Throwable) {
                android.util.Log.w("C207EvtCb", "unregister tx=$tx failed", t)
            } finally {
                reply.recycle()
                data.recycle()
            }
        }
    }

    /**
     * Registers dashboard/air-data push channels. These setters are single-slot:
     * registering replaces the previous holder, so this runs once per Binder
     * connection and the stock UI re-registers its own callbacks when it starts.
     */
    private fun registerPushCallbacks() {
        if (!pushCallbacksEnabled) return
        val svc = binder ?: return
        if (callbacksRegisteredFor === svc) return
        callbacksRegisteredFor = svc
        fun register(tx: Int, callback: IBinder, label: String) {
            val data = Parcel.obtain()
            val reply = Parcel.obtain()
            try {
                data.writeInterfaceToken(DESCRIPTOR_SERVICE)
                data.writeStrongBinder(callback)
                val ok = svc.transact(tx, data, reply, 0)
                reply.readException()
                android.util.Log.d("C207EvtCb", "register $label tx=$tx ok=$ok")
            } catch (t: Throwable) {
                android.util.Log.w("C207EvtCb", "register $label failed", t)
            } finally {
                reply.recycle()
                data.recycle()
            }
        }
        register(TX_SET_DASHBOARD_CALLBACK, dashboardCallback, "dashboard")
        register(TX_SET_AIR_DATA_CALLBACK, airDataCallback, "airdata")
        register(TX_SET_CAR_MEDIA_CALLBACK, carMediaCallback, "carmedia")
        register(TX_SET_KNOB_CALLBACK, knobCallback, "knob")
    }

    // Polls the handful of SysVars that may mirror belt/park/selector state and
    // logs only changes, so car-side tests need no repeated content queries.
    private val watchedSysVars = listOf(
        "KESAIWEI_RECORD_BELT",
        "KESAIWEI_RECORD_PARK",
        "KESAIWEI_CUR_SELECT_POSITION",
        "KSW_DATA_SMALL_LIGHT_ON"
    )
    private val sysVarSeen = HashMap<String, Int>()
    private val sysVarPoll = object : Runnable {
        override fun run() {
            if (!running) return
            for (key in watchedSysVars) {
                val value = SysVarProbe.readInt(context, key) ?: continue
                if (sysVarSeen[key] != value) {
                    sysVarSeen[key] = value
                    android.util.Log.d("C207SysVar", "$key=$value")
                }
            }
            main.postDelayed(this, 1500L)
        }
    }

    private val main = android.os.Handler(android.os.Looper.getMainLooper())
    private var running = false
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
                registerPushCallbacks()
            } else reconnect()
            onConnectionChanged(service != null)
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            binder = null
            onConnectionChanged(false)
            reconnect()
        }
        override fun onBindingDied(name: ComponentName?) = onServiceDisconnected(name)
        override fun onNullBinding(name: ComponentName?) = onServiceDisconnected(name)
    }

    fun start() {
        running = true
        main.removeCallbacks(sysVarPoll)
        main.postDelayed(sysVarPoll, 1500L)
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
        main.removeCallbacks(sysVarPoll)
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
        if (isConnected()) "IEventService (Binder+колбэки) · подключён · " + info else "IEventService · нет связи"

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
