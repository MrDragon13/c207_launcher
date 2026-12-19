package com.c207.drive.system

import org.junit.Assert.*
import org.junit.Test

class NetworkTimeProbeTest {
    private val nonce = ByteArray(8) { it.toByte() }
    private fun packet(): ByteArray = ByteArray(48).apply {
        this[0] = 0x24
        this[1] = 2
        nonce.copyInto(this, 24)
        this[32] = 1
        val seconds = 3_990_000_000L
        for (i in 0..3) this[40 + i] = (seconds shr (24 - 8 * i)).toByte()
    }

    @Test
    fun acceptsMatchingServerResponse() {
        assertEquals((3_990_000_000L - 2_208_988_800L) * 1000L,
            NetworkTimeProbe.validatedTimestamp(packet(), 48, nonce))
    }

    @Test
    fun rejectsInvalidResponse() {
        assertTrue(runCatching { NetworkTimeProbe.validatedTimestamp(packet(), 20, nonce) }.isFailure)
        assertTrue(runCatching { NetworkTimeProbe.validatedTimestamp(packet(), 48, ByteArray(8)) }.isFailure)
        assertTrue(runCatching { NetworkTimeProbe.validatedTimestamp(packet().apply { this[0] = 0xe4.toByte() }, 48, nonce) }.isFailure)
        assertTrue(runCatching { NetworkTimeProbe.validatedTimestamp(packet().apply { this[1] = 0 }, 48, nonce) }.isFailure)
    }
}
