package com.c207.drive.app

import com.c207.drive.media.AccSleepSessionGate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

internal class RuntimeSession(
    private val host: MainRuntimeHost,
    private val runtime: MainActivityRuntime,
) {
    val sceneGate = SceneResumeGate()
    var settingsReady = false
    private var wifiRunning = false
    private var adbRequested = false
    private val accSleepSessionGate = AccSleepSessionGate().apply { sync(host.isAccSleeping) }

    fun stop() {
        sceneGate.defer()
        wifiRunning = false
    }

    fun onAccSleepChanged(sleeping: Boolean) = with(host) { with(runtime) {
        if (isAccSleeping == sleeping) return
        val sleepStarted = accSleepSessionGate.onOemAccSleepState(sleeping)
        isAccSleeping = sleeping
        mediaAndPriority.accSleeping = sleeping
        runtime.gearSnapshot.invalidate()
        iEventServiceBridge.setCanGatherStreamEnabled(!sleeping, busIndex = 1)
        if (sleeping) { mcuLogObserver.stop(); rawFrameCache.reset() }
        telemetryController.setAccSleeping(sleeping)
        boardJournalService.onAccSleeping(sleeping)
        if (sleeping) {
            boardJournalService.setCanStreamOwned(false)
            if (sleepStarted) {
                mediaAutostartCoordinator.onAccSleepStarted()
                mediaSessionController.pauseForSuspend()
            }
        } else {
            mcuLogObserver.start()
            runtime.gearSnapshot.refresh()
            eventCenterBridge.refreshCallStatus()
            if (isStarted && !mediaAndPriority.hasPriorityTakeover()) mediaAutostartCoordinator.onAccWake()
        }
        host.onPriorityChanged()
    } }

    fun reconcile() = with(host) { with(runtime) {
        val blocked = mediaAndPriority.hasPriorityTakeover()
        if (blocked) {
            sceneGate.defer((!isAccSleeping || currentSettings.autoRestoreAfterAcc) &&
                (!mediaAndPriority.oemCameraActive || currentSettings.autoRestoreAfter360))
            shellBinder.quickAndSettings.exitNightDrive(false)
            iEventServiceBridge.setMonitoringEnabled(false)
            vdHostController.stop()
        }
        shellBinder.setSuspended(blocked)
        val wifi = isStarted && settingsReady && !isAccSleeping && currentSettings.preferredWifiAutoConnect
        if (wifi != wifiRunning) {
            wifiRunning = wifi
            if (wifi) preferredWifiController.start() else preferredWifiController.stop()
        }
        val autoAdb = isStarted && settingsReady && !isAccSleeping && currentSettings.wifiAdbAutoStart
        if (autoAdb && !adbRequested) scope.launch(Dispatchers.IO) {
            if (!wifiAdbAdapter.isTcpEnabled()) wifiAdbAdapter.enableTcp5555()
        }
        adbRequested = autoAdb
        sceneGate.take(currentSettings.takeIf { settingsReady }, isStarted, blocked, vdHostController.activeProfileId)
            ?.let { shellBinder.applyActiveProfile(it.id, it.persist) }
        Unit
    } }
}
