package com.c207.drive.ui

import java.util.Locale

/** User-facing formatting for estimated and exact remaining-range values. */
internal object RangeFormatter {
    fun label(km: Int, estimated: Boolean): String =
        (if (estimated) "~" else "") + "$km км"

    fun basisNote(basisL100: Float?): String? =
        basisL100?.let { String.format(Locale.US, "оценка %.1f л/100", it) }
}
