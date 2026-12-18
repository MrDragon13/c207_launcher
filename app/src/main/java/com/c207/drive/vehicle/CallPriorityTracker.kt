package com.c207.drive.vehicle

import android.media.AudioManager

internal class CallPriorityTracker {
    private var androidCallActive = false
    private var bluetoothCallActive = false

    val active: Boolean
        get() = androidCallActive || bluetoothCallActive

    fun updateAudioMode(mode: Int) {
        androidCallActive = when (mode) {
            AudioManager.MODE_RINGTONE,
            AudioManager.MODE_IN_CALL,
            AudioManager.MODE_CALL_SCREENING,
            AudioManager.MODE_CALL_REDIRECT -> true
            else -> false
        }
    }

    fun updateBluetoothStatus(status: Int?) {
        when (status) {
            in 0..3 -> bluetoothCallActive = false
            // ZXW EventCenter handles 4 and 5 as call setup and 6 as an active call.
            in 4..6 -> bluetoothCallActive = true
        }
    }
}
