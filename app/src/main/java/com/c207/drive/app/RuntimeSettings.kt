package com.c207.drive.app

import android.widget.Toast
import com.c207.drive.settings.DriveSettings
import com.c207.drive.settings.SettingsRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

internal class RuntimeSettings(
    private val host: MainRuntimeHost,
    private val runtime: MainActivityRuntime,
    private val session: RuntimeSession,
    private val settingsRepository: SettingsRepository,
    private val settingsState: MutableStateFlow<DriveSettings>,
) {
    private val shellBinder get() = runtime.shellBinder
    private var catalogIncludesSystemApps: Boolean? = null

    fun observe() {
        host.scope.launch {
            if (!settingsRepository.recoverHostImport()) {
                Toast.makeText(host.activity, "Не удалось восстановить настройки", Toast.LENGTH_LONG).show()
                return@launch
            }
            settingsRepository.settingsFlow().distinctUntilChanged().collect { loaded ->
                val refreshApps = catalogIncludesSystemApps != loaded.showSystemApps
                catalogIncludesSystemApps = loaded.showSystemApps
                settingsState.value = loaded
                if (refreshApps) shellBinder.catalogController.reloadInstalledApps()
                runtime.telemetryController.updateSpeedSource(loaded.speedSource)
                runtime.telemetryController.updateWindowSmartLogic(loaded.windowSmartLogic)
                runtime.vdHostController.vdHost?.setDensityDpi(loaded.vdDpi)
                runtime.mediaAutostartCoordinator.onSettingChanged()
                runtime.debugToolsController.syncHttp()
                shellBinder.applyTheme(loaded.cockpitTheme, loaded.cockpitAppearance, loaded.accentTheme, loaded.motionMode)
                shellBinder.quickAndSettings.renderSettings(loaded)
                session.settingsReady = true
                host.onPriorityChanged()
            }
        }
    }

    fun updateSettings(transform: (DriveSettings) -> DriveSettings) {
        settingsState.value = transform(settingsState.value)
        val write = settingsRepository.enqueue(transform)
        host.scope.launch {
            if (!write.await()) {
                settingsState.value = settingsRepository.load()
                shellBinder.applyActiveProfile(host.currentSettings.activeProfileId, false)
                Toast.makeText(host.activity, "Настройки не сохранены", Toast.LENGTH_LONG).show()
            }
        }
    }

    fun importSettings(loaded: DriveSettings, done: (Boolean) -> Unit) {
        host.scope.launch {
            val candidate = loaded.copy(wifiAdbAutoStart = false, debugHttpEnabled = host.currentSettings.debugHttpEnabled)
            val ok = settingsRepository.importWithPlacement(candidate) {
                shellBinder.previewImport(candidate)
            }
            if (!ok && host.isStarted && !runtime.mediaAndPriority.hasPriorityTakeover() && !runtime.vdHostController.inTransition) {
                shellBinder.applyActiveProfile(host.currentSettings.activeProfileId, false)
            }
            done(ok)
        }
    }
}
