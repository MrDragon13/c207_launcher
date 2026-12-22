package com.c207.drive.media

/**
 * Session-scoped edge detector for ACC sleep starts.
 *
 * Only an observed OEM ACC broadcast edge (awake -> sleeping) starts a sleep. The
 * system-property reconciliation via [sync] seeds/updates the baseline without ever
 * reporting a start, so Activity recreation or process restart while ACC is already
 * asleep does not overwrite the persisted sleep timestamp and restart the 20-minute
 * idle window.
 */
internal class AccSleepSessionGate {
    private var sleeping = false

    /** Reconciles with the system-property state without reporting a sleep start. */
    fun sync(sleepingNow: Boolean) {
        sleeping = sleepingNow
    }

    /** Feeds an OEM ACC broadcast; returns true only on an observed awake -> sleeping edge. */
    fun onOemAccSleepState(sleepingNow: Boolean): Boolean {
        val started = sleepingNow && !sleeping
        sleeping = sleepingNow
        return started
    }
}
