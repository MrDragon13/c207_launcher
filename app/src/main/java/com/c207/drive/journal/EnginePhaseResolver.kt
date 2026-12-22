package com.c207.drive.journal

enum class EnginePhase { OFF, ACC, CRANK, RUNNING, IDLE_STOP, STOPPED, UNKNOWN }

/**
 * Resolves ignition state, RPM and speed into an [EnginePhase].
 *
 * ECO Start/Stop stops the engine at a light with ignition still ON and near-zero speed;
 * that [EnginePhase.IDLE_STOP] state must stay distinct from a keyed-off [EnginePhase.STOPPED]
 * so trips are frozen instead of finished.
 */
internal object EnginePhaseResolver {
    fun resolve(ignition: String?, rpm: Int?, speedKmh: Float?): EnginePhase {
        val ign = ignition?.uppercase()
        when (ign) {
            "OFF" -> return EnginePhase.OFF
            "ACC" -> return EnginePhase.ACC
            "CRANK" -> return EnginePhase.CRANK
        }
        if (rpm == null) return EnginePhase.UNKNOWN
        if (rpm > 150) return EnginePhase.RUNNING
        return if (ign == "ON" && (speedKmh == null || speedKmh < 1f)) EnginePhase.IDLE_STOP else EnginePhase.STOPPED
    }
}
