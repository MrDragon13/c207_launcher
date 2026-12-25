package com.c207.drive.app

import com.c207.drive.core.model.BuiltInProfiles
import com.c207.drive.settings.DriveSettings
import org.junit.Assert.*
import org.junit.Test

class SceneResumeGateTest {
    @Test fun explicitIntentWaitsForSettingsAndAllBlockersAndIsConsumedOnce() {
        val gate = SceneResumeGate()
        val settings = DriveSettings()
        gate.request(BuiltInProfiles.ID_MEDIA_100)
        gate.request("bogus")
        assertNull(gate.take(null, true, false, null))
        assertNull(gate.take(settings, false, false, null))
        gate.defer(false)
        assertNull(gate.take(settings, true, true, null))
        assertEquals(SceneResumeGate.Request(BuiltInProfiles.ID_MEDIA_100, true),
            gate.take(settings, true, false, null))
        assertNull(gate.take(settings, true, false, null))
        gate.defer(false)
        gate.defer()
        assertNull(gate.take(settings, true, false, null))
        gate.defer()
        gate.defer()
        assertNotNull(gate.take(settings, true, false, null))
        assertNull(gate.take(settings, true, false, null))
    }
}
