package com.c207.drive.ui

import java.util.Locale

/** Formats the zone-3 temperature strip in fixed order: coolant, oil, outside. */
object TemperatureStripFormatter {
    fun header(coolantC: Int?, oilC: Int?, _gearboxC: Int?, outsideC: Float?): String {
        val labels = listOfNotNull(
            "??".takeIf { coolantC != null },
            "?????".takeIf { oilC != null },
            "?????".takeIf { outsideC != null }
        )
        return labels.joinToString(" / ").ifEmpty { "?????" }
    }

    fun values(coolantC: Int?, oilC: Int?, _gearboxC: Int?, outsideC: Float?): List<String> =
        listOfNotNull(
            coolantC?.let { "$it?" },
            oilC?.let { "$it?" },
            outsideC?.let { "%.0f?".format(Locale.US, it) }
        )
}
