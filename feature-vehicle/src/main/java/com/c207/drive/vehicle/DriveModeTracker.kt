package com.c207.drive.vehicle

import com.c207.drive.core.model.DriveMode

/** Reconstructs the E/S/A/M cycle from the mode button pulse (0x03FC.b0&0x20) and the E bit (0x0388.b2&0x04). */
class DriveModeTracker {
    data class Update(val mode: DriveMode, val reason: String, val changed: Boolean)

    var mode: DriveMode = DriveMode.E
        private set

    fun onModeBit(eBit: Boolean): Update {
        if (!eBit) return Update(mode, "left_e", false)
        val changed = mode != DriveMode.E
        mode = DriveMode.E
        return Update(mode, "e_bit_resync", changed)
    }

    fun onButtonPulse(): Update {
        val next = when (mode) {
            DriveMode.E -> DriveMode.S
            DriveMode.S -> DriveMode.A
            DriveMode.A -> DriveMode.M
            DriveMode.M -> DriveMode.E
            DriveMode.UNKNOWN -> DriveMode.UNKNOWN
        }
        val changed = next != mode
        mode = next
        return Update(mode, "button_edge", changed)
    }

    fun reset(): Update {
        val changed = mode != DriveMode.E
        mode = DriveMode.E
        return Update(mode, "reset", changed)
    }
}
