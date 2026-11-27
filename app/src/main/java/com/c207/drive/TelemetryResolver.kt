package com.c207.drive

data class CanCarState(
    val speedKmh: Int? = null,
    val rpm: Int? = null,
    val isParked: Boolean? = null,
    val seatbeltAlert: Boolean? = null,
    val doorFL: Boolean = false,
    val doorFR: Boolean = false,
    val doorRL: Boolean = false,
    val doorRR: Boolean = false,
    val trunkOpen: Boolean = false,
    val hoodOpen: Boolean = false,
    val outsideTempC: Float? = null,
    val fuelPercent: Int? = null,
    val rawHexDump: String = ""
)

data class TelemetryState(
    val speedKmh: Int? = null,
    val rpm: Int? = null,
    val isParked: Boolean = false,
    val weatherTempC: Int? = null,
    val weatherLabel: String = "",
    val canState: CanCarState = CanCarState()
)

object TelemetryResolver {
    fun resolveSpeedKmh(source: SpeedSource, canSpeed: Int?, gpsSpeed: Int?): Int? {
        return when (source) {
            SpeedSource.HIDDEN -> null
            SpeedSource.GPS_ONLY -> gpsSpeed?.takeIf { it >= 0 }
            SpeedSource.AUTO_CAN_GPS -> canSpeed?.takeIf { it >= 0 } ?: gpsSpeed?.takeIf { it >= 0 }
        }
    }

    fun parseRawCanInfo(bytes: ByteArray?): CanCarState {
        if (bytes == null || bytes.isEmpty()) return CanCarState()
        val hex = bytes.joinToString(" ") { "%02X".format(it) }
        return CanCarState(rawHexDump = hex)
    }
}
