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

    fun onAccSleepChanged(sleeping: Boolean) = with(runtime) {
        if (host.isAccSleeping == sleeping) return
        val sleepStarted = accSleepSessionGate.onOemAccSleepState(sleeping)
        host.isAccSleeping = sleeping
        mediaAndPriority.accSleeping = sleeping
        runtime.gearSnapshot.invalidate()
        iEventServiceBridge.setCanGatherStreamEnabled(!sleeping, busIndex = 1)
        if (sleeping) {
            mcuLogObserver.stop()
            host.rawFrameCache.reset()
        }
        telemetryController.setAccSleeping(sleeping)
        host.boardJournalService.onAccSleeping(sleeping)
        if (sleeping) {
            host.boardJournalService.setCanStreamOwned(false)
            if (sleepStarted) {
                mediaAutostartCoordinator.onAccSleepStarted()
                mediaSessionController.pauseForSuspend()
            }
        } else {
            mcuLogObserver.start()
            runtime.gearSnapshot.refresh()
            eventCenterBridge.refreshCallStatus()
            if (host.isStarted && settingsReady && !mediaAndPriority.hasPriorityTakeover()) {
                mediaAutostartCoordinator.onAccWake()
            }
        }
        host.onPriorityChanged()
    }

    fun reconcile(): Unit = with(runtime) {
        val blocked = mediaAndPriority.hasPriorityTakeover()
        if (blocked) {
            sceneGate.defer((!host.isAccSleeping || host.currentSettings.autoRestoreAfterAcc) &&
                (!mediaAndPriority.oemCameraActive || host.currentSettings.autoRestoreAfter360))
            shellBinder.quickAndSettings.exitNightDrive(false)
            iEventServiceBridge.setMonitoringEnabled(false)
            vdHostController.stop()
        }
        shellBinder.setSuspended(blocked)
        val wifi = host.isStarted && settingsReady && !host.isAccSleeping && host.currentSettings.preferredWifiAutoConnect
        if (wifi != wifiRunning) {
            wifiRunning = wifi
            if (wifi) preferredWifiController.start() else preferredWifiController.stop()
        }
        val autoAdb = host.isStarted && settingsReady && !host.isAccSleeping && host.currentSettings.wifiAdbAutoStart
        if (autoAdb && !adbRequested) host.scope.launch(Dispatchers.IO) {
            if (!host.wifiAdbAdapter.isTcpEnabled()) host.wifiAdbAdapter.enableTcp5555()
        }
        adbRequested = autoAdb
        sceneGate.take(host.currentSettings.takeIf { settingsReady }, host.isStarted, blocked, vdHostController.activeProfileId)
            ?.let { shellBinder.applyActiveProfile(it.id, it.persist) }
    }
}
