package com.c207.drive.vehicle

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Binder
import android.os.IBinder
import android.os.Parcel
import android.os.SystemClock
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
    private val onDashBoardEvt: (RawEventRecord) -> Unit = {},
    private val onAirDataEvt: (RawEventRecord) -> Unit = {},
    private val onKnobEvt: (RawEventRecord) -> Unit = {},
    private val onOriginalVehicleEvt: (RawEventRecord) -> Unit = {},
    private val onConnectionChanged: (Boolean) -> Unit = {}
) {
    companion object {
        private const val EVENT_PKG = "com.szchoiceway.eventcenter"
        private const val EVENT_ACTION = "com.szchoiceway.eventcenter.EventService"
        private const val DESCRIPTOR_SERVICE = "com.szchoiceway.eventcenter.IEventService"
        private const val DESCRIPTOR_CALLBACK = "com.szchoiceway.eventcenter.ICallbackfn"

        // Verified against GT7HPro-CAR EventCenter.apk Stub$Proxy bytecode:
        private const val TX_CB_NOTIFY_EVT = 1
        private const val TX_SEND_SYSTEM_KEY = 4
        private const val TX_GET_MCU_VER = 32
        private const val TX_SEND_SYS_RTC_TIME_MCU = 65
        private const val TX_SEND_BL_VAL = 68
        private const val TX_SEND_BLACK_STATE = 72
        private const val TX_IS_BRAKE_CONNECTED = 73
        private const val TX_GET_CURR_DIM = 112
        private const val TX_GET_TFT_VER = 113
        private const val TX_GET_PARK = 117
        private const val TX_SET_DASHBOARD_CB = 120
        private const val TX_SET_ORIGINAL_VEHICLE_CB = 150
        private const val TX_SET_AIR_DATA_CB = 153
        private const val TX_GET_GEAR_TYPE = 154
        private const val TX_SET_KNOB_CB = 156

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

    private val dashBoardCb = makeCallback("DASH") { onDashBoardEvt(it) }
    private val airDataCb = makeCallback("AIR") { onAirDataEvt(it) }
    private val knobCb = makeCallback("KNOB") { onKnobEvt(it) }
    private val origVehicleCb = makeCallback("ORIG") { onOriginalVehicleEvt(it) }

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            binder = service
            if (service != null) {
                registerCallback(service, TX_SET_DASHBOARD_CB, dashBoardCb)
                registerCallback(service, TX_SET_AIR_DATA_CB, airDataCb)
                registerCallback(service, TX_SET_KNOB_CB, knobCb)
                registerCallback(service, TX_SET_ORIGINAL_VEHICLE_CB, origVehicleCb)
            }
            onConnectionChanged(service != null)
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            binder = null
            onConnectionChanged(false)
        }
    }

    fun start() {
        if (bound) return
        val intent = Intent(EVENT_ACTION).setPackage(EVENT_PKG)
        bound = runCatching {
            context.bindService(intent, connection, Context.BIND_AUTO_CREATE)
        }.getOrDefault(false)
        if (!bound) onConnectionChanged(false)
    }

    fun stop() {
        val svc = binder
        if (svc != null) {
            registerCallback(svc, TX_SET_DASHBOARD_CB, null)
            registerCallback(svc, TX_SET_AIR_DATA_CB, null)
            registerCallback(svc, TX_SET_KNOB_CB, null)
            registerCallback(svc, TX_SET_ORIGINAL_VEHICLE_CB, null)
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
    fun readParkBrake(): Boolean? = transactBool(TX_GET_PARK) ?: transactBool(TX_IS_BRAKE_CONNECTED)
    fun readGearType(): Int? = transactInt(TX_GET_GEAR_TYPE)
    fun readCurrentDim(): Int? = transactInt(TX_GET_CURR_DIM)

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
                svc.transact(TX_SEND_BL_VAL, data, reply, 0)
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
                svc.transact(TX_SEND_BLACK_STATE, data, reply, 0)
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
                svc.transact(TX_SEND_SYS_RTC_TIME_MCU, data, reply, 0)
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
                svc.transact(TX_SEND_SYSTEM_KEY, data, reply, 0)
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
        return items.joinToString("\n") { it.formatLine() }
    }

    fun summaryStatus(): String {
        if (!isConnected()) return "IEventService: disconnected"
        val mcu = readMcuVersion() ?: "?"
        val tft = readTftVersion() ?: "?"
        val gear = readGearType()?.toString() ?: "?"
        return "IEventService: CONNECTED | MCU=$mcu | TFT=$tft | gearType=$gear"
    }

    private fun makeCallback(channel: String, handler: (RawEventRecord) -> Unit): Binder =
        object : Binder() {
            override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
                if (code == INTERFACE_TRANSACTION) {
                    reply?.writeString(DESCRIPTOR_CALLBACK)
                    return true
                }
                if (code == TX_CB_NOTIFY_EVT) {
                    runCatching {
                        data.enforceInterface(DESCRIPTOR_CALLBACK)
                        val p1 = data.readInt()
                        val p2 = data.readInt()
                        val p3 = data.readInt()
                        val bytes = data.createByteArray()
                        val extra = data.readString()
                        val rec = RawEventRecord(
                            channel = channel,
                            param1 = p1,
                            param2 = p2,
                            param3 = p3,
                            hexData = formatHex(bytes),
                            extra = extra,
                            elapsedMs = SystemClock.elapsedRealtime()
                        )
                        recordExternal(rec)
                        handler(rec)
                        reply?.writeNoException()
                    }
                    return true
                }
                return super.onTransact(code, data, reply, flags)
            }
        }

    private fun registerCallback(svc: IBinder, txCode: Int, cb: IBinder?) {
        runCatching {
            val data = Parcel.obtain()
            val reply = Parcel.obtain()
            try {
                data.writeInterfaceToken(DESCRIPTOR_SERVICE)
                data.writeStrongBinder(cb)
                svc.transact(txCode, data, reply, 0)
                reply.readException()
            } finally {
                reply.recycle()
                data.recycle()
            }
        }
    }

    private fun transactString(txCode: Int): String? {
        val svc = binder ?: return null
        return runCatching {
            val data = Parcel.obtain()
            val reply = Parcel.obtain()
            try {
                data.writeInterfaceToken(DESCRIPTOR_SERVICE)
                svc.transact(txCode, data, reply, 0)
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
                svc.transact(txCode, data, reply, 0)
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
                svc.transact(txCode, data, reply, 0)
                reply.readException()
                reply.readInt() != 0
            } finally {
                reply.recycle()
                data.recycle()
            }
        }.getOrNull()
    }
}
