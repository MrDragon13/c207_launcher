package com.c207.drive.vehicle

import com.c207.drive.journal.OwnerHistorySeed
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VinAccumulatorTest {
    // Synthetic VIN: valid alphabet/length, not the owner's car.
    private val syntheticVin = "WDB12345678901234"

    @Test
    fun `assembles out of order fragments once and masks the result`() {
        val acc = VinAccumulator(VinAccumulator.sha256Hex(syntheticVin))
        assertNull(acc.onFragment(2, "234"))
        assertNull(acc.onFragment(0, "WDB1234"))
        val obs = acc.onFragment(1, "5678901")!!
        assertEquals("WDB…901234", obs.masked)
        assertTrue(obs.matchesHistory)
        // Repeating the same VIN stream does not flap state.
        assertNull(acc.onFragment(0, "WDB1234"))
        assertNull(acc.onFragment(1, "5678901"))
        assertNull(acc.onFragment(2, "234"))
    }

    @Test
    fun `rejects malformed fragments without corrupting good ones`() {
        val acc = VinAccumulator(VinAccumulator.sha256Hex(syntheticVin))
        assertNull(acc.onFragment(0, "WDB12348")) // wrong length for part 0
        assertNull(acc.onFragment(0, "WDB123O")) // 'O' is not allowed in a VIN
        assertNull(acc.onFragment(1, "5678901"))
        assertNull(acc.onFragment(2, "234"))
        assertEquals("WDB…901234", acc.onFragment(0, "WDB1234")!!.masked)
    }

    @Test
    fun `valid vin that differs from history seed is masked but flagged`() {
        val acc = VinAccumulator(VinAccumulator.sha256Hex(syntheticVin))
        assertNull(acc.onFragment(0, "WDD2073"))
        assertNull(acc.onFragment(1, "551F237"))
        val obs = acc.onFragment(2, "426")!!
        assertEquals("WDD…237426", obs.masked)
        assertFalse(obs.matchesHistory)
    }

    @Test
    fun `seed identity constants match the real car without storing full vin`() {
        assertEquals("WDD…237426", OwnerHistorySeed.VIN_MASK)
        val acc = VinAccumulator(OwnerHistorySeed.VIN_SHA256)
        assertNull(acc.onFragment(0, "WDD2073"))
        assertNull(acc.onFragment(1, "551F237"))
        val obs = acc.onFragment(2, "426")!!
        assertEquals(OwnerHistorySeed.VIN_MASK, obs.masked)
        assertTrue(obs.matchesHistory)
    }
}
