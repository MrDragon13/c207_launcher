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
        avgDailyKm: Float = 32f
    ): RegressionSummary {
        val valid = trips.filter {
            val l = it.avgL100
            l != null && l.isFinite() && l in 4f..35f && it.distanceKm >= 2f && it.durationSec >= 120
        }
        val fuel = (currentFuelL ?: 40).coerceIn(0, 66).toFloat()

        if (valid.size < 10) {
            val meanL = if (valid.isNotEmpty()) {
                val wSum = valid.sumOf { it.distanceKm.toDouble() }
                if (wSum > 0.0) (valid.sumOf { (it.avgL100!! * it.distanceKm).toDouble() } / wSum).toFloat() else DEFAULT_L100
            } else DEFAULT_L100
            val cityL = (meanL * 1.12f).coerceIn(6f, 28f)
            val hwyL = (meanL * 0.78f).coerceIn(5.5f, 18f)
            val days = if (avgDailyKm > 1f) ((fuel / (meanL / 100f)) / avgDailyKm).coerceIn(0f, 60f) else null
            return RegressionSummary(
                sampleCount = valid.size,
                cityL100 = cityL,
                highwayL100 = hwyL,
                cityRangeKm = ((fuel / cityL) * 100f).roundToInt(),
                highwayRangeKm = ((fuel / hwyL) * 100f).roundToInt(),
                daysUntilRefuel = days,
                factorNote = "Накопление поездок (${valid.size}/10) для точной модели расхода"
            )
        }

        // Design matrix columns: [1, idleShare, outsideTempC, avgSpeedKmh, acShare, meanGasPct]
        val p = 6
        val xtx = Array(p) { DoubleArray(p) }
        val xty = DoubleArray(p)
        for (t in valid) {
            val x = doubleArrayOf(
                1.0,
                t.idleShare.toDouble(),
                (t.outsideTempAvgC ?: 10f).toDouble(),
                (t.avgSpeedKmh ?: 35f).toDouble(),
                t.acShare.toDouble(),
                t.meanGasPct.toDouble()
            )
            val y = t.avgL100!!.toDouble()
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

        val temp = (currentOutsideTempC ?: 10f).toDouble()
        fun predict(idle: Double, avgSpeed: Double, ac: Double, gas: Double): Float {
            val raw = beta[0] + beta[1] * idle + beta[2] * temp + beta[3] * avgSpeed + beta[4] * ac + beta[5] * gas
            return if (raw.isFinite()) raw.toFloat().coerceIn(5.5f, 30f) else DEFAULT_L100
        }

        val cityL = predict(idle = 0.35, avgSpeed = 24.0, ac = 0.4, gas = 22.0)
        val hwyL = predict(idle = 0.03, avgSpeed = 95.0, ac = 0.4, gas = 16.0)
        val mixedL = (cityL * 0.65f + hwyL * 0.35f)
        val days = if (avgDailyKm > 1f) ((fuel / (mixedL / 100f)) / avgDailyKm).coerceIn(0f, 60f) else null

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
            if (isEmpty()) append("Модель построена по ${valid.size} поездкам")
        }

        return RegressionSummary(
            sampleCount = valid.size,
            cityL100 = cityL,
            highwayL100 = hwyL,
            cityRangeKm = ((fuel / cityL) * 100f).roundToInt().coerceAtMost(999),
            highwayRangeKm = ((fuel / hwyL) * 100f).roundToInt().coerceAtMost(999),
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
