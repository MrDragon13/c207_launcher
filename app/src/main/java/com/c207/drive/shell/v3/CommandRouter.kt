package com.c207.drive.shell.v3

import com.c207.drive.core.model.BuiltInProfiles
import java.util.concurrent.atomic.AtomicLong

/**
 * Platform side-effect port executed by MainActivity / Android adapters after CommandRouter validation.
 */
interface CockpitEffectHandler {
    fun applyScene(sceneId: String, generation: Long, draft: SceneDraft? = null)
    fun restoreScene(sceneId: String, generation: Long)
    fun launchAppInZone(zoneId: String, packageName: String, temporary: Boolean = false): CommandProgress
    fun launchAppFullscreen(packageName: String): CommandProgress
    fun maximizeZone(zoneId: String): CommandProgress
    fun restoreZone(zoneId: String): CommandProgress
    fun swapZones(command: CockpitCommand.SwapZones): CommandProgress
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

        if (current.windowChangesSuspended && command != CockpitCommand.ClosePanels &&
            (current.displaySuspended || command != CockpitCommand.OpenOemCamera)
        ) {
            return record(CommandResult(traceId, command, CommandProgress.BLOCKED, "system_priority"))
        }

        val result = when (command) {
            CockpitCommand.ReturnToCockpit -> {
                val sceneId = current.appliedSceneId
                val nextState = store.dispatch(ShellEvent.SelectScene(sceneId))
                effects.restoreScene(sceneId, nextState.transactionGeneration)
                CommandResult(traceId, command, CommandProgress.EXECUTING)
            }

            CockpitCommand.ClosePanels -> {
                store.dispatch(ShellEvent.ClosePanels)
                CommandResult(traceId, command, CommandProgress.COMMITTED)
            }

            CockpitCommand.OpenApplications -> {
                store.dispatch(ShellEvent.OpenPanel(ShellPanel.APPLICATIONS))
                CommandResult(traceId, command, CommandProgress.COMMITTED)
            }

            CockpitCommand.ChooseZoneApp -> {
                val zone = current.zoneActionsTargetId
                if (current.activePanel == ShellPanel.ZONE_ACTIONS && (zone == "nav" || zone == "media")) {
                    store.dispatch(ShellEvent.OpenPanel(ShellPanel.APPLICATIONS, zoneTargetId = zone))
                    CommandResult(traceId, command, CommandProgress.COMMITTED)
                } else {
                    CommandResult(traceId, command, CommandProgress.BLOCKED, "zone_unavailable")
                }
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
                val progress = effects.maximizeZone(command.zoneId)
                CommandResult(traceId, command, progress)
            }

            is CockpitCommand.RestoreZone -> {
                val progress = effects.restoreZone(command.zoneId)
                CommandResult(traceId, command, progress)
            }

            is CockpitCommand.SwapZones -> {
                val progress = effects.swapZones(command)
                CommandResult(traceId, command, progress)
            }

            is CockpitCommand.SwitchScene -> {
                val nextState = store.dispatch(ShellEvent.SelectScene(command.sceneId))
                effects.applyScene(command.sceneId, nextState.transactionGeneration, command.draft)
                CommandResult(traceId, command, CommandProgress.EXECUTING, "gen=${nextState.transactionGeneration}")
            }

            is CockpitCommand.AssignZoneApp -> {
                store.dispatch(ShellEvent.ClosePanels)
                val progress = effects.launchAppInZone(command.zoneId, command.packageName)
                CommandResult(traceId, command, progress)
            }

            is CockpitCommand.OpenApp -> {
                when (val dest = command.destination) {
                    is Destination.Zone -> {
                        store.dispatch(ShellEvent.ClosePanels)
                        val progress = effects.launchAppInZone(dest.zoneId, command.packageName, command.temporary)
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
                store.dispatch(ShellEvent.CameraLaunchChanged(true))
                val ok = effects.openOemCamera()
                if (!ok) store.dispatch(ShellEvent.CameraLaunchChanged(false))
                CommandResult(traceId, command, if (ok) CommandProgress.COMMITTED else CommandProgress.FAILED)
            }

            CockpitCommand.OpenOemComand -> {
                store.dispatch(ShellEvent.ComandLaunchChanged(true))
                val ok = effects.openOemComand()
                if (!ok) store.dispatch(ShellEvent.ComandLaunchChanged(false))
                CommandResult(traceId, command, if (ok) CommandProgress.EXECUTING else CommandProgress.FAILED)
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
                if (current.isSceneTransitionActive) {
                    return record(CommandResult(traceId, command, CommandProgress.BLOCKED, "scene_in_progress"))
                }
                val mediaPkg = "ru.yandex.music"
                val hasMediaZone = current.appliedSceneId != BuiltInProfiles.ID_FOCUS_100 &&
                    (current.maximizedZoneId == null || current.maximizedZoneId == "media")
                val progress = if (hasMediaZone && current.activeMediaPackage != mediaPkg) {
                    effects.launchAppFullscreen(mediaPkg)
                } else if (hasMediaZone) {
                    effects.launchAppInZone("media", mediaPkg, temporary = true)
                } else {
                    val targetScene = if (current.appliedSceneId == BuiltInProfiles.ID_FOCUS_100) {
                        current.lastSplitSceneId
                    } else {
                        current.appliedSceneId
                    }
                    val next = store.dispatch(ShellEvent.SelectScene(targetScene, returningToMusic = true))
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
