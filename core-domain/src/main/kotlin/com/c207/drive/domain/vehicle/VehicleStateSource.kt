package com.c207.drive.domain.vehicle

import com.c207.drive.core.model.VehicleState

interface VehicleStateSource {
    fun currentState(): VehicleState
}
