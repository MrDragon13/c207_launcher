package com.c207.drive.di

import com.c207.drive.system.DebugDiagnosticsOwner
import com.c207.drive.system.SysVarAdapter
import com.c207.drive.system.WifiAdbAdapter
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object SystemModule {
    @Provides
    @Singleton
    fun provideSysVarAdapter(): SysVarAdapter = SysVarAdapter()

    @Provides
    @Singleton
    fun provideWifiAdbAdapter(): WifiAdbAdapter = WifiAdbAdapter()

    @Provides
    @Singleton
    fun provideDebugDiagnosticsOwner(): DebugDiagnosticsOwner = DebugDiagnosticsOwner()
}
