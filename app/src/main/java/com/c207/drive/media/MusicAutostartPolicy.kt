package com.c207.drive.media

/**
 * Persisted autostart session gate: the boot count last seen by the launcher, whether
 * the user paused music manually during that boot, and when ACC sleep last began.
 */
internal data class MusicAutostartState(
    val bootCount: Int = -1,
    val manualPause: Boolean = false,
    val accSleepStartedAtMs: Long = 0L
)

internal interface MusicAutostartStateStore {
    fun load(): MusicAutostartState
    fun save(state: MusicAutostartState)
}

/**
 * Pure decision policy for music autostart.
 *
 * A manual pause lasts for the rest of the current boot. It is cleared on a new boot
 * or once ACC sleep has lasted at least [idleResetMs]. A sleep shorter than that only
 * clears the recorded sleep timestamp, so the latch still applies on the next wake.
 */
internal class MusicAutostartPolicy(
    private val store: MusicAutostartStateStore,
    private val clockMs: () -> Long,
    private val idleResetMs: Long = IDLE_RESET_MS
) {
    /** Returns true when autostart is allowed for [bootCount] and records the check. */
    fun onLauncherReady(bootCount: Int): Boolean {
        val cur = store.load()
        val now = clockMs()
        // A negative boot count means the read failed; keep the stored value so a
        // transient failure never looks like a new boot and clears the manual-pause latch.
        val effectiveBootCount = if (bootCount >= 0) bootCount else cur.bootCount
        val next: MusicAutostartState = when {
            cur.bootCount != effectiveBootCount -> MusicAutostartState(bootCount = effectiveBootCount)
            cur.manualPause && cur.accSleepStartedAtMs > 0L && now - cur.accSleepStartedAtMs >= idleResetMs ->
                cur.copy(manualPause = false, accSleepStartedAtMs = 0L)
            cur.accSleepStartedAtMs != 0L -> cur.copy(accSleepStartedAtMs = 0L)
            else -> cur
        }
        if (next != cur) store.save(next)
        return !next.manualPause
    }

    fun onAccSleepStarted() {
        store.save(store.load().copy(accSleepStartedAtMs = clockMs()))
    }

    fun onUserPaused() {
        val cur = store.load()
        if (!cur.manualPause) store.save(cur.copy(manualPause = true))
    }

    fun onPlaybackStarted() {
        val cur = store.load()
        if (cur.manualPause) store.save(cur.copy(manualPause = false))
    }

    /** Read-only view of the persisted state for diagnostics and tests. */
    fun snapshot(): MusicAutostartState = store.load()

    companion object {
        const val IDLE_RESET_MS = 1_200_000L
    }
}
