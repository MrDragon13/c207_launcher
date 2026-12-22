package com.c207.drive.media

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AccSleepSessionGateTest {
    @Test
    fun `observed awake to sleeping edge reports start`() {
        val gate = AccSleepSessionGate()
        assertFalse(gate.onOemAccSleepState(false))
        assertTrue(gate.onOemAccSleepState(true))
    }

    @Test
    fun `repeated sleeping broadcast reports no start`() {
        val gate = AccSleepSessionGate()
        gate.onOemAccSleepState(false)
        assertTrue(gate.onOemAccSleepState(true))
        assertFalse(gate.onOemAccSleepState(true))
        assertFalse(gate.onOemAccSleepState(true))
    }

    @Test
    fun `awake after sleep reports no start and next sleep edge reports start`() {
        val gate = AccSleepSessionGate()
        gate.onOemAccSleepState(false)
        assertTrue(gate.onOemAccSleepState(true))
        assertFalse(gate.onOemAccSleepState(false))
        assertFalse(gate.onOemAccSleepState(false))
        assertTrue(gate.onOemAccSleepState(true))
    }

    @Test
    fun `sync sleeping reports no start and suppresses repeated sleeping broadcast`() {
        val gate = AccSleepSessionGate()
        gate.sync(true)
        assertFalse(gate.onOemAccSleepState(true))
        assertFalse(gate.onOemAccSleepState(false))
    }

    @Test
    fun `sync sleeping then awake allows next observed sleep`() {
        val gate = AccSleepSessionGate()
        gate.sync(true)
        gate.sync(false)
        assertFalse(gate.onOemAccSleepState(false))
        assertTrue(gate.onOemAccSleepState(true))
    }

    @Test
    fun `sync awake and initial state never report start`() {
        val gate = AccSleepSessionGate()
        assertFalse(gate.onOemAccSleepState(false))
        gate.sync(false)
        assertFalse(gate.onOemAccSleepState(false))
        assertTrue(gate.onOemAccSleepState(true))
    }
}
