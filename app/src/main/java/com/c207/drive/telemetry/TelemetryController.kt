package com.c207.drive.telemetry

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.c207.drive.core.model.VehicleState
import com.c207.drive.settings.SpeedSource
import com.c207.drive.vehicle.CanReading
import com.c207.drive.vehicle.VehicleStateRepository
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

class TelemetryController(
    private val context: Context,
    speedSource: SpeedSource,
    private val onVehicleStateChanged: (VehicleState) -> Unit = {},
    private val boardJournalService: com.c207.drive.journal.BoardJournalService? = null,
    private val vehicleStateStore: com.c207.drive.vehicle.domain.VehicleStateStore? = null,
    private val clockMs: () -> Long = { SystemClock.elapsedRealtime() },
) {
    private val locationManager = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
    private val mainHandler = Handler(Looper.getMainLooper())
    private val ioExecutor = Executors.newSingleThreadExecutor()
    private val vehicleRepo = VehicleStateRepository(
        speedSource = speedSource,
        lockLatch = com.c207.drive.vehicle.CentralLockLatch(
            com.c207.drive.vehicle.SharedPrefsLockLatchStore(context)
        ),
        bootCount = android.provider.Settings.Global.getInt(
            context.contentResolver,
            android.provider.Settings.Global.BOOT_COUNT,
            -1
        ),
        clockMs = clockMs,
        externalStore = vehicleStateStore,
    )
    private val tripCache = com.c207.drive.vehicle.VehicleTripCache(context)
    private val tripFuelTracker = com.c207.drive.vehicle.TripFuelTracker(context)
    private var lastObservedFuelLiters: Int? = null
    private val fuelFreshness = com.c207.drive.vehicle.SourceFreshness(FUEL_FRESH_MS)
    private var tripSavePending = false
    private val saveTripSnapshot = Runnable {
        tripSavePending = false
        val status = com.c207.drive.vehicle.VehicleStatus.from(vehicleRepo.currentState(), SystemClock.elapsedRealtime())
        tripCache.save(status)
    }

    private var started = false
    private var lastWeatherFetchMs = 0L
    private var publishedState: VehicleState? = null
    private val expireReadings = Runnable { emitState(force = true) }
    private val fuelExpiryRunnable: Runnable = object : Runnable {
        override fun run() {
            val now = clockMs()
            val before = visibleRange()
            syncTripFuelStats(now)
            val stillFresh = fuelFreshness.isFresh(now)
            if (!stillFresh || visibleRange() != before) emitState()
            if (stillFresh) mainHandler.postDelayed(this, 1_000L)
        }
    }
    private var suspended = false

    private val gpsListener = LocationListener { loc: Location ->
        if (suspended) return@LocationListener
        // P0 fix: if Location.hasSpeed() is false, speed is unknown (null), never 0.
        // In urban canyons ignore coarse GPS fixes (>50m accuracy) so they don't overwrite speed with bogus 0.
        val accurate = !loc.hasAccuracy() || loc.accuracy <= 50f
        val speed = if (loc.hasSpeed() && accurate) (loc.speed * 3.6f).toInt().coerceAtLeast(0) else null
        vehicleRepo.onGpsSpeed(speed)
        if (SystemClock.elapsedRealtimeNanos() - loc.elapsedRealtimeNanos in 0L..5_000_000_000L) boardJournalService?.onGpsFix(
            lat = loc.latitude,
            lon = loc.longitude,
            altM = if (loc.hasAltitude() && loc.hasVerticalAccuracy() && loc.verticalAccuracyMeters <= 10f) loc.altitude else null,
            speedKmh = if (loc.hasSpeed() && accurate) loc.speed * 3.6f else null,
            accuracyM = if (loc.hasAccuracy()) loc.accuracy else null
        )
        maybeFetchWeather(loc.latitude, loc.longitude)
        emitState()
    }

    fun start(accSleeping: Boolean = false) {
        started = true
        suspended = accSleeping
        if (suspended) tripCache.clear() else tripCache.restore(vehicleRepo)
        val hasFine = context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (hasFine) {
            runCatching {
                locationManager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 1f, gpsListener, Looper.getMainLooper())
                locationManager.getLastKnownLocation(LocationManager.GPS_PROVIDER)?.let {
                    maybeFetchWeather(it.latitude, it.longitude)
                }
            }
        }
        emitState()
    }

    fun stop() {
        tripFuelTracker.flush()
        if (started && !suspended && tripSavePending) saveTripSnapshot.run()
        started = false
        mainHandler.removeCallbacks(fuelExpiryRunnable)
        mainHandler.removeCallbacksAndMessages(null)
        ioExecutor.shutdownNow()
        runCatching { locationManager.removeUpdates(gpsListener) }
    }

    fun updateSpeedSource(source: SpeedSource) {
        vehicleRepo.updateSpeedSource(source)
        emitState()
    }

    fun updateWindowSmartLogic(enabled: Boolean) {
        vehicleRepo.updateWindowSmartLogic(enabled)
    }

    fun setAccSleeping(sleeping: Boolean) {
        suspended = sleeping
        if (sleeping) {
            lastObservedFuelLiters = null
            fuelFreshness.reset()
            tripFuelTracker.flush()
            mainHandler.removeCallbacks(fuelExpiryRunnable)
            mainHandler.removeCallbacks(saveTripSnapshot)
            tripSavePending = false
            tripCache.clear()
            vehicleRepo.resetVehicleReadings()
            emitState()
        }
    }

    fun updateCanState(reading: CanReading) {
        if (suspended) return
        vehicleRepo.onCanReading(reading)
        emitState()
    }

    fun onCamera360Changed(active: Boolean) {
        vehicleRepo.onCamera360Changed(active)
        emitState()
    }

    fun onCoolantTemp(tempC: Int) {
        if (suspended) return
        vehicleRepo.onCoolantTemp(tempC)
        emitState()
    }

    fun onOutsideTemp(tempC: Float) {
        if (suspended) return
        vehicleRepo.onOutsideTemp(tempC)
        emitState()
    }

    fun onBatteryVoltage(volts: Float) {
        if (suspended) return
        vehicleRepo.onBatteryVoltage(volts)
        emitState()
    }

    fun onGearLabel(gear: String?) {
        if (suspended) return
        vehicleRepo.onGearLabel(gear)
        emitState()
    }

    fun onParkBrake(engaged: Boolean) {
        if (suspended) return
        vehicleRepo.onParkBrake(engaged)
        emitState()
    }

    fun onClimate(climate: com.c207.drive.vehicle.ClimateState) {
        if (suspended) return
        vehicleRepo.onClimate(climate)
        boardJournalService?.onClimateChanged(climate.acOn == true)
        emitState()
    }

    fun onCanSpeed(kmh: Int) {
        if (suspended) return
        vehicleRepo.onCanSpeed(kmh)
        emitState()
    }

    fun onCanRpm(rpm: Int) {
        if (suspended) return
        vehicleRepo.onCanRpm(rpm)
        emitState()
    }

    fun onRawCanFrame(canId: Int, data: ByteArray?, bus: Int = 1) {
        if (suspended) return
        val reading = com.c207.drive.vehicle.RawCanC207Decoder.decode(canId, data) ?: return
        vehicleRepo.onDecodedCanFrame(canId, reading, bus)
        if (reading is com.c207.drive.vehicle.RawCanC207Decoder.Reading.Fuel) {
            fuelFreshness.mark(clockMs())
            reading.liters?.let { lastObservedFuelLiters = it }
        }
        if (reading is com.c207.drive.vehicle.RawCanC207Decoder.Reading.OutsideTemp ||
            reading is com.c207.drive.vehicle.RawCanC207Decoder.Reading.Fuel
        ) {
            syncTripFuelStats()
        }
        emitState()
    }

    /**
     * Handles per-batch CAN observations, including steady repeated values.
     * Returns true only when a DriverControls observation moves turn-signal
     * freshness from stale to fresh.
     */
    fun onRawCanObserved(frames: Map<Int, com.c207.drive.vehicle.RawCanC207Decoder.Reading>, nowMs: Long): Boolean {
        if (suspended) return false
        // The coalescer only delivers changed values. A steady 60 km/h is still a new sample.
        var sampled = false
        frames.forEach { (id, reading) ->
            if (reading is com.c207.drive.vehicle.RawCanC207Decoder.Reading.WheelSpeeds ||
                reading is com.c207.drive.vehicle.RawCanC207Decoder.Reading.Engine) {
                vehicleRepo.onDecodedCanFrame(id, reading)
                sampled = true
            }
        }
        var turnSignalFreshEdge = false
        if (frames.values.any { it is com.c207.drive.vehicle.RawCanC207Decoder.Reading.DriverControls }) {
            val wasFresh = vehicleRepo.isTurnSignalSourceFresh(nowMs)
            vehicleRepo.noteDriverControlsObserved(nowMs)
            turnSignalFreshEdge = !wasFresh && vehicleRepo.isTurnSignalSourceFresh(nowMs)
        }
        val fuelReadings = frames.values.filterIsInstance<com.c207.drive.vehicle.RawCanC207Decoder.Reading.Fuel>()
        if (fuelReadings.isNotEmpty()) {
            fuelFreshness.mark(nowMs)
            fuelReadings.forEach { fuel -> fuel.liters?.let { lastObservedFuelLiters = it } }
            mainHandler.removeCallbacks(fuelExpiryRunnable)
            mainHandler.postDelayed(fuelExpiryRunnable, FUEL_FRESH_MS + 250L)
            val before = visibleRange()
            syncTripFuelStats(nowMs)
            if (visibleRange() != before) emitState()
        }
        if (sampled || turnSignalFreshEdge) emitState(force = turnSignalFreshEdge)
        return turnSignalFreshEdge
    }

    fun isTurnSignalSourceFresh(nowMs: Long): Boolean = vehicleRepo.isTurnSignalSourceFresh(nowMs)

    fun onRawCanBatch(frames: Map<Int, com.c207.drive.vehicle.RawCanC207Decoder.Reading>) {
        if (suspended) return
        var tripRelevant = false
        frames.forEach { (id, reading) ->
            vehicleRepo.onDecodedCanFrame(id, reading, bus = 1)
            if (reading is com.c207.drive.vehicle.RawCanC207Decoder.Reading.Fuel) {
                fuelFreshness.mark(clockMs())
                if (reading.liters != null) {
                    lastObservedFuelLiters = reading.liters
                    tripRelevant = true
                }
            } else if (reading is com.c207.drive.vehicle.RawCanC207Decoder.Reading.OutsideTemp) {
                tripRelevant = true
            }
        }
        if (tripRelevant) syncTripFuelStats()
        emitState()
    }

    private fun visibleRange(): Pair<Int?, Float?> {
        val state = vehicleRepo.currentState()
        return state.rangeKm.value.takeIf { state.rangeKm.isUsable() } to
            state.rangeBasisL100.value.takeIf { state.rangeBasisL100.isUsable() }
    }

    private fun syncTripFuelStats(nowMs: Long = clockMs()) {
        val odo = vehicleRepo.currentState().odometerKm.value
        val freshFuel = lastObservedFuelLiters?.takeIf { fuelFreshness.isFresh(nowMs) }
        val learnedL100 = boardJournalService?.currentSnapshot()?.learnedL100
        val snap = tripFuelTracker.update(odo, freshFuel, learnedL100)
        vehicleRepo.onTripFuelMetrics(
            tripDistanceKm = snap.tripDistanceKm,
            avgL100 = snap.avgLitersPer100Km,
            estimatedRangeKm = snap.estimatedRangeKm,
            rangeBasisL100 = snap.rangeBasisL100
        )
    }

    fun currentVehicleState(): VehicleState = vehicleRepo.currentState()

    private fun emitState(force: Boolean = false) {
        if (!started) return
        val state = vehicleRepo.currentState()
        if (force || state != publishedState) {
            val previous = publishedState
            if (!suspended) {
                if (state.rpm.isUsable() && (state.rpm.value ?: 0) > 150 && previous?.rpm?.isUsable() == true && (previous.rpm.value ?: 0) <= 150) {
                    tripFuelTracker.startNewTrip()
                }
                val contours = listOf(
                    Triple("driver_door", previous?.doorDriver, state.doorDriver),
                    Triple("passenger_door", previous?.doorPassenger, state.doorPassenger),
                    Triple("hood", previous?.hood, state.hood),
                    Triple("trunk", previous?.trunk, state.trunk)
                )
                contours.forEach { (name, old, signal) ->
                    if (signal.isUsable() && (! (old?.isUsable() ?: false) || old?.value != signal.value)) {
                        signal.value?.let { boardJournalService?.onContourChanged(name, it) }
                    }
                }
                val ac = state.climate.value?.acOn
                if (state.climate.isUsable() && ac != null && previous?.climate?.value?.acOn != ac) {
                    boardJournalService?.onClimateChanged(ac)
                }
            }
            publishedState = state
            onVehicleStateChanged(state)
            if (!suspended && !tripSavePending) {
                tripSavePending = true
                mainHandler.postDelayed(saveTripSnapshot, 5000L)
            }
        }
        mainHandler.removeCallbacks(expireReadings)
        vehicleRepo.nextExpiryElapsedMs()?.let { expiry ->
            mainHandler.postDelayed(expireReadings, (expiry - SystemClock.elapsedRealtime()).coerceAtLeast(1))
        }
    }

    private fun maybeFetchWeather(lat: Double, lon: Double) {
        val now = System.currentTimeMillis()
        if (now - lastWeatherFetchMs < 45 * 60 * 1000L) return
        lastWeatherFetchMs = now
        ioExecutor.execute {
            runCatching {
                val url = URL("https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon&current_weather=true")
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    connectTimeout = 5000
                    readTimeout = 5000
                }
                val body = conn.inputStream.bufferedReader().readText()
                val match = Regex("\"temperature\"\\s*:\\s*(-?\\d+(?:\\.\\d+)?)").find(body)
                val temp = match?.groupValues?.get(1)?.toDoubleOrNull()?.toInt()
                if (temp != null) {
                    mainHandler.post {
                        if (!started || suspended) return@post
                        val label = "${temp}°C"
                        vehicleRepo.onWeatherUpdated(temp, label)
                        emitState()
                    }
                }
            }
        }
    }

    companion object {
        const val FUEL_FRESH_MS = 30_000L
    }
}
