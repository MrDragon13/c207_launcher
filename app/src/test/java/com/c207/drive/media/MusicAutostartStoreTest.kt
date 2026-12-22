package com.c207.drive.media

import android.content.Context
import android.provider.Settings
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MusicAutostartStoreTest {
    @Test fun `state round trips through shared preferences and defaults cleanly`() {
        val context = RuntimeEnvironment.getApplication()
        val store = MusicAutostartStore(context)
        assertEquals(MusicAutostartState(), store.load())
        val saved = MusicAutostartState(bootCount = 42, manualPause = true, accSleepStartedAtMs = 123456L)
        store.save(saved)
        assertEquals(saved, MusicAutostartStore(context).load())
    }

    @Test fun `state persists under the documented preference names and formats`() {
        val context = RuntimeEnvironment.getApplication()
        val store = MusicAutostartStore(context)
        store.save(MusicAutostartState(bootCount = 42, manualPause = true, accSleepStartedAtMs = 123456L))
        val prefs = context.getSharedPreferences("c207_music_autostart", Context.MODE_PRIVATE)
        assertEquals("42", prefs.getString("boot", null))
        assertEquals("1", prefs.getString("manualPause", null))
        assertEquals(123456L, prefs.getLong("accSleepAt", 0L))

        store.save(MusicAutostartState(bootCount = 0, manualPause = false, accSleepStartedAtMs = 0L))
        assertEquals("0", prefs.getString("boot", null))
        assertEquals("0", prefs.getString("manualPause", null))
        assertEquals(0L, prefs.getLong("accSleepAt", 0L))
    }

    @Test fun `load tolerates missing and garbled values with sane defaults`() {
        val context = RuntimeEnvironment.getApplication()
        val prefs = context.getSharedPreferences("c207_music_autostart", Context.MODE_PRIVATE)
        prefs.edit()
            .putString("boot", "not-a-number")
            .putString("manualPause", "maybe")
            .putString("accSleepAt", "oops")
            .commit()
        assertEquals(MusicAutostartState(), MusicAutostartStore(context).load())
    }

    @Test fun `current boot count reads Settings Global boot count`() {
        val context = RuntimeEnvironment.getApplication()
        Settings.Global.putInt(context.contentResolver, Settings.Global.BOOT_COUNT, 17)
        assertEquals(17, MusicAutostartStore(context).currentBootCount())
    }
}
