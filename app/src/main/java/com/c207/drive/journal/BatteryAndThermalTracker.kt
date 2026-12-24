package com.c207.drive.journal

import kotlin.math.abs

/**
 * Tracks starter crank voltage sags, alternator recovery, parasitic parking
 * drain (`mV/h`), and coolant warmup / thermostat steady-state drift.
 */
class BatteryAndThermalTracker {
    // Crank state
    private var lastIgnition: String? = null
    private var restVoltageV: Float? = null
    private var crankStartMs: Long = 0L
    private var minCrankV: Float? = null
    private var crankOutsideC: Float? = null
    private var crankCoolantC: Int? = null
    private var awaitingAltRecovery = false
    private var altRecoveryStartMs: Long = 0L
    private var pendingCrank: CrankEvent? = null
    private var idleLoadMinV: Float? = null

    // Parking state
    private var parkedAtMs: Long? = null
    private var parkedVoltageV: Float? = null
    private var parkedOutsideC: Float? = null
    private var wakePendingAtMs: Long? = null

    // Warmup state
    private var warmupStartMs: Long = 0L
    private var warmupStartCoolant: Int? = null
    private var warmupStartOdo: Float? = null
    private var warmupOutsideC: Float? = null
    private var secTo70: Int? = null
    private var secTo85: Int? = null
    private var kmTo85: Float? = null
    private val steadySamples = ArrayList<Int>(64)

    data class Output(
        val crankEvent: CrankEvent? = null,
        val parkingSession: ParkingSession? = null,
        val warmupEvent: WarmupEvent? = null
    )

    fun onSample(
        nowMs: Long,
        ignition: String?,
        voltageV: Float?,
        rpm: Int?,
        coolantC: Int?,
        outsideTempC: Float?,
        odometerKm: Float?,
        lowBeamOn: Boolean,
        acOn: Boolean
    ): Output {
        var outCrank: CrankEvent? = null
        var outPark: ParkingSession? = null
        var outWarmup: WarmupEvent? = null

        val v = voltageV?.takeIf { it.isFinite() && it in 6f..17f }

        // Parking drain tracking
        val parkedAtSnapshot = parkedAtMs
        if (ignition == "OFF") {
            wakePendingAtMs = null
            if (parkedAtSnapshot == null) {
                parkedAtMs = nowMs
                parkedVoltageV = v
                parkedOutsideC = outsideTempC
            } else if (v != null && parkedVoltageV == null) {
                parkedVoltageV = v
            }
        } else if (parkedAtSnapshot != null && (ignition == "ON" || ignition == "ACC" || ignition == "CRANK")) {
            val wake = wakePendingAtMs ?: nowMs.also { wakePendingAtMs = it }
            val comparable = ignition != "CRANK" && rpm?.let { it < 100 } == true && v != null && parkedVoltageV != null
            val complete = comparable || ignition == "CRANK" || (rpm ?: 0) > 150 || nowMs - wake > 5_000L
            val durH = (wake - parkedAtSnapshot) / 3_600_000f
            if (complete && durH >= 0.5f) {
                val parkedV = parkedVoltageV
                val wakeV = v
                val drainMvH = if (comparable && parkedV != null && wakeV != null) ((parkedV - wakeV) * 1000f) / durH else null
                outPark = ParkingSession(
                    parkedAtMs = parkedAtSnapshot,
                    wokeAtMs = wake,
                    voltageParkV = parkedVoltageV,
                    voltageWakeV = v.takeIf { comparable },
                    durationHours = durH,
                    drainMvPerHour = drainMvH,
                    outsideTempC = parkedOutsideC ?: outsideTempC
                )
            }
            if (complete) { parkedAtMs = null; parkedVoltageV = null; parkedOutsideC = null; wakePendingAtMs = null }
        }

        // Rest voltage before crank
        if (v != null && (ignition == "OFF" || ignition == "ACC") && (rpm ?: 0) < 100) {
            restVoltageV = v
        }

        // Crank cycle
        if (ignition == "CRANK") {
            if (lastIgnition != "CRANK") {
                crankStartMs = nowMs
                minCrankV = v
                crankOutsideC = outsideTempC
                crankCoolantC = coolantC
                idleLoadMinV = null
            } else if (v != null) {
                val prevMinCrankV = minCrankV
                if (prevMinCrankV == null || v < prevMinCrankV) {
                    minCrankV = v
                }
            }
        } else if (lastIgnition == "CRANK" && crankStartMs > 0L) {
            val dur = (nowMs - crankStartMs).toInt().coerceIn(0, 20_000)
            pendingCrank = CrankEvent(
                timestampMs = crankStartMs,
                restVoltageV = restVoltageV,
                minCrankVoltageV = minCrankV,
                crankDurationMs = dur,
                outsideTempC = crankOutsideC,
                coolantStartC = crankCoolantC
            )
            awaitingAltRecovery = true
            altRecoveryStartMs = nowMs
            crankStartMs = 0L
        }

        val pendingCrankSnapshot = pendingCrank
        if (awaitingAltRecovery && pendingCrankSnapshot != null) {
            if (v != null && v >= 14.0f) {
                val recMs = (nowMs - altRecoveryStartMs).toInt().coerceAtLeast(0)
                outCrank = pendingCrankSnapshot.copy(altRecoveryMs = recMs, idleLoadMinV = idleLoadMinV)
                pendingCrank = null; awaitingAltRecovery = false
            } else if (nowMs - altRecoveryStartMs > 30_000L) {
                outCrank = pendingCrankSnapshot.copy(idleLoadMinV = idleLoadMinV)
                pendingCrank = null; awaitingAltRecovery = false
            }
        }
        if ((rpm ?: 0) in 450..850 && (lowBeamOn || acOn) && v != null) {
            val prevIdleLoadMinV = idleLoadMinV
            if (prevIdleLoadMinV == null || v < prevIdleLoadMinV) idleLoadMinV = v
        }
        lastIgnition = ignition

        // Coolant warmup tracking
        if (coolantC != null && (rpm ?: 0) > 150) {
            if (warmupStartCoolant == null) {
                if (coolantC < 50) {
                    warmupStartMs = nowMs
                    warmupStartCoolant = coolantC
                    warmupStartOdo = odometerKm
                    warmupOutsideC = outsideTempC
                    secTo70 = null; secTo85 = null; kmTo85 = null
                    steadySamples.clear()
                }
            } else {
                val elapsed = ((nowMs - warmupStartMs) / 1000L).toInt().coerceAtLeast(0)
                if (secTo70 == null && coolantC >= 70) secTo70 = elapsed
                if (secTo85 == null && coolantC >= 85) {
                    secTo85 = elapsed
                    val startOdo = warmupStartOdo
                    kmTo85 = if (startOdo != null && odometerKm != null && odometerKm >= startOdo) {
                        odometerKm - startOdo
                    } else null
                }
                val reached85Sec = secTo85
                if (reached85Sec != null && elapsed >= reached85Sec + 180 && steadySamples.size < 64) {
                    steadySamples.add(coolantC)
                }
            }
        } else if (warmupStartCoolant != null && (ignition == "OFF" || (rpm ?: 0) < 50 && steadySamples.size >= 5)) {
            outWarmup = buildWarmupEvent()
            warmupStartCoolant = null
        }

        return Output(outCrank, outPark, outWarmup)
    }

    fun flushWarmup(): WarmupEvent? {
        if (warmupStartCoolant == null) return null
        val ev = buildWarmupEvent()
        warmupStartCoolant = null
        return ev
    }

    fun parkingCheckpoint(): String = listOf(parkedAtMs ?: "", parkedVoltageV ?: "", parkedOutsideC ?: "").joinToString("|")

    fun restoreParking(raw: String?) {
        val fields = raw.orEmpty().split('|')
        parkedAtMs = fields.getOrNull(0)?.toLongOrNull()
        parkedVoltageV = fields.getOrNull(1)?.toFloatOrNull()?.takeIf { it.isFinite() && it in 6f..17f }
        parkedOutsideC = fields.getOrNull(2)?.toFloatOrNull()?.takeIf { it.isFinite() }
        wakePendingAtMs = null
    }

    private fun buildWarmupEvent(): WarmupEvent? {
        val startCoolant = warmupStartCoolant ?: return null
        val median = if (steadySamples.isNotEmpty()) {
            val s = steadySamples.sorted()
            s[s.size / 2].toFloat()
        } else null
        return WarmupEvent(
            timestampMs = warmupStartMs,
            startCoolantC = startCoolant,
            outsideTempC = warmupOutsideC,
            secTo70c = secTo70,
            secTo85c = secTo85,
            kmTo85c = kmTo85,
            steadyCoolantMedianC = median
        )
    }

    companion object {
        fun summarizeBattery(cranks: List<CrankEvent>, parking: List<ParkingSession>): BatteryHealthSummary {
            val latest = cranks.firstOrNull()
            val lastDrain = parking.firstOrNull { it.drainMvPerHour != null }?.drainMvPerHour
            var projected0c: Float? = null
            var trendPerMonth: Float? = null
            val valid = cranks.filter { it.minCrankVoltageV != null }
            if (valid.size >= 12) {
                val baseMs = valid.minOf { it.timestampMs }
                val xs = valid.map { ((it.timestampMs - baseMs) / 86_400_000.0) }
                val ys = valid.mapNotNull { it.minCrankVoltageV?.toDouble() }
                if (ys.size == xs.size) {
                    val meanX = xs.average(); val meanY = ys.average()
                    var num = 0.0; var den = 0.0
                    for (i in xs.indices) {
                        val dx = xs[i] - meanX
                        num += dx * (ys[i] - meanY)
                        den += dx * dx
                    }
                    if (den > 1e-6) {
                        val slopePerDay = num / den
                        trendPerMonth = (slopePerDay * 30.0).toFloat()
                    }
                }
                projected0c = valid.mapNotNull { c ->
                    val crankV = c.minCrankVoltageV ?: return@mapNotNull null
                    val temp = c.outsideTempC ?: return@mapNotNull null
                    crankV - (temp * 0.015f)
                }.takeIf { it.isNotEmpty() }?.average()?.toFloat()
            }
            val warn = when {
                (latest?.minCrankVoltageV ?: 12f) < 10.5f -> "Низкая прокрутка АКБ (< 10.5 В)"
                (projected0c ?: 12f) < 10.5f -> "Тренд деградации АКБ при 0 °C"
                (lastDrain ?: 0f) > 15f && (parking.firstOrNull()?.durationHours ?: 0f) >= 12f ->
                    "Высокий саморазряд на стоянке (${"%.1f".format(lastDrain)} мВ/ч)"
                else -> null
            }
            return BatteryHealthSummary(
                lastRestV = latest?.restVoltageV,
                lastCrankMinV = latest?.minCrankVoltageV,
                projected0cCrankV = projected0c,
                trendVPerMonth = trendPerMonth,
                lastDrainMvPerHour = lastDrain,
                warning = warn
            )
        }

        fun summarizeThermal(warmups: List<WarmupEvent>): ThermalHealthSummary {
            val latest = warmups.firstOrNull()
            val recentMedians = warmups.take(3).mapNotNull { it.steadyCoolantMedianC }
            val avgSteady = recentMedians.takeIf { it.isNotEmpty() }?.average()?.toFloat()
            val warn = if (recentMedians.size >= 3 && recentMedians.all { it < 80f }) {
                "Низкая рабочая ОЖ (${"%.0f".format(avgSteady)} °C) — проверьте термостат"
            } else null
            return ThermalHealthSummary(
                lastWarmupSecTo85 = latest?.secTo85c,
                steadyCoolantMedianC = avgSteady,
                warning = warn
            )
        }
    }
}
