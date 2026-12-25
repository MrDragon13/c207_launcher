package com.c207.drive.ui.compose.cockpit

import com.c207.drive.core.model.VehicleState
import com.c207.drive.settings.DriveSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class CockpitViewModelTest {

    private val dispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun toggleFuelUnit_updatesSettingsRepository() = runTest(dispatcher) {
        val settings = MutableStateFlow(DriveSettings(showFuelLiters = false))
        val repo = FakeSettingsRepository(settings)
        val vm = CockpitViewModel(FakeVehicleStateStore(MutableStateFlow(VehicleState())), repo)
        vm.onIntent(CockpitIntent.ToggleFuelUnit)
        advanceUntilIdle()
        assertTrue(repo.settings.value.showFuelLiters)
    }
}

class FakeVehicleStateStore(override val state: StateFlow<VehicleState>) : CockpitVehicleStateSource

class FakeSettingsRepository(override val settings: MutableStateFlow<DriveSettings>) : CockpitSettingsSource {
    override suspend fun update(transform: (DriveSettings) -> DriveSettings) {
        settings.value = transform(settings.value)
    }
}
