package com.c207.drive.vehicle

import java.security.MessageDigest

/**
 * Pure assembler for the multiplexed `0x0204` VIN stream (`b0 = 0/1/2` → 7+7+3 ASCII chars).
 *
 * Privacy contract: the full 17-character VIN never leaves this class. Callers receive only
 * the masked form (`WDD…last6`) and a boolean match against the owner's history seed SHA-256.
 * Nothing here logs.
 *
 * Fragments older than [STALE_FRAGMENT_MS] since the last accepted fragment start a new
 * group, so a partial stream interrupted by a dropout cannot mix with the next VIN read.
 */
class VinAccumulator(
    private val expectedSha256: String,
    private val clockMs: () -> Long = { System.nanoTime() / 1_000_000L }
) {
    data class Observation(val masked: String, val matchesHistory: Boolean)

    private val parts = arrayOfNulls<String>(3)
    private var lastFragmentAtMs = Long.MIN_VALUE
    private var lastMasked: String? = null
    private var lastMatches: Boolean? = null

    /**
     * Stores a validated fragment and returns an [Observation] only when all three parts form
     * a complete valid VIN and its masked identity or history-match flag differs from the last one.
     */
    fun onFragment(index: Int, text: String): Observation? {
        if (index !in parts.indices) return null
        if (text.length != EXPECTED_LENGTHS[index]) return null
        if (text.any { it !in VIN_ALPHABET }) return null
        val now = clockMs()
        if (lastFragmentAtMs != Long.MIN_VALUE && now - lastFragmentAtMs > STALE_FRAGMENT_MS) {
            parts.fill(null)
        }
        lastFragmentAtMs = now
        parts[index] = text
        val full = (parts[0] ?: return null) + (parts[1] ?: return null) + (parts[2] ?: return null)
        val masked = mask(full)
        val matches = sha256Hex(full) == expectedSha256
        if (masked == lastMasked && matches == lastMatches) return null
        lastMasked = masked
        lastMatches = matches
        return Observation(masked = masked, matchesHistory = matches)
    }

    companion object {
        // ISO 3779 VIN alphabet: digits + A-Z without I, O, Q.
        private const val VIN_ALPHABET = "ABCDEFGHJKLMNPRSTUVWXYZ0123456789"
        private val EXPECTED_LENGTHS = intArrayOf(7, 7, 3)

        /** Max gap between accepted fragments of one VIN group before partial parts are dropped. */
        const val STALE_FRAGMENT_MS = 500L

        /** `WDD…237426`: first 3 characters, ellipsis, last 6 characters. */
        fun mask(vin: String): String =
            if (vin.length >= 9) vin.take(3) + "…" + vin.takeLast(6) else "…"

        fun sha256Hex(text: String): String =
            MessageDigest.getInstance("SHA-256")
                .digest(text.toByteArray(Charsets.US_ASCII))
                .joinToString("") { "%02x".format(it) }
    }
}
