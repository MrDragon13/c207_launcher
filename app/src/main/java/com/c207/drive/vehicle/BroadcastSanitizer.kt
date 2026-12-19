package com.c207.drive.vehicle

object BroadcastSanitizer {
    const val ACTION_SWITCH_ORIGINACAR = "com.szchoiceway.eventcenter.EventUtils.ACTION_SWITCH_ORIGINACAR"
    const val ACTION_INTERFACE_STATUS_CHANGED = "ZXW_ACTION_CHANGE_INTERFACE_STATUS"
    const val ACTION_BT_HFP_STATUS = "com.szchoiceway.btsuite.HBCP_EVT_HSHF_STATUS"
    const val ACTION_BT_STATUS_CHANGED = "ZXW_ACTION_SEND_BT_STATUS"
    const val EXTRA_BT_HFP_STATUS = "com.szchoiceway.btsuite.DATA_INT"
    const val ACTION_SHOW_BLACK_SCREEN = "com.szchoiceway.eventcenter.EventUtils.ZXW_ACTION_SHOW_BLACK_SCREEN"
    const val ACTION_ACC_SLEEP = "com.szchoiceway.eventcenter.EventUtils.ACTION_ACC_SLEEP_STATUS_EVT"
    const val EXTRA_ACC_STATUS = "ACC_Status"
    const val ACTION_360_CAM = "com.szchoiceway.eventcenter.EventUtils.IS_360CAMERA_START_STOP"
    const val ACTION_MCU_CAN = "com.szchoiceway.eventcenter.EventUtils.MCU_CAR_CAN_INFO"
    const val ACTION_CAN_SPEED = "com.choiceway.eventcenter.EventUtils.ZXW_CAN_SPEED_EVT"
    const val ACTION_CAN_RPM = "com.choiceway.eventcenter.EventUtils.ZXW_CAN_ROTATING_SPEED_EVT"
    const val ACTION_CAN_SEATBELT = "com.choiceway.eventcenter.EventUtils.ZXW_CAN_SEATBELT_EVT"
    const val ACTION_KNOB_MOVE = "com.choiceway.eventcenter.EventUtils.ZXW_ORIGINAL_MCU_KEY_FOCUS_MOVE_EVT"
    const val ACTION_CAN_KEY = "com.choiceway.eventcenter.EventUtils.ZXW_CAN_KEY_EVT"
    const val EXTRA_CAN_KEY = "com.choiceway.eventcenter.EventUtils.ZXW_CAN_KEY_EVT_EXTRA"
    const val ACTION_CAN_KEY_NEXT = "com.choiceway.eventcenter.EventUtils.ZXW_CAN_KEY_EVT_NEXT"
    const val ACTION_CAN_KEY_PREV = "com.choiceway.eventcenter.EventUtils.ZXW_CAN_KEY_EVT_PREV"
    const val ACTION_CAN_KEY_PLAY_PAUSE = "com.choiceway.eventcenter.EventUtils.ZXW_CAN_KEY_EVT_PLAY_PAUSE"
    const val ACTION_CAN_WHEEL_TRACK = "com.choiceway.eventcenter.EventUtils.ZXW_CAN_WHEEL_TRACK_EVT"
    const val ACTION_CAN_SHOW_AIR_INFO = "com.choiceway.eventcenter.CanUtils.CAN_SHOW_AIR_INFO_EVT"
    const val ACTION_CMD_CAR_AIR = "com.choiceway.eventcenter.EventUtils.CMD_CAR_AIR"
    const val FACTORY_FRAME = "ZXW_ACTION_SEND_MCU_DATA_FROM_EVENTCENTER"
    const val ACC_DISCONNECTED = "com.choiceway.eventcenter.EventUtils.MCU_MSG_ACC_DISCONNECTED_EVT"
    const val ACC_BEFORE = "com.choiceway.eventcenter.EventUtils.KSW_ZXW_ACC_CONTROL_BEFORE"
    const val ACTION_SEND_AIR_DATA = "ZXW_ACTION_SEND_AIR_DATA"
    const val EXTRA_SEND_AIR_DATA = "ZXW_ACTION_SEND_AIR_DATA_KEY"
    const val ACTION_SHOW_AIR_DIALOG = "ZXW_ACTION_SHOW_AIR_DIALOG"
    const val ACTION_HIDE_AIR_DIALOG = "ZXW_ACTION_HIDE_AIR_DIALOG"
    const val ACTION_ZXW_KEY_EVT = "com.choiceway.eventcenter.EventUtils.ZXW_KEY_EVT"
    const val EXTRA_ZXW_KEY_EVT = "com.choiceway.eventcenter.EventUtils.ZXW_KEY_EVT_EXTRA"
    const val ACTION_MCU_MSG_CAN_ALL_INFO = "com.choiceway.eventcenter.EventUtils.MCU_MSG_CAN_ALL_INFO"
    const val ACTION_VIDEO_BAN_PARK = "com.choiceway.eventcenter.EventUtils.KSW_ZXW_VIDEO_BAN_PARK"
    const val ACTION_DSP_VOL_VALUE = "ZXW_ACTION_SYS_DSP_VOL_VALUE_EVT"
    const val ACTION_WYD_CAR_INFO = "com.szchoiceway.eventcenter.ACTION_WYD_WIDGETS_CAR_INFOR_EVT"
    const val ACTION_ZXW_8902MOD = "com.szchoiceway.eventcenter.EventUtils.ZXW_SENDBROADCAST8902MOD"

    val ALLOWED_INCOMING_ACTIONS = setOf(
        ACTION_INTERFACE_STATUS_CHANGED,
        ACTION_BT_HFP_STATUS,
        ACTION_BT_STATUS_CHANGED,
        ACTION_ACC_SLEEP, FACTORY_FRAME, ACC_DISCONNECTED, ACC_BEFORE,
        ACTION_360_CAM,
        ACTION_MCU_CAN,
        ACTION_CAN_SPEED,
        ACTION_CAN_RPM,
        ACTION_CAN_SEATBELT,
        ACTION_KNOB_MOVE,
        ACTION_CAN_KEY,
        ACTION_CAN_KEY_NEXT,
        ACTION_CAN_KEY_PREV,
        ACTION_CAN_KEY_PLAY_PAUSE,
        ACTION_CAN_WHEEL_TRACK,
        ACTION_CAN_SHOW_AIR_INFO,
        ACTION_CMD_CAR_AIR,
        ACTION_SEND_AIR_DATA,
        ACTION_SHOW_AIR_DIALOG,
        ACTION_HIDE_AIR_DIALOG,
        ACTION_ZXW_KEY_EVT,
        ACTION_MCU_MSG_CAN_ALL_INFO,
        ACTION_VIDEO_BAN_PARK,
        ACTION_DSP_VOL_VALUE,
        ACTION_WYD_CAR_INFO,
        ACTION_ZXW_8902MOD
    )

    private const val MAX_SPEED_KMH = 350
    private const val MAX_RPM = 12000
    private const val MAX_CAN_BYTES = 256
    private const val MAX_LOG_LENGTH = 180

    fun isAllowedIncomingAction(action: String?): Boolean =
        action != null && action in ALLOWED_INCOMING_ACTIONS

    fun sanitizeSpeed(raw: Int): Int? =
        if (raw in 0..MAX_SPEED_KMH) raw else null

    fun sanitizeRpm(raw: Int): Int? =
        if (raw in 0..MAX_RPM) raw else null

    fun accSleeping(status: Int?): Boolean? = when (status) {
        0 -> true
        1 -> false
        else -> null
    }

    fun sanitizeKnobDirection(raw: Int): Int =
        when {
            raw > 0 -> 1
            raw < 0 -> -1
            else -> 0
        }

    fun sanitizeCanBytes(bytes: ByteArray?): ByteArray? {
        if (bytes == null || bytes.isEmpty()) return null
        return if (bytes.size <= MAX_CAN_BYTES) bytes else bytes.copyOf(MAX_CAN_BYTES)
    }

    fun sanitizeLogLine(action: String, extrasSummary: String): String {
        val cleanAction = action.substringAfterLast('.').replace(Regex("[\\r\\n\\t]"), " ").take(48)
        val cleanExtras = extrasSummary.replace(Regex("[\\r\\n\\t]"), " ")
        val combined = "$cleanAction [$cleanExtras]"
        return if (combined.length <= MAX_LOG_LENGTH) combined else combined.take(MAX_LOG_LENGTH - 3) + "..."
    }
}
