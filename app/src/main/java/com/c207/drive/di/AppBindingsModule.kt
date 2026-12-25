package com.c207.drive.di

import com.c207.drive.domain.debug.DebugEndpoint
import com.c207.drive.domain.vehicle.VehicleStateSource
import com.c207.drive.domain.windowing.ZoneWindowHost
import com.c207.drive.system.DebugHttpServer
import com.c207.drive.vehicle.domain.VehicleStateStore
import com.c207.drive.windowing.VirtualDisplayZoneHost
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object AppBindingsModule {
    @Provides
    @Singleton
    fun provideVehicleStateSource(): VehicleStateSource = VehicleStateStore()
}
