package com.c207.drive.media

internal enum class PlaybackEvent { PLAYBACK_STARTED, USER_PAUSED }

internal class PlaybackTransitionTracker(private val isPauseExempt: () -> Boolean) {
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
                val internal = internalPausePending
                internalPausePending = false
                return if (internal || isPauseExempt()) null else PlaybackEvent.USER_PAUSED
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
