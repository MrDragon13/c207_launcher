package com.c207.drive

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import com.c207.drive.vehicle.BroadcastSanitizer
import java.util.ArrayDeque

class EventCenterBridge(
    private val context: Context,
    private val onCanUpdated: (CanCarState) -> Unit,
    private val onWakeFromAcc: () -> Unit,
    private val onCameraStarted: () -> Unit = {},
    private val onCameraClosed: () -> Unit,
    private val onKnobRotate: (direction: Int) -> Unit,
    private val onCanLogEvent: (String) -> Unit
) {
    companion object {
        const val ACTION_SWITCH_ORIGINACAR = BroadcastSanitizer.ACTION_SWITCH_ORIGINACAR
        const val ACTION_SHOW_BLACK_SCREEN = BroadcastSanitizer.ACTION_SHOW_BLACK_SCREEN
        const val ACTION_ACC_SLEEP = BroadcastSanitizer.ACTION_ACC_SLEEP
        const val ACTION_360_CAM = BroadcastSanitizer.ACTION_360_CAM
        const val ACTION_MCU_CAN = BroadcastSanitizer.ACTION_MCU_CAN
        const val ACTION_CAN_SPEED = BroadcastSanitizer.ACTION_CAN_SPEED
        const val ACTION_CAN_RPM = BroadcastSanitizer.ACTION_CAN_RPM
        const val ACTION_CAN_SEATBELT = BroadcastSanitizer.ACTION_CAN_SEATBELT
        const val ACTION_KNOB_MOVE = BroadcastSanitizer.ACTION_KNOB_MOVE
        const val ACTION_WYD_CAR_INFO = BroadcastSanitizer.ACTION_WYD_CAR_INFO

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
            if (!BroadcastSanitizer.isAllowedIncomingAction(action)) return
            logAction(action, intent)
            when (action) {
                ACTION_CAN_SPEED -> {
                    val raw = intent.getIntExtra("com.choiceway.eventcenter.EventUtils.ZXW_CAN_SPEED_EVT_EXTRA", -1)
                    val spd = BroadcastSanitizer.sanitizeSpeed(raw)
                    if (spd != null) {
                        latestCan = latestCan.copy(speedKmh = spd)
                        onCanUpdated(latestCan)
                    }
                }
                ACTION_CAN_RPM -> {
                    val raw = intent.getIntExtra("com.choiceway.eventcenter.EventUtils.ZXW_CAN_ROTATING_SPEED_EVT_EXTRA", -1)
                    val rpm = BroadcastSanitizer.sanitizeRpm(raw)
                    if (rpm != null) {
                        latestCan = latestCan.copy(rpm = rpm)
                        onCanUpdated(latestCan)
                    }
                }
                ACTION_CAN_SEATBELT -> {
                    if (intent.hasExtra("com.choiceway.eventcenter.EventUtils.ZXW_CAN_SEATBELT_EVT_EXTRA")) {
                        val belt = intent.getBooleanExtra("com.choiceway.eventcenter.EventUtils.ZXW_CAN_SEATBELT_EVT_EXTRA", false)
                        latestCan = latestCan.copy(seatbeltAlert = belt)
                        onCanUpdated(latestCan)
                    }
                }
                ACTION_MCU_CAN -> {
                    val bytes = BroadcastSanitizer.sanitizeCanBytes(
                        intent.getByteArrayExtra("EventUtils.CAR_CAN_DATA")
                            ?: intent.getByteArrayExtra("CAR_CAN_DATA")
                    )
                    val parsed = TelemetryResolver.parseRawCanInfo(bytes)
                    if (parsed.rawHexDump.isNotEmpty()) {
                        latestCan = latestCan.copy(rawHexDump = parsed.rawHexDump)
                        onCanUpdated(latestCan)
                    }
                }
                ACTION_ACC_SLEEP -> {
                    if (intent.hasExtra("status")) {
                        val sleeping = intent.getBooleanExtra("status", false)
                        if (!sleeping) onWakeFromAcc()
                    }
                }
                ACTION_360_CAM -> {
                    if (intent.hasExtra("status")) {
                        val active = intent.getBooleanExtra("status", false)
                        if (active) onCameraStarted() else onCameraClosed()
                    }
                }
                ACTION_KNOB_MOVE -> {
                    val rawDir = intent.getIntExtra("com.choiceway.eventcenter.EventUtils.ZXW_ORIGINAL_MCU_KEY_FOCUS_MOVE_DATA", 0)
                    val dir = BroadcastSanitizer.sanitizeKnobDirection(rawDir)
                    if (dir != 0) onKnobRotate(dir)
                }
            }
        }
    }

    fun start() {
        if (registered) return
        val filter = IntentFilter().apply {
            BroadcastSanitizer.ALLOWED_INCOMING_ACTIONS.forEach { addAction(it) }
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
        val extras = intent.extras?.keySet()?.take(8)?.joinToString(",") { k ->
            val v = intent.extras?.get(k)
            val vs = if (v is ByteArray) {
                v.take(24).joinToString(" ") { "%02X".format(it) }
            } else {
                v?.toString()?.take(32) ?: "null"
            }
            "$k=$vs"
        } ?: ""
        val line = BroadcastSanitizer.sanitizeLogLine(action, extras)
        if (recentLogs.size >= 40) recentLogs.removeFirst()
        recentLogs.addLast(line)
        onCanLogEvent(line)
    }
}
