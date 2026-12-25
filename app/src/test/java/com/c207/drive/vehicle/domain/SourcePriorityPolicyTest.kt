package com.c207.drive.vehicle.domain

import com.c207.drive.core.model.SignalQuality
import com.c207.drive.core.model.VehicleSignal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SourcePriorityPolicyTest {
    @Test fun `valid signal blocks different source unless same tag`() {
        val current = VehicleSignal.valid(95, "c207_can1_0x0355", 1L, "v3")
        assertFalse(SourcePriorityPolicy.shouldApplyIncoming(current, "c207_can1_0x0231", incomingVerified = false))
        assertTrue(SourcePriorityPolicy.shouldApplyIncoming(current, "c207_can1_0x0355", incomingVerified = false))
    }

    @Test fun `fuel percent formula is explicit for known xentry correlation`() {
        assertEquals(83, VehicleSignalSemantics.fuelPercentFromLiters(55))
        assertEquals(100, VehicleSignalSemantics.fuelPercentFromLiters(66))
    }
}
