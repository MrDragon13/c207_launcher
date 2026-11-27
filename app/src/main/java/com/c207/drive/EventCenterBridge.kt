package com.c207.drive

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import java.util.ArrayDeque

class EventCenterBridge(
    private val context: Context,
    private val onCanUpdated: (CanCarState) -> Unit,
    private val onWakeFromAcc: () -> Unit,
    private val onCameraClosed: () -> Unit,
    private val onKnobRotate: (direction: Int) -> Unit,
    private val onCanLogEvent: (String) -> Unit
) {
    companion object {
        const val ACTION_SWITCH_ORIGINACAR = "com.szchoiceway.eventcenter.EventUtils.ACTION_SWITCH_ORIGINACAR"
        const val ACTION_SHOW_BLACK_SCREEN = "com.szchoiceway.eventcenter.EventUtils.ZXW_ACTION_SHOW_BLACK_SCREEN"
        const val ACTION_ACC_SLEEP = "com.szchoiceway.eventcenter.EventUtils.ACTION_ACC_SLEEP_STATUS_EVT"
        const val ACTION_360_CAM = "com.szchoiceway.eventcenter.EventUtils.IS_360CAMERA_START_STOP"
        const val ACTION_MCU_CAN = "com.szchoiceway.eventcenter.EventUtils.MCU_CAR_CAN_INFO"
        const val ACTION_CAN_SPEED = "com.choiceway.eventcenter.EventUtils.ZXW_CAN_SPEED_EVT"
        const val ACTION_CAN_RPM = "com.choiceway.eventcenter.EventUtils.ZXW_CAN_ROTATING_SPEED_EVT"
        const val ACTION_CAN_SEATBELT = "com.choiceway.eventcenter.EventUtils.ZXW_CAN_SEATBELT_EVT"
        const val ACTION_KNOB_MOVE = "com.choiceway.eventcenter.EventUtils.ZXW_ORIGINAL_MCU_KEY_FOCUS_MOVE_EVT"
        const val ACTION_WYD_CAR_INFO = "com.szchoiceway.eventcenter.ACTION_WYD_WIDGETS_CAR_INFOR_EVT"

        fun switchToComand(context: Context) {
            runCatching { context.sendBroadcast(Intent(ACTION_SWITCH_ORIGINACAR)) }
        }

        fun triggerScreenOff(context: Context) {
            runCatching { context.sendBroadcast(Intent(ACTION_SHOW_BLACK_SCREEN)) }
        }
    }

    private var registered = false
    private var latestCan = CanCarState()
    private val recentLogs = ArrayDeque<String>(40)

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            val action = intent?.action ?: return
            logAction(action, intent)
            when (action) {
                ACTION_CAN_SPEED -> {
                    val spd = intent.getIntExtra("com.choiceway.eventcenter.EventUtils.ZXW_CAN_SPEED_EVT_EXTRA", -1)
                    if (spd >= 0) {
                        latestCan = latestCan.copy(speedKmh = spd)
                        onCanUpdated(latestCan)
                    }
                }
                ACTION_CAN_RPM -> {
                    val rpm = intent.getIntExtra("com.choiceway.eventcenter.EventUtils.ZXW_CAN_ROTATING_SPEED_EVT_EXTRA", -1)
                    if (rpm >= 0) {
                        latestCan = latestCan.copy(rpm = rpm)
                        onCanUpdated(latestCan)
                    }
                }
                ACTION_CAN_SEATBELT -> {
                    val belt = intent.getBooleanExtra("com.choiceway.eventcenter.EventUtils.ZXW_CAN_SEATBELT_EVT_EXTRA", false)
                    latestCan = latestCan.copy(seatbeltAlert = belt)
                    onCanUpdated(latestCan)
                }
                ACTION_MCU_CAN -> {
                    val bytes = intent.getByteArrayExtra("EventUtils.CAR_CAN_DATA")
                        ?: intent.getByteArrayExtra("CAR_CAN_DATA")
                    val parsed = TelemetryResolver.parseRawCanInfo(bytes)
                    if (parsed.rawHexDump.isNotEmpty()) {
                        latestCan = latestCan.copy(rawHexDump = parsed.rawHexDump)
                        onCanUpdated(latestCan)
                    }
                }
                ACTION_ACC_SLEEP -> {
                    val sleeping = intent.getBooleanExtra("status", false)
                    if (!sleeping) onWakeFromAcc()
                }
                ACTION_360_CAM -> {
                    val active = intent.getBooleanExtra("status", false)
                    if (!active) onCameraClosed()
                }
                ACTION_KNOB_MOVE -> {
                    val dir = intent.getIntExtra("com.choiceway.eventcenter.EventUtils.ZXW_ORIGINAL_MCU_KEY_FOCUS_MOVE_DATA", 0)
                    if (dir != 0) onKnobRotate(dir)
                }
            }
        }
    }

    fun start() {
        if (registered) return
        val filter = IntentFilter().apply {
            addAction(ACTION_CAN_SPEED)
            addAction(ACTION_CAN_RPM)
            addAction(ACTION_CAN_SEATBELT)
            addAction(ACTION_MCU_CAN)
            addAction(ACTION_ACC_SLEEP)
            addAction(ACTION_360_CAM)
            addAction(ACTION_KNOB_MOVE)
            addAction(ACTION_WYD_CAR_INFO)
        }
        if (Build.VERSION.SDK_INT >= 33) {
            context.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED)
        } else {
            @Suppress("DEPRECATION")
            context.registerReceiver(receiver, filter)
        }
        registered = true
    }

    fun stop() {
        if (!registered) return
        runCatching { context.unregisterReceiver(receiver) }
        registered = false
    }

    fun getRecentLogs(): List<String> = recentLogs.toList()

    private fun logAction(action: String, intent: Intent) {
        val extras = intent.extras?.keySet()?.joinToString(",") { k ->
            val v = intent.extras?.get(k)
            val vs = if (v is ByteArray) v.joinToString(" ") { "%02X".format(it) } else v.toString()
            "$k=$vs"
        } ?: ""
        val line = "${action.substringAfterLast('.')} [$extras]"
        if (recentLogs.size >= 40) recentLogs.removeFirst()
        recentLogs.addLast(line)
        onCanLogEvent(line)
    }
}
