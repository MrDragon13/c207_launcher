package com.c207.drive

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Handler
import android.os.Looper
import com.c207.drive.core.model.VehicleState
import com.c207.drive.vehicle.VehicleStateRepository
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

class TelemetryController(
    private val context: Context,
    private var speedSource: SpeedSource,
    private val onStateChanged: (TelemetryState) -> Unit,
    private val onVehicleStateChanged: (VehicleState) -> Unit = {}
) {
    private val locationManager = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
    private val mainHandler = Handler(Looper.getMainLooper())
    private val ioExecutor = Executors.newSingleThreadExecutor()
    private val vehicleRepo = VehicleStateRepository(speedSource)

    private var gpsSpeedKmh: Int? = null
    private var lastWeatherFetchMs = 0L
    private var currentState = TelemetryState()

    private val gpsListener = LocationListener { loc: Location ->
        // P0 fix: if Location.hasSpeed() is false, speed is unknown (null), never 0
        gpsSpeedKmh = if (loc.hasSpeed()) (loc.speed * 3.6f).toInt().coerceAtLeast(0) else null
        vehicleRepo.onGpsSpeed(gpsSpeedKmh)
        maybeFetchWeather(loc.latitude, loc.longitude)
        emitState()
    }

    fun start() {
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
        runCatching { locationManager.removeUpdates(gpsListener) }
    }

    fun updateSpeedSource(source: SpeedSource) {
        speedSource = source
        vehicleRepo.updateSpeedSource(source)
        emitState()
    }

    fun updateCanState(can: CanCarState) {
        can.speedKmh?.let { vehicleRepo.onCanSpeed(it) }
        can.rpm?.let { vehicleRepo.onCanRpm(it) }
        can.seatbeltAlert?.let { vehicleRepo.onSeatbelt(it) }
        if (can.rawHexDump.isNotEmpty()) {
            val bytes = can.rawHexDump.split(" ").mapNotNull { it.toIntOrNull(16)?.toByte() }.toByteArray()
            vehicleRepo.onRawCanBytes(bytes)
        }
        currentState = currentState.copy(
            rpm = can.rpm ?: currentState.rpm,
            isParked = can.isParked == true,
            canState = can
        )
        emitState()
    }

    fun onCamera360Changed(active: Boolean) {
        vehicleRepo.onCamera360Changed(active)
        onVehicleStateChanged(vehicleRepo.currentState())
    }

    fun currentVehicleState(): VehicleState = vehicleRepo.currentState()

    private fun emitState() {
        val resolvedSpeed = TelemetryResolver.resolveSpeedKmh(speedSource, currentState.canState.speedKmh, gpsSpeedKmh)
        // P0 fix: never infer parkGear from speed == 0 or null
        val parked = currentState.canState.isParked == true
        currentState = currentState.copy(speedKmh = resolvedSpeed, isParked = parked)
        onStateChanged(currentState)
        onVehicleStateChanged(vehicleRepo.currentState())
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
                        val label = "${temp}°C"
                        vehicleRepo.onWeatherUpdated(temp, label)
                        currentState = currentState.copy(weatherTempC = temp, weatherLabel = label)
                        onStateChanged(currentState)
                        onVehicleStateChanged(vehicleRepo.currentState())
                    }
                }
            }
        }
    }
}
