package com.c207.drive.ui.compose.cockpit

import com.c207.drive.settings.DriveSettings
import com.c207.drive.settings.SettingsRepository
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow

@Module
@InstallIn(SingletonComponent::class)
object CockpitModule {

    @Provides
    @Singleton
    fun provideCockpitVehicleStateSource(holder: CockpitVehicleStateHolder): CockpitVehicleStateSource = holder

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
