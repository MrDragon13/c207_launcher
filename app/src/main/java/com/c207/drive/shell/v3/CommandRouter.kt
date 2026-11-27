package com.c207.drive.shell.v3

import java.util.concurrent.atomic.AtomicLong

/**
 * Platform side-effect port executed by MainActivity / Android adapters after CommandRouter validation.
 */
interface CockpitEffectHandler {
    fun applyScene(sceneId: String, generation: Long)
    fun launchAppInZone(zoneId: String, packageName: String): CommandProgress
    fun launchAppFullscreen(packageName: String): CommandProgress
    fun maximizeZone(zoneId: String): CommandProgress
    fun restoreZone(zoneId: String): CommandProgress
    fun openOemCamera(): Boolean
    fun openOemComand(): Boolean
    fun mediaPlayPause()
    fun mediaNext()
    fun mediaPrev()
    fun toggleTheme()
    fun screenOff()
    fun toggleStatusBar()
}

/**
 * Single point of entry for all user intents in C207 Drive v3.
 * Ensures identical commands from Dock, Applications, Zone Actions, and COMAND produce identical behavior.
 */
class CommandRouter(
    private val store: CockpitStore,
    private val effects: CockpitEffectHandler
) {
    private val traceCounter = AtomicLong(0L)
    private val recentTraces = ArrayDeque<CommandResult>(32)

    fun dispatch(command: CockpitCommand): CommandResult {
        val traceId = traceCounter.incrementAndGet()
        val current = store.state

        // Strict OEM priority: while 360 camera is active, block shell panels & scene reflows
        if (current.oemCameraActive && command !is CockpitCommand.OpenOemCamera && command !is CockpitCommand.ClosePanels) {
            return record(CommandResult(traceId, command, CommandProgress.BLOCKED, "oem_camera_active"))
        }

        val result = when (command) {
            CockpitCommand.ReturnToCockpit -> {
                val wasMaximized = current.maximizedZoneId != null
                store.dispatch(ShellEvent.ClosePanels)
                if (wasMaximized) {
                    store.dispatch(ShellEvent.RestoreMaximizedZone)
                }
                val gen = store.state.transactionGeneration
                effects.applyScene(store.state.appliedSceneId, gen)
                CommandResult(traceId, command, CommandProgress.COMMITTED)
            }

            CockpitCommand.ClosePanels -> {
                store.dispatch(ShellEvent.ClosePanels)
                CommandResult(traceId, command, CommandProgress.COMMITTED)
            }

            CockpitCommand.OpenApplications -> {
                store.dispatch(ShellEvent.OpenPanel(ShellPanel.APPLICATIONS))
                CommandResult(traceId, command, CommandProgress.COMMITTED)
            }

            CockpitCommand.OpenScenePicker -> {
                store.dispatch(ShellEvent.OpenPanel(ShellPanel.SCENE_PICKER))
                CommandResult(traceId, command, CommandProgress.COMMITTED)
            }

            CockpitCommand.OpenSceneEditor -> {
                store.dispatch(ShellEvent.OpenPanel(ShellPanel.SCENE_EDITOR))
                CommandResult(traceId, command, CommandProgress.COMMITTED)
            }

            CockpitCommand.OpenVehicleCenter -> {
                store.dispatch(ShellEvent.OpenPanel(ShellPanel.VEHICLE_CENTER))
                CommandResult(traceId, command, CommandProgress.COMMITTED)
            }

            CockpitCommand.OpenQuickControls -> {
                store.dispatch(ShellEvent.OpenPanel(ShellPanel.QUICK_CONTROLS))
                CommandResult(traceId, command, CommandProgress.COMMITTED)
            }

            CockpitCommand.OpenSettings -> {
                store.dispatch(ShellEvent.OpenPanel(ShellPanel.SETTINGS))
                CommandResult(traceId, command, CommandProgress.COMMITTED)
            }

            CockpitCommand.OpenDiagnostics -> {
                store.dispatch(ShellEvent.OpenPanel(ShellPanel.DIAGNOSTICS))
                CommandResult(traceId, command, CommandProgress.COMMITTED)
            }

            is CockpitCommand.OpenZoneActions -> {
                store.dispatch(ShellEvent.FocusZone(command.zoneId))
                store.dispatch(ShellEvent.OpenPanel(ShellPanel.ZONE_ACTIONS, zoneTargetId = command.zoneId))
                CommandResult(traceId, command, CommandProgress.COMMITTED)
            }

            is CockpitCommand.FocusZone -> {
                store.dispatch(ShellEvent.FocusZone(command.zoneId))
                CommandResult(traceId, command, CommandProgress.COMMITTED)
            }

            is CockpitCommand.MaximizeZone -> {
                store.dispatch(ShellEvent.MaximizeZone(command.zoneId))
                val progress = effects.maximizeZone(command.zoneId)
                CommandResult(traceId, command, progress)
            }

            is CockpitCommand.RestoreZone -> {
                store.dispatch(ShellEvent.RestoreMaximizedZone)
                val progress = effects.restoreZone(command.zoneId)
                CommandResult(traceId, command, progress)
            }

            is CockpitCommand.SwitchScene -> {
                val nextState = store.dispatch(ShellEvent.SelectScene(command.sceneId))
                effects.applyScene(command.sceneId, nextState.transactionGeneration)
                CommandResult(traceId, command, CommandProgress.EXECUTING, "gen=${nextState.transactionGeneration}")
            }

            is CockpitCommand.AssignZoneApp -> {
                if (command.zoneId == "nav") {
                    store.dispatch(ShellEvent.NavPackageChanged(command.packageName))
                } else if (command.zoneId == "media") {
                    store.dispatch(ShellEvent.MediaPackageChanged(command.packageName))
                }
                store.dispatch(ShellEvent.ClosePanels)
                val progress = effects.launchAppInZone(command.zoneId, command.packageName)
                CommandResult(traceId, command, progress)
            }

            is CockpitCommand.OpenApp -> {
                when (val dest = command.destination) {
                    is Destination.Zone -> {
                        if (dest.zoneId == "nav") {
                            store.dispatch(ShellEvent.NavPackageChanged(command.packageName))
                        } else if (dest.zoneId == "media") {
                            store.dispatch(ShellEvent.MediaPackageChanged(command.packageName))
                        }
                        store.dispatch(ShellEvent.ClosePanels)
                        val progress = effects.launchAppInZone(dest.zoneId, command.packageName)
                        CommandResult(traceId, command, progress)
                    }
                    Destination.Fullscreen -> {
                        store.dispatch(ShellEvent.ClosePanels)
                        val progress = effects.launchAppFullscreen(command.packageName)
                        CommandResult(traceId, command, progress)
                    }
                    Destination.AskUser -> {
                        store.dispatch(
                            ShellEvent.OpenPanel(
                                panel = ShellPanel.APP_TARGET_PICKER,
                                pendingPackage = command.packageName
                            )
                        )
                        CommandResult(traceId, command, CommandProgress.EXECUTING, "ask_target")
                    }
                }
            }

            CockpitCommand.OpenOemCamera -> {
                store.dispatch(ShellEvent.ClosePanels)
                val ok = effects.openOemCamera()
                CommandResult(traceId, command, if (ok) CommandProgress.COMMITTED else CommandProgress.FAILED)
            }

            CockpitCommand.OpenOemComand -> {
                store.dispatch(ShellEvent.ClosePanels)
                val ok = effects.openOemComand()
                CommandResult(traceId, command, if (ok) CommandProgress.COMMITTED else CommandProgress.FAILED)
            }

            CockpitCommand.MediaPlayPause -> {
                effects.mediaPlayPause()
                CommandResult(traceId, command, CommandProgress.COMMITTED)
            }

            CockpitCommand.MediaNext -> {
                effects.mediaNext()
                CommandResult(traceId, command, CommandProgress.COMMITTED)
            }

            CockpitCommand.MediaPrev -> {
                effects.mediaPrev()
                CommandResult(traceId, command, CommandProgress.COMMITTED)
            }

            CockpitCommand.ReturnToMusic -> {
                val mediaPkg = store.state.activeMediaPackage
                val hasMediaZone = store.state.appliedSceneId != com.c207.drive.core.model.BuiltInProfiles.ID_FOCUS_100 &&
                    store.state.maximizedZoneId == null
                val progress = if (hasMediaZone) {
                    effects.launchAppInZone("media", mediaPkg)
                } else {
                    store.dispatch(ShellEvent.RestoreMaximizedZone)
                    val targetScene = if (store.state.appliedSceneId == com.c207.drive.core.model.BuiltInProfiles.ID_FOCUS_100) {
                        com.c207.drive.core.model.BuiltInProfiles.ID_CITY_70_30
                    } else {
                        store.state.appliedSceneId
                    }
                    val next = store.dispatch(ShellEvent.SelectScene(targetScene))
                    effects.applyScene(targetScene, next.transactionGeneration)
                    CommandProgress.EXECUTING
                }
                CommandResult(traceId, command, progress)
            }

            CockpitCommand.ToggleTheme -> {
                effects.toggleTheme()
                CommandResult(traceId, command, CommandProgress.COMMITTED)
            }

            CockpitCommand.ScreenOff -> {
                store.dispatch(ShellEvent.ClosePanels)
                effects.screenOff()
                CommandResult(traceId, command, CommandProgress.COMMITTED)
            }

            CockpitCommand.ToggleStatusBar -> {
                effects.toggleStatusBar()
                CommandResult(traceId, command, CommandProgress.COMMITTED)
            }

            is CockpitCommand.SetMotionMode -> {
                store.dispatch(ShellEvent.MotionModeChanged(command.mode))
                CommandResult(traceId, command, CommandProgress.COMMITTED)
            }
        }

        return record(result)
    }

    fun recentTraces(): List<CommandResult> = recentTraces.toList()

    private fun record(result: CommandResult): CommandResult {
        if (recentTraces.size >= 32) {
            recentTraces.removeFirst()
        }
        recentTraces.addLast(result)
        return result
    }
}
