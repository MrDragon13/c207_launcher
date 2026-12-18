package com.c207.drive.vehicle

import com.c207.drive.core.model.VehicleState

data class VehicleStatus(
    val speed: Int?,
    val speedFromGps: Boolean,
    val rpm: Int?
) {
    val hasCarReadings: Boolean
        get() = rpm != null || (speed != null && !speedFromGps)

    companion object {
        fun from(state: VehicleState): VehicleStatus = VehicleStatus(
            speed = state.speedKmh.value.takeIf { state.speedKmh.isUsable() },
            speedFromGps = state.speedKmh.source == "gps",
            rpm = state.rpm.value.takeIf { state.rpm.isUsable() }
        )
    }
}
