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
        if (vehicleCenterPanel.visibility == View.VISIBLE) {
            render(st, lastRenderedSettings, SystemClock.elapsedRealtime())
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
            carTelemetryOverlay.update(st.copy(leftTurn = frame.visualLeft, rightTurn = frame.visualRight))
        }
    }

    fun render(status: VehicleStatus, settings: DriveSettings, nowMs: Long = SystemClock.elapsedRealtime()) {
        lastRenderedStatus = status
        lastRenderedSettings = settings
        val outside = status.outsideTempC?.let { "%.1f°C".format(it) } ?: "—"
        tvOutsideUnderTitle.text = "За бортом $outside"
        tvOutsideUnderTitle.alpha = if (status.outsideMuted) 0.55f else 1f

        val chips = buildList {
            addAll(VehicleStatusChips.build(status))
            if (status.temp355B1C != null) {
                add(StatusChip("0x355.b1: ${status.temp355B1C}°C (диагн.)", 1))
            }
        }
        val sig = chips.joinToString("|") { "${it.label}:${it.level}" }
        if (sig != lastChipSignature) {
            lastChipSignature = sig
            populatePillRow(chips)
        }
        tvVehicleStatus.text = chips.joinToString("  ·  ") { it.label }.ifBlank { "Замок: —" }
        tvVehicleBadges.text = chips.joinToString(" · ") { it.label }

        val blinkFrame = blinkerAnimator.update(
            left = status.leftTurn == true,
            right = status.rightTurn == true,
            sourceFresh = status.leftTurn != null || status.rightTurn != null,
            eligible = vehicleCenterPanel.visibility == View.VISIBLE,
            nowMs = nowMs,
            halfPeriodMs = settings.blinkerHalfPeriodMs.toLong().coerceAtLeast(100L)
        )
        val effectiveStatus = if (blinkFrame.nextToggleInMs != null) {
            status.copy(leftTurn = blinkFrame.visualLeft, rightTurn = blinkFrame.visualRight)
        } else status
        blinkerHandler.removeCallbacks(blinkerTickRunnable)
        val nextMs = blinkFrame.nextToggleInMs
        if (nextMs != null && vehicleCenterPanel.visibility == View.VISIBLE) {
            blinkerHandler.postDelayed(blinkerTickRunnable, nextMs)
        }

        sportCockpitGauge.updateMetrics(
            speed = effectiveStatus.speed,
            rpm = effectiveStatus.rpm,
            gear = effectiveStatus.gearLabel,
            speedStale = effectiveStatus.speedStale,
            rpmStale = effectiveStatus.rpmStale,
            gas = null,
            coolant = effectiveStatus.coolantTempC,
            voltage = effectiveStatus.batteryVoltage,
            fuel = if (settings.showFuelLiters) effectiveStatus.fuelLiters else effectiveStatus.fuelPercent,
            range = effectiveStatus.rangeKm,
            rangeEstimated = false
        )
        carTelemetryOverlay.visibility = if (effectiveStatus.steeringAngleDeg != null) View.VISIBLE else View.GONE
        carTelemetryOverlay.update(effectiveStatus)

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
