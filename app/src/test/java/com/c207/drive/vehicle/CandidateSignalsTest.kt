package com.c207.drive.vehicle

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CandidateSignalsTest {
    @Test fun `primary coolant candidate from 0355 b0 is labeled`() {
        val cache = LiveFrameCache()
        cache.onCanFrame(0x355, byteArrayOf(0x94.toByte(), 0x8d.toByte(), 0x8b.toByte()), 1_000)
        val row = CandidateSignals.build(cache, 1_000).first { it.label == "?? (0x355.b0)" }
        assertEquals("108 ?C", row.value)
        assertTrue(row.detail!!.contains("???????? ????????"))
    }

    @Test fun `local clock frame renders as human time`() {
        val cache = LiveFrameCache()
        cache.onCanFrame(0x39f, byteArrayOf(0x0f, 0x08, 0x2c, 0x17, 0x0c, 0x1a, 0x12, 0xff.toByte()), 1_000)
        assertEquals("15:08:44 23.12.26", CandidateSignals.build(cache, 1_000).first { it.label == "Часы ГУ" }.value)
    }

    @Test fun `utc frame renders as human time`() {
        val cache = LiveFrameCache()
        cache.onCanFrame(0x3e9, byteArrayOf(0x07, 0xea.toByte(), 0x0c, 0x17, 0x0c, 0x08, 0x11, 0x30), 1_000)
        assertEquals("12:08:44 23.12.2026 UTC", CandidateSignals.build(cache, 1_000).first { it.label == "UTC" }.value)
    }

    @Test fun `engine raw fields are human readable`() {
        val cache = LiveFrameCache()
        cache.onCanFrame(0x105, byteArrayOf(0x00, 0x00, 0x80.toByte(), 0x10, 0x20, 0x30), 1_000)
        val rows = CandidateSignals.build(cache, 1_000)
        assertEquals("16 / 255", rows.first { it.label == "Газ совмещённый (сырой)" }.value)
        assertEquals("32 / 255", rows.first { it.label == "Газ педаль (сырой)" }.value)
        assertEquals("48 / 255", rows.first { it.label == "Нагрузка двигателя (сырая)" }.value)
    }

    @Test fun `stale frames are omitted`() {
        val cache = LiveFrameCache()
        cache.onCanFrame(0x355, byteArrayOf(0x94.toByte(), 0x8d.toByte(), 0x8b.toByte()), 1_000)
        assertTrue(CandidateSignals.build(cache, 200_000).isEmpty())
    }

    @Test fun `unknown 355 b1 is exposed as diagnostics candidate not gearbox`() {
        val cache = LiveFrameCache()
        cache.onCanFrame(0x355, byteArrayOf(0x94.toByte(), 0x5f, 0x8b.toByte()), 1_000)
        val row = CandidateSignals.build(cache, 1_000).first { it.label.contains("0x355.b1") }
        assertEquals("55 (raw)", row.value)
        assertTrue(row.label.contains("0x355.b1"))
        assertFalse(row.label.contains("gearbox", ignoreCase = true))
        assertFalse(row.label.contains("АКПП", ignoreCase = true))
    }
}
