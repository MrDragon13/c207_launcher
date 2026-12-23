package com.c207.drive.system

import com.c207.drive.core.model.VehicleSignal
import com.c207.drive.core.model.VehicleState
import com.c207.drive.journal.SignalRow
import com.c207.drive.journal.SignalTone
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DebugSnapshotFormatterTest {

    @Test
    fun `format includes state signal fields and candidates but never leaks full vin or raw can`() {
        val fullVin = "WDD2074021F123456" // 17 chars
        val state = VehicleState(
            coolantTempC = VehicleSignal.valid(
                value = 90,
                source = "c207_0x0355_coolant",
                observedAtElapsedMs = 1000L
            ),
            vinMasked = VehicleSignal.valid(
                value = fullVin,
                source = "c207_0x0204_vin",
                observedAtElapsedMs = 2000L
            ),
            rawCanHex = VehicleSignal.valid(
                value = "AA BB CC DD",
                source = "zxw_mcu_can",
                observedAtElapsedMs = 3000L
            )
        )
        val candidates = listOf(
            SignalRow(label = "0x123 cand", value = "42", detail = "some detail", tone = SignalTone.WARN)
        )
        val nowMs = 1_700_000_000_000L

        val json = DebugSnapshotFormatter.format(state, candidates, nowMs)

        // structure / required fields
        assertTrue(json.contains("coolantTempC"))
        assertTrue(json.contains("\"value\""))
        assertTrue(json.contains("90"))
        assertTrue(json.contains("\"source\""))
        assertTrue(json.contains("c207_0x0355_coolant"))
        assertTrue(json.contains("\"quality\""))
        assertTrue(json.contains("VALID"))

        // candidates present
        assertTrue(json.contains("0x123 cand"))
        assertTrue(json.contains("42"))
        assertTrue(json.contains("some detail"))

        // nowMs present
        assertTrue(json.contains(nowMs.toString()))

        // VIN must never leak as full 17-char string
        assertFalse("full VIN must not appear in snapshot", json.contains(fullVin))
        // raw CAN hex must be omitted
        assertFalse("rawCanHex must not appear in snapshot", json.contains("rawCanHex"))
        assertFalse("raw CAN payload must not appear in snapshot", json.contains("AA BB CC DD"))

        // parseable JSON object
        val root = JSONObject(json)
        assertEquals(nowMs, root.getLong("nowMs"))
        val coolant = root.getJSONObject("state").getJSONObject("coolantTempC")
        assertEquals(90, coolant.getInt("value"))
        assertEquals("c207_0x0355_coolant", coolant.getString("source"))
        assertEquals("VALID", coolant.getString("quality"))
        val vinValue = root.getJSONObject("state").getJSONObject("vinMasked").getString("value")
        assertTrue("masked VIN should keep last 4 chars", vinValue.endsWith("3456"))
        assertFalse("masked VIN must not equal full VIN", vinValue == fullVin)
    }

    @Test
    fun `maskVin masks short non-empty values too`() {
        val shortVin = "VIN12345" // 8 chars, previously leaked as-is
        val state = VehicleState(
            vinMasked = VehicleSignal.valid(
                value = shortVin,
                source = "c207_0x0204_vin",
                observedAtElapsedMs = 1L
            )
        )
        val json = DebugSnapshotFormatter.format(state, emptyList(), 100L)
        assertFalse("short VIN-like value must not leak", json.contains(shortVin))
        val vinValue = JSONObject(json).getJSONObject("state").getJSONObject("vinMasked").getString("value")
        assertTrue("masked short VIN should keep last 4 chars", vinValue.endsWith("2345"))
        assertTrue("masked short VIN should contain mask chars", vinValue.startsWith("****"))
    }

    @Test
    fun `formatNdjsonLine wraps payload with kind and nowMs`() {
        val nowMs = 1_700_000_000_123L
        val payload = """{"hello":"world"}"""
        val line = DebugSnapshotFormatter.formatNdjsonLine(kind = "snapshot", payloadJson = payload, nowMs = nowMs)

        val obj = JSONObject(line)
        assertEquals("snapshot", obj.getString("kind"))
        assertEquals(nowMs, obj.getLong("nowMs"))
        assertEquals("world", obj.getJSONObject("payload").getString("hello"))
    }
}
