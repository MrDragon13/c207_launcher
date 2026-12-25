package com.c207.drive.vehicle

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import com.c207.drive.infra.concurrency.LifecycleBound
import java.util.ArrayDeque

object EventCenterActions {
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
    private val onKnobAction: (KnobAction) -> Unit,
    private val onCanLogEvent: (String) -> Unit,
    private val onMediaNext: () -> Unit = {},
    private val onMediaPrev: () -> Unit = {},
    private val onMediaPlayPause: () -> Unit = {},
    private val onMediaPlay: () -> Unit = {},
    private val onMediaPause: () -> Unit = {}
) : LifecycleBound {
    companion object {
        const val ACTION_SWITCH_ORIGINACAR = EventCenterActions.ACTION_SWITCH_ORIGINACAR
        const val ACTION_SHOW_BLACK_SCREEN = EventCenterActions.ACTION_SHOW_BLACK_SCREEN
        const val ACTION_ACC_SLEEP = EventCenterActions.ACTION_ACC_SLEEP
        const val ACTION_360_CAM = EventCenterActions.ACTION_360_CAM
        const val ACTION_MCU_CAN = EventCenterActions.ACTION_MCU_CAN
        const val ACTION_CAN_SPEED = EventCenterActions.ACTION_CAN_SPEED
        const val ACTION_CAN_RPM = EventCenterActions.ACTION_CAN_RPM
        const val ACTION_CAN_SEATBELT = EventCenterActions.ACTION_CAN_SEATBELT
        const val ACTION_KNOB_MOVE = EventCenterActions.ACTION_KNOB_MOVE
        const val ACTION_WYD_CAR_INFO = EventCenterActions.ACTION_WYD_CAR_INFO
        const val ACTION_ENTER_THIRD_MEDIA = EventCenterActions.ACTION_ENTER_THIRD_MEDIA
        const val EXTRA_ENTER_THIRD_MEDIA = EventCenterActions.EXTRA_ENTER_THIRD_MEDIA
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
                    android.util.Log.d("C207CanBus", "ACC sleep status=$status")
                    BroadcastSanitizer.accSleeping(status)?.let(onAccSleepChanged)
                }
                ACTION_360_CAM -> {
                    readStatus(intent)?.let { active ->
                        if (active) onCameraStarted() else onCameraClosed()
                    }
                }
                ACTION_KNOB_MOVE, BroadcastSanitizer.ACTION_KNOB_MOVE_ALT -> {
                    val rawDir = intent.getIntExtra("com.choiceway.eventcenter.EventUtils.ZXW_ORIGINAL_MCU_KEY_FOCUS_MOVE_DATA", -1)
                    val mapped = BroadcastSanitizer.knobAction(rawDir)
                    // Diagnostic: prove which channel/value each rotation direction uses.
                    android.util.Log.d("C207Knob", "recv action=${action.substringAfterLast('.')} raw=$rawDir mapped=$mapped extras=${intent.extras?.keySet()?.joinToString(",")}")
                    if (action == ACTION_KNOB_MOVE) mapped?.let(onKnobAction)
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
                    when (BroadcastSanitizer.mediaKey(action, value)) {
                        HardwareMediaAction.NEXT -> onMediaNext()
                        HardwareMediaAction.PREVIOUS -> onMediaPrev()
                        HardwareMediaAction.TOGGLE -> onMediaPlayPause()
                        HardwareMediaAction.PLAY -> onMediaPlay()
                        HardwareMediaAction.PAUSE -> onMediaPause()
                        null -> Unit
                    }
                }
                BroadcastSanitizer.ACTION_GEAR_TYPE_CHANGE -> {
                    val code = runCatching { intent.getIntExtra(BroadcastSanitizer.EXTRA_GEAR_TYPE_CHANGE, -1) }.getOrNull()
                    if (code != null && code in 0..3) onCanUpdated(CanReading.Gear(code))
                }
                BroadcastSanitizer.ACTION_SEND_AIR_DATA -> {
                    val bytes = BroadcastSanitizer.sanitizeCanBytes(
                        intent.getByteArrayExtra(BroadcastSanitizer.EXTRA_SEND_AIR_DATA)
                            ?: intent.getByteArrayExtra("EventUtils.CAR_AIR_DATA")
                    )
                    if (bytes != null) onFactoryFrame(bytes)
                }
                BroadcastSanitizer.ACTION_ZXW_8902MOD -> {
                    val fields = intent.extras
                    val f = com.c207.drive.vehicle.FactoryDashboard
                    val subtype = runCatching { fields?.get(f.EXTRA) as? Int }.getOrNull()
                    if (subtype == 16) {
                        val controls = CanReading.Controls(
                            smallLight = fields?.get(f.LIGHT) as? Boolean,
                            belt = fields?.get(f.BELT) as? Boolean,
                            park = fields?.get(f.PARK) as? Boolean,
                            verifiedSubtype16 = true
                        )
                        if (controls.smallLight != null || controls.belt != null || controls.park != null) onCanUpdated(controls)
                        return
                    }
                    val reading = runCatching {
                        f.decode(
                            fields?.get(f.EXTRA) as? Int ?: -1,
                            fields?.get(f.SPEED) as? Int,
                            fields?.get(f.SPEED_UNIT) as? Boolean,
                            fields?.get(f.RPM) as? Int,
                            fields?.get(f.TEMPERATURE) as? String,
                            fields?.get(f.RANGE) as? String,
                            fields?.get(f.FUEL) as? String,
                            fields?.get(f.CONSUMPTION) as? String
                        )
                    }.getOrNull()
                    if (reading != null) onCanUpdated(reading)
                }
                // WYD payloads are logged until exact fields and units are known.
            }
        }
    }

    override fun start() {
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

    override fun stop() {
        if (!registered) return
        runCatching { context.unregisterReceiver(receiver) }
        registered = false
        if (observingAudio) runCatching { audioManager?.removeOnModeChangedListener(audioModeListener) }
        observingAudio = false
    }

    override fun release() {
        stop()
    }

    @Suppress("DEPRECATION")
    private fun readStatus(intent: Intent): Boolean? =
        runCatching { intent.extras?.get("status") as? Boolean }.getOrNull()

    fun notifyThirdPartyMediaActive(active: Boolean) {
        EventCenterActions.notifyThirdPartyMediaActive(context, active)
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
            val subtype = bundle?.get(f.EXTRA)
            if (subtype == 16) listOf(short("subtype", subtype), short("belt", bundle?.get(f.BELT)),
                short("park", bundle?.get(f.PARK)), short("light", bundle?.get(f.LIGHT))).joinToString(",")
            else listOf(
                short("subtype", subtype),
                short("spd", bundle?.get(f.SPEED)),
                short("mph", bundle?.get(f.SPEED_UNIT)),
                short("rpm", bundle?.get(f.RPM)),
                short("temp", bundle?.get(f.TEMPERATURE)),
                short("range", bundle?.get(f.RANGE)), short("fuel", bundle?.get(f.FUEL)),
                short("cons", bundle?.get(f.CONSUMPTION))
            ).joinToString(",")
        } else if (action == BroadcastSanitizer.ACTION_MCU_KEY_INFO) {
            "mcuKey=" + intent.getIntExtra(BroadcastSanitizer.EXTRA_MCU_KEY_INFO, -1)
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
        // Throttled field-level trace for every incoming vehicle broadcast: lets
        // a real-car session prove which action carries which value or key.
        val now = android.os.SystemClock.elapsedRealtime()
        val traceKey = if (action == BroadcastSanitizer.ACTION_ZXW_8902MOD)
            action + ":" + when (intent.getIntExtra(com.c207.drive.vehicle.FactoryDashboard.EXTRA, -1)) {
                16 -> "16"
                25 -> "25"
                else -> "other"
            } else action
        val keyEvent = when (action) {
            BroadcastSanitizer.ACTION_CAN_KEY, BroadcastSanitizer.ACTION_ZXW_KEY_EVT,
            BroadcastSanitizer.ACTION_CAN_KEY_NEXT, BroadcastSanitizer.ACTION_CAN_KEY_PREV, BroadcastSanitizer.ACTION_CAN_KEY_PLAY_PAUSE,
            BroadcastSanitizer.ACTION_KNOB_MOVE, BroadcastSanitizer.ACTION_KNOB_MOVE_ALT, BroadcastSanitizer.ACTION_MCU_KEY_INFO -> true
            else -> false
        }
        if (keyEvent || now - (lastLogAtByAction[traceKey] ?: 0L) >= 400L || action == BroadcastSanitizer.ACTION_GEAR_TYPE_CHANGE) {
            lastLogAtByAction[traceKey] = now
            android.util.Log.d("C207CanBus", line)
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
