package com.c207.drive.journal

import kotlin.math.roundToInt

data class SpeedBins(
    val b0: Int = 0,
    val b1To30: Int = 0,
    val b30To60: Int = 0,
    val b60To90: Int = 0,
    val b90To120: Int = 0,
    val b120Plus: Int = 0
) {
    val totalSec: Int get() = b0 + b1To30 + b30To60 + b60To90 + b90To120 + b120Plus

    fun toJson(): String =
        """{"b0":$b0,"b1_30":$b1To30,"b30_60":$b30To60,"b60_90":$b60To90,"b90_120":$b90To120,"b120p":$b120Plus}"""

    fun formatSummary(): String {
        val t = totalSec.coerceAtLeast(1)
        fun pct(v: Int) = ((v * 100f) / t).roundToInt()
        return "0: ${pct(b0)}% · 1–30: ${pct(b1To30)}% · 30–60: ${pct(b30To60)}% · " +
            "60–90: ${pct(b60To90)}% · 90–120: ${pct(b90To120)}% · 120+: ${pct(b120Plus)}%"
    }

    companion object {
        private val fieldRegex = Regex(""""([a-z0-9_]+)":\s*(\d+)""")
        fun fromJson(raw: String?): SpeedBins {
            if (raw.isNullOrBlank()) return SpeedBins()
            val map = HashMap<String, Int>()
            fieldRegex.findAll(raw).forEach { m ->
                map[m.groupValues[1]] = m.groupValues[2].toIntOrNull() ?: 0
            }
            return SpeedBins(
                b0 = map["b0"] ?: 0,
                b1To30 = map["b1_30"] ?: 0,
                b30To60 = map["b30_60"] ?: 0,
                b60To90 = map["b60_90"] ?: 0,
                b90To120 = map["b90_120"] ?: 0,
                b120Plus = map["b120p"] ?: 0
            )
        }
    }
}

data class TripRecord(
    val id: Long = 0L,
    val startedAtMs: Long,
    val endedAtMs: Long? = null,
    val startOdoKm: Float? = null,
    val endOdoKm: Float? = null,
    val distanceKm: Float = 0f,
    val durationSec: Int = 0,
    val movingSec: Int = 0,
    val idleSec: Int = 0,
    val avgSpeedKmh: Float? = null,
    val maxSpeedKmh: Float? = null,
    val avgRpm: Float? = null,
    val maxRpm: Int? = null,
    val maxCoolantC: Int? = null,
    val minBatteryV: Float? = null,
    val fuelStartL: Int? = null,
    val fuelEndL: Int? = null,
    val fuelUsedL: Float = 0f,
    val avgL100: Float? = null,
    val outsideTempAvgC: Float? = null,
    val acShare: Float = 0f,
    val meanGasPct: Float = 0f,
    val heavyGasShare: Float = 0f,
    val highRpmShare: Float = 0f,
    val coastShare: Float = 0f,
    val coldDriveKm: Float = 0f,
    val isShortCold: Boolean = false,
    val isWeekend: Boolean = false,
    val hardAccelCount: Int = 0,
    val hardBrakeCount: Int = 0,
    val wheelSlipCount: Int = 0,
    val latGMax: Float? = null,
    val speedBins: SpeedBins = SpeedBins(),
    val elevGainM: Float? = null,
    val elevLossM: Float? = null,
    val startLat: Double? = null,
    val startLon: Double? = null,
    val endLat: Double? = null,
    val endLon: Double? = null,
    val routeClusterId: Long? = null,
    val calculationVersion: Int = 2,
    val acObserved: Boolean = false,
    val gasObserved: Boolean = false,
    val startedAfterBootDelay: Boolean = false
) {
    val idleShare: Float get() = if (durationSec > 0) (idleSec.toFloat() / durationSec).coerceIn(0f, 1f) else 0f
}

data class RefuelRecord(
    val id: Long = 0L,
    val timestampMs: Long,
    val odometerKm: Float,
    val litersBefore: Int,
    val litersAfter: Int,
    val litersAdded: Int,
    val distanceSincePrevKm: Float? = null,
    val tankL100: Float? = null,
    val pricePerLiter: Float? = null,
    val totalCost: Float? = null,
    val note: String? = null,
    val calculationVersion: Int = 2
)

data class CrankEvent(
    val id: Long = 0L,
    val timestampMs: Long,
    val restVoltageV: Float? = null,
    val minCrankVoltageV: Float? = null,
    val crankDurationMs: Int? = null,
    val altRecoveryMs: Int? = null,
    val idleLoadMinV: Float? = null,
    val outsideTempC: Float? = null,
    val coolantStartC: Int? = null
)

data class ParkingSession(
    val id: Long = 0L,
    val parkedAtMs: Long,
    val wokeAtMs: Long? = null,
    val voltageParkV: Float? = null,
    val voltageWakeV: Float? = null,
    val durationHours: Float? = null,
    val drainMvPerHour: Float? = null,
    val outsideTempC: Float? = null
)

data class WarmupEvent(
    val id: Long = 0L,
    val timestampMs: Long,
    val startCoolantC: Int,
    val outsideTempC: Float? = null,
    val secTo70c: Int? = null,
    val secTo85c: Int? = null,
    val kmTo85c: Float? = null,
    val steadyCoolantMedianC: Float? = null
)

data class AccelPoint(val elapsedMs: Int, val speedKmh: Float, val accelerationG: Float)

data class AccelRun(
    val id: Long = 0L,
    val runType: String, // "0_60" | "0_100" | "80_120" | "100_0"
    val timestampMs: Long,
    val manual: Boolean,
    val durationMs: Int,
    val split30Ms: Int? = null,
    val split60Ms: Int? = null,
    val split80Ms: Int? = null,
    val distanceM: Float? = null,
    val peakG: Float? = null,
    val outsideTempC: Float? = null,
    val coolantC: Int? = null,
    val fuelL: Int? = null,
    val maxRpm: Int? = null,
    val avgGasPct: Float? = null,
    val acOn: Boolean? = null,
    val slopePct: Float? = null,
    val wheelSlip: Boolean = false,
    val isValid: Boolean = true,
    val trace: List<AccelPoint> = emptyList()
)

data class ServiceItem(
    val id: Long = 0L,
    val name: String,
    val category: String, // oil | filter | brake | tires | insurance | other
    val lastDateMs: Long? = null,
    val lastOdoKm: Float? = null,
    val lastEngineHours: Float? = null,
    val intervalKm: Float? = null,
    val intervalHours: Float? = null,
    val intervalDays: Int? = null,
    val useAssyst: Boolean = false
)

data class JournalEntry(
    val id: Long = 0L,
    val timestampMs: Long,
    val odometerKm: Float? = null,
    val category: String, // service | anomaly | note | cost | contour
    val code: String? = null,
    val title: String,
    val details: String? = null,
    val cost: Float? = null
)

data class RouteCluster(
    val id: Long = 0L,
    val label: String,
    val startLat: Double,
    val startLon: Double,
    val endLat: Double,
    val endLon: Double,
    val tripCount: Int = 0,
    val avgDurationSec: Float? = null,
    val bestDurationSec: Int? = null,
    val avgL100: Float? = null,
    val winterL100: Float? = null,
    val summerL100: Float? = null
)

data class WheelRatioSample(
    val id: Long = 0L,
    val timestampMs: Long,
    val odometerKm: Float,
    val isCalibration: Boolean,
    val ratioFl: Float,
    val ratioFr: Float,
    val ratioRl: Float,
    val ratioRr: Float,
    val frontRearRatio: Float,
    val gpsSpeedRatio: Float? = null,
    val sampleCount: Int
)

data class ContourEvent(
    val id: Long = 0L,
    val timestampMs: Long,
    val odometerKm: Float? = null,
    val contour: String, // driver_door | passenger_door | hood | trunk
    val isOpen: Boolean
)

enum class AccelPhase { IDLE, WAIT_STOP, ARMED, RUNNING, DONE }

data class LiveAccelState(
    val phase: AccelPhase = AccelPhase.IDLE,
    val speedKmh: Float = 0f,
    val elapsedMs: Long = 0L,
    val peakG: Float = 0f,
    val currentG: Float = 0f,
    val lastRun: AccelRun? = null,
    val personalBest0To100Ms: Int? = null,
    val statusText: String = "Нажмите «Подготовить замер»",
    val wheelSlip: Boolean = false
)

data class TireStatus(
    val calibrated: Boolean = false,
    val sampleCount: Int = 0,
    val alertWheel: String? = null,
    val driftFlPct: Float = 0f,
    val driftFrPct: Float = 0f,
    val driftRlPct: Float = 0f,
    val driftRrPct: Float = 0f,
    val gpsSpeedRatio: Float? = null
)

data class BatteryHealthSummary(
    val lastRestV: Float? = null,
    val lastCrankMinV: Float? = null,
    val projected0cCrankV: Float? = null,
    val trendVPerMonth: Float? = null,
    val lastDrainMvPerHour: Float? = null,
    val warning: String? = null
)

data class ThermalHealthSummary(
    val lastWarmupSecTo85: Int? = null,
    val steadyCoolantMedianC: Float? = null,
    val warning: String? = null
)

data class RegressionSummary(
    val sampleCount: Int = 0,
    val cityL100: Float? = null,
    val highwayL100: Float? = null,
    val cityRangeKm: Int? = null,
    val highwayRangeKm: Int? = null,
    val daysUntilRefuel: Float? = null,
    val factorNote: String? = null
)

data class SmartJourneySummary(
    val active: Boolean = false,
    val startedAtMs: Long? = null,
    val lastActiveAtMs: Long? = null,
    val distanceKm: Float = 0f,
    val drivingSec: Int = 0,
    val stopSec: Int = 0,
    val stopCount: Int = 0,
    val segmentCount: Int = 0,
    val fuelUsedL: Float = 0f,
    val maxSpeedKmh: Float? = null,
    val avgL100: Float? = null,
    val lastStopOdoKm: Float? = null
)

data class JournalPeriodStats(
    val count: Int = 0,
    val distanceKm: Float = 0f,
    val durationSec: Long = 0L,
    val avgL100: Float? = null,
    val fuelCost: Float = 0f,
    val serviceCost: Float = 0f,
    val otherCost: Float = 0f,
    val purchaseCost: Float = 0f,
    val mileageKm: Float? = null,
    val firstTripMs: Long? = null
) {
    val operatingCost: Float get() = fuelCost + serviceCost + otherCost
    val totalCost: Float get() = operatingCost + purchaseCost
    val hasMileageCoverage: Boolean get() = mileageKm != null && mileageKm > 0f
    val costPerKm: Float? get() {
        val km = mileageKm
        return if (km != null && km > 0f && operatingCost > 0f) operatingCost / km else null
    }
}

data class JournalSummarySnapshot(
    val odometerKm: Float? = null,
    val fuelLiters: Int? = null,
    val outsideTempC: Float? = null,
    val engineHours: Float = 0f,
    val lowBeamHours: Float = 0f,
    val highBeamHours: Float = 0f,
    val fogHours: Float = 0f,
    val tripCount: Int = 0,
    val totalDistanceKm: Float = 0f,
    val avgTripKm: Float = 0f,
    val totalRoadHours: Float = 0f,
    val avgL100: Float? = null,
    val learnedL100: Float? = null,
    val costPerKm: Float? = null,
    val winterAlertActive: Boolean = false,
    val startedAfterBootDelay: Boolean = false,
    val currentTrip: TripRecord? = null,
    val smartJourney: SmartJourneySummary = SmartJourneySummary(),
    val battery: BatteryHealthSummary = BatteryHealthSummary(),
    val thermal: ThermalHealthSummary = ThermalHealthSummary(),
    val tires: TireStatus = TireStatus(),
    val regression: RegressionSummary = RegressionSummary(),
    val assystOilFactor: Float = 1.0f,
    val oilExtraWearKm: Float = 0f,
    val recentTrips: List<TripRecord> = emptyList(),
    val recentRefuels: List<RefuelRecord> = emptyList(),
    val recentCranks: List<CrankEvent> = emptyList(),
    val recentParking: List<ParkingSession> = emptyList(),
    val recentWarmups: List<WarmupEvent> = emptyList(),
    val recentRuns: List<AccelRun> = emptyList(),
    val wheelHistory: List<WheelRatioSample> = emptyList(),
    val serviceItems: List<ServiceItem> = emptyList(),
    val entries: List<JournalEntry> = emptyList(),
    val clusters: List<RouteCluster> = emptyList(),
    val contours: Map<String, ContourEvent> = emptyMap(),
    val passiveAccelEnabled: Boolean = true,
    val monthStats: JournalPeriodStats = JournalPeriodStats(),
    val yearStats: JournalPeriodStats = JournalPeriodStats(),
    val allStats: JournalPeriodStats = JournalPeriodStats(),
    val serviceComparison: String? = null,
    val accelLive: LiveAccelState = LiveAccelState()
)
