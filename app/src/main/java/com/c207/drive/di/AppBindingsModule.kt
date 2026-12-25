package com.c207.drive.di

import android.content.Context
import android.provider.Settings
import com.c207.drive.domain.vehicle.VehicleStateSource
import com.c207.drive.vehicle.CentralLockLatch
import com.c207.drive.vehicle.SharedPrefsLockLatchStore
import com.c207.drive.vehicle.domain.VehicleStateStore
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object AppBindingsModule {
    @Provides
    @Singleton
    fun provideVehicleStateStore(@ApplicationContext context: Context): VehicleStateStore = VehicleStateStore(
        lockLatch = CentralLockLatch(SharedPrefsLockLatchStore(context)),
        bootCount = Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, -1),
    )

    @Provides
    @Singleton
    fun provideVehicleStateSource(store: VehicleStateStore): VehicleStateSource = store
}
