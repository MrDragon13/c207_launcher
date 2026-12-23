package com.c207.drive.ui

import java.util.Locale

/** Formats the zone-3 temperature strip in fixed order: coolant, oil, gearbox (ATF), outside. */
object TemperatureStripFormatter {
    fun header(coolantC: Int?, oilC: Int?, gearboxC: Int?, outsideC: Float?): String {
        val labels = listOfNotNull(
            "ОЖ".takeIf { coolantC != null },
            "МАСЛО".takeIf { oilC != null },
            "АКПП".takeIf { gearboxC != null },
            "УЛИЦА".takeIf { outsideC != null }
        )
        return labels.joinToString(" / ").ifEmpty { "УЛИЦА" }
    }

    fun values(coolantC: Int?, oilC: Int?, gearboxC: Int?, outsideC: Float?): List<String> =
        listOfNotNull(
            coolantC?.let { "$it°" },
            oilC?.let { "$it°" },
            gearboxC?.let { "$it°" },
            outsideC?.let { "%.0f°".format(Locale.US, it) }
        )
}
