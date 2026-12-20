package com.c207.drive.journal

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.c207.drive.vehicle.RawCanC207Decoder
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs

/**
 * Single-threaded background coordinator for the entire C207 Board Journal.
 *
 * Guarantees:
 * - Zero SQLite or file I/O on the UI thread.
 * - Zero raw 100 Hz writes to eMMC (periodic 60 s checkpoint + event-based inserts).
 * - Toggles `highRateWheelEnabled` only while a `0–100` run is `ARMED` or `RUNNING`.
 */
class BoardJournalService(
    private val context: Context,
    private val onHighFreqWheelChanged: (Boolean) -> Unit = {}
) {
    private val db = BoardJournalDb(context)
    private val executor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "C207-Journal").apply { isDaemon = true }
    }
    private val main = Handler(Looper.getMainLooper())
    private val initialized = AtomicBoolean(false)

    private fun submit(block: () -> Unit) {
        if (executor.isShutdown) return
        try {
            executor.execute(block)
        } catch (_: java.util.concurrent.RejectedExecutionException) {
            // Activity is shutting down; ignore late callbacks cleanly.
        }
    }

    private val tripAggregator = TripAggregator()
    private val smartJourney = SmartJourneyTracker()
    private val refuelDetector = RefuelDetector()
    private val batteryThermal = BatteryAndThermalTracker()
    private val wheelDiagnostics = WheelDiagnosticsEngine()
    private val accelEngine = AccelerationTimerEngine()

    private val listeners = ArrayList<(JournalSummarySnapshot) -> Unit>()
    @Volatile private var lastSnapshot = JournalSummarySnapshot()
    @Volatile private var highFreqActive = false

    // Latest live inputs
    private var odometerKm: Float? = null
    private var fuelLiters: Int? = null
    private var outsideTempC: Float? = null
    private var coolantC: Int? = null
    private var batteryV: Float? = null
    private var rpm: Int? = null
    private var speedKmh: Float? = null
    private var gasPct: Int? = null
    private var steeringDeg: Float? = null
    private var ignition: String? = null
    private var acOn: Boolean = false
    private var lowBeamOn: Boolean = false
    private var highBeamOn: Boolean = false
    private var fogOn: Boolean = false
    private var flKmh: Float = 0f; private var frKmh: Float = 0f
    private var rlKmh: Float = 0f; private var rrKmh: Float = 0f
    private var gpsLat: Double? = null; private var gpsLon: Double? = null
    private var gpsAltM: Double? = null; private var gpsSpeedKmh: Float? = null
    private var gpsAccM: Float? = null

    // Accumulated counters persisted in kv_state
    private var engineHours: Double = 0.0
    private var lowBeamHours: Double = 0.0
    private var highBeamHours: Double = 0.0
    private var fogHours: Double = 0.0
    private var lastSampleMs: Long = 0L
    private var lastCheckpointMs: Long = 0L
    private var lastSnapshotPushMs: Long = 0L
    private var idleSinceMs: Long = 0L
    private var idleAlertLogged = false
    private var coolantAlertLogged = false
    private var lightsAlertLogged = false
    private var lastContours = HashMap<String, Boolean>()

    fun start() {
        executor.execute {
            if (!initialized.compareAndSet(false, true)) return@execute
            engineHours = db.getKv("engine_hours")?.toDoubleOrNull() ?: 0.0
            lowBeamHours = db.getKv("low_beam_hours")?.toDoubleOrNull() ?: 0.0
            highBeamHours = db.getKv("high_beam_hours")?.toDoubleOrNull() ?: 0.0
            fogHours = db.getKv("fog_hours")?.toDoubleOrNull() ?: 0.0
            smartJourney.restore(db.getKv("smart_journey_v1"))
            refuelDetector.seed(db.queryRefuels(1).firstOrNull())
            wheelDiagnostics.loadBaseline(db.queryLatestWheelCalibration())
            accelEngine.setPersonalBest(db.bestAccelRunMs("0_100"))
            db.queryLatestContours().forEach { (k, v) -> lastContours[k] = v.isOpen }
            refreshSnapshotLocked(force = true)
        }
    }

    fun shutdown() {
        executor.execute {
            persistCountersLocked()
            flushActiveTripLocked(System.currentTimeMillis())
        }
        executor.shutdown()
    }

    fun addListener(listener: (JournalSummarySnapshot) -> Unit) {
        synchronized(listeners) { listeners.add(listener) }
        main.post { listener(lastSnapshot) }
    }

    fun removeListener(listener: (JournalSummarySnapshot) -> Unit) {
        synchronized(listeners) { listeners.remove(listener) }
    }

    fun currentSnapshot(): JournalSummarySnapshot = lastSnapshot

    fun onAccSleeping(sleeping: Boolean) {
        if (!sleeping) return
        executor.execute {
            val now = System.currentTimeMillis()
            persistCountersLocked()
            flushActiveTripLocked(now)
            if (accelEngine.isHighFreqRequired()) {
                accelEngine.cancel()
                updateHighFreq(false)
            }
            refreshSnapshotLocked(force = true)
        }
    }

    fun onGpsFix(lat: Double, lon: Double, altM: Double?, speedKmh: Float?, accuracyM: Float?) {
        submit {
            gpsLat = lat
            gpsLon = lon
            gpsAltM = altM
            gpsSpeedKmh = speedKmh
            gpsAccM = accuracyM
        }
    }

    fun onClimateChanged(isAcOn: Boolean) {
        executor.execute { acOn = isAcOn }
    }

    fun onContourChanged(contour: String, isOpen: Boolean) {
        executor.execute {
            val prev = lastContours[contour]
            if (prev == isOpen) return@execute
            lastContours[contour] = isOpen
            val now = System.currentTimeMillis()
            db.insertContourEvent(ContourEvent(timestampMs = now, odometerKm = odometerKm, contour = contour, isOpen = isOpen))
            if (isOpen && ignition == "OFF") {
                db.insertEntry(
                    JournalEntry(
                        timestampMs = now, odometerKm = odometerKm,
                        category = "anomaly", code = "OPEN_CONTOUR_PARK",
                        title = "Открыт контур на стоянке: $contour"
                    )
                )
            }
            refreshSnapshotLocked(force = true)
        }
    }

    fun onRawCanBatch(frames: Map<Int, RawCanC207Decoder.Reading>) {
        if (frames.isEmpty()) return
        val now = System.currentTimeMillis()
        submit {
            var wheelUpdated = false
            frames.values.forEach { r ->
                when (r) {
                    is RawCanC207Decoder.Reading.Ignition -> ignition = r.state.name
                    is RawCanC207Decoder.Reading.OutsideTemp -> {
                        outsideTempC = r.tempC
                        r.odometerKm?.let { odometerKm = it }
                    }
                    is RawCanC207Decoder.Reading.Fuel -> {
                        r.liters?.let { fuelLiters = it }
                    }
                    is RawCanC207Decoder.Reading.BatteryVoltage -> batteryV = r.volts
                    is RawCanC207Decoder.Reading.Engine -> {
                        rpm = r.rpm
                        coolantC = r.coolantTempC
                        gasPct = ((r.gasPedalRaw * 100f) / 255f).toInt().coerceIn(0, 100)
                    }
                    is RawCanC207Decoder.Reading.Steering -> steeringDeg = r.angleDeg
                    is RawCanC207Decoder.Reading.Lights -> {
                        lowBeamOn = r.mainLightsOn
                        fogOn = r.frontFogOn || r.rearFogOn
                    }
                    is RawCanC207Decoder.Reading.HighBeamAndPark -> highBeamOn = r.highBeam
                    is RawCanC207Decoder.Reading.PassengerDoor -> {
                        val prev = lastContours["passenger_door"]
                        if (prev != r.open) {
                            lastContours["passenger_door"] = r.open
                            db.insertContourEvent(ContourEvent(timestampMs = now, odometerKm = odometerKm, contour = "passenger_door", isOpen = r.open))
                        }
                    }
                    is RawCanC207Decoder.Reading.WheelSpeeds -> {
                        flKmh = r.frontLeftKmh; frKmh = r.frontRightKmh
                        rlKmh = r.rearLeftKmh; rrKmh = r.rearRightKmh
                        speedKmh = (flKmh + frKmh + rlKmh + rrKmh) / 4f
                        wheelUpdated = true
                    }
                    else -> Unit
                }
            }
            processSampleLocked(now, wheelUpdated)
        }
    }

    /** High-frequency `0x203` wheel speed hook (only active while `0–100` is armed/running). */
    fun onHighRateWheelSpeeds(fl: Float, fr: Float, rl: Float, rr: Float, timestampMs: Long = System.currentTimeMillis()) {
        submit {
            flKmh = fl; frKmh = fr; rlKmh = rl; rrKmh = rr
            speedKmh = (fl + fr + rl + rr) / 4f
            val run = accelEngine.onSample(
                nowMs = timestampMs,
                flKmh = fl, frKmh = fr, rlKmh = rl, rrKmh = rr,
                rpm = rpm, gasPct = gasPct, outsideTempC = outsideTempC,
                coolantC = coolantC, fuelL = fuelLiters, acOn = acOn, altM = gpsAltM
            )
            if (run != null) {
                db.insertAccelRun(run)
                updateHighFreq(accelEngine.isHighFreqRequired())
                refreshSnapshotLocked(force = true)
            } else if (timestampMs - lastSnapshotPushMs >= 120L) {
                pushLiveAccelOnlyLocked(timestampMs)
            }
        }
    }

    private fun processSampleLocked(now: Long, wheelUpdated: Boolean) {
        val dtSec = if (lastSampleMs > 0L) ((now - lastSampleMs) / 1000.0).coerceIn(0.0, 5.0) else 0.0
        lastSampleMs = now

        val engineRunning = (rpm ?: 0) > 150
        if (engineRunning) {
            engineHours += dtSec / 3600.0
            if (lowBeamOn) lowBeamHours += dtSec / 3600.0
            if (highBeamOn) highBeamHours += dtSec / 3600.0
            if (fogOn) fogHours += dtSec / 3600.0
        }

        // Anomaly: coolant overheat
        val cTemp = coolantC
        if (cTemp != null && cTemp >= 103 && !coolantAlertLogged) {
            coolantAlertLogged = true
            db.insertEntry(
                JournalEntry(
                    timestampMs = now, odometerKm = odometerKm,
                    category = "anomaly", code = "COOLANT_HIGH",
                    title = "Высокая температура ОЖ: $cTemp °C"
                )
            )
        } else if (cTemp != null && cTemp <= 96) {
            coolantAlertLogged = false
        }

        // Anomaly: long idle (>20 min)
        if (engineRunning && (speedKmh ?: 0f) < 1f) {
            if (idleSinceMs == 0L) idleSinceMs = now
            if (!idleAlertLogged && now - idleSinceMs >= 20 * 60_000L) {
                idleAlertLogged = true
                db.insertEntry(
                    JournalEntry(
                        timestampMs = now, odometerKm = odometerKm,
                        category = "anomaly", code = "LONG_IDLE",
                        title = "Долгий холостой ход (>20 мин)"
                    )
                )
            }
        } else {
            idleSinceMs = 0L; idleAlertLogged = false
        }

        // Anomaly: lights left on when ignition OFF
        if (ignition == "OFF" && (lowBeamOn || fogOn) && !lightsAlertLogged) {
            lightsAlertLogged = true
            db.insertEntry(
                JournalEntry(
                    timestampMs = now, odometerKm = odometerKm,
                    category = "anomaly", code = "LIGHTS_LEFT_ON",
                    title = "Свет оставлен включённым при OFF"
                )
            )
        } else if (ignition != "OFF" || (!lowBeamOn && !fogOn)) {
            lightsAlertLogged = false
        }

        val wheelSlipNow = wheelUpdated && wheelDiagnostics.detectWheelSlip(flKmh, frKmh, rlKmh, rrKmh, gasPct)
        if (wheelUpdated) {
            wheelDiagnostics.onSample(now, flKmh, frKmh, rlKmh, rrKmh, steeringDeg, gpsSpeedKmh, gpsAccM)
            if (!highFreqActive) {
                val run = accelEngine.onSample(
                    nowMs = now,
                    flKmh = flKmh, frKmh = frKmh, rlKmh = rlKmh, rrKmh = rrKmh,
                    rpm = rpm, gasPct = gasPct, outsideTempC = outsideTempC,
                    coolantC = coolantC, fuelL = fuelLiters, acOn = acOn, altM = gpsAltM
                )
                if (run != null) {
                    db.insertAccelRun(run)
                    updateHighFreq(accelEngine.isHighFreqRequired())
                }
            }
        }

        val bt = batteryThermal.onSample(
            nowMs = now, ignition = ignition, voltageV = batteryV,
            rpm = rpm, coolantC = coolantC, outsideTempC = outsideTempC,
            odometerKm = odometerKm, lowBeamOn = lowBeamOn, acOn = acOn
        )
        bt.crankEvent?.let { ev ->
            db.insertCrank(ev)
            if ((ev.minCrankVoltageV ?: 12f) < 9.5f) {
                db.insertEntry(
                    JournalEntry(
                        timestampMs = now, odometerKm = odometerKm,
                        category = "anomaly", code = "CRANK_LOW",
                        title = String.format(java.util.Locale.US, "Глубокая просадка АКБ при пуске: %.2f В", ev.minCrankVoltageV)
                    )
                )
            }
        }
        bt.parkingSession?.let { p ->
            db.insertParking(p)
            if ((p.drainMvPerHour ?: 0f) > 35f && (p.durationHours ?: 0f) > 6f) {
                db.insertEntry(
                    JournalEntry(
                        timestampMs = now, odometerKm = odometerKm,
                        category = "anomaly", code = "PARK_DRAIN",
                        title = String.format(java.util.Locale.US, "Повышенный саморазряд: %.0f мВ/ч", p.drainMvPerHour)
                    )
                )
            }
        }
        bt.warmupEvent?.let { db.insertWarmup(it) }

        val refuel = refuelDetector.onSample(now, odometerKm, fuelLiters)
        if (refuel != null) {
            db.insertRefuel(refuel)
            db.insertEntry(
                JournalEntry(
                    timestampMs = now, odometerKm = refuel.odometerKm,
                    category = "note", code = "REFUEL",
                    title = "Заправка +${refuel.litersAdded} л (${refuel.litersBefore} → ${refuel.litersAfter} л)"
                )
            )
        }

        smartJourney.onSample(
            nowMs = now, odometerKm = odometerKm, speedKmh = speedKmh,
            rpm = rpm, fuelLiters = fuelLiters
        )
        val finishedTrip = tripAggregator.onSample(
            nowMs = now, odometerKm = odometerKm, speedKmh = speedKmh,
            rpm = rpm, coolantC = coolantC, batteryV = batteryV,
            fuelLiters = fuelLiters, outsideTempC = outsideTempC,
            gasPct = gasPct, acOn = acOn, steeringAngleDeg = steeringDeg,
            wheelSlipNow = wheelSlipNow, lat = gpsLat, lon = gpsLon,
            altM = gpsAltM, gpsAccuracyM = gpsAccM
        )
        if (finishedTrip != null) saveTripWithClusterLocked(finishedTrip)

        if (now - lastCheckpointMs >= 60_000L) {
            lastCheckpointMs = now
            persistCountersLocked()
            odometerKm?.let { odo ->
                wheelDiagnostics.buildSample(now, odo, isCalibration = false)?.let {
                    db.insertWheelRatio(it)
                }
            }
            refreshSnapshotLocked(force = true)
        } else if (now - lastSnapshotPushMs >= 1000L) {
            refreshSnapshotLocked(force = false)
        }
    }

    // ---- User actions ----

    fun armAccelTimer() {
        executor.execute {
            accelEngine.arm(System.currentTimeMillis(), (flKmh + frKmh) / 2f)
            updateHighFreq(true)
            refreshSnapshotLocked(force = true)
        }
    }

    fun cancelAccelTimer() {
        executor.execute {
            accelEngine.cancel()
            updateHighFreq(false)
            refreshSnapshotLocked(force = true)
        }
    }

    fun calibrateTpms() {
        executor.execute {
            val now = System.currentTimeMillis()
            val odo = odometerKm ?: 0f
            val sample = wheelDiagnostics.buildSample(now, odo, isCalibration = true)
            if (sample != null) {
                db.insertWheelRatio(sample)
                wheelDiagnostics.resetAccumulators()
                db.insertEntry(
                    JournalEntry(timestampMs = now, odometerKm = odometerKm, category = "note", code = "TPMS_CAL", title = "Калибровка шин сохранена")
                )
            }
            refreshSnapshotLocked(force = true)
        }
    }

    fun updateRefuelPrice(refuelId: Long, pricePerLiter: Float) {
        executor.execute {
            val r = db.queryRefuels(50).firstOrNull { it.id == refuelId } ?: return@execute
            val total = if (pricePerLiter > 0f) pricePerLiter * r.litersAdded else null
            db.updateRefuelPrice(refuelId, pricePerLiter.takeIf { it > 0f }, total)
            refreshSnapshotLocked(force = true)
        }
    }

    fun markServiceDone(item: ServiceItem, cost: Float? = null) {
        executor.execute {
            val now = System.currentTimeMillis()
            val updated = item.copy(
                lastDateMs = now,
                lastOdoKm = odometerKm ?: item.lastOdoKm,
                lastEngineHours = engineHours.toFloat()
            )
            db.upsertServiceItem(updated)
            db.insertEntry(
                JournalEntry(
                    timestampMs = now, odometerKm = odometerKm,
                    category = "service", code = item.category.uppercase(),
                    title = "Выполнено: ${item.name}", cost = cost
                )
            )
            refreshSnapshotLocked(force = true)
        }
    }

    fun addNote(title: String, details: String? = null, cost: Float? = null) {
        if (title.isBlank()) return
        executor.execute {
            db.insertEntry(
                JournalEntry(
                    timestampMs = System.currentTimeMillis(),
                    odometerKm = odometerKm,
                    category = if (cost != null && cost > 0f) "cost" else "note",
                    title = title.trim(),
                    details = details?.trim()?.takeIf { it.isNotEmpty() },
                    cost = cost?.takeIf { it > 0f }
                )
            )
            refreshSnapshotLocked(force = true)
        }
    }

    fun exportDossier(format: JournalExporter.Format, onDone: (Result<File>) -> Unit) {
        executor.execute {
            val result = runCatching { JournalExporter.export(context, lastSnapshot, format) }
            main.post { onDone(result) }
        }
    }

    fun resetSmartJourney() {
        submit {
            smartJourney.reset()
            db.putKv("smart_journey_v1", smartJourney.serialize())
            refreshSnapshotLocked(force = true)
        }
    }

    fun requestRefresh() {
        executor.execute { refreshSnapshotLocked(force = true) }
    }

    private fun saveTripWithClusterLocked(trip: TripRecord) {
        val existing = db.queryClusters()
        val cluster = RouteClusterer.assignCluster(trip, existing)
        val cid = if (cluster != null) db.upsertCluster(cluster) else null
        db.upsertTrip(trip.copy(routeClusterId = cid))
    }

    private fun flushActiveTripLocked(now: Long) {
        tripAggregator.finish(now)?.let { saveTripWithClusterLocked(it) }
        batteryThermal.flushWarmup()?.let { db.insertWarmup(it) }
    }

    private fun persistCountersLocked() {
        db.putKv("engine_hours", engineHours.toString())
        db.putKv("low_beam_hours", lowBeamHours.toString())
        db.putKv("high_beam_hours", highBeamHours.toString())
        db.putKv("fog_hours", fogHours.toString())
        db.putKv("smart_journey_v1", smartJourney.serialize())
    }

    private fun updateHighFreq(enabled: Boolean) {
        if (highFreqActive == enabled) return
        highFreqActive = enabled
        main.post { onHighFreqWheelChanged(enabled) }
    }

    private fun pushLiveAccelOnlyLocked(now: Long) {
        lastSnapshotPushMs = now
        val snap = lastSnapshot.copy(accelLive = accelEngine.liveState(speedKmh ?: 0f, now))
        lastSnapshot = snap
        dispatchSnapshot(snap)
    }

    private fun refreshSnapshotLocked(force: Boolean) {
        val now = System.currentTimeMillis()
        if (!force && now - lastSnapshotPushMs < 1000L) return
        lastSnapshotPushMs = now

        val trips = db.queryTrips(50)
        val refuels = db.queryRefuels(50)
        val cranks = db.queryCranks(40)
        val parking = db.queryParking(30)
        val warmups = db.queryWarmups(30)
        val runs = db.queryAccelRuns(40)
        val services = db.queryServiceItems()
        val entries = db.queryEntries(60)
        val clusters = db.queryClusters()
        val contours = db.queryLatestContours()

        val totalDist = trips.sumOf { it.distanceKm.toDouble() }.toFloat()
        val totalRoadH = (trips.sumOf { it.durationSec.toLong() } / 3600.0).toFloat()
        val avgTrip = if (trips.isNotEmpty()) totalDist / trips.size else 0f
        val avgL = refuels.mapNotNull { it.tankL100 }.takeIf { it.isNotEmpty() }?.average()?.toFloat()
            ?: trips.mapNotNull { it.avgL100 }.takeIf { it.isNotEmpty() }?.average()?.toFloat()
        val priced = refuels.filter { it.totalCost != null && (it.distanceSincePrevKm ?: 0f) > 5f }
        val costPerKm = if (priced.isNotEmpty()) {
            (priced.sumOf { it.totalCost!!.toDouble() } / priced.sumOf { it.distanceSincePrevKm!!.toDouble() }).toFloat()
        } else null

        val lastCrank = cranks.firstOrNull()
        val lastPark = parking.firstOrNull()
        val proj0c = projectCrankAt0c(cranks)
        val batWarn = when {
            (proj0c ?: 12f) < 9.6f -> "Риск слабого пуска зимой (<9.6 В при 0 °C)"
            (lastPark?.drainMvPerHour ?: 0f) > 35f -> "Высокий саморазряд на стоянке"
            else -> null
        }

        val lastWarm = warmups.firstOrNull()
        val thermWarn = if ((lastWarm?.steadyCoolantMedianC ?: 90f) < 82f && lastWarm?.steadyCoolantMedianC != null) {
            "Подозрение на термостат (<82 °C на трассе)"
        } else null

        val reg = ConsumptionRegressionEngine.fit(db.queryTripsForRegression(200), fuelLiters, outsideTempC)
        val assyst = AssystOilEstimator.wearFactor(trips)
        val winterAlert = (outsideTempC ?: 20f) <= 3f

        val snap = JournalSummarySnapshot(
            odometerKm = odometerKm,
            fuelLiters = fuelLiters,
            outsideTempC = outsideTempC,
            engineHours = engineHours.toFloat(),
            lowBeamHours = lowBeamHours.toFloat(),
            highBeamHours = highBeamHours.toFloat(),
            fogHours = fogHours.toFloat(),
            tripCount = trips.size,
            totalDistanceKm = totalDist,
            avgTripKm = avgTrip,
            totalRoadHours = totalRoadH,
            avgL100 = avgL,
            costPerKm = costPerKm,
            winterAlertActive = winterAlert,
            currentTrip = tripAggregator.snapshot(now),
            smartJourney = smartJourney.snapshot(),
            battery = BatteryHealthSummary(
                lastRestV = lastCrank?.restVoltageV,
                lastCrankMinV = lastCrank?.minCrankVoltageV,
                projected0cCrankV = proj0c,
                trendVPerMonth = crankTrendPerMonth(cranks),
                lastDrainMvPerHour = lastPark?.drainMvPerHour,
                warning = batWarn
            ),
            thermal = ThermalHealthSummary(
                lastWarmupSecTo85 = lastWarm?.secTo85c,
                steadyCoolantMedianC = lastWarm?.steadyCoolantMedianC,
                warning = thermWarn
            ),
            tires = wheelDiagnostics.status(),
            regression = reg,
            assystOilFactor = assyst,
            recentTrips = trips,
            recentRefuels = refuels,
            recentCranks = cranks,
            recentParking = parking,
            recentWarmups = warmups,
            recentRuns = runs,
            serviceItems = services,
            entries = entries,
            clusters = clusters,
            contours = contours,
            accelLive = accelEngine.liveState(speedKmh ?: 0f, now)
        )
        lastSnapshot = snap
        dispatchSnapshot(snap)
    }

    private fun dispatchSnapshot(snap: JournalSummarySnapshot) {
        val copy = synchronized(listeners) { listeners.toList() }
        if (copy.isEmpty()) return
        main.post { copy.forEach { it(snap) } }
    }

    private fun projectCrankAt0c(cranks: List<CrankEvent>): Float? {
        val pts = cranks.filter { it.minCrankVoltageV != null && it.outsideTempC != null }
        if (pts.size < 3) return pts.firstOrNull()?.minCrankVoltageV
        val meanX = pts.map { it.outsideTempC!!.toDouble() }.average()
        val meanY = pts.map { it.minCrankVoltageV!!.toDouble() }.average()
        var num = 0.0; var den = 0.0
        for (p in pts) {
            val dx = p.outsideTempC!! - meanX
            num += dx * (p.minCrankVoltageV!! - meanY)
            den += dx * dx
        }
        if (abs(den) < 1e-4) return meanY.toFloat()
        val slope = (num / den).coerceIn(-0.08, 0.15)
        val intercept = meanY - slope * meanX
        return intercept.toFloat().coerceIn(6.0f, 13.5f)
    }

    private fun crankTrendPerMonth(cranks: List<CrankEvent>): Float? {
        val pts = cranks.filter { it.minCrankVoltageV != null }
        if (pts.size < 4) return null
        val t0 = pts.last().timestampMs
        val xs = pts.map { (it.timestampMs - t0) / (30.0 * 86_400_000.0) }
        val ys = pts.map { it.minCrankVoltageV!!.toDouble() }
        val mx = xs.average(); val my = ys.average()
        var num = 0.0; var den = 0.0
        for (i in pts.indices) {
            val dx = xs[i] - mx
            num += dx * (ys[i] - my)
            den += dx * dx
        }
        if (den < 1e-4) return null
        return (num / den).toFloat().coerceIn(-2f, 2f)
    }
}
