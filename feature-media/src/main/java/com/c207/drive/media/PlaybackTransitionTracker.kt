package com.c207.drive.media

enum class PlaybackEvent { PLAYBACK_STARTED, USER_PAUSED }

class PlaybackTransitionTracker(private val isPauseExempt: () -> Boolean) {
    private var lastPlaying: Boolean? = null
    private var internalPausePending = false

    fun onState(isPlaying: Boolean, isPaused: Boolean): PlaybackEvent? {
        if (isPlaying) {
            val was = lastPlaying
            lastPlaying = true
            internalPausePending = false
            return if (was != true) PlaybackEvent.PLAYBACK_STARTED else null
        }
        if (isPaused) {
            val was = lastPlaying
            lastPlaying = false
            if (was == true) {
                val wasInternalPause = internalPausePending
                internalPausePending = false
                return if (wasInternalPause || isPauseExempt()) null else PlaybackEvent.USER_PAUSED
            }
            internalPausePending = false
            return null
        }
        lastPlaying = false
        internalPausePending = false
        return null
    }

    fun noteInternalPause() {
        internalPausePending = true
    }

    fun reset() {
        lastPlaying = null
        internalPausePending = false
    }
}
