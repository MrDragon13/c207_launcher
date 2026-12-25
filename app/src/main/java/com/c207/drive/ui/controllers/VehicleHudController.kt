package com.c207.drive.ui.controllers

import android.content.res.Resources
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import com.c207.drive.R
import com.c207.drive.core.model.VehicleState
import com.c207.drive.infra.concurrency.LifecycleBound
import com.c207.drive.settings.DriveSettings
import com.c207.drive.ui.BlinkerAnimator
import com.c207.drive.ui.CarTelemetryOverlayView
import com.c207.drive.ui.climate.ClimateCanInput
import com.c207.drive.ui.climate.ClimateComposer
import com.c207.drive.ui.MiniCockpitWidgetView
import com.c207.drive.shell.v3.MotionChoreographer
import com.c207.drive.shell.v3.MotionMode
import com.c207.drive.ui.RangeFormatter
import com.c207.drive.ui.SportCockpitView
import com.c207.drive.ui.VehicleStatusChips
import com.c207.drive.ui.climate.ZoneMode
import com.c207.drive.ui.art.VehicleArtworkRenderer
import com.c207.drive.vehicle.VehicleStatus

internal data class VehicleHudViews(
    val zone3GearContainer: View,
    val tvZone3Gear: TextView,
    val zone3TelemetryContainer: View,
    val tvZone3EmptyStatus: TextView,
    val tvZone3Speed: TextView,
    val tvZone3Rpm: TextView,
    val tvZone3Temps: TextView,
    val tvZone3Power: TextView,
    val zone3ClimateContainer: View,
    val tvZone3ClimL: TextView,
    val tvZone3ClimR: TextView,
    val tvZone3ClimStatus: TextView,
    val pbZone3ClimFan: ProgressBar,
    val tvZone3CanStatus: TextView,
    val tvZone3TripFooter: TextView,
    val miniCockpitWidget: MiniCockpitWidgetView,
    val sportCockpitGauge: SportCockpitView,
    val tvOutsideUnderTitle: TextView,
    val tvVehicleBadges: TextView,
    val vehiclePillRow: LinearLayout,
    val carTelemetryOverlay: CarTelemetryOverlayView,
    val vehicleCenterPanel: View,
    val tvVehicleStatus: TextView,
    val tvClimateTempLeft: TextView,
    val tvClimateTempRight: TextView,
    val tvClimateModes: TextView,
    val tvClimateStatus: TextView,
    val pbClimateFan: ProgressBar,
    val tvNightDriveSpeed: TextView,
)

internal data class BlinkContext(
    val eligible: Boolean,
    val halfPeriodMs: Int,
    val showSteeringArtwork: Boolean,
    val steeringThresholdDeg: Int,
)

internal class VehicleHudController(
    private val resources: Resources,
    private val timeProvider: () -> Long = { SystemClock.elapsedRealtime() },
    private val settingsProvider: () -> DriveSettings,
    private val motion: MotionChoreographer,
    private val uiScheduler: Handler = Handler(Looper.getMainLooper()),
    private val artworkRendererProvider: () -> VehicleArtworkRenderer?,
    private val blinkContext: () -> BlinkContext,
    private val turnSignalFreshProvider: (Long) -> Boolean,
    private val motionMode: () -> MotionMode = { MotionMode.OFF },
    private val boardJournalCurrentTripProvider: () -> com.c207.drive.journal.TripRecord? = { null },
    private val onStateObserved: (VehicleState) -> Unit = {},
    private val onClockSpeedRefresh: () -> Unit = {},
    private val onFuelDisplayToggled: (Boolean) -> Unit = {},
) : LifecycleBound {

    private var views: VehicleHudViews? = null
    private val blinkerAnimator = BlinkerAnimator()
    private var lastRenderedStatus: VehicleStatus = VehicleStatus(null, false, null)
    private var lastVehiclePillKey = ""
    private var showFuelLiters: Boolean = settingsProvider().showFuelLiters
    var latestVehicleState: VehicleState = VehicleState()
        private set

    private val blinkerTickRunnable = Runnable { renderBlinkerInternal() }

    fun bind(views: VehicleHudViews) {
        this.views = views
        views.miniCockpitWidget.setOnClickListener { toggleFuelDisplay() }
        views.tvZone3Temps.setOnClickListener { toggleFuelDisplay() }
        views.tvZone3Power.setOnClickListener { toggleFuelDisplay() }
        (views.tvZone3Power.parent as? View)?.setOnClickListener { toggleFuelDisplay() }
    }

    private fun toggleFuelDisplay() {
        showFuelLiters = !showFuelLiters
        onFuelDisplayToggled(showFuelLiters)
        render(latestVehicleState, settingsProvider())
    }

    override fun stop() {
        stopBlinkerInternal()
    }

    override fun release() {
        stopBlinkerInternal()
        views = null
    }

    fun stopBlinker() {
        stopBlinkerInternal()
    }

    private fun updateClimateText(view: TextView, text: String) {
        if (view.text == text) return
        view.text = text
        motion.revealContent(view, motionMode(), 130L)
    }

    fun renderBlinker(state: VehicleState, nowMs: Long = timeProvider()) {
        renderBlinkerInternal(nowMs)
    }

    fun renderBlinker(nowMs: Long = timeProvider()) {
        renderBlinkerInternal(nowMs)
    }

    private fun renderBlinkerInternal(nowMs: Long = timeProvider()) {
        val artwork = artworkRendererProvider() ?: return
        val st = lastRenderedStatus
        val blink = blinkContext()
        val fresh = turnSignalFreshProvider(nowMs)
        val frame = blinkerAnimator.update(st.leftTurn == true, st.rightTurn == true, fresh, blink.eligible, nowMs, blink.halfPeriodMs.toLong())
        uiScheduler.removeCallbacks(blinkerTickRunnable)
        frame.nextToggleInMs?.let { uiScheduler.postDelayed(blinkerTickRunnable, it) }
        artwork.update(st.copy(leftTurn = frame.visualLeft, rightTurn = frame.visualRight),
            blink.showSteeringArtwork, blink.steeringThresholdDeg)
    }

    private fun stopBlinkerInternal() {
        uiScheduler.removeCallbacks(blinkerTickRunnable)
        val frame = blinkerAnimator.stop()
        val artwork = artworkRendererProvider() ?: return
        val st = lastRenderedStatus
        val blink = blinkContext()
        artwork.update(st.copy(leftTurn = frame.visualLeft, rightTurn = frame.visualRight),
            blink.showSteeringArtwork, blink.steeringThresholdDeg)
    }

    fun render(state: VehicleState, settings: DriveSettings) {
        val v = views ?: return
        onStateObserved(state)
        latestVehicleState = state
        val status = VehicleStatus.from(state, android.os.SystemClock.elapsedRealtime())
        val shownSpeed = status.displaySpeed
        val outsideStr = status.outsideTempC?.let { "%.1f °C".format(it) }
        // The selector rests in P when no gear frame has arrived yet.
        val gearTxtShort = status.gearLabel ?: "P"
        val factoryClimate = status.climate?.takeIf { it.hasVerifiedReading() }
        val climate = ClimateComposer.compose(
            ClimateCanInput(
                status.climateDirCode, status.climatePassengerDirCode, status.climateAutoCan1,
                status.frontDefrost, status.climateZoneSplit, status.climateTempDriverC,
                status.climateTempPassengerC, status.climateFanAutoCan1, status.climateFanLevelCan1
            ),
            factoryClimate
        )
        // Event-driven CAN goes quiet while parked, so last known values stay
        // visible with a stale marker instead of blinking out after 2.5s.
        val shownRpm = status.displayRpm
        val hasTelemetry = shownSpeed != null || shownRpm != null || status.coolantTempC != null || status.oilTempC != null || status.gearboxTempC != null ||
            status.outsideTempC != null || status.batteryVoltage != null || status.fuelPercent != null || status.rangeKm != null
        val hasAnyCarData = status.hasCarReadings || hasTelemetry

        // Zone 3 (50/25/25): show clean empty state when no real telemetry exists; zero fake "--" clutter.
        v.zone3GearContainer.visibility = View.GONE
        v.tvZone3Gear.text = gearTxtShort
        v.zone3TelemetryContainer.visibility = View.GONE
        motion.toggleNative(v.tvZone3EmptyStatus, !hasAnyCarData, motionMode(), 150L)
        // Grey only after the 2-minute hold expires: a stable idle reading stays
        // white, a value unconfirmed for minutes dims without disappearing.
        v.tvZone3Speed.text = shownSpeed?.toString() ?: "—"
        v.tvZone3Speed.alpha = if (status.speedMuted) 0.55f else 1f
        v.tvZone3Rpm.text = shownRpm?.toString() ?: "—"
        v.tvZone3Rpm.alpha = if (status.rpmMuted) 0.55f else 1f
        fun configurePair(left: TextView, right: TextView, leftPresent: Boolean, rightPresent: Boolean, animateCells: Boolean = false) {
            val leftCell = left.parent as View
            val rightCell = right.parent as View
            val row = leftCell.parent as LinearLayout
            val mode = if (animateCells && v.zone3TelemetryContainer.isShown) motionMode() else MotionMode.OFF
            val changed = (leftCell.visibility == View.VISIBLE) != leftPresent || (rightCell.visibility == View.VISIBLE) != rightPresent
            val before = if (changed) listOf(leftCell, rightCell).associateWith(motion.layoutMotion::bounds) else emptyMap()
            leftCell.visibility = if (leftPresent) View.VISIBLE else View.GONE
            rightCell.visibility = if (rightPresent) View.VISIBLE else View.GONE
            row.getChildAt(1).visibility = if (leftPresent && rightPresent) View.VISIBLE else View.GONE
            row.visibility = if (leftPresent || rightPresent) View.VISIBLE else View.GONE
            if (changed) for (cell in listOf(leftCell, rightCell)) {
                if (cell.visibility == View.VISIBLE) motion.layoutMotion.move(cell, before[cell], mode, 160L, resize = false)
                else motion.layoutMotion.cancel(cell)
            }
        }
        val temps = com.c207.drive.ui.TemperatureStripFormatter.values(
            status.coolantTempC, status.oilTempC, status.gearboxTempC, status.outsideTempC
        )
        val fuelText = fuelLabel(showFuelLiters, status.fuelLiters?.toFloat(), status.fuelPercent?.toFloat()).ifEmpty { null }
        val power = listOfNotNull(status.batteryVoltage?.let { "%.1f?".format(it) }, fuelText, status.rangeKm?.let { RangeFormatter.label(it, status.rangeKmIsEstimate) })
        v.tvZone3Temps.text = temps.joinToString("  /  ")
        v.tvZone3Temps.alpha = if (status.outsideMuted && status.coolantTempC == null && status.oilTempC == null) 0.55f else 1f
        v.tvZone3Power.text = power.joinToString("  /  ")
        ((v.tvZone3Temps.parent as LinearLayout).getChildAt(0) as TextView).text =
            com.c207.drive.ui.TemperatureStripFormatter.header(
                status.coolantTempC, status.oilTempC, status.gearboxTempC, status.outsideTempC
            )
        ((v.tvZone3Power.parent as LinearLayout).getChildAt(0) as TextView).text = listOfNotNull(
            "АКБ".takeIf { status.batteryVoltage != null },
            (if (showFuelLiters) "??? (?)" else "???").takeIf { status.fuelPercent != null || status.fuelLiters != null },
            "ЗАПАС".takeIf { status.rangeKm != null }
        ).joinToString(" / ")
        configurePair(v.tvZone3Speed, v.tvZone3Rpm, shownSpeed != null, shownRpm != null)
        configurePair(v.tvZone3Temps, v.tvZone3Power, temps.isNotEmpty(), power.isNotEmpty(), animateCells = true)
        val telemetryLayout = v.zone3TelemetryContainer as LinearLayout
        if (telemetryLayout.childCount == 3) {
            telemetryLayout.getChildAt(1).visibility = if (
                telemetryLayout.getChildAt(0).visibility == View.VISIBLE && telemetryLayout.getChildAt(2).visibility == View.VISIBLE
            ) View.VISIBLE else View.GONE
        }
        // Climate strip slides in/out instead of popping in a single frame.
        motion.animateVisibility(
            v.zone3ClimateContainer,
            climate.available,
            motionMode()
        )
        if (climate.available) {
            updateClimateText(v.tvZone3ClimL, ClimateComposer.tempLabel(climate.driverTemp))
            updateClimateText(v.tvZone3ClimR, ClimateComposer.tempLabel(climate.passengerTemp))
            v.tvZone3ClimStatus.text = listOfNotNull(
                ClimateComposer.airflowLabel(climate),
                ClimateComposer.modeFlags(climate).joinToString(" · ").takeIf { it.isNotEmpty() }
            ).joinToString(" · ").ifEmpty { climate.fanLevel?.let { "ВЕНТ. $it" } ?: "" }
            v.pbZone3ClimFan.progress = (climate.fanLevel ?: 0).coerceIn(0, ClimateComposer.FAN_LEVEL_MAX)
        }
        // Compact sculpted semantic status pills (active bronze / warning amber / danger red).
        val statusSlots = VehicleStatusChips.build(status).map { it.label to it.level }
        val badges = statusSlots.joinToString("  ·  ") { it.first }
        v.tvZone3CanStatus.text = badges
        v.tvVehicleBadges.text = badges

        // Feed the new Mini Performance Cockpit + Context-Adaptive Home Widget
        run {
            v.miniCockpitWidget.motionMode = motionMode()
            val topAlert = when {
                status.driverDoorOpen == true -> "ВОД. ДВЕРЬ" to 3
                status.passengerDoorOpen == true -> "ПАСС. ДВЕРЬ" to 3
                status.trunkOpen == true -> "БАГАЖНИК" to 3
                status.hoodOpen == true -> "КАПОТ" to 3
                status.seatbeltAlert == true -> "РЕМЕНЬ" to 2
                status.passengerSeatbeltAlert == true -> "РЕМЕНЬ ПАСС." to 2
                status.holdActive == true -> "HOLD" to 2
                status.outsideTempC != null && status.outsideTempC <= 3f -> "РИСК ЛЬДА" to 2
                status.parkGear == true -> "РУЧНИК" to 1
                else -> null
            }
            v.miniCockpitWidget.updateState(
                com.c207.drive.ui.MiniCockpitWidgetView.State(
                    speedKmh = shownSpeed,
                    rpm = shownRpm,
                    gear = status.gearLabel ?: "—",
                    coolantC = status.coolantTempC,
                    outsideTempC = status.outsideTempC,
                    batteryV = status.batteryVoltage,
                    fuelPct = status.fuelPercent,
                    fuelLiters = status.fuelLiters,
                    showFuelLiters = showFuelLiters,
                    rangeKm = status.rangeKm,
                    isParked = status.gearLabel == "P",
                    isFrost = status.outsideTempC != null && status.outsideTempC <= 3f,
                    alertText = topAlert?.first,
                    alertLevel = topAlert?.second ?: 0,
                    rangeEstimated = status.rangeKmIsEstimate
                )
            )
        }
        run {
            val odoStr = status.odometerKm?.let { "%,.0f км".format(java.util.Locale.US, it).replace(',', ' ') }
            val current = boardJournalCurrentTripProvider()
            val tripStr = current?.distanceKm?.let { "%.1f км".format(java.util.Locale.US, it) }
            val l100Str = current?.avgL100?.let { "~%.1f л/100".format(java.util.Locale.US, it) }
            val parts = listOfNotNull(odoStr, tripStr?.let { "Поездка $it" }, l100Str)
            v.tvZone3TripFooter.text = if (parts.isNotEmpty()) "${parts.joinToString("  ·  ")}   ▸" else "БОРТЖУРНАЛ   ▸"
        }
        val heroStatusSlots = statusSlots.filterNot { it.first.startsWith("Руль ") || it.first.startsWith("Газ ") }
        val pillKey = heroStatusSlots.joinToString("|") { "${it.first}:${it.second}" }
        if (pillKey != lastVehiclePillKey) {
            lastVehiclePillKey = pillKey
            v.vehiclePillRow.removeAllViews()
            for ((idx, slot) in heroStatusSlots.withIndex()) {
                val (label, level) = slot
                val (bgRes, textColor) = when (level) {
                    3 -> R.drawable.bg_ecoupe_status_danger to v.vehiclePillRow.context.getColor(R.color.ecoupe_status_danger)
                    2 -> R.drawable.bg_ecoupe_status_warning to v.vehiclePillRow.context.getColor(R.color.ecoupe_status_warning)
                    else -> R.drawable.bg_ecoupe_status_active to v.vehiclePillRow.context.getColor(R.color.ecoupe_accent_primary)
                }
                val chip = TextView(v.vehiclePillRow.context).apply {
                    text = label
                    gravity = android.view.Gravity.CENTER
                    maxLines = 1
                    setTextColor(textColor)
                    setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, 20f)
                    fontFeatureSettings = "tnum"
                    includeFontPadding = false
                    letterSpacing = 0.02f
                    setPadding(22, 10, 22, 10)
                    setBackgroundResource(bgRes)
                }
                val lp = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { if (idx > 0) marginStart = 12 }
                v.vehiclePillRow.addView(chip, lp)
            }
        }
        lastRenderedStatus = status
        renderBlinkerInternal(timeProvider())
        v.carTelemetryOverlay.update(status)

        val metricMode = if (v.vehicleCenterPanel.isShown) motionMode() else MotionMode.OFF
        motion.toggleNative(v.carTelemetryOverlay, status.steeringAngleDeg != null, metricMode, 180L)
        v.tvOutsideUnderTitle.text = "За бортом ${outsideStr ?: "—"}"
        v.tvOutsideUnderTitle.alpha = if (status.outsideMuted) 0.55f else 1f

        val odoText = status.odometerKm?.let { km ->
            val whole = kotlin.math.round(km).toLong()
            "%,d км".format(java.util.Locale.US, whole).replace(',', ' ')
        }
        val tripParts = listOfNotNull(
            odoText,
            status.tripDistanceKm?.takeIf { it >= 0.1f }?.let { "поездка %.1f км".format(java.util.Locale.US, it) },
            status.avgConsumptionL100?.let { "%.1f л/100".format(java.util.Locale.US, it) }
        )
        when {
            !hasAnyCarData -> {
                v.tvVehicleStatus.text = "Нет данных автомобиля"
                motion.toggleNative(v.tvVehicleStatus, true, metricMode, 150L)
            }
            tripParts.isNotEmpty() -> {
                v.tvVehicleStatus.text = tripParts.joinToString("  ·  ")
                motion.toggleNative(v.tvVehicleStatus, true, metricMode, 150L)
            }
            else -> {
                motion.toggleNative(v.tvVehicleStatus, false, metricMode, 150L)
            }
        }
        motion.toggleNative(v.vehicleCenterPanel.findViewById(R.id.vehicleClimate), climate.available, metricMode, 180L)
        if (climate.available) {
            updateClimateText(v.tvClimateTempLeft, ClimateComposer.tempLabel(climate.driverTemp))
            updateClimateText(v.tvClimateTempRight, ClimateComposer.tempLabel(climate.passengerTemp))
            v.tvClimateModes.text = if (climate.powerOn == false) "Климат выключен" else listOfNotNull(
                "AUTO".takeIf { climate.autoOn == true },
                "A/C".takeIf { climate.acOn == true },
                "ECO".takeIf { climate.ecoOn == true },
                when (climate.zoneMode) {
                    ZoneMode.ZONE -> "ZONE"
                    ZoneMode.DUAL -> "DUAL"
                    ZoneMode.SYNC -> "SYNC"
                    else -> null
                },
                "Рециркуляция".takeIf { climate.recircOn == true }
            ).joinToString("  ·  ")
            val airflow = ClimateComposer.airflowLabel(climate)
            v.tvClimateStatus.text = listOfNotNull(
                airflow,
                "MAX".takeIf { climate.maxDefrost },
                "Обогрев".takeIf { climate.rearDefrost == true },
                ("Вент. ${factoryClimate?.fanLevel} / ${factoryClimate?.rightFanLevel}").takeIf { climate.fanSidesDiffer }
            ).joinToString(" · ")
            v.pbClimateFan.visibility = if (climate.fanLevel != null && climate.powerOn != false) View.VISIBLE else View.GONE
            v.pbClimateFan.progress = (climate.fanLevel ?: 0).coerceIn(0, ClimateComposer.FAN_LEVEL_MAX)
        }

        v.sportCockpitGauge.updateMetrics(
            speed = status.speed ?: shownSpeed?.takeIf { it == 0 && !status.speedFromGps },
            rpm = shownRpm, gear = status.gearLabel,
            speedStale = status.speedMuted, rpmStale = status.rpmMuted,
            gas = status.gasPedalPercent, coolant = status.coolantTempC,
            voltage = status.batteryVoltage, fuel = status.fuelPercent,
            range = status.rangeKm, rangeEstimated = status.rangeKmIsEstimate
        )
        v.tvNightDriveSpeed.text = if (status.speedStale) "— км/ч" else status.speed?.let { "$it км/ч" } ?: "— км/ч"
        if (settings.clockShowsSpeed) onClockSpeedRefresh()
    }

    companion object {
        fun blinkerVisible(isOn: Boolean, phaseOn: Boolean): Boolean = isOn && phaseOn

        fun fuelLabel(showLiters: Boolean, liters: Float?, percent: Float?): String {
            val pct = percent?.let { val i = it.toInt(); if (it == i.toFloat()) "$i%" else "$it%" }
            val lit = liters?.let { val i = it.toInt(); if (it == i.toFloat()) "${i}?" else "${it}?" }
            return if (showLiters) {
                lit ?: pct ?: ""
            } else {
                pct ?: lit ?: ""
            }
        }
    }
}
