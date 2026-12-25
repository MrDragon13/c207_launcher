package com.c207.drive.journal

import android.content.Context
import com.c207.drive.domain.LifecycleBound
import com.c207.drive.vehicle.RawCanC207Decoder
import java.io.File
import java.time.Clock
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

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
    private val repo: JournalRepository,
    private val clock: Clock = Clock.systemDefaultZone(),
    private val defaultDispatcher: CoroutineDispatcher = Dispatchers.Default,
) : LifecycleBound {
    // Explicitly serialized: Hilt-provided dispatchers may be multi-thread.
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private val journalDispatcher: CoroutineDispatcher =
        if (defaultDispatcher === Dispatchers.Unconfined) {
            Dispatchers.Unconfined
        } else {
            defaultDispatcher.limitedParallelism(1)
        }
    private val scope = CoroutineScope(SupervisorJob() + journalDispatcher)
    @Volatile var startupWarning: String? = null
        private set
    private val initialized = AtomicBoolean(false)
    private val closing = AtomicBoolean(false)
    private val released = AtomicBoolean(false)
    private val startRequested = AtomicBoolean(false)
    private val pendingSamples = java.util.concurrent.atomic.AtomicInteger(0)
    private val sourceGeneration = java.util.concurrent.atomic.AtomicLong(0L)
    private val canOwned = AtomicBoolean(false)
    private val periodicJob = java.util.concurrent.atomic.AtomicReference<kotlinx.coroutines.Job?>(null)
    @Volatile private var acceptingSamples = true
    @Volatile private var onHighFreqWheelChanged: ((Boolean) -> Unit)? = null

    fun setOnHighFreqWheelChanged(listener: ((Boolean) -> Unit)?) {
        onHighFreqWheelChanged = listener
    }

    internal fun isRunningForTest(): Boolean = startRequested.get() && !released.get()

    private fun submit(starting: Boolean = false, block: () -> Unit) {
        if (closing.get() || released.get()) return
        scope.launch {
            if (closing.get() || released.get()) return@launch
            if (!starting && !initialized.get()) return@launch
            try {
                block()
            } catch (e: Exception) {
                if (starting) {
                    startupWarning = "Бортжурнал недоступен. Исходная история сохранена. Откройте журнал для повтора."
                    acceptingSamples = false
                    startRequested.set(false)
                }
                android.util.Log.e("C207-Journal", "Journal operation failed", e)
            }
        }
    }

    private fun submitCanSample(block: () -> Unit) {
        if (!acceptingSamples || !canOwned.get() || closing.get() || released.get()) return
        val generation = sourceGeneration.get()
        if (pendingSamples.incrementAndGet() > 64) {
            pendingSamples.decrementAndGet()
            return
        }
        val job = scope.launch {
            try {
                if (initialized.get() && canOwned.get() && sourceGeneration.get() == generation) {
                    block()
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.e("C207-Journal", "CAN sample failed", e)
            }
        }
        job.invokeOnCompletion { pendingSamples.decrementAndGet() }
    }

    fun setCanStreamOwned(owned: Boolean) {
        if (canOwned.getAndSet(owned) == owned) return
        sourceGeneration.incrementAndGet()
        if (!owned) submit {
            observedAt.clear()
            rpm = null; speedKmh = null; gasPct = null; coolantC = null; batteryV = null; ignition = null
            steeringDeg = null; fuelLiters = null; odometerKm = null; outsideTempC = null
            acceptedOdo = null; acceptedOdoAtMs = 0L
            candidateFuel = null; candidateFuelSamples = 0
            lastSampleMs = 0L
            idleSinceMs = 0L
            accelEngine.cancel(); updateHighFreq(false)
        }
    }

    private val tripAggregator = TripAggregator()
    private val bootStartGate = BootStartGate()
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
    private var acOn: Boolean? = null
    private var lowBeamOn: Boolean = false
    private var highBeamOn: Boolean = false
    private var fogOn: Boolean = false
    private var flKmh: Float = 0f; private var frKmh: Float = 0f
    private var rlKmh: Float = 0f; private var rrKmh: Float = 0f
    private var gpsLat: Double? = null; private var gpsLon: Double? = null
    private var gpsAltM: Double? = null; private var gpsSpeedKmh: Float? = null
    private var gpsAccM: Float? = null
    private var gpsAtMs = 0L
    private val observedAt = HashMap<Class<*>, Long>()
    private var activeTripId = 0L
    private var recoveryTrip: TripRecord? = null
    private var lastLivePushMs = 0L
    private var lastWheelReceiptMs = 0L
    private val markerHistory = ArrayDeque<String>()
    private var lastMarkerSampleMs = 0L
    private var acceptedOdo: Float? = null
    private var acceptedOdoAtMs = 0L
    private var lastWheelHistoryOdo: Float? = null
    private var candidateFuel: Int? = null
    private var candidateFuelSamples = 0
    private var firstLiveSampleMs = 0L
    private val startedAfterBootDelay: Boolean
        get() = bootStartGate.startedAfterBootDelay(tripAggregator.snapshot())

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

    override fun start() {
        if (released.get() || closing.get() || !startRequested.compareAndSet(false, true)) return
        acceptingSamples = true
        submit(starting = true) {
            if (initialized.get()) return@submit
            val separate = context.getDatabasePath(com.c207.drive.journal.db.LegacyJournal.NAME).exists() &&
                repo.hasSeparateLegacyHistory()
            startupWarning = if (separate) "Найдены две истории. Старая БД сохранена отдельно." else null
            if (!separate) repo.seedOwnerHistoryIfEmpty()
            engineHours = repo.getKv("engine_hours")?.toDoubleOrNull() ?: 0.0
            lowBeamHours = repo.getKv("low_beam_hours")?.toDoubleOrNull() ?: 0.0
            highBeamHours = repo.getKv("high_beam_hours")?.toDoubleOrNull() ?: 0.0
            fogHours = repo.getKv("fog_hours")?.toDoubleOrNull() ?: 0.0
            smartJourney.restore(repo.getKv("smart_journey_v1"))
            recoveryTrip = repo.getKv("active_trip_id")?.toLongOrNull()?.takeIf { it > 0L }?.let(repo::queryTrip)
            refuelDetector.seed(repo.queryRefuels(50).firstOrNull { it.litersAdded >= 3 })
            refuelDetector.restoreLevel(repo.getKv("fuel_last_level"))
            batteryThermal.restoreParking(repo.getKv("parking_checkpoint"))
            wheelDiagnostics.loadBaseline(repo.queryLatestWheelCalibration())
            lastWheelHistoryOdo = repo.queryLatestWheelHistory()?.odometerKm
            accelEngine.setPersonalBest(repo.bestAccelRunMs("0_100"))
            accelEngine.passiveEnabled = repo.getKv("passive_accel_enabled") != "0"
            repo.queryLatestContours().forEach { (k, v) -> lastContours[k] = v.isOpen }
            refreshSnapshotLocked(force = true)
            initialized.set(true)
        }
        periodicJob.getAndSet(scope.launch {
            while (isActive) {
                delay(1000)
                if (closing.get()) break
                submit {
                    if (closing.get()) return@submit
                    if (highFreqActive && System.currentTimeMillis() - lastWheelReceiptMs > 5_000L) {
                        accelEngine.cancel(); updateHighFreq(false); refreshSnapshotLocked(force = true)
                    }
                    if (!closing.get()) {
                        smartJourney.expire(System.currentTimeMillis())
                        if (archiveCompletedJourney()) { persistCountersLocked(); refreshSnapshotLocked(force = true) }
                    }
                }
            }
        })?.cancel()
    }

    override fun stop() {
        if (released.get() || closing.get() || !startRequested.compareAndSet(true, false)) return
        acceptingSamples = false
        sourceGeneration.incrementAndGet()
        periodicJob.getAndSet(null)?.cancel()
        submit {
            persistCountersLocked()
            updateHighFreq(false)
        }
    }

    override fun release() {
        if (!released.compareAndSet(false, true)) return
        closing.set(true)
        acceptingSamples = false
        startRequested.set(false)
        val periodic = periodicJob.getAndSet(null)
        periodic?.cancel()
        onHighFreqWheelChanged = null
        synchronized(listeners) { listeners.clear() }
        scope.launch {
            try {
                if (initialized.get()) {
                    persistCountersLocked()
                }
            } finally {
                runCatching { repo.close() }
                scope.cancel()
            }
        }
    }

    fun shutdown() = release()

    fun addListener(listener: (JournalSummarySnapshot) -> Unit) {
        synchronized(listeners) { if (!listeners.contains(listener)) listeners.add(listener) }
        postToMain { listener(lastSnapshot) }
    }

    fun removeListener(listener: (JournalSummarySnapshot) -> Unit) {
        synchronized(listeners) { listeners.remove(listener) }
    }

    fun currentSnapshot(): JournalSummarySnapshot = lastSnapshot

    // PREPARE can be followed by a cancelled sleep. Checkpoint without ending the trip.
    fun prepareForSuspend() {
        submit { persistCountersLocked() }
    }

    fun onAccSleeping(sleeping: Boolean) {
        acceptingSamples = !sleeping
        sourceGeneration.incrementAndGet()
        submit {
            if (!sleeping) return@submit
            val now = System.currentTimeMillis()
            flushActiveTripLocked(now)
            smartJourney.onEngineOff()
            persistCountersLocked()
            accelEngine.cancel()
            updateHighFreq(false)
            observedAt.clear()
            rpm = null; speedKmh = null; gasPct = null; coolantC = null; batteryV = null
            ignition = null; steeringDeg = null; fuelLiters = null; odometerKm = null; outsideTempC = null
            acceptedOdo = null; acceptedOdoAtMs = 0L
            candidateFuel = null; candidateFuelSamples = 0
            acOn = null; lowBeamOn = false; highBeamOn = false; fogOn = false
            gpsLat = null; gpsLon = null; gpsAltM = null; gpsAccM = null; gpsSpeedKmh = null; gpsAtMs = 0L
            lastSampleMs = 0L; idleSinceMs = 0L
            firstLiveSampleMs = 0L
            bootStartGate.reset()
            markerHistory.clear(); lastMarkerSampleMs = 0L
            wheelDiagnostics.resetAccumulators()
            refreshSnapshotLocked(force = true)
        }
    }

    fun onGpsFix(lat: Double, lon: Double, altM: Double?, speedKmh: Float?, accuracyM: Float?) {
        if (!acceptingSamples || accuracyM == null || accuracyM > 40f) return
        submit {
            if (!acceptingSamples) return@submit
            gpsLat = lat
            gpsLon = lon
            gpsAltM = altM
            gpsSpeedKmh = speedKmh
            gpsAccM = accuracyM
            gpsAtMs = System.currentTimeMillis()
        }
    }

    fun onClimateChanged(isAcOn: Boolean) {
        submit { if (acceptingSamples) acOn = isAcOn }
    }

    fun onContourChanged(contour: String, isOpen: Boolean) {
        submit {
            if (!acceptingSamples) return@submit
            val prev = lastContours[contour]
            if (prev == isOpen) return@submit
            lastContours[contour] = isOpen
            if (prev == null && !isOpen) return@submit
            val now = System.currentTimeMillis()
            repo.insertContourEvent(ContourEvent(timestampMs = now, odometerKm = odometerKm, contour = contour, isOpen = isOpen))
            if (isOpen && ignition == "OFF") {
                repo.insertEntry(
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

    fun onRawCanBatch(frames: Map<Int, RawCanC207Decoder.Reading>, wheelTimestamp: Long? = null) {
        if (frames.isEmpty() || !acceptingSamples) return
        val now = System.currentTimeMillis()
        submitCanSample {
            if (!acceptingSamples) return@submitCanSample
            var wheelUpdated = false
            frames.values.forEach { r ->
                observedAt[r.javaClass] = now
                when (r) {
                    is RawCanC207Decoder.Reading.Ignition -> ignition = r.state.name
                    is RawCanC207Decoder.Reading.OutsideTemp -> {
                        outsideTempC = r.tempC
                        r.odometerKm?.let { candidate ->
                            val previous = acceptedOdo
                            val allowance = 0.25f + ((now - acceptedOdoAtMs).coerceIn(0L, 300_000L) / 1000f) * 300f / 3600f
                            if (previous == null || candidate >= previous && candidate - previous <= allowance) {
                                acceptedOdo = candidate
                                acceptedOdoAtMs = now
                                odometerKm = candidate
                            }
                        }
                    }
                    is RawCanC207Decoder.Reading.Fuel -> {
                        r.liters?.let { liters ->
                            if (candidateFuel == liters) candidateFuelSamples++ else { candidateFuel = liters; candidateFuelSamples = 1 }
                            if (candidateFuelSamples >= 3) fuelLiters = liters
                        }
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
                    is RawCanC207Decoder.Reading.DoorFlags -> Unit // Normalized VehicleState owns contours.
                    is RawCanC207Decoder.Reading.WheelSpeeds -> {
                        flKmh = r.frontLeftKmh; frKmh = r.frontRightKmh
                        rlKmh = r.rearLeftKmh; rrKmh = r.rearRightKmh
                        speedKmh = (flKmh + frKmh + rlKmh + rrKmh) / 4f
                        wheelUpdated = true
                    }
                    else -> Unit
                }
            }
            fun fresh(type: Class<*>, ttlMs: Long = 5_000L): Boolean = observedAt[type]?.let { now - it in 0..ttlMs } == true
            if (!fresh(RawCanC207Decoder.Reading.Engine::class.java)) { rpm = null; gasPct = null; coolantC = null }
            if (!fresh(RawCanC207Decoder.Reading.WheelSpeeds::class.java)) speedKmh = null
            if (!fresh(RawCanC207Decoder.Reading.BatteryVoltage::class.java)) batteryV = null
            if (!fresh(RawCanC207Decoder.Reading.Steering::class.java)) steeringDeg = null
            if (!fresh(RawCanC207Decoder.Reading.Lights::class.java, 30_000L)) { lowBeamOn = false; fogOn = false }
            if (!fresh(RawCanC207Decoder.Reading.HighBeamAndPark::class.java, 30_000L)) highBeamOn = false
            if (!fresh(RawCanC207Decoder.Reading.Ignition::class.java, 30_000L)) ignition = null
            if (!fresh(RawCanC207Decoder.Reading.Fuel::class.java, 30_000L)) fuelLiters = null
            if (!fresh(RawCanC207Decoder.Reading.OutsideTemp::class.java, 30_000L)) outsideTempC = null
            if (now - acceptedOdoAtMs > 30_000L) odometerKm = null
            if (now - gpsAtMs > 5_000L) { gpsLat = null; gpsLon = null; gpsAltM = null; gpsSpeedKmh = null; gpsAccM = null }
            processSampleLocked(now, wheelUpdated, wheelTimestamp)
        }
    }

    /** High-frequency `0x203` wheel speed hook (only active while `0–100` is armed/running). */
    fun onHighRateWheelSpeeds(fl: Float, fr: Float, rl: Float, rr: Float, timestampMs: Long = System.currentTimeMillis()) {
        if (!acceptingSamples) return
        submitCanSample {
            if (!acceptingSamples || !highFreqActive) return@submitCanSample
            if (kotlin.math.abs(System.currentTimeMillis() - timestampMs) > 5_000L) return@submitCanSample
            lastWheelReceiptMs = System.currentTimeMillis()
            flKmh = fl; frKmh = fr; rlKmh = rl; rrKmh = rr
            speedKmh = (fl + fr + rl + rr) / 4f
            val run = accelEngine.onSample(
                nowMs = timestampMs,
                flKmh = fl, frKmh = fr, rlKmh = rl, rrKmh = rr,
                rpm = rpm, gasPct = gasPct, outsideTempC = outsideTempC,
                coolantC = coolantC, fuelL = fuelLiters, acOn = acOn, altM = gpsAltM
            )
            updateHighFreq(accelEngine.isHighFreqRequired())
            val distanceRuns = accelEngine.takeDistanceRuns()
            distanceRuns.forEach { repo.insertAccelRun(it) }
            if (run != null) {
                repo.insertAccelRun(run)
                updateHighFreq(accelEngine.isHighFreqRequired())
                refreshSnapshotLocked(force = true)
            } else if (distanceRuns.isNotEmpty()) {
                refreshSnapshotLocked(force = true)
            } else if (timestampMs - lastLivePushMs >= 120L) {
                pushLiveAccelOnlyLocked(timestampMs)
            }
        }
    }

    private fun processSampleLocked(now: Long, wheelUpdated: Boolean, wheelTimestamp: Long?) {
        if (firstLiveSampleMs == 0L) firstLiveSampleMs = now
        val phase = EnginePhaseResolver.resolve(ignition, rpm, speedKmh)
        if (bootStartGate.onSample(now, ignition, rpm, speedKmh).markBootDelayedStart) {
            tripAggregator.markBootDelayedStart()
        }
        val dtSec = if (lastSampleMs > 0L) ((now - lastSampleMs) / 1000.0).coerceIn(0.0, 5.0) else 0.0
        lastSampleMs = now

        val engineRunning = (rpm ?: 0) > 150
        recoveryTrip?.let { record ->
            if (rpm != null) {
                val checkpoint = record.endedAtMs ?: record.startedAtMs
                if (engineRunning && ignition != "OFF" && now - checkpoint in 0L..120_000L) {
                    activeTripId = record.id
                    tripAggregator.restore(record)
                } else {
                    activeTripId = record.id
                    saveTripWithClusterLocked(record)
                }
                recoveryTrip = null
                repo.putKv("active_trip_id", activeTripId.toString())
            }
        }
        if (now - lastMarkerSampleMs >= 1000L) {
            lastMarkerSampleMs = now
            if (markerHistory.size >= 20) markerHistory.removeFirst()
            markerHistory.addLast("$now · ${markerValues()}")
        }
        if (phase == EnginePhase.RUNNING) {
            engineHours += dtSec / 3600.0
            if (lowBeamOn) lowBeamHours += dtSec / 3600.0
            if (highBeamOn) highBeamHours += dtSec / 3600.0
            if (fogOn) fogHours += dtSec / 3600.0
        }

        // Anomaly: coolant overheat
        val cTemp = coolantC
        if (cTemp != null && cTemp >= 103 && !coolantAlertLogged) {
            coolantAlertLogged = true
            repo.insertEntry(
                JournalEntry(
                    timestampMs = now, odometerKm = odometerKm,
                    category = "note", code = "COOLANT_HIGH",
                    title = "Зафиксирована температура ОЖ: $cTemp °C"
                )
            )
        } else if (cTemp != null && cTemp <= 96) {
            coolantAlertLogged = false
        }

        // Anomaly: long idle (>20 min)
        if (engineRunning && speedKmh?.let { it < 1f } == true) {
            if (idleSinceMs == 0L) idleSinceMs = now
            if (!idleAlertLogged && now - idleSinceMs >= 20 * 60_000L) {
                idleAlertLogged = true
                repo.insertEntry(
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
            repo.insertEntry(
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
            if (wheelTimestamp != null && kotlin.math.abs(now - wheelTimestamp) < 5_000L) lastWheelReceiptMs = now
            wheelDiagnostics.onSample(now, flKmh, frKmh, rlKmh, rrKmh, steeringDeg, gpsSpeedKmh, gpsAccM)
            if (!highFreqActive && wheelTimestamp != null && kotlin.math.abs(now - wheelTimestamp) < 5_000L) {
                val run = accelEngine.onSample(
                    nowMs = wheelTimestamp,
                    flKmh = flKmh, frKmh = frKmh, rlKmh = rlKmh, rrKmh = rrKmh,
                    rpm = rpm, gasPct = gasPct, outsideTempC = outsideTempC,
                    coolantC = coolantC, fuelL = fuelLiters, acOn = acOn, altM = gpsAltM
                )
                if (run != null) {
                    repo.insertAccelRun(run)
                }
                accelEngine.takeDistanceRuns().forEach { repo.insertAccelRun(it) }
                updateHighFreq(accelEngine.isHighFreqRequired())
            }
        }

        val bt = batteryThermal.onSample(
            nowMs = now, ignition = ignition, voltageV = batteryV?.takeIf { observedAt[RawCanC207Decoder.Reading.BatteryVoltage::class.java]?.let { t -> now - t in 0..250L } == true },
            rpm = rpm, coolantC = coolantC, outsideTempC = outsideTempC,
            odometerKm = odometerKm, lowBeamOn = lowBeamOn, acOn = acOn == true
        )
        bt.crankEvent?.let { ev ->
            repo.insertCrank(ev)
            if ((ev.minCrankVoltageV ?: 12f) < 9.5f) {
                repo.insertEntry(
                    JournalEntry(
                        timestampMs = now, odometerKm = odometerKm,
                        category = "anomaly", code = "CRANK_LOW",
                        title = String.format(java.util.Locale.US, "Глубокая просадка АКБ при пуске: %.2f В", ev.minCrankVoltageV)
                    )
                )
            }
        }
        bt.parkingSession?.let { p ->
            repo.insertParking(p)
            if ((p.drainMvPerHour ?: 0f) > 35f && (p.durationHours ?: 0f) > 6f) {
                repo.insertEntry(
                    JournalEntry(
                        timestampMs = now, odometerKm = odometerKm,
                        category = "anomaly", code = "PARK_DRAIN",
                        title = String.format(java.util.Locale.US, "Изменение напряжения на стоянке: %.0f мВ/ч", p.drainMvPerHour)
                    )
                )
            }
        }
        bt.warmupEvent?.let { repo.insertWarmup(it) }

        val refuel = if (observedAt[RawCanC207Decoder.Reading.Fuel::class.java] == now) {
            val parked = (speedKmh?.let { it < 1f } == true || rpm == 0 && ignition == "OFF") &&
                (rpm == 0 || ignition == "OFF" || ignition == "ACC" || now - firstLiveSampleMs < 60_000L)
            refuelDetector.onSample(now, odometerKm, fuelLiters, stationary = parked)
        } else null
        if (refuel != null) {
            repo.insertRefuel(refuel)
            repo.insertEntry(
                JournalEntry(
                    timestampMs = now, odometerKm = refuel.odometerKm,
                    category = "note", code = "REFUEL",
                    title = "Заправка +${refuel.litersAdded} л (${refuel.litersBefore} → ${refuel.litersAfter} л)"
                )
            )
        }

        smartJourney.onSample(
            nowMs = now, odometerKm = odometerKm, speedKmh = speedKmh,
            rpm = rpm, fuelLiters = fuelLiters, idleStop = phase == EnginePhase.IDLE_STOP
        )
        archiveCompletedJourney()
        val finishedTrip = tripAggregator.onSample(
            nowMs = now, odometerKm = odometerKm, speedKmh = speedKmh,
            rpm = rpm, coolantC = coolantC, batteryV = batteryV,
            fuelLiters = fuelLiters, outsideTempC = outsideTempC,
            gasPct = gasPct, acOn = acOn, steeringAngleDeg = steeringDeg,
            wheelSlipNow = wheelSlipNow, lat = gpsLat, lon = gpsLon,
            altM = gpsAltM, gpsAccuracyM = gpsAccM, ignition = ignition
        )
        if (finishedTrip != null) saveTripWithClusterLocked(finishedTrip)

        if (now - lastCheckpointMs >= 60_000L) {
            lastCheckpointMs = now
            persistCountersLocked()
            odometerKm?.let { odo ->
                val lastOdo = lastWheelHistoryOdo
                if (lastOdo == null || odo - lastOdo >= 1000f) {
                    wheelDiagnostics.buildSample(now, odo, isCalibration = false)?.let {
                        repo.insertWheelRatio(it); lastWheelHistoryOdo = odo
                    }
                }
            }
            refreshSnapshotLocked(force = true)
        } else if (finishedTrip != null || refuel != null || bt.crankEvent != null || bt.parkingSession != null || bt.warmupEvent != null) {
            refreshSnapshotLocked(force = true)
        } else if (now - lastSnapshotPushMs >= 1000L) {
            lastSnapshotPushMs = now
            val snap = lastSnapshot.copy(odometerKm = odometerKm, fuelLiters = fuelLiters, outsideTempC = outsideTempC,
                currentTrip = tripAggregator.snapshot(), smartJourney = smartJourney.snapshot(),
                accelLive = accelEngine.liveState(speedKmh ?: 0f, now))
            lastSnapshot = snap
            dispatchSnapshot(snap)
        }
    }

    // ---- User actions ----

    fun armAccelTimer() {
        submit {
            lastWheelReceiptMs = System.currentTimeMillis()
            accelEngine.arm(System.currentTimeMillis(), (flKmh + frKmh) / 2f)
            updateHighFreq(true)
            refreshSnapshotLocked(force = true)
        }
    }

    fun cancelAccelTimer() {
        submit {
            accelEngine.cancel()
            updateHighFreq(false)
            refreshSnapshotLocked(force = true)
        }
    }

    fun setPassiveAcceleration(enabled: Boolean) {
        submit {
            accelEngine.passiveEnabled = enabled
            updateHighFreq(accelEngine.isHighFreqRequired())
            repo.putKv("passive_accel_enabled", if (enabled) "1" else "0")
            refreshSnapshotLocked(force = true)
        }
    }

    fun calibrateTpms(onDone: (Boolean) -> Unit = {}) {
        submit {
            val now = System.currentTimeMillis()
            val odo = odometerKm
            val sample = odo?.let { wheelDiagnostics.buildSample(now, it, isCalibration = true) }
            if (sample != null) {
                repo.insertWheelRatio(sample)
                wheelDiagnostics.resetAccumulators()
                repo.insertEntry(
                    JournalEntry(timestampMs = now, odometerKm = odometerKm, category = "note", code = "TPMS_CAL", title = "Калибровка шин сохранена")
                )
            }
            refreshSnapshotLocked(force = true)
            postToMain { onDone(sample != null) }
        }
    }

    fun updateRefuelPrice(refuelId: Long, pricePerLiter: Float) {
        submit {
            val r = repo.queryRefuels(50).firstOrNull { it.id == refuelId } ?: return@submit
            val total = if (pricePerLiter > 0f) pricePerLiter * r.litersAdded else null
            repo.updateRefuelPrice(refuelId, pricePerLiter.takeIf { it > 0f }, total)
            refreshSnapshotLocked(force = true)
        }
    }

    fun correctRefuel(refuelId: Long, liters: Int) {
        submit {
            repo.correctRefuel(refuelId, liters)
            refreshSnapshotLocked(force = true)
        }
    }

    fun markServiceDone(item: ServiceItem, cost: Float? = null) {
        submit {
            val now = System.currentTimeMillis()
            val updated = item.copy(
                lastDateMs = now,
                lastOdoKm = odometerKm ?: item.lastOdoKm,
                lastEngineHours = engineHours.toFloat()
            )
            repo.upsertServiceItem(updated)
            repo.insertEntry(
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
        submit {
            repo.insertEntry(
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
        submit {
            val result = runCatching {
                refreshSnapshotLocked(force = true)
                JournalExporter.export(context, lastSnapshot.copy(
                    recentTrips = repo.queryTrips(-1), recentRefuels = repo.queryRefuels(-1),
                    recentCranks = repo.queryCranks(-1), recentParking = repo.queryParking(-1),
                    recentWarmups = repo.queryWarmups(-1), recentRuns = repo.queryAccelRuns(-1),
                    entries = repo.queryEntries(-1)), format, if (format == JournalExporter.Format.JSON) repo.exportBackup() else null)
            }
            postToMain { onDone(result) }
        }
    }

    fun exportBackup(onDone: (Result<File>) -> Unit) {
        submit {
            val result = runCatching {
                persistCountersLocked()
                File(JournalExporter.directory(context), "c207_backup_${System.currentTimeMillis()}.json").apply {
                    writeText(repo.exportBackup().toString())
                }
            }
            postToMain { onDone(result) }
        }
    }

    private fun requireParked() {
        val now = System.currentTimeMillis()
        fun recent(type: Class<*>) = observedAt[type]?.let { now - it in 0..5_000 } == true
        val stopped = recent(RawCanC207Decoder.Reading.WheelSpeeds::class.java) && speedKmh?.let { it < 1f } == true
        val engineOff = (recent(RawCanC207Decoder.Reading.Engine::class.java) && rpm?.let { it <= 150 } == true) ||
            (recent(RawCanC207Decoder.Reading.Ignition::class.java) && ignition in setOf("ACC", "OFF"))
        require(acceptingSamples && canOwned.get() && !tripAggregator.isActive() && stopped && engineOff) {
            "Для восстановления нужна подтверждённая стоянка с выключенным двигателем"
        }
    }

    private val restoring = AtomicBoolean()

    fun restoreBackup(uri: android.net.Uri, onDone: (Result<Unit>) -> Unit) {
        if (!restoring.compareAndSet(false, true)) {
            onDone(Result.failure(IllegalStateException("Восстановление уже выполняется")))
            return
        }
        scope.launch {
            val result = runCatching {
                check(initialized.get() && !closing.get()) { "Бортжурнал недоступен" }
                requireParked()
                val generation = sourceGeneration.get()
                val data = kotlinx.coroutines.withContext(Dispatchers.IO) {
                    val raw = context.contentResolver.openInputStream(uri)?.use { stream ->
                        val buffer = java.io.ByteArrayOutputStream()
                        val chunk = ByteArray(8192)
                        while (true) {
                            val count = stream.read(chunk)
                            if (count < 0) break
                            require(buffer.size() + count <= 64 * 1024 * 1024) { "Слишком большой файл" }
                            buffer.write(chunk, 0, count)
                        }
                        buffer.toString(Charsets.UTF_8.name())
                    } ?: error("Файл недоступен")
                    org.json.JSONObject(raw)
                }
                check(!closing.get() && generation == sourceGeneration.get()) { "Сессия автомобиля изменилась" }
                requireParked()
                persistCountersLocked()
                val before = File(JournalExporter.directory(context), "c207_before_restore_${System.currentTimeMillis()}.json")
                before.outputStream().use {
                    it.write(repo.exportBackup().toString().toByteArray(Charsets.UTF_8))
                    it.fd.sync()
                }
                requireParked()
                check(generation == sourceGeneration.get())
                repo.restoreBackup(data)
                recoveryTrip = null; activeTripId = 0L
                engineHours = repo.getKv("engine_hours")?.toDoubleOrNull() ?: 0.0
                lowBeamHours = repo.getKv("low_beam_hours")?.toDoubleOrNull() ?: 0.0
                highBeamHours = repo.getKv("high_beam_hours")?.toDoubleOrNull() ?: 0.0
                fogHours = repo.getKv("fog_hours")?.toDoubleOrNull() ?: 0.0
                smartJourney.reset(); smartJourney.restore(repo.getKv("smart_journey_v1"))
                refuelDetector.seed(repo.queryRefuels(50).firstOrNull { it.litersAdded >= 3 })
                refuelDetector.restoreLevel(repo.getKv("fuel_last_level"))
                batteryThermal.restoreParking(repo.getKv("parking_checkpoint"))
                wheelDiagnostics.resetAccumulators(); wheelDiagnostics.loadBaseline(repo.queryLatestWheelCalibration())
                lastWheelHistoryOdo = repo.queryLatestWheelHistory()?.odometerKm
                accelEngine.cancel(); updateHighFreq(false); accelEngine.setPersonalBest(repo.bestAccelRunMs("0_100"))
                accelEngine.passiveEnabled = repo.getKv("passive_accel_enabled") != "0"
                lastContours.clear(); repo.queryLatestContours().forEach { (k, v) -> lastContours[k] = v.isOpen }
                refreshSnapshotLocked(force = true)
            }
            restoring.set(false)
            postToMain { onDone(result) }
        }
    }

    fun addEventMarker() {
        submit {
            repo.insertEntry(JournalEntry(timestampMs = System.currentTimeMillis(), odometerKm = odometerKm,
                category = "note", code = "MARKER", title = "Метка события", details = (listOf(markerValues(), "Последние наблюдения:") + markerHistory).joinToString("\n")))
            refreshSnapshotLocked(force = true)
        }
    }

    private fun markerValues(): String = listOfNotNull(rpm?.let { "$it об/мин" }, speedKmh?.let { "$it км/ч" },
        coolantC?.let { "ОЖ $it °C" }, batteryV?.let { "АКБ $it В" }, fuelLiters?.let { "Бак $it л" },
        steeringDeg?.let { "Руль $it°" }, ignition?.let { "Зажигание $it" }).joinToString(" · ")

    fun resetSmartJourney() {
        submit {
            smartJourney.finish()
            archiveCompletedJourney()
            persistCountersLocked()
            refreshSnapshotLocked(force = true)
        }
    }

    private fun archiveCompletedJourney(): Boolean {
        val journey = smartJourney.takeCompleted() ?: return false
        repo.transaction {
            repo.insertEntry(JournalEntry(timestampMs = journey.lastActiveAtMs ?: System.currentTimeMillis(),
            odometerKm = journey.lastStopOdoKm, category = "journey", code = "SMART_JOURNEY",
            title = String.format(java.util.Locale.US, "Маршрут %.1f км · %d остановок", journey.distanceKm, journey.stopCount),
            details = String.format(java.util.Locale.US, "Сегментов %d · двигатель %d мин · остановки %d мин · топливо %.1f л",
                journey.segmentCount, journey.drivingSec / 60, journey.stopSec / 60, journey.fuelUsedL)))
            repo.putKv("smart_journey_v1", smartJourney.serialize())
        }
        return true
    }

    fun requestRefresh() {
        submit { refreshSnapshotLocked(force = true) }
    }

    fun loadRouteHistory(clusterId: Long, onDone: (List<TripRecord>) -> Unit) {
        submit {
            val trips = repo.queryRouteTrips(clusterId)
            postToMain { onDone(trips) }
        }
    }

    private fun saveTripWithClusterLocked(trip: TripRecord) {
        repo.transaction {
            val cluster = RouteClusterer.assignCluster(trip, repo.queryClusters())
            val cid = if (cluster != null) repo.upsertCluster(cluster) else null
            repo.upsertTrip(trip.copy(id = activeTripId, routeClusterId = cid))
            if (cid != null) repo.updateClusterStatistics(cid)
            repo.putKv("active_trip_id", "0")
        }
        activeTripId = 0L
    }

    private fun flushActiveTripLocked(now: Long) {
        tripAggregator.finish(now)?.let { saveTripWithClusterLocked(it) }
        batteryThermal.flushWarmup()?.let { repo.insertWarmup(it) }
    }

    private fun persistCountersLocked() {
        repo.transaction {
            repo.putKv("engine_hours", engineHours.toString())
            repo.putKv("low_beam_hours", lowBeamHours.toString())
            repo.putKv("high_beam_hours", highBeamHours.toString())
            repo.putKv("fog_hours", fogHours.toString())
            repo.putKv("smart_journey_v1", smartJourney.serialize())
            repo.putKv("fuel_last_level", refuelDetector.checkpoint())
            repo.putKv("parking_checkpoint", batteryThermal.parkingCheckpoint())
            tripAggregator.snapshot()?.let { trip -> activeTripId = repo.upsertTrip(trip.copy(id = activeTripId, endedAtMs = trip.startedAtMs + trip.durationSec * 1000L)) }
            repo.putKv("active_trip_id", (recoveryTrip?.id ?: activeTripId).toString())
        }
    }

    private fun updateHighFreq(enabled: Boolean) {
        if (highFreqActive == enabled) return
        highFreqActive = enabled
        val cb = onHighFreqWheelChanged ?: return
        postToMain { cb(enabled) }
    }

    private fun pushLiveAccelOnlyLocked(now: Long) {
        lastLivePushMs = now
        val snap = lastSnapshot.copy(accelLive = accelEngine.liveState(speedKmh ?: 0f, now))
        lastSnapshot = snap
        dispatchSnapshot(snap)
    }

    private fun refreshSnapshotLocked(force: Boolean) {
        val now = System.currentTimeMillis()
        if (!force && now - lastSnapshotPushMs < 1000L) return
        lastSnapshotPushMs = now

        val trips = repo.queryTrips(51).filter { it.id != activeTripId }.take(50)
        val refuels = repo.queryRefuels(50)
        val cranks = repo.queryCranks(40)
        val parking = repo.queryParking(30)
        val warmups = repo.queryWarmups(30)
        val runs = repo.queryAccelRuns(40)
        val services = repo.queryServiceItems()
        val entries = repo.queryEntries(60)
        val clusters = repo.queryClusters()
        val contours = repo.queryLatestContours()

        val allStats = repo.periodStats(0L, activeTripId)
        val monthStats = repo.periodStats(now - 30L * 86_400_000L, activeTripId)
        val yearStats = repo.periodStats(now - 365L * 86_400_000L, activeTripId)
        val totalDist = allStats.distanceKm
        val totalRoadH = (allStats.durationSec / 3600.0).toFloat()
        val avgTrip = if (allStats.count > 0) totalDist / allStats.count else 0f
        val avgL = allStats.avgL100
        val costPerKm = allStats.costPerKm

        val lastCrank = cranks.firstOrNull()
        val lastPark = parking.firstOrNull()
        val proj0c = projectCrankAt0c(cranks)
        val batWarn = when {
            (proj0c ?: 12f) < 9.6f -> "Риск слабого пуска зимой (<9.6 В при 0 °C)"
            (lastPark?.drainMvPerHour ?: 0f) > 35f -> "Заметное изменение напряжения на стоянке"
            else -> null
        }

        val lastWarm = warmups.firstOrNull()
        val thermWarn: String? = null

        val spanDays = allStats.firstTripMs?.let { (now - it) / 86_400_000.0 } ?: 0.0
        val reg = ConsumptionRegressionEngine.fit(repo.queryTripsForRegression(200), fuelLiters, outsideTempC,
            avgDailyKm = if (spanDays >= 7) (totalDist / spanDays).toFloat() else 0f)
        val oil = services.firstOrNull { it.useAssyst }
        val serviceTrips = oil?.lastDateMs?.let { date -> repo.queryTripsSince(date).filter { it.id != activeTripId } }.orEmpty()
        val oilExtraWear = AssystOilEstimator.extraWearKm(serviceTrips)
        val measuredServiceKm = serviceTrips.sumOf { it.distanceKm.toDouble() }.toFloat()
        val assyst = if (measuredServiceKm > 0) 1f + oilExtraWear / measuredServiceKm else 1f
        val winterAlert = (outsideTempC ?: 20f) <= 3f
        val learnedL100 = JournalConsumptionBaseline.estimate(
            repo.queryTripsForRegression(200).filter { it.id != activeTripId }, now
        )

        val snap = JournalSummarySnapshot(
            odometerKm = odometerKm,
            fuelLiters = fuelLiters,
            outsideTempC = outsideTempC,
            engineHours = engineHours.toFloat(),
            lowBeamHours = lowBeamHours.toFloat(),
            highBeamHours = highBeamHours.toFloat(),
            fogHours = fogHours.toFloat(),
            tripCount = allStats.count,
            totalDistanceKm = totalDist,
            avgTripKm = avgTrip,
            totalRoadHours = totalRoadH,
            avgL100 = avgL,
            learnedL100 = learnedL100,
            costPerKm = costPerKm,
            winterAlertActive = winterAlert,
            startedAfterBootDelay = startedAfterBootDelay,
            currentTrip = tripAggregator.snapshot(),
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
            oilExtraWearKm = oilExtraWear,
            recentTrips = trips,
            recentRefuels = refuels,
            recentCranks = cranks,
            recentParking = parking,
            recentWarmups = warmups,
            recentRuns = runs,
            wheelHistory = repo.queryWheelHistory(),
            serviceItems = services,
            entries = entries,
            clusters = clusters,
            contours = contours,
            passiveAccelEnabled = accelEngine.passiveEnabled,
            monthStats = monthStats,
            yearStats = yearStats,
            allStats = allStats,
            serviceComparison = serviceComparison(entries, cranks, warmups),
            accelLive = accelEngine.liveState(speedKmh ?: 0f, now)
        )
        lastSnapshot = snap
        dispatchSnapshot(snap)
    }

    private fun dispatchSnapshot(snap: JournalSummarySnapshot) {
        val copy = synchronized(listeners) { listeners.toList() }
        if (copy.isEmpty()) return
        postToMain { copy.forEach { listener -> if (synchronized(listeners) { listeners.contains(listener) }) listener(snap) } }
    }

    private fun postToMain(block: () -> Unit) {
        CoroutineScope(Dispatchers.Main.immediate).launch { block() }
    }

    private fun serviceComparison(entries: List<JournalEntry>, cranks: List<CrankEvent>, warmups: List<WarmupEvent>): String? {
        val service = entries.firstOrNull { it.category == "service" } ?: return null
        val whenMs = service.timestampMs
        val beforeCranks = cranks.filter { it.timestampMs < whenMs && it.minCrankVoltageV != null && it.outsideTempC != null }
        val afterCranks = cranks.filter { it.timestampMs >= whenMs && it.minCrankVoltageV != null && it.outsideTempC != null }
        val crankPairs = afterCranks.mapNotNull { after ->
            val afterTemp = after.outsideTempC ?: return@mapNotNull null
            val afterV = after.minCrankVoltageV ?: return@mapNotNull null
            val before = beforeCranks.minByOrNull { b ->
                val bTemp = b.outsideTempC ?: return@minByOrNull Float.MAX_VALUE
                abs(bTemp - afterTemp)
            } ?: return@mapNotNull null
            val beforeTemp = before.outsideTempC ?: return@mapNotNull null
            val beforeV = before.minCrankVoltageV ?: return@mapNotNull null
            if (abs(beforeTemp - afterTemp) <= 5f) beforeV to afterV else null
        }
        val beforeWarm = warmups.filter { it.timestampMs < whenMs && it.secTo85c != null && it.outsideTempC != null }
        val afterWarm = warmups.filter { it.timestampMs >= whenMs && it.secTo85c != null && it.outsideTempC != null }
        val warmPairs = afterWarm.mapNotNull { after ->
            val afterTemp = after.outsideTempC ?: return@mapNotNull null
            val afterSec = after.secTo85c ?: return@mapNotNull null
            val before = beforeWarm.minByOrNull { b ->
                val bTemp = b.outsideTempC ?: return@minByOrNull Float.MAX_VALUE
                abs(bTemp - afterTemp) + abs(b.startCoolantC - after.startCoolantC)
            } ?: return@mapNotNull null
            val beforeTemp = before.outsideTempC ?: return@mapNotNull null
            val beforeSec = before.secTo85c ?: return@mapNotNull null
            if (abs(beforeTemp - afterTemp) <= 5f && abs(before.startCoolantC - after.startCoolantC) <= 5) beforeSec to afterSec else null
        }
        val lines = mutableListOf(service.title)
        if (beforeCranks.size >= 3 && crankPairs.size >= 3) lines.add(String.format(java.util.Locale.US, "Пуск: %.2f → %.2f В (%d сопоставимых запусков)", crankPairs.map { it.first }.average(), crankPairs.map { it.second }.average(), crankPairs.size))
        if (beforeWarm.size >= 3 && warmPairs.size >= 3) lines.add(String.format(java.util.Locale.US, "Прогрев до 85 °C: %.0f → %.0f с (%d наблюдений)", warmPairs.map { it.first }.average(), warmPairs.map { it.second }.average(), warmPairs.size))
        if (lines.size == 1) lines.add("Накопление сопоставимых наблюдений до и после ТО")
        return lines.joinToString("\n")
    }

    private fun projectCrankAt0c(cranks: List<CrankEvent>): Float? {
        val pts = cranks.mapNotNull { e ->
            val t = e.outsideTempC ?: return@mapNotNull null
            val v = e.minCrankVoltageV ?: return@mapNotNull null
            t to v
        }
        if (pts.size < 3) return null
        val minTemp = pts.minOf { it.first }
        val maxTemp = pts.maxOf { it.first }
        if (maxTemp - minTemp < 5f) return null
        if (minTemp > 5f || maxTemp < -5f) return null
        val meanX = pts.map { it.first.toDouble() }.average()
        val meanY = pts.map { it.second.toDouble() }.average()
        var num = 0.0; var den = 0.0
        for ((temp, volt) in pts) {
            val dx = temp - meanX
            num += dx * (volt - meanY)
            den += dx * dx
        }
        if (abs(den) < 1e-4) return null
        val slope = (num / den).coerceIn(-0.08, 0.15)
        val intercept = meanY - slope * meanX
        return intercept.toFloat().coerceIn(6.0f, 13.5f)
    }

    private fun crankTrendPerMonth(cranks: List<CrankEvent>): Float? {
        val pts = cranks.mapNotNull { e -> e.minCrankVoltageV?.let { v -> e.timestampMs to v } }
        if (pts.size < 4 || pts.maxOf { it.first } - pts.minOf { it.first } < 30L * 86_400_000L) return null
        val t0 = pts.last().first
        val xs = pts.map { (it.first - t0) / (30.0 * 86_400_000.0) }
        val ys = pts.map { it.second.toDouble() }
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
