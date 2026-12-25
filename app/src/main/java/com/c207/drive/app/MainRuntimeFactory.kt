package com.c207.drive.app

import android.app.Activity
import android.widget.Toast
import com.c207.drive.journal.BoardJournalService
import com.c207.drive.settings.DriveSettings
import com.c207.drive.settings.SpeedSource
import com.c207.drive.system.DebugDiagnosticsOwner
import com.c207.drive.system.SysVarAdapter
import com.c207.drive.system.WifiAdbAdapter
import com.c207.drive.telemetry.TelemetryController
import com.c207.drive.ui.controllers.DebugToolsController

internal class MainRuntimeFactory {
    fun createTelemetry(
        activity: Activity,
        speedSource: SpeedSource,
        boardJournalService: BoardJournalService,
        onVehicleStateChanged: (com.c207.drive.core.model.VehicleState) -> Unit,
    ): TelemetryController = TelemetryController(
        context = activity,
        speedSource = speedSource,
        onVehicleStateChanged = onVehicleStateChanged,
        boardJournalService = boardJournalService
    )

    fun createDebugTools(
        activity: Activity,
        diagnosticsOwner: DebugDiagnosticsOwner,
        getSettings: () -> DriveSettings,
        setSettings: (DriveSettings) -> Unit,
        stateSupplier: () -> com.c207.drive.core.model.VehicleState,
        diagnosticsEventsSupplier: () -> String,
        vdSummarySupplier: () -> String,
        eventServiceStatusSupplier: () -> String,
        eventServiceEventsSupplier: () -> String,
        sysVarAdapter: SysVarAdapter,
        wifiAdbAdapter: WifiAdbAdapter,
    ): DebugToolsController = DebugToolsController(
        context = activity,
        diagnosticsOwner = diagnosticsOwner,
        getSettings = getSettings,
        setSettings = setSettings,
        onMessage = { msg -> Toast.makeText(activity, msg, Toast.LENGTH_SHORT).show() },
        stateSupplier = stateSupplier,
        diagnosticsEventsSupplier = diagnosticsEventsSupplier,
        vdSummarySupplier = vdSummarySupplier,
        eventServiceStatusSupplier = eventServiceStatusSupplier,
        eventServiceEventsSupplier = eventServiceEventsSupplier,
        sysVarSnapshotSupplier = { sysVarAdapter.dumpSnapshot(activity) },
        memorySnapshotSupplier = { com.c207.drive.system.SensorProbe.memorySummary(activity) },
        adbStatusSupplier = { wifiAdbAdapter.probeStatus(checkSocket = true).formatLine() },
        runOnUi = { r -> activity.runOnUiThread(r) },
        isUiAlive = { !activity.isDestroyed && !activity.isFinishing }
    )
}
