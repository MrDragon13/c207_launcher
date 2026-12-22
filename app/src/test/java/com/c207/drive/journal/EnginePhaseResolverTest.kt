package com.c207.drive.journal

import org.junit.Assert.assertEquals
import org.junit.Test

class EnginePhaseResolverTest {
    @Test
    fun `maps ignition and rpm to phases`() {
        assertEquals(EnginePhase.OFF, EnginePhaseResolver.resolve("OFF", 0, 0f))
        assertEquals(EnginePhase.ACC, EnginePhaseResolver.resolve("ACC", 0, 0f))
        assertEquals(EnginePhase.CRANK, EnginePhaseResolver.resolve("CRANK", 300, 0f))
        assertEquals(EnginePhase.RUNNING, EnginePhaseResolver.resolve("ON", 800, 0f))
        assertEquals(EnginePhase.RUNNING, EnginePhaseResolver.resolve(null, 800, 0f))
        assertEquals(EnginePhase.IDLE_STOP, EnginePhaseResolver.resolve("ON", 0, 0f))
        assertEquals(EnginePhase.IDLE_STOP, EnginePhaseResolver.resolve("ON", 37, null))
        assertEquals(EnginePhase.STOPPED, EnginePhaseResolver.resolve("ON", 0, 12f))
        assertEquals(EnginePhase.STOPPED, EnginePhaseResolver.resolve(null, 0, 0f))
        assertEquals(EnginePhase.UNKNOWN, EnginePhaseResolver.resolve("ON", null, 0f))
    }

    @Test
    fun `ignition matching is case insensitive and pre-start states outrank rpm`() {
        assertEquals(EnginePhase.OFF, EnginePhaseResolver.resolve("off", 800, 0f))
        assertEquals(EnginePhase.ACC, EnginePhaseResolver.resolve("acc", 800, 0f))
        assertEquals(EnginePhase.CRANK, EnginePhaseResolver.resolve("crank", 800, 0f))
        assertEquals(EnginePhase.IDLE_STOP, EnginePhaseResolver.resolve("on", 100, null))

        assertEquals(EnginePhase.OFF, EnginePhaseResolver.resolve("OFF", 800, 0f))
        assertEquals(EnginePhase.ACC, EnginePhaseResolver.resolve("ACC", null, 0f))
        assertEquals(EnginePhase.CRANK, EnginePhaseResolver.resolve("CRANK", null, 0f))
    }

    @Test
    fun `rpm threshold idle stop speed boundary and unknown rpm`() {
        assertEquals(EnginePhase.RUNNING, EnginePhaseResolver.resolve("ON", 151, 0f))
        assertEquals(EnginePhase.IDLE_STOP, EnginePhaseResolver.resolve("ON", 150, 0.5f))
        assertEquals(EnginePhase.IDLE_STOP, EnginePhaseResolver.resolve("ON", 0, null))
        assertEquals(EnginePhase.STOPPED, EnginePhaseResolver.resolve("ON", 150, 1f))
        assertEquals(EnginePhase.STOPPED, EnginePhaseResolver.resolve(null, 150, 0f))
        assertEquals(EnginePhase.UNKNOWN, EnginePhaseResolver.resolve(null, null, 0f))
    }
}
