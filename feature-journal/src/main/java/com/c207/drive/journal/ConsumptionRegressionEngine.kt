package com.c207.drive.journal

import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Pure Kotlin Ridge-regularized OLS (`λ = 0.1`) consumption model:
 * `avgL100 ~ 1 + idleShare + outsideTempC + avgSpeedKmh + acShare + meanGasPct`.
 *
 * Falls back cleanly to a rolling weighted average when `n < 10` trips or if the
 * normal matrix is singular.
 */
object ConsumptionRegressionEngine {
    private const val TANK_LITERS = 66f
    private const val DEFAULT_L100 = 11.8f

    fun fit(
        trips: List<TripRecord>,
        currentFuelL: Int?,
        currentOutsideTempC: Float? = null,
        avgDailyKm: Float = 0f
    ): RegressionSummary {
        val valid = trips.filter {
            val l = it.avgL100
            l != null && l.isFinite() && l in 4f..35f && it.distanceKm >= 10f && it.durationSec >= 120 && it.calculationVersion >= 2
        }
        val fuel = currentFuelL?.takeIf { it in 0..72 }?.toFloat()

        if (valid.isEmpty()) return RegressionSummary(factorNote = "Накопление данных о расходе")

        val complete = valid.filter { it.outsideTempAvgC != null && it.avgSpeedKmh != null && it.acObserved && it.gasObserved }
        if (complete.size < 10 || currentOutsideTempC == null) {
            val meanL = if (valid.isNotEmpty()) {
                val wSum = valid.sumOf { it.distanceKm.toDouble() }
                if (wSum > 0.0) {
                    var weighted = 0.0
                    for (t in valid) {
                        val l100 = t.avgL100 ?: continue
                        weighted += (l100 * t.distanceKm).toDouble()
                    }
                    (weighted / wSum).toFloat()
                } else DEFAULT_L100
            } else DEFAULT_L100
            fun measuredAverage(group: List<TripRecord>): Float? {
                val distance = group.sumOf { it.distanceKm.toDouble() }
                if (group.size < 2 || distance < 20.0) return null
                var weighted = 0.0
                for (t in group) {
                    val l100 = t.avgL100 ?: continue
                    weighted += l100.toDouble() * t.distanceKm
                }
                return (weighted / distance).toFloat()
            }
            val cityL = measuredAverage(valid.filter { it.avgSpeedKmh?.let { speed -> speed <= 40f } == true })
            val hwyL = measuredAverage(valid.filter { it.avgSpeedKmh?.let { speed -> speed >= 65f } == true })
            val days = if (fuel != null && avgDailyKm > 1f) ((fuel / (meanL / 100f)) / avgDailyKm).coerceIn(0f, 60f) else null
            return RegressionSummary(
                sampleCount = valid.size,
                cityL100 = cityL,
                highwayL100 = hwyL,
                cityRangeKm = if (fuel != null && cityL != null) ((fuel / cityL) * 100f).roundToInt() else null,
                highwayRangeKm = if (fuel != null && hwyL != null) ((fuel / hwyL) * 100f).roundToInt() else null,
                daysUntilRefuel = days,
                factorNote = "Накопление сопоставимых поездок (${complete.size}/10) для модели расхода"
            )
        }

        // Design matrix columns: [1, idleShare, outsideTempC, avgSpeedKmh, acShare, meanGasPct]
        val p = 6
        val xtx = Array(p) { DoubleArray(p) }
        val xty = DoubleArray(p)
        for (t in complete) {
            val outsideTempAvgC = t.outsideTempAvgC ?: continue
            val avgSpeedKmh = t.avgSpeedKmh ?: continue
            val avgL100 = t.avgL100 ?: continue
            val x = doubleArrayOf(
                1.0,
                t.idleShare.toDouble(),
                outsideTempAvgC.toDouble(),
                avgSpeedKmh.toDouble(),
                t.acShare.toDouble(),
                t.meanGasPct.toDouble()
            )
            val y = avgL100.toDouble()
            for (i in 0 until p) {
                xty[i] += x[i] * y
                for (j in 0 until p) {
                    xtx[i][j] += x[i] * x[j]
                }
            }
        }
        // Ridge penalty (do not penalize intercept)
        val lambda = 0.1
        for (i in 1 until p) xtx[i][i] += lambda

        val beta = solveGaussian(xtx, xty) ?: return RegressionSummary(
            sampleCount = valid.size,
            factorNote = "Недостаточный разброс условий для регрессии"
        )

        val temp = currentOutsideTempC.toDouble()
        fun predict(idle: Double, avgSpeed: Double, ac: Double, gas: Double): Float {
            val raw = beta[0] + beta[1] * idle + beta[2] * temp + beta[3] * avgSpeed + beta[4] * ac + beta[5] * gas
            return if (raw.isFinite()) raw.toFloat().coerceIn(5.5f, 30f) else DEFAULT_L100
        }

        val cityL = predict(idle = 0.35, avgSpeed = 24.0, ac = 0.4, gas = 22.0)
        val hwyL = predict(idle = 0.03, avgSpeed = 95.0, ac = 0.4, gas = 16.0)
        val mixedL = (cityL * 0.65f + hwyL * 0.35f)
        val days = if (fuel != null && avgDailyKm > 1f) ((fuel / (mixedL / 100f)) / avgDailyKm).coerceIn(0f, 60f) else null

        val note = buildString {
            val bTemp = beta[2]
            if (abs(bTemp) >= 0.03) {
                append(String.format(java.util.Locale.US, "−10 °C: %+.1f л/100", -10.0 * bTemp))
            }
            val bIdle = beta[1]
            if (abs(bIdle) >= 0.5) {
                if (isNotEmpty()) append(" · ")
                append(String.format(java.util.Locale.US, "простой +10%%: %+.2f л", 0.1 * bIdle))
            }
            if (isEmpty()) append("Модель построена по ${complete.size} поездкам")
            else append(" · оценочная связь")
        }

        return RegressionSummary(
            sampleCount = valid.size,
            cityL100 = cityL,
            highwayL100 = hwyL,
            cityRangeKm = fuel?.let { ((it / cityL) * 100f).roundToInt().coerceAtMost(999) },
            highwayRangeKm = fuel?.let { ((it / hwyL) * 100f).roundToInt().coerceAtMost(999) },
            daysUntilRefuel = days,
            factorNote = note
        )
    }

    private fun solveGaussian(aIn: Array<DoubleArray>, bIn: DoubleArray): DoubleArray? {
        val n = bIn.size
        val a = Array(n) { r -> aIn[r].clone() }
        val b = bIn.clone()
        for (col in 0 until n) {
            var pivot = col
            var maxAbs = abs(a[col][col])
            for (r in col + 1 until n) {
                if (abs(a[r][col]) > maxAbs) {
                    maxAbs = abs(a[r][col])
                    pivot = r
                }
            }
            if (maxAbs < 1e-9) return null
            if (pivot != col) {
                val tmpRow = a[col]; a[col] = a[pivot]; a[pivot] = tmpRow
                val tmpB = b[col]; b[col] = b[pivot]; b[pivot] = tmpB
            }
            val diag = a[col][col]
            for (r in col + 1 until n) {
                val factor = a[r][col] / diag
                for (c in col until n) a[r][c] -= factor * a[col][c]
                b[r] -= factor * b[col]
            }
        }
        val x = DoubleArray(n)
        for (r in n - 1 downTo 0) {
            var sum = b[r]
            for (c in r + 1 until n) sum -= a[r][c] * x[c]
            x[r] = sum / a[r][r]
            if (!x[r].isFinite()) return null
        }
        return x
    }
}
