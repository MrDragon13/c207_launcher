package com.c207.drive.journal

import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** Privacy-first local GPS start/end route clustering (350 m Haversine radius). */
object RouteClusterer {
    const val CLUSTER_RADIUS_M = 350.0

    fun haversineMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val r = 6_371_000.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2) * sin(dLat / 2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) *
            sin(dLon / 2) * sin(dLon / 2)
        return 2.0 * r * atan2(sqrt(a), sqrt(1.0 - a))
    }

    fun assignCluster(trip: TripRecord, existing: List<RouteCluster>): RouteCluster? {
        val sLat = trip.startLat ?: return null
        val sLon = trip.startLon ?: return null
        val eLat = trip.endLat ?: return null
        val eLon = trip.endLon ?: return null
        val match = existing.firstOrNull { c ->
            (haversineMeters(sLat, sLon, c.startLat, c.startLon) <= CLUSTER_RADIUS_M &&
                haversineMeters(eLat, eLon, c.endLat, c.endLon) <= CLUSTER_RADIUS_M) ||
            (haversineMeters(sLat, sLon, c.endLat, c.endLon) <= CLUSTER_RADIUS_M &&
                haversineMeters(eLat, eLon, c.startLat, c.startLon) <= CLUSTER_RADIUS_M)
        }
        return if (match != null) {
            val n = match.tripCount + 1
            val avgDur = ((match.avgDurationSec ?: trip.durationSec.toFloat()) * match.tripCount + trip.durationSec) / n
            val bestDur = minOf(match.bestDurationSec ?: trip.durationSec, trip.durationSec)
            val avgL = trip.avgL100?.let { v ->
                if (match.avgL100 == null) v else (match.avgL100 * (n - 1) + v) / n
            } ?: match.avgL100
            val winter = trip.avgL100?.takeIf { (trip.outsideTempAvgC ?: 20f) <= 5f }?.let { v ->
                if (match.winterL100 == null) v else (match.winterL100 + v) / 2f
            } ?: match.winterL100
            val summer = trip.avgL100?.takeIf { (trip.outsideTempAvgC ?: 0f) >= 15f }?.let { v ->
                if (match.summerL100 == null) v else (match.summerL100 + v) / 2f
            } ?: match.summerL100
            match.copy(
                tripCount = n,
                avgDurationSec = avgDur,
                bestDurationSec = bestDur,
                avgL100 = avgL,
                winterL100 = winter,
                summerL100 = summer
            )
        } else {
            RouteCluster(
                label = "Маршрут #${existing.size + 1}",
                startLat = sLat, startLon = sLon, endLat = eLat, endLon = eLon,
                tripCount = 1,
                avgDurationSec = trip.durationSec.toFloat(),
                bestDurationSec = trip.durationSec,
                avgL100 = trip.avgL100,
                winterL100 = trip.avgL100?.takeIf { (trip.outsideTempAvgC ?: 20f) <= 5f },
                summerL100 = trip.avgL100?.takeIf { (trip.outsideTempAvgC ?: 0f) >= 15f }
            )
        }
    }
}
