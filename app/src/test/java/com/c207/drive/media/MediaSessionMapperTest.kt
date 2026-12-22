package com.c207.drive.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MediaSessionMapperTest {
    @Test
    fun prioritizesYandexMusicOverEventCenterAndFormatsDurationSafely() {
        val chosen = MediaSessionMapper.selectPreferredPackage(
            listOf("com.szchoiceway.eventcenter", "ru.yandex.music", "com.szchoiceway.musicplayer")
        )
        assertEquals("ru.yandex.music", chosen)
        assertNull(MediaSessionMapper.selectPreferredPackage(listOf("com.szchoiceway.eventcenter")))
        assertEquals("03:25", MediaSessionMapper.formatTime(205_000L))
        assertEquals("00:00", MediaSessionMapper.formatTime(-10L))
        assertEquals(0, MediaSessionMapper.calculatePermille(10_000L, 0L))
    }
}
