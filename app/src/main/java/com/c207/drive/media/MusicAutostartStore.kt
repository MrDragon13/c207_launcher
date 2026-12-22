package com.c207.drive.media

import android.content.Context
import android.provider.Settings

/**
 * SharedPreferences adapter for [MusicAutostartPolicy].
 *
 * Keeps the manual-pause latch and last ACC sleep timestamp across process death so
 * the next launcher start sees the same session. Missing or garbled entries fall back
 * to defaults; only [save] writes.
 */
internal class MusicAutostartStore(context: Context) : MusicAutostartStateStore {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val appContext = context.applicationContext

    override fun load(): MusicAutostartState = MusicAutostartState(
        bootCount = readString(KEY_BOOT)?.toIntOrNull() ?: -1,
        manualPause = readString(KEY_MANUAL_PAUSE) == "1",
        accSleepStartedAtMs = runCatching { prefs.getLong(KEY_ACC_SLEEP_AT, 0L) }.getOrDefault(0L)
    )

    override fun save(state: MusicAutostartState) {
        prefs.edit()
            .putString(KEY_BOOT, state.bootCount.toString())
            .putString(KEY_MANUAL_PAUSE, if (state.manualPause) "1" else "0")
            .putLong(KEY_ACC_SLEEP_AT, state.accSleepStartedAtMs)
            .apply()
    }

    fun currentBootCount(): Int =
        runCatching { Settings.Global.getInt(appContext.contentResolver, Settings.Global.BOOT_COUNT, -1) }
            .getOrDefault(-1)

    private fun readString(key: String): String? = runCatching { prefs.getString(key, null) }.getOrNull()

    companion object {
        private const val PREFS_NAME = "c207_music_autostart"
        private const val KEY_BOOT = "boot"
        private const val KEY_MANUAL_PAUSE = "manualPause"
        private const val KEY_ACC_SLEEP_AT = "accSleepAt"
    }
}
