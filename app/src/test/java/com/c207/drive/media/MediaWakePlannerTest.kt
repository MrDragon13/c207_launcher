package com.c207.drive.media

import com.c207.drive.MediaSessionMapper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaWakePlannerTest {
    @Test
    fun `targeted play success completes without global fallback`() {
        val planner = MediaWakePlanner()
        assertEquals(listOf(MediaWakePlanner.Action.SEND_TARGETED_PLAY), planner.start(targetInstalled = true))
        assertEquals(MediaWakePlanner.Phase.WAIT_TARGET_SESSION, planner.phase)
        assertTrue(planner.isPending)
        assertEquals(emptyList<MediaWakePlanner.Action>(), planner.onSessionsChanged(listOf("ru.yandex.music")))
        assertEquals(MediaWakePlanner.Phase.IDLE, planner.phase)
        assertFalse(planner.isPending)
        assertEquals(emptyList<MediaWakePlanner.Action>(), planner.onTimeout())
    }

    @Test
    fun `timeout sends one global play then a later timeout finishes`() {
        val planner = MediaWakePlanner()
        assertEquals(listOf(MediaWakePlanner.Action.SEND_TARGETED_PLAY), planner.start(targetInstalled = true))
        assertEquals(MediaWakePlanner.Phase.WAIT_TARGET_SESSION, planner.phase)
        assertEquals(listOf(MediaWakePlanner.Action.SEND_GLOBAL_PLAY), planner.onTimeout())
        assertEquals(MediaWakePlanner.Phase.WAIT_GLOBAL_SESSION, planner.phase)
        assertTrue(planner.isPending)
        assertEquals(emptyList<MediaWakePlanner.Action>(), planner.onTimeout())
        assertEquals(MediaWakePlanner.Phase.IDLE, planner.phase)
        assertFalse(planner.isPending)
        assertEquals(listOf(MediaWakePlanner.Action.SEND_TARGETED_PLAY), planner.start(targetInstalled = true))
        assertEquals(MediaWakePlanner.Phase.WAIT_TARGET_SESSION, planner.phase)
    }

    @Test
    fun `any music session during global wait finishes but foreign packages do not`() {
        val planner = MediaWakePlanner()
        planner.start(targetInstalled = true)
        assertEquals(emptyList<MediaWakePlanner.Action>(), planner.onSessionsChanged(listOf("com.other", "com.szchoiceway.eventcenter", "com.szchoiceway.musicplayer")))
        assertEquals(MediaWakePlanner.Phase.WAIT_TARGET_SESSION, planner.phase)
        assertTrue(planner.isPending)
        assertEquals(listOf(MediaWakePlanner.Action.SEND_GLOBAL_PLAY), planner.onTimeout())
        assertEquals(emptyList<MediaWakePlanner.Action>(), planner.onSessionsChanged(listOf("com.other", "com.szchoiceway.eventcenter")))
        assertEquals(MediaWakePlanner.Phase.WAIT_GLOBAL_SESSION, planner.phase)
        assertTrue(planner.isPending)
        assertEquals(emptyList<MediaWakePlanner.Action>(), planner.onSessionsChanged(listOf("com.szchoiceway.musicplayer")))
        assertEquals(MediaWakePlanner.Phase.IDLE, planner.phase)
        assertFalse(planner.isPending)
        assertEquals(emptyList<MediaWakePlanner.Action>(), planner.onTimeout())
    }

    @Test
    fun `repeated start while pending is ignored`() {
        val planner = MediaWakePlanner()
        assertEquals(listOf(MediaWakePlanner.Action.SEND_TARGETED_PLAY), planner.start(targetInstalled = true))
        assertEquals(emptyList<MediaWakePlanner.Action>(), planner.start(targetInstalled = true))
        assertEquals(MediaWakePlanner.Phase.WAIT_TARGET_SESSION, planner.phase)
        assertEquals(listOf(MediaWakePlanner.Action.SEND_GLOBAL_PLAY), planner.onTimeout())
        assertEquals(emptyList<MediaWakePlanner.Action>(), planner.start(targetInstalled = false))
        assertEquals(MediaWakePlanner.Phase.WAIT_GLOBAL_SESSION, planner.phase)
    }

    @Test
    fun `missing target package goes straight to global play`() {
        val planner = MediaWakePlanner()
        assertEquals(listOf(MediaWakePlanner.Action.SEND_GLOBAL_PLAY), planner.start(targetInstalled = false))
        assertEquals(MediaWakePlanner.Phase.WAIT_GLOBAL_SESSION, planner.phase)
        assertTrue(planner.isPending)
    }

    @Test
    fun `cancel clears pending state`() {
        val planner = MediaWakePlanner()
        planner.start(targetInstalled = true)
        planner.cancel()
        assertEquals(MediaWakePlanner.Phase.IDLE, planner.phase)
        assertFalse(planner.isPending)
        assertEquals(emptyList<MediaWakePlanner.Action>(), planner.onTimeout())
        assertEquals(emptyList<MediaWakePlanner.Action>(), planner.onSessionsChanged(listOf("ru.yandex.music")))
        assertEquals(listOf(MediaWakePlanner.Action.SEND_TARGETED_PLAY), planner.start(targetInstalled = true))
    }

    @Test
    fun `global wait completes on target and youtube sessions too`() {
        val targetPlanner = MediaWakePlanner()
        targetPlanner.start(targetInstalled = false)
        targetPlanner.onSessionsChanged(listOf("ru.yandex.music"))
        assertFalse(targetPlanner.isPending)

        val youtubePlanner = MediaWakePlanner()
        youtubePlanner.start(targetInstalled = false)
        youtubePlanner.onSessionsChanged(listOf("com.google.android.youtube"))
        assertFalse(youtubePlanner.isPending)
        assertEquals(emptyList<MediaWakePlanner.Action>(), youtubePlanner.onTimeout())
    }

    @Test
    fun `custom target and success packages are honored`() {
        val planner = MediaWakePlanner(
            targetPackage = "com.custom.target",
            isSuccessPackage = { it == "com.custom.other" }
        )
        planner.start(targetInstalled = true)
        planner.onSessionsChanged(listOf("ru.yandex.music"))
        assertTrue(planner.isPending)
        planner.onSessionsChanged(listOf("com.custom.target"))
        assertFalse(planner.isPending)

        planner.start(targetInstalled = false)
        planner.onSessionsChanged(listOf("com.szchoiceway.musicplayer"))
        assertTrue(planner.isPending)
        planner.onSessionsChanged(listOf("com.custom.other"))
        assertFalse(planner.isPending)
    }

    @Test
    fun `music package helper accepts priority packages and excludes event center`() {
        assertTrue(MediaSessionMapper.isMusicPackage("ru.yandex.music"))
        assertTrue(MediaSessionMapper.isMusicPackage("com.szchoiceway.musicplayer"))
        assertTrue(MediaSessionMapper.isMusicPackage("com.google.android.youtube"))
        assertFalse(MediaSessionMapper.isMusicPackage("com.szchoiceway.eventcenter"))
        assertFalse(MediaSessionMapper.isMusicPackage("com.other"))
    }
}
