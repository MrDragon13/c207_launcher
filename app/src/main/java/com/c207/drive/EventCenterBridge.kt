package com.c207.drive

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import com.c207.drive.vehicle.BroadcastSanitizer
import com.c207.drive.vehicle.CallPriorityTracker
import com.c207.drive.vehicle.CanReading
import java.util.ArrayDeque

class EventCenterBridge(
    private val context: Context,
    private val onFactoryFrame: (ByteArray) -> Unit,
    private val onAccPrepare: () -> Unit,
    private val onCanUpdated: (CanReading) -> Unit,
    private val onAccSleepChanged: (Boolean) -> Unit,
    private val onSystemCallChanged: (Boolean) -> Unit,
    private val readBluetoothCallStatus: () -> Int?,
    private val onComandDisplayHint: () -> Unit,
    private val onCameraStarted: () -> Unit = {},
    private val onCameraClosed: () -> Unit,
    private val onKnobRotate: (direction: Int) -> Unit,
    private val onCanLogEvent: (String) -> Unit,
    private val onMediaNext: () -> Unit = {},
    private val onMediaPrev: () -> Unit = {},
    private val onMediaPlayPause: () -> Unit = {}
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

        const val ACTION_ENTER_THIRD_MEDIA = "com.szchoiceway.eventcenter.EventUtils.ZXW_ACTION_ENTER_THIRD_MEDIA"
        const val EXTRA_ENTER_THIRD_MEDIA = "com.szchoiceway.eventcenter.EventUtils.ZXW_ACTION_ENTER_THIRD_MEDIA_EXTRA"

        fun switchToComand(context: Context) {
            runCatching { context.sendBroadcast(Intent(ACTION_SWITCH_ORIGINACAR)) }
        }

        fun triggerScreenOff(context: Context) {
            runCatching {
                context.sendBroadcast(
                    Intent("com.android.quicksetting.BROADCAST")
                        .setPackage("com.szchoiceway.eventcenter")
                        .putExtra("msg", "backlight")
                )
            }
        }

        fun notifyThirdPartyMediaActive(context: Context, active: Boolean) {
            runCatching {
                context.sendBroadcast(
                    Intent(ACTION_ENTER_THIRD_MEDIA).putExtra(EXTRA_ENTER_THIRD_MEDIA, if (active) 1 else 0)
                )
            }
        }
    }

    private var registered = false
    private val audioManager = context.getSystemService(AudioManager::class.java)
    private val callPriority = CallPriorityTracker()
    private val audioModeListener = AudioManager.OnModeChangedListener(::reportAudioMode)
    private var observingAudio = false

    private fun reportAudioMode(mode: Int) {
        if (!registered) return
        callPriority.updateAudioMode(mode)
        onSystemCallChanged(callPriority.active)
    }

    private fun reportBluetoothStatus(status: Int?) {
        callPriority.updateBluetoothStatus(status)
        onSystemCallChanged(callPriority.active)
    }

    fun refreshCallStatus() {
        if (!registered) return
        callPriority.updateBluetoothStatus(readBluetoothCallStatus())
        runCatching { audioManager?.mode }.getOrNull()?.let(callPriority::updateAudioMode)
        onSystemCallChanged(callPriority.active)
    }
    private val recentLogs = ArrayDeque<String>(40)
    private var lastLogLine: String? = null

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            val action = intent?.action ?: return
            if (!BroadcastSanitizer.isAllowedIncomingAction(action)) return
            if (action == BroadcastSanitizer.ACTION_BT_HFP_STATUS) {
                val status = runCatching { intent.getIntExtra(BroadcastSanitizer.EXTRA_BT_HFP_STATUS, -1) }.getOrNull()
                reportBluetoothStatus(status)
                return
            }
            if (action == BroadcastSanitizer.ACTION_BT_STATUS_CHANGED) {
                reportBluetoothStatus(readBluetoothCallStatus())
                return
            }
            logAction(action, intent)
            when (action) {
                BroadcastSanitizer.ACTION_INTERFACE_STATUS_CHANGED -> onComandDisplayHint()
                ACTION_CAN_SPEED -> {
                    val raw = intent.getIntExtra("com.choiceway.eventcenter.EventUtils.ZXW_CAN_SPEED_EVT_EXTRA", -1)
                    val spd = BroadcastSanitizer.sanitizeSpeed(raw)
                    if (spd != null) onCanUpdated(CanReading.Speed(spd))
                }
                ACTION_CAN_RPM -> {
                    val raw = intent.getIntExtra("com.choiceway.eventcenter.EventUtils.ZXW_CAN_ROTATING_SPEED_EVT_EXTRA", -1)
                    val rpm = BroadcastSanitizer.sanitizeRpm(raw)
                    if (rpm != null) onCanUpdated(CanReading.Rpm(rpm))
                }
                ACTION_CAN_SEATBELT -> {
                    if (intent.hasExtra("com.choiceway.eventcenter.EventUtils.ZXW_CAN_SEATBELT_EVT_EXTRA")) {
                        val belt = intent.getBooleanExtra("com.choiceway.eventcenter.EventUtils.ZXW_CAN_SEATBELT_EVT_EXTRA", false)
                        onCanUpdated(CanReading.Seatbelt(belt))
                    }
                }
                ACTION_MCU_CAN -> {
                    val bytes = BroadcastSanitizer.sanitizeCanBytes(
                        intent.getByteArrayExtra("EventUtils.CAR_CAN_DATA")
                            ?: intent.getByteArrayExtra("CAR_CAN_DATA")
                    )
                    if (bytes != null) onCanUpdated(CanReading.Raw(bytes))
                }
                BroadcastSanitizer.ACC_BEFORE -> onAccPrepare()
                BroadcastSanitizer.ACC_DISCONNECTED -> onAccSleepChanged(true)
                BroadcastSanitizer.FACTORY_FRAME -> {
                    runCatching { intent.getByteArrayExtra("data") }.getOrNull()
                        ?.takeIf { it.size in 1..256 }?.let(onFactoryFrame)
                }
                ACTION_ACC_SLEEP -> {
                    val status = runCatching { intent.getIntExtra(BroadcastSanitizer.EXTRA_ACC_STATUS, -1) }.getOrNull()
                    BroadcastSanitizer.accSleeping(status)?.let(onAccSleepChanged)
                }
                ACTION_360_CAM -> {
                    readStatus(intent)?.let { active ->
                        if (active) onCameraStarted() else onCameraClosed()
                    }
                }
                ACTION_KNOB_MOVE -> {
                    val rawDir = intent.getIntExtra("com.choiceway.eventcenter.EventUtils.ZXW_ORIGINAL_MCU_KEY_FOCUS_MOVE_DATA", 0)
                    val dir = BroadcastSanitizer.sanitizeKnobDirection(rawDir)
                    if (dir != 0) onKnobRotate(dir)
                }
                BroadcastSanitizer.ACTION_CAN_KEY_NEXT -> onMediaNext()
                BroadcastSanitizer.ACTION_CAN_KEY_PREV -> onMediaPrev()
                BroadcastSanitizer.ACTION_CAN_KEY_PLAY_PAUSE -> onMediaPlayPause()
                BroadcastSanitizer.ACTION_CAN_KEY, BroadcastSanitizer.ACTION_ZXW_KEY_EVT -> {
                    val extras = intent.extras
                    val keyName = if (action == BroadcastSanitizer.ACTION_ZXW_KEY_EVT) {
                        BroadcastSanitizer.EXTRA_ZXW_KEY_EVT
                    } else {
                        BroadcastSanitizer.EXTRA_CAN_KEY
                    }
                    val rawStr = extras?.getString(keyName).orEmpty().uppercase()
                    val rawInt = runCatching { intent.getIntExtra(keyName, -1) }.getOrDefault(-1)
                    when {
                        rawStr.contains("NEXT") || rawInt == android.view.KeyEvent.KEYCODE_MEDIA_NEXT -> onMediaNext()
                        rawStr.contains("PREV") || rawInt == android.view.KeyEvent.KEYCODE_MEDIA_PREVIOUS -> onMediaPrev()
                        rawStr.contains("PLAY") || rawStr.contains("PAUSE") || rawInt == android.view.KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> onMediaPlayPause()
                    }
                }
                BroadcastSanitizer.ACTION_SEND_AIR_DATA -> {
                    val bytes = BroadcastSanitizer.sanitizeCanBytes(
                        intent.getByteArrayExtra(BroadcastSanitizer.EXTRA_SEND_AIR_DATA)
                            ?: intent.getByteArrayExtra("EventUtils.CAR_AIR_DATA")
                    )
                    if (bytes != null) onCanUpdated(CanReading.Raw(bytes))
                }
                BroadcastSanitizer.ACTION_WYD_CAR_INFO -> {
                    // Best-effort numeric extraction for ZXW widget car info broadcasts (also logged in Diagnostics)
                    val extras = intent.extras
                    if (extras != null) {
                        for (k in extras.keySet()) {
                            val kl = k.lowercase()
                            val v = runCatching { extras.get(k) }.getOrNull()
                            val num = (v as? Number)?.toInt()
                            if (num != null) {
                                when {
                                    kl.contains("speed") && !kl.contains("rotat") -> {
                                        BroadcastSanitizer.sanitizeSpeed(num)?.let { onCanUpdated(CanReading.Speed(it)) }
                                    }
                                    kl.contains("rotat") || kl.contains("rpm") -> {
                                        BroadcastSanitizer.sanitizeRpm(num)?.let { onCanUpdated(CanReading.Rpm(it)) }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    fun start() {
        if (registered) return
        val filter = IntentFilter().apply {
            BroadcastSanitizer.ALLOWED_INCOMING_ACTIONS.forEach { addAction(it) }
        }
        context.registerReceiver(
            receiver, filter, Context.RECEIVER_EXPORTED
        )
        registered = true
        if (audioManager != null) {
            observingAudio = runCatching {
                audioManager.addOnModeChangedListener(context.mainExecutor, audioModeListener)
                true
            }.getOrDefault(false)
        }
        refreshCallStatus()
    }

    fun stop() {
        if (!registered) return
        runCatching { context.unregisterReceiver(receiver) }
        registered = false
        if (observingAudio) runCatching { audioManager?.removeOnModeChangedListener(audioModeListener) }
        observingAudio = false
    }

    @Suppress("DEPRECATION")
    private fun readStatus(intent: Intent): Boolean? =
        runCatching { intent.extras?.get("status") as? Boolean }.getOrNull()

    fun notifyThirdPartyMediaActive(active: Boolean) {
        Companion.notifyThirdPartyMediaActive(context, active)
    }

    fun getRecentLogs(): List<String> = recentLogs.toList()

    @Suppress("DEPRECATION")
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
        // Suppress consecutive identical high-rate frames (e.g. ZXW_SENDBROADCAST8902MOD).
        if (line == lastLogLine) return
        lastLogLine = line
        if (recentLogs.size >= 40) recentLogs.removeFirst()
        recentLogs.addLast(line)
        onCanLogEvent(line)
    }
}
