package com.c207.drive

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Handler
import android.os.Looper
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

class TelemetryController(
    private val context: Context,
    private var speedSource: SpeedSource,
    private val onStateChanged: (TelemetryState) -> Unit
) {
    private val locationManager = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
    private val mainHandler = Handler(Looper.getMainLooper())
    private val ioExecutor = Executors.newSingleThreadExecutor()

    private var gpsSpeedKmh: Int? = null
    private var lastLat: Double? = null
    private var lastLon: Double? = null
    private var lastWeatherFetchMs = 0L
    private var currentState = TelemetryState()

    private val gpsListener = LocationListener { loc: Location ->
        gpsSpeedKmh = if (loc.hasSpeed()) (loc.speed * 3.6f).toInt().coerceAtLeast(0) else 0
        lastLat = loc.latitude
        lastLon = loc.longitude
        maybeFetchWeather(loc.latitude, loc.longitude)
        emitState()
    }

    fun start() {
        val hasFine = context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (hasFine) {
            runCatching {
                locationManager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 1f, gpsListener, Looper.getMainLooper())
                locationManager.getLastKnownLocation(LocationManager.GPS_PROVIDER)?.let {
                    lastLat = it.latitude
                    lastLon = it.longitude
                    maybeFetchWeather(it.latitude, it.longitude)
                }
            }
        }
        emitState()
    }

    fun stop() {
        runCatching { locationManager.removeUpdates(gpsListener) }
    }

    fun updateSpeedSource(source: SpeedSource) {
        speedSource = source
        emitState()
    }

    fun updateCanState(can: CanCarState) {
        currentState = currentState.copy(
            rpm = can.rpm ?: currentState.rpm,
            isParked = can.isParked ?: ((TelemetryResolver.resolveSpeedKmh(speedSource, can.speedKmh, gpsSpeedKmh) ?: 0) == 0),
            canState = can
        )
        emitState()
    }

    private fun emitState() {
        val resolvedSpeed = TelemetryResolver.resolveSpeedKmh(speedSource, currentState.canState.speedKmh, gpsSpeedKmh)
        val parked = currentState.canState.isParked ?: ((resolvedSpeed ?: 0) == 0)
        currentState = currentState.copy(speedKmh = resolvedSpeed, isParked = parked)
        onStateChanged(currentState)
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
                        currentState = currentState.copy(weatherTempC = temp, weatherLabel = "${temp}°C")
                        onStateChanged(currentState)
                    }
                }
            }
        }
    }
}
