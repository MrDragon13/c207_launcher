package com.c207.drive.ui.shell

import android.graphics.Color
import android.os.SystemClock
import android.util.TypedValue
import android.view.View
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.c207.drive.R
import com.c207.drive.settings.DriveSettings
import com.c207.drive.ui.BlinkerAnimator
import com.c207.drive.ui.climate.ClimateComposer
import com.c207.drive.vehicle.domain.VehicleSignalSemantics
import com.c207.drive.ui.CarTelemetryOverlayView
import com.c207.drive.ui.SportCockpitView
import com.c207.drive.ui.StatusChip
import com.c207.drive.ui.VehicleStatusChips
import com.c207.drive.ui.art.CarRenderView
import com.c207.drive.vehicle.VehicleStatus

/**
 * Owns `overlay_vehicle_center.xml`:
 * bronze E Coupé hero render + `CarTelemetryOverlayView`, `SportCockpitView`,
 * semantic `vehiclePillRow` status chips, `BlinkerAnimator`, dual-zone climate console,
 * close button, and vertical `БОРТЖУРНАЛ` pill opening the 8-tab BoardJournalOverlay.
 */
class VehicleCenterController(
    root: View,
    private val callbacks: Callbacks,
    private val sourceFresh: (Long) -> Boolean = { false },
    private val canAnimate: () -> Boolean = { false },
    private val artwork: (VehicleStatus, DriveSettings) -> Unit = { _, _ -> },
) {
    interface Callbacks {
        fun onCloseVehicleCenter()
        fun onOpenBoardJournal()
    }

    val vehicleCenterPanel: View = root.findViewById(R.id.vehicleCenterPanel)
    private val tvOutsideUnderTitle: TextView = root.findViewById(R.id.tvOutsideUnderTitle)
    private val vehiclePillRow: LinearLayout = root.findViewById(R.id.vehiclePillRow)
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
    private val blinkerAnimator = BlinkerAnimator()
    private val blinkerHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private var lastRenderedStatus: VehicleStatus? = null
    private var lastRenderedSettings: DriveSettings = DriveSettings()
    private val blinkerTickRunnable = Runnable {
        val st = lastRenderedStatus ?: return@Runnable
        if (canAnimate()) {
            renderBlinker(st, lastRenderedSettings, SystemClock.elapsedRealtime())
        }
    }
    private var lastChipSignature: String = ""

    init {
        btnCloseVehicleCenter.setOnClickListener { callbacks.onCloseVehicleCenter() }
        btnOpenBoardJournal.setOnClickListener { callbacks.onCloseVehicleCenter(); callbacks.onOpenBoardJournal() }
    }

    fun applyAccentAndMotion(accentColor: Int, motionMode: com.c207.drive.shell.v3.MotionMode) {
        pbClimateFan.progressTintList = android.content.res.ColorStateList.valueOf(accentColor)
        sportCockpitGauge.motionMode = motionMode
        carTelemetryOverlay.motionMode = motionMode
    }

    fun stopBlinker() {
        blinkerHandler.removeCallbacks(blinkerTickRunnable)
        val frame = blinkerAnimator.stop()
        lastRenderedStatus?.let { st ->
            val stopped = st.copy(leftTurn = frame.visualLeft, rightTurn = frame.visualRight)
            carTelemetryOverlay.update(stopped)
            artwork(stopped, lastRenderedSettings)
        }
    }

    fun render(status: VehicleStatus, settings: DriveSettings, nowMs: Long = SystemClock.elapsedRealtime()) {
        lastRenderedStatus = status
        lastRenderedSettings = settings
        val outside = status.outsideTempC?.let { "%.1f°C".format(it) } ?: "—"
        tvOutsideUnderTitle.text = "За бортом $outside"
        tvOutsideUnderTitle.alpha = if (status.outsideMuted) 0.55f else 1f

        val chips = VehicleStatusChips.build(status)
        val sig = chips.joinToString("|") { "${it.label}:${it.level}" }
        if (sig != lastChipSignature) {
            lastChipSignature = sig
            populatePillRow(chips)
        }
        val trip = listOfNotNull(
            status.odometerKm?.let { "%.0f км".format(it) },
            status.tripDistanceKm?.takeIf { it >= 0.1f }?.let { "поездка %.1f км".format(it) },
            status.avgConsumptionL100?.let { "%.1f л/100".format(it) },
            status.fuelLiters?.takeIf { settings.showFuelLiters }?.let { "Бак $it л" },
        )
        tvVehicleStatus.text = trip.joinToString("  ·  ").ifBlank { if (status.hasCarReadings) "" else "Нет данных автомобиля" }
        tvVehicleStatus.visibility = if (tvVehicleStatus.text.isBlank()) View.GONE else View.VISIBLE
        tvVehicleBadges.text = chips.joinToString(" · ") { it.label }
        renderBlinker(status, settings, nowMs)
        sportCockpitGauge.updateMetrics(
            speed = status.speed,
            rpm = status.rpm,
            gear = status.gearLabel,
            speedStale = status.speedStale,
            rpmStale = status.rpmStale,
            gas = status.gasPedalPercent,
            coolant = status.coolantTempC,
            voltage = status.batteryVoltage,
            fuel = status.fuelPercent ?: status.fuelLiters?.let(VehicleSignalSemantics::fuelPercentFromLiters),
            range = status.rangeKm,
            rangeEstimated = status.rangeKmIsEstimate,
        )
        val climate = status.combinedClimate()
        vehicleClimate.visibility = if (climate.available) View.VISIBLE else View.GONE
        if (climate.available) {
            tvClimateTempLeft.text = ClimateComposer.tempLabel(climate.driverTemp)
            tvClimateTempRight.text = ClimateComposer.tempLabel(climate.passengerTemp)
            pbClimateFan.progress = climate.fanLevel ?: 0
            tvClimateStatus.text = climate.airflow()
            tvClimateModes.text = climate.modes()
        }
    }

    private fun renderBlinker(status: VehicleStatus, settings: DriveSettings, nowMs: Long) {
        val blinkFrame = blinkerAnimator.update(
            left = status.leftTurn == true,
            right = status.rightTurn == true,
            sourceFresh = sourceFresh(nowMs),
            eligible = canAnimate(),
            nowMs = nowMs,
            halfPeriodMs = settings.blinkerHalfPeriodMs.toLong().coerceAtLeast(100L)
        )
        val effective = status.copy(leftTurn = blinkFrame.visualLeft, rightTurn = blinkFrame.visualRight)
        blinkerHandler.removeCallbacks(blinkerTickRunnable)
        blinkFrame.nextToggleInMs?.let { blinkerHandler.postDelayed(blinkerTickRunnable, it) }
        carTelemetryOverlay.visibility = if (effective.hasCarReadings) View.VISIBLE else View.GONE
        carTelemetryOverlay.update(effective)
        artwork(effective, settings)
    }

    private fun populatePillRow(chips: List<StatusChip>) {
        val ctx = vehiclePillRow.context
        vehiclePillRow.removeAllViews()
        chips.forEachIndexed { idx, chip ->
            val (bgRes, textColor) = when (chip.level) {
                3 -> R.drawable.bg_ecoupe_status_danger to ContextCompat.getColor(ctx, R.color.ecoupe_status_danger)
                2 -> R.drawable.bg_ecoupe_status_warning to Color.parseColor("#E6AD58")
                else -> R.drawable.bg_ecoupe_status_active to Color.parseColor("#E1C99D")
            }
            val tv = TextView(ctx).apply {
                text = chip.label
                setTextColor(textColor)
                setTextSize(TypedValue.COMPLEX_UNIT_PX, 21f)
                setBackgroundResource(bgRes)
                setPadding(20, 8, 20, 8)
                includeFontPadding = false
            }
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                if (idx > 0) marginStart = 12
            }
            vehiclePillRow.addView(tv, lp)
        }
    }
}
