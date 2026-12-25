package com.c207.drive.vehicle.domain

import kotlin.math.roundToInt

/**
 * Explicit, confirmed signal semantics for the C207 W204 platform.
 * Values here are the single source of truth for policy/decoder decisions;
 * UI and repository code must not re-encode these literals ad hoc.
 */
object VehicleSignalSemantics {
    const val C207_TANK_LITERS = 66f

    // Confirmed: 0x355.b0 tracks cluster/Xentry coolant; 0x231.b1 is a secondary source.
    const val COOLANT_PRIMARY_TAG_SUFFIX = "_0x0355"
    const val COOLANT_SECONDARY_TAG_SUFFIX = "_0x0231"

    // 0x355.b1 is a temperature candidate only (diagnostics). Never map to gearbox gear/HUD.
    const val GEARBOX_355B1_DIAGNOSTIC_ONLY = true

    const val LIM_MODE_LABEL_LIM = "LIM"
    const val LIM_MODE_LABEL_TEMPO = "TEMPO"

    fun fuelPercentFromLiters(liters: Int, tankLiters: Float = C207_TANK_LITERS): Int {
        return ((liters * 100f) / tankLiters).roundToInt().coerceIn(0, 100)
    }
}
