package com.c207.drive.vehicle

import com.c207.drive.settings.SpeedSource
import com.c207.drive.vehicle.domain.VehicleStateStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class VehicleStateStoreSharingTest {

    @Test
    fun repositoryRoutesUpdatesDirectlyIntoExternalSingletonStore() {
        var now = 10_000L
        val sharedStore = VehicleStateStore(
            speedSource = SpeedSource.AUTO_CAN_GPS,
            clockMs = { now },
        )
        val repo = VehicleStateRepository(
            speedSource = SpeedSource.AUTO_CAN_GPS,
            clockMs = { now },
            externalStore = sharedStore,
        )

        val updated = repo.onCanReading(CanReading.Speed(88))
        assertEquals(88, sharedStore.currentState().speedKmh.value)
        assertEquals(updated, sharedStore.currentState())
        assertEquals(sharedStore.currentState(), repo.currentState())
    }
}
