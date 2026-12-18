package com.c207.drive.vehicle

import android.media.AudioManager
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CallPriorityTrackerTest {
    @Test
    fun communicationAudioAloneDoesNotSuspendCockpit() {
        val priority = CallPriorityTracker()
        priority.updateAudioMode(AudioManager.MODE_IN_COMMUNICATION)
        assertFalse(priority.active)
        priority.updateBluetoothStatus(5)
        assertTrue(priority.active)
        priority.updateBluetoothStatus(3)
        assertFalse(priority.active)
    }

    @Test
    fun eitherCallSourceCanKeepPriorityUntilItEnds() {
        val priority = CallPriorityTracker()
        priority.updateAudioMode(AudioManager.MODE_RINGTONE)
        priority.updateBluetoothStatus(4)
        priority.updateBluetoothStatus(6)
        priority.updateBluetoothStatus(255)
        priority.updateAudioMode(AudioManager.MODE_NORMAL)
        assertTrue(priority.active)

        priority.updateAudioMode(AudioManager.MODE_IN_CALL)
        priority.updateBluetoothStatus(1)
        assertTrue(priority.active)
        priority.updateAudioMode(AudioManager.MODE_NORMAL)
        assertFalse(priority.active)
    }
}
