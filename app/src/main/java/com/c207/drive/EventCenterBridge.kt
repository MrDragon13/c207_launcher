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

        private val DIAG_TRACED_ACTIONS = setOf(
            BroadcastSanitizer.ACTION_ZXW_8902MOD,
            BroadcastSanitizer.ACTION_CAN_SPEED,
            BroadcastSanitizer.ACTION_CAN_RPM,
            BroadcastSanitizer.ACTION_CAN_SEATBELT,
            BroadcastSanitizer.ACTION_MCU_CAN,
            BroadcastSanitizer.ACTION_MCU_MSG_CAN_ALL_INFO,
            BroadcastSanitizer.FACTORY_FRAME,
            BroadcastSanitizer.ACTION_ZXW_KEY_EVT,
            BroadcastSanitizer.ACTION_CAN_KEY
        )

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
    private val recentLogs = ArrayDeque<String>(120)
    private var receivedEvents = 0L
    private var repeatedEvents = 0L
    private var lastEventAt = 0L
    private var lastLogLine: String? = null
    private val lastLogAtByAction = HashMap<String, Long>()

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
                        val raw = intent.extras?.get("com.choiceway.eventcenter.EventUtils.ZXW_CAN_SEATBELT_EVT_EXTRA")
                        val belt = when (raw) { is Boolean -> raw; is Int -> raw.takeIf { it in 0..1 }?.let { it == 1 }; else -> null }
                        belt?.let { onCanUpdated(CanReading.Seatbelt(it)) }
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
                    val value = runCatching { extras?.get(keyName) }.getOrNull()
                    val rawStr = (value as? String).orEmpty().uppercase()
                    val rawInt = (value as? Int) ?: -1
                    when {
                        rawStr in setOf("NEXT", "MCU_KEY_NEXT") || rawInt == android.view.KeyEvent.KEYCODE_MEDIA_NEXT || (action == BroadcastSanitizer.ACTION_CAN_KEY && rawInt == 2) -> onMediaNext()
                        rawStr in setOf("PREV", "PREVIOUS", "MCU_KEY_PREV") || rawInt == android.view.KeyEvent.KEYCODE_MEDIA_PREVIOUS || (action == BroadcastSanitizer.ACTION_CAN_KEY && rawInt == 3) -> onMediaPrev()
                        rawStr in setOf("PLAY_PAUSE", "PLAY", "PAUSE", "MCU_KEY_PLAY_PAUSE") || rawInt == android.view.KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE || (action == BroadcastSanitizer.ACTION_CAN_KEY && rawInt == 4) -> onMediaPlayPause()
                    }
                }
                BroadcastSanitizer.ACTION_SEND_AIR_DATA -> {
                    val bytes = BroadcastSanitizer.sanitizeCanBytes(
                        intent.getByteArrayExtra(BroadcastSanitizer.EXTRA_SEND_AIR_DATA)
                            ?: intent.getByteArrayExtra("EventUtils.CAR_AIR_DATA")
                    )
                    if (bytes != null) onCanUpdated(CanReading.Raw(bytes))
                }
                BroadcastSanitizer.ACTION_ZXW_8902MOD -> {
                    val fields = intent.extras
                    val f = com.c207.drive.vehicle.FactoryDashboard
                    val reading = runCatching {
                        f.decode(
                            fields?.get(f.EXTRA) as? Int ?: -1,
                            fields?.get(f.SPEED) as? Int,
                            fields?.get(f.SPEED_UNIT) as? Boolean,
                            fields?.get(f.RPM) as? Int,
                            fields?.get(f.TEMPERATURE) as? String
                        )
                    }.getOrNull()
                    if (reading != null) onCanUpdated(reading)
                }
                // WYD payloads are logged until exact fields and units are known.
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

    fun getRecentLogs(): List<String> = listOf("received=$receivedEvents repeated=$repeatedEvents lastElapsed=$lastEventAt") + recentLogs.toList()

    @Suppress("DEPRECATION")
    private fun logAction(action: String, intent: Intent) {
        // 8902MOD keys are long fully-qualified names that exhaust the 180-char log
        // budget before any values appear; log a compact specialized summary instead.
        val extras = if (action == BroadcastSanitizer.ACTION_ZXW_8902MOD) {
            val f = com.c207.drive.vehicle.FactoryDashboard
            val bundle = intent.extras
            fun short(key: String, value: Any?): String = "$key=${value?.toString()?.take(16) ?: "-"}"
            listOf(
                short("subtype", bundle?.get(f.EXTRA)),
                short("spd", bundle?.get(f.SPEED)),
                short("mph", bundle?.get(f.SPEED_UNIT)),
                short("rpm", bundle?.get(f.RPM)),
                short("temp", bundle?.get(f.TEMPERATURE))
            ).joinToString(",")
        } else {
            intent.extras?.keySet()?.take(8)?.joinToString(",") { k ->
                val v = intent.extras?.get(k)
                val vs = if (v is ByteArray) {
                    v.take(24).joinToString(" ") { "%02X".format(it) }
                } else {
                    v?.toString()?.take(32) ?: "null"
                }
                "${k.substringAfterLast('.')}=$vs"
            } ?: ""
        }
        val line = BroadcastSanitizer.sanitizeLogLine(action, extras)
        // Throttled field-level trace for vehicle channels: lets a real-car
        // session prove which broadcast carries which value (gear, speed, rpm...).
        if (action in DIAG_TRACED_ACTIONS) {
            val now = android.os.SystemClock.elapsedRealtime()
            if (now - (lastLogAtByAction[action] ?: 0L) >= 400L) {
                lastLogAtByAction[action] = now
                android.util.Log.d("C207CanBus", line)
            }
        }
        // Suppress consecutive identical high-rate frames (e.g. ZXW_SENDBROADCAST8902MOD).
        receivedEvents++
        lastEventAt = android.os.SystemClock.elapsedRealtime()
        if (line == lastLogLine) { repeatedEvents++; return }
        lastLogLine = line
        if (recentLogs.size >= 120) recentLogs.removeFirst()
        val timed = "[$lastEventAt] $line"
        recentLogs.addLast(timed)
        onCanLogEvent(timed)
    }
}
