package com.c207.drive.vehicle.domain

import com.c207.drive.core.model.SignalQuality
import com.c207.drive.core.model.VehicleSignal

/**
 * Source-priority rules for merging vehicle observations.
 *
 * Mirrors the decision previously embedded in VehicleStateRepository:
 * - a VALID signal blocks a different source
 * - the same source may refresh an existing VALID signal
 */
object SourcePriorityPolicy {
    @Suppress("UNUSED_PARAMETER")
    fun <T> shouldApplyIncoming(
        current: VehicleSignal<T>,
        incomingSource: String,
        incomingVerified: Boolean
    ): Boolean {
        if (current.quality == SignalQuality.VALID && current.source != incomingSource) return false
        return true
    }

    @Suppress("UNUSED_PARAMETER")
    fun canRefreshMultiSource(
        current: VehicleSignal<*>,
        incomingSource: String,
        allowedSuffixes: Set<String>
    ): Boolean {
        // Exact repo rule: a VALID signal is only refreshable when its current owner
        // is within the allowed multi-source family. Same-tag refresh is included.
        if (current.quality == SignalQuality.VALID && allowedSuffixes.none { current.source.endsWith(it) }) {
            return false
        }
        return true
    }
}
