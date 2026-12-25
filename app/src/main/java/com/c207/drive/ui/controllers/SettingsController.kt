package com.c207.drive.ui.controllers

import android.view.View
import android.widget.Button
import android.widget.ImageButton
import android.widget.SeekBar
import android.widget.TextView
import com.c207.drive.infra.concurrency.LifecycleBound
import com.c207.drive.settings.DriveSettings
import com.c207.drive.shell.v3.ShellStateV3

internal data class SettingsViews(
    val settingsV3Panel: View,
    val scenePickerPanel: View,
    val zoneActionsPanel: View,
    val appTargetPickerPanel: View,
    val workspaceStudioPanel: View,
    val catalogFloatingControls: View,
    val btnPanelFloatingClose: ImageButton,
    val btnRestartZoneApp: Button,
    val tvStudioValidation: TextView,
    val seekZoneRatio: SeekBar,
    val previewZone1: View,
    val previewZone2: View,
    val previewZone3: View,
    val tvPreviewZone1Title: TextView,
    val tvPreviewZone2Title: TextView,
    val tvPreviewZone3Title: TextView,
    val tvPreviewZone1Dims: TextView,
    val tvPreviewZone2Dims: TextView,
    val tvPreviewZone3Dims: TextView,
    val tvTargetPickerPackage: TextView,
)

internal class SettingsController(
    private val renderScenePickerFn: (String, DriveSettings) -> Unit,
    private val renderSceneRecoveryActionsFn: (ShellStateV3) -> Unit,
    private val renderSceneZoneLinksFn: () -> Unit,
    private val renderZoneActionsFn: (ShellStateV3, DriveSettings) -> Unit,
    private val renderAppTargetPickerFn: (ShellStateV3) -> Unit,
) : LifecycleBound {
    private var views: SettingsViews? = null

    fun bind(views: SettingsViews) {
        this.views = views
    }

    fun render(settings: DriveSettings, state: ShellStateV3) {
        renderScenePickerFn(state.appliedSceneId, settings)
        renderSceneRecoveryActionsFn(state)
        renderSceneZoneLinksFn()
        renderZoneActionsFn(state, settings)
        renderAppTargetPickerFn(state)
    }

    fun renderScenePicker(appliedSceneId: String, settings: DriveSettings) = renderScenePickerFn(appliedSceneId, settings)
    fun renderSceneRecoveryActions(state: ShellStateV3) = renderSceneRecoveryActionsFn(state)
    fun renderSceneZoneLinks() = renderSceneZoneLinksFn()
    fun renderZoneActions(state: ShellStateV3, settings: DriveSettings) = renderZoneActionsFn(state, settings)
    fun renderAppTargetPicker(state: ShellStateV3) = renderAppTargetPickerFn(state)
}
