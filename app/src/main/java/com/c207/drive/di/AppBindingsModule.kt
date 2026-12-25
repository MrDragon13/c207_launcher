package com.c207.drive.di

import com.c207.drive.domain.vehicle.VehicleStateSource
import com.c207.drive.vehicle.domain.VehicleStateStore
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
    fun provideVehicleStateSource(store: VehicleStateStore): VehicleStateSource = store
}
