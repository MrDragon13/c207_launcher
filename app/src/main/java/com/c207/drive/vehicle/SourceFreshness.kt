package com.c207.drive.vehicle

/**
 * Freshness clock for a CAN source. A source is fresh from its last observation
 * through [ttlMs] inclusive; it never counts as fresh before the first [mark].
 */
internal class SourceFreshness(val ttlMs: Long) {
    var lastObservedAtMs: Long = Long.MIN_VALUE
        private set

    fun mark(nowMs: Long) {
        lastObservedAtMs = nowMs
    }

    fun isFresh(nowMs: Long): Boolean =
        lastObservedAtMs != Long.MIN_VALUE && nowMs - lastObservedAtMs in 0L..ttlMs

    fun reset() {
        lastObservedAtMs = Long.MIN_VALUE
    }
}
