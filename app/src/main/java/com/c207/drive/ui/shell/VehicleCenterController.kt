package com.c207.drive.ui.shell

import android.view.View
import android.widget.ProgressBar
import android.widget.TextView
import com.c207.drive.R
import com.c207.drive.settings.DriveSettings
import com.c207.drive.ui.CarTelemetryOverlayView
import com.c207.drive.ui.SportCockpitView
import com.c207.drive.ui.VehicleStatusChips
import com.c207.drive.ui.art.CarRenderView
import com.c207.drive.vehicle.VehicleStatus

/**
 * Owns `overlay_vehicle_center.xml`:
 * bronze E Coupé hero render + `CarTelemetryOverlayView`, `SportCockpitView`,
 * status chips/badges, dual-zone climate console, close button,
 * and vertical `БОРТЖУРНАЛ` pill opening the 8-tab BoardJournalOverlay.
 */
class VehicleCenterController(
    root: View,
    private val callbacks: Callbacks,
) {
    interface Callbacks {
        fun onCloseVehicleCenter()
        fun onOpenBoardJournal()
    }

    val vehicleCenterPanel: View = root.findViewById(R.id.vehicleCenterPanel)
    private val tvOutsideUnderTitle: TextView = root.findViewById(R.id.tvOutsideUnderTitle)
    private val tvVehicleStatus: TextView = root.findViewById(R.id.tvVehicleStatus)
    private val tvVehicleBadges: TextView = root.findViewById(R.id.tvVehicleBadges)
    private val btnCloseVehicleCenter: View = root.findViewById(R.id.btnCloseVehicleCenter)
    private val btnOpenBoardJournal: View = root.findViewById(R.id.btnOpenBoardJournal)
    val vehicleHeroCar: CarRenderView = root.findViewById(R.id.vehicleHeroCar)
    val carTelemetryOverlay: CarTelemetryOverlayView = root.findViewById(R.id.carTelemetryOverlay)
    val sportCockpitGauge: SportCockpitView = root.findViewById(R.id.sportCockpitGauge)
    private val vehicleClimate: View = root.findViewById(R.id.vehicleClimate)
    private val tvClimateTempLeft: TextView = root.findViewById(R.id.tvClimateTempLeft)
    private val tvClimateTempRight: TextView = root.findViewById(R.id.tvClimateTempRight)
    private val tvClimateStatus: TextView = root.findViewById(R.id.tvClimateStatus)
    private val tvClimateModes: TextView = root.findViewById(R.id.tvClimateModes)
    private val pbClimateFan: ProgressBar = root.findViewById(R.id.pbClimateFan)

    init {
        btnCloseVehicleCenter.setOnClickListener { callbacks.onCloseVehicleCenter() }
        btnOpenBoardJournal.setOnClickListener { callbacks.onOpenBoardJournal() }
    }

    fun render(status: VehicleStatus, settings: DriveSettings) {
        val outside = status.outsideTempC?.let { "%.1f°C".format(it) } ?: "—"
        tvOutsideUnderTitle.text = "За бортом $outside"
        val chips = VehicleStatusChips.build(status)
        tvVehicleStatus.text = chips.joinToString("  ·  ") { it.label }.ifBlank { "Замок: —" }
        val badges = buildList {
            status.driveMode?.let { add(it.name) }
            if (status.holdActive == true) add("HOLD")
            if (status.economyMode == true) add("ECO")
            if (status.temp355B1C != null) add("0x355.b1: ${status.temp355B1C}°C (диагн.)")
        }
        tvVehicleBadges.text = badges.joinToString(" · ")
        sportCockpitGauge.updateMetrics(
            speed = status.speed,
            rpm = status.rpm,
            gear = status.gearLabel,
            speedStale = status.speedStale,
            rpmStale = status.rpmStale,
            gas = null,
            coolant = status.coolantTempC,
            voltage = status.batteryVoltage,
            fuel = if (settings.showFuelLiters) status.fuelLiters else status.fuelPercent,
            range = status.rangeKm,
            rangeEstimated = false
        )
        carTelemetryOverlay.update(status)
        val hasClimate = status.climateTempDriverC != null || status.climateTempPassengerC != null || status.climateFanLevelCan1 != null
        vehicleClimate.visibility = if (hasClimate) View.VISIBLE else View.GONE
        if (hasClimate) {
            tvClimateTempLeft.text = status.climateTempDriverC?.let { "${it.toInt()}°" } ?: "--°"
            tvClimateTempRight.text = status.climateTempPassengerC?.let { "${it.toInt()}°" } ?: "--°"
            pbClimateFan.progress = (status.climateFanLevelCan1 ?: 0).coerceIn(0, 5)
            tvClimateStatus.text = when {
                status.climateAutoCan1 == true -> "AUTO"
                status.climateFanAutoCan1 == true -> "AUTO FAN"
                else -> "CAN1"
            }
            tvClimateModes.text = buildList {
                if (status.frontDefrost == true) add("MAX")
                if (status.rearDefrost == true) add("REAR")
            }.joinToString(" · ")
        }
    }
}
