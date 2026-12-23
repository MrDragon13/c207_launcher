package com.c207.drive.vehicle

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FactoryMcuFrameTest {
    private fun frame(cmd: Int, vararg payload: Int): ByteArray {
        val body = mutableListOf(0xf2, 0x00, 0xa1, payload.size + 1, cmd)
        body += payload.toList()
        var sum = 0
        for (i in 1 until body.size) sum += body[i] and 0xFF
        body += (255 - (sum and 0xFF)) and 0xFF
        return body.map { it.toByte() }.toByteArray()
    }

    @Test fun isValidChecksHeaderLengthCommandAndChecksum() {
        val ok = frame(0x12, 0x10, 0x00)
        assertTrue(FactoryMcuFrame.isValid(ok, 0x12))
        assertFalse(FactoryMcuFrame.isValid(ok, 0x10))
        assertFalse(FactoryMcuFrame.isValid(null, 0x12))
        val badHeader = ok.copyOf().also { it[0] = 0x00 }
        assertFalse(FactoryMcuFrame.isValid(badHeader, 0x12))
        val badChecksum = ok.copyOf().also { it[it.lastIndex] = (it[it.lastIndex] + 1).toByte() }
        assertFalse(FactoryMcuFrame.isValid(badChecksum, 0x12))
        assertFalse(FactoryMcuFrame.isValid(byteArrayOf(0xf2.toByte(), 0x00), 0x12))
    }

    @Test fun openingsControlsAndRawCanStillDecode() {
        val openings = FactoryMcuFrame.openings(frame(0x12, 0x10))
        assertNotNull(openings)
        assertEquals(true, openings!!.driver)
        assertEquals(false, openings.passenger)
        val controls = FactoryMcuFrame.controls(frame(0x10, 0x01, 0x06))
        assertNotNull(controls)
        assertEquals(3, controls!!.gear)
        val raw = FactoryMcuFrame.rawCan1D(
            frame(0x1d, 0x00, 0x00, 0x03, 0x88, 0x00, 0x00, 0x08, 0x08, 0xff, 0x07, 0x30, 0x00, 0x8f, 0x07, 0xff)
        )
        assertNotNull(raw)
        assertEquals(0x388, raw!!.first)
        assertEquals(8, raw.second.size)
        assertNull(FactoryMcuFrame.rawCan1D(frame(0x10, 0x01, 0x04)))
    }
}
