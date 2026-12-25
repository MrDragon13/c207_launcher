package com.c207.drive.ui.compose.cockpit

import com.c207.drive.core.model.VehicleState
import com.c207.drive.settings.DriveSettings
import com.c207.drive.settings.SettingsRepository
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

@Module
@InstallIn(SingletonComponent::class)
object CockpitModule {

    @Provides
    @Singleton
    fun provideCockpitVehicleStateSource(): CockpitVehicleStateSource =
        object : CockpitVehicleStateSource {
            override val state: StateFlow<VehicleState> = MutableStateFlow(VehicleState())
        }

    @Provides
    @Singleton
    fun provideCockpitSettingsSource(
        repository: SettingsRepository
    ): CockpitSettingsSource = object : CockpitSettingsSource {
        override val settings: Flow<DriveSettings> = repository.settings
        override suspend fun update(transform: (DriveSettings) -> DriveSettings) {
            repository.update(transform)
        }
    }
}
