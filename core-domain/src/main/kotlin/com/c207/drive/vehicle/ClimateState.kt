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
    fun sanitizeTemp355B1C(raw: Int?): Int? = raw?.takeIf { it in -40..150 }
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
