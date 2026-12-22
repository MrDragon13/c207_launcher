package com.c207.drive.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlaybackTransitionTrackerTest {
    @Test
    fun `playing to paused reports user pause`() {
        val tracker = PlaybackTransitionTracker { false }
        assertEquals(PlaybackEvent.PLAYBACK_STARTED, tracker.onState(isPlaying = true, isPaused = false))
        assertEquals(PlaybackEvent.USER_PAUSED, tracker.onState(isPlaying = false, isPaused = true))
    }

    @Test
    fun `internal pause is not a user pause`() {
        val tracker = PlaybackTransitionTracker { false }
        assertEquals(PlaybackEvent.PLAYBACK_STARTED, tracker.onState(isPlaying = true, isPaused = false))
        tracker.noteInternalPause()
        assertNull(tracker.onState(isPlaying = false, isPaused = true))
        assertEquals(PlaybackEvent.PLAYBACK_STARTED, tracker.onState(isPlaying = true, isPaused = false))
        assertEquals(PlaybackEvent.USER_PAUSED, tracker.onState(isPlaying = false, isPaused = true))
    }

    @Test
    fun `exempt pause is not a user pause`() {
        val tracker = PlaybackTransitionTracker { true }
        assertEquals(PlaybackEvent.PLAYBACK_STARTED, tracker.onState(isPlaying = true, isPaused = false))
        assertNull(tracker.onState(isPlaying = false, isPaused = true))
    }

    @Test
    fun `paused to playing reports playback started`() {
        val tracker = PlaybackTransitionTracker { false }
        assertEquals(PlaybackEvent.PLAYBACK_STARTED, tracker.onState(isPlaying = true, isPaused = false))
        assertEquals(PlaybackEvent.USER_PAUSED, tracker.onState(isPlaying = false, isPaused = true))
        assertEquals(PlaybackEvent.PLAYBACK_STARTED, tracker.onState(isPlaying = true, isPaused = false))
    }

    @Test
    fun `initial paused state is not a user pause`() {
        val tracker = PlaybackTransitionTracker { false }
        assertNull(tracker.onState(isPlaying = false, isPaused = true))
    }

    @Test
    fun `initial playing state reports playback started`() {
        val tracker = PlaybackTransitionTracker { false }
        assertEquals(PlaybackEvent.PLAYBACK_STARTED, tracker.onState(isPlaying = true, isPaused = false))
        assertNull(tracker.onState(isPlaying = true, isPaused = false))
    }

    @Test
    fun `stopped state clears pending internal pause and emits nothing`() {
        val tracker = PlaybackTransitionTracker { false }
        assertEquals(PlaybackEvent.PLAYBACK_STARTED, tracker.onState(isPlaying = true, isPaused = false))
        tracker.noteInternalPause()
        assertNull(tracker.onState(isPlaying = false, isPaused = false))
        assertNull(tracker.onState(isPlaying = false, isPaused = true))
        assertEquals(PlaybackEvent.PLAYBACK_STARTED, tracker.onState(isPlaying = true, isPaused = false))
    }

    @Test
    fun `reset forgets previous state and pending pause`() {
        val tracker = PlaybackTransitionTracker { false }
        assertEquals(PlaybackEvent.PLAYBACK_STARTED, tracker.onState(isPlaying = true, isPaused = false))
        assertEquals(PlaybackEvent.USER_PAUSED, tracker.onState(isPlaying = false, isPaused = true))
        assertEquals(PlaybackEvent.PLAYBACK_STARTED, tracker.onState(isPlaying = true, isPaused = false))
        tracker.noteInternalPause()
        tracker.reset()
        assertNull(tracker.onState(isPlaying = false, isPaused = true))
        assertEquals(PlaybackEvent.PLAYBACK_STARTED, tracker.onState(isPlaying = true, isPaused = false))
        assertEquals(PlaybackEvent.USER_PAUSED, tracker.onState(isPlaying = false, isPaused = true))
    }
}
