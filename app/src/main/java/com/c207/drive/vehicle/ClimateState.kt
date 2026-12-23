package com.c207.drive.vehicle

data class ClimateState(
    val powerOn: Boolean? = null,
    val acOn: Boolean? = null,
    val autoOn: Boolean? = null,
    val dualOn: Boolean? = null,
    val recircOn: Boolean? = null,
    val frontDefrost: Boolean? = null,
    val rearDefrost: Boolean? = null,
    val leftTempC: Float? = null,
    val rightTempC: Float? = null,
    val fanLevel: Int? = null,
    val airflowMode: Int? = null,
    val rawHex: String = "",
    val leftLimit: String? = null,
    val rightLimit: String? = null,
    val sync: Boolean? = null,
    val rightAirflowMode: Int? = null,
    val fanAuto: Boolean? = null,
    val rightFanLevel: Int? = null,
    val rightFanAuto: Boolean? = null,
    val ecoOn: Boolean? = null,
    val verified: Boolean = false
) {
    fun hasAnyReading(): Boolean =
        powerOn != null || leftTempC != null || rightTempC != null || fanLevel != null || acOn != null

    fun hasVerifiedReading(): Boolean = verified && hasAnyReading()
}

object Ntg45TelemetrySanitizer {
    fun sanitizeCoolantTempC(raw: Int?): Int? = raw?.takeIf { it in -60..200 }
    fun sanitizeOilTempC(raw: Int?): Int? = raw?.takeIf { it in -40..150 }
    fun sanitizeGearboxTempC(raw: Int?): Int? = raw?.takeIf { it in -40..150 }
    fun sanitizeOutsideTempC(raw: Float?): Float? = raw?.takeIf { it.isFinite() && it in -60f..80f }
    fun sanitizeBatteryVoltage(raw: Float?): Float? = raw?.takeIf { it.isFinite() && it in 5.0f..20.0f }
    fun sanitizeClimateTempC(raw: Float?): Float? = raw?.takeIf { it.isFinite() && it in 14.0f..35.0f }
    fun sanitizeFanLevel(raw: Int?): Int? = raw?.takeIf { it in 0..12 }
    fun sanitizeGearLabel(raw: String?): String? {
        val cleaned = raw?.trim()?.uppercase()?.takeIf { it.isNotEmpty() } ?: return null
        return cleaned.takeIf { it in setOf("P", "R", "N", "D", "M", "S") || it.startsWith("D") || it.startsWith("M") }
    }

    /**
     * Preserves raw hex for live NTG 4.5 (BC_Protocol_type_4.5, id=33) verification
     * without guessing unconfirmed byte offsets.
     */
    fun captureUnverifiedClimate(bytes: ByteArray?): ClimateState? {
        if (bytes == null || bytes.isEmpty()) return null
        val hex = bytes.take(32).joinToString(" ") { "%02X".format(it) }
        return ClimateState(rawHex = hex)
    }
}

/** EventService.onCmdKSW0x00_0xA1_0x1CEvent and CustomerUI.AirDataUtil.getTempStr. */
object FactoryClimate {
    fun decode(frame: ByteArray?): ClimateState? {
        if (frame == null || frame.size !in 11..256) return null
        fun byte(index: Int) = frame[index].toInt() and 255
        if (byte(0) != 0xf2 || byte(1) != 0 || byte(2) != 0xa1 || byte(4) != 0x1c) return null
        if (byte(3) + 5 != frame.size) return null
        fun flag(mask: Int) = byte(5) and mask != 0
        fun temperature(index: Int) = byte(index).takeIf { it in 1..39 }?.let { 15.5f + it / 2f }
        fun limit(index: Int) = when (byte(index)) { 0 -> "LO"; 255 -> "HI"; else -> null }
        fun fanLevel(raw: Int): Int? {
            val low = raw and 0x0F
            return if (low in 0..10 && low % 2 == 0) low / 2 else null
        }
        return ClimateState(powerOn = flag(128), acOn = flag(64), recircOn = flag(32),
            frontDefrost = flag(8), rearDefrost = flag(2), sync = flag(1),
            autoOn = byte(6) and 0x11 != 0, airflowMode = byte(6) ushr 5,
            rightAirflowMode = (byte(6) ushr 1) and 7, fanAuto = byte(9) and 16 != 0,
            rightFanAuto = if (frame.size > 11) byte(10) and 16 != 0 else null,
            rightFanLevel = if (frame.size > 11) fanLevel(byte(10)) else null,
            ecoOn = byte(9) and 32 != 0,
            leftTempC = temperature(7), rightTempC = temperature(8),
            leftLimit = limit(7), rightLimit = limit(8),
            fanLevel = fanLevel(byte(9)),
            rawHex = frame.take(32).joinToString(" ") { "%02X".format(it) },
            verified = frame.size == 15 && FactoryMcuFrame.isValid(frame, 0x1c) &&
                listOf(byte(7), byte(8)).all { it in 0..39 || it == 255 } &&
                fanLevel(byte(9)) != null &&
                (frame.size <= 11 || fanLevel(byte(10)) != null))
    }
}
