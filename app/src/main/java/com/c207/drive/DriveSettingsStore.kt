package com.c207.drive

import android.content.Context

class DriveSettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("c207_drive_settings", Context.MODE_PRIVATE)

    fun load(): DriveSettings {
        val raw = prefs.getString("settings_json", null) ?: return DriveSettings(
            cockpitTheme = CockpitTheme.MODERN, cockpitAppearance = CockpitAppearance.NIGHT,
            musicArtworkBackground = true, musicArtworkBlur = true, musicBackgroundTexture = true
        )
        return DriveSettingsCodec.fromJson(raw, DriveSettings())
    }

    fun save(settings: DriveSettings) {
        prefs.edit().putString("settings_json", DriveSettingsCodec.toJson(settings)).apply()
    }

    fun saveConfirmed(settings: DriveSettings): Boolean =
        prefs.edit().putString("settings_json", DriveSettingsCodec.toJson(settings)).commit()

    fun appUseCount(packageName: String): Long = prefs.getLong("use_count_$packageName", 0L)

    fun pinnedApps(defaults: List<String>): List<String> =
        prefs.getString("pinned_apps", null)?.split('|')?.filter(String::isNotBlank)?.distinct()?.take(6) ?: defaults.take(6)

    fun togglePinnedApp(packageName: String, defaults: List<String>): Boolean {
        val current = pinnedApps(defaults)
        val next = if (packageName in current) current - packageName else (current + packageName).takeLast(6)
        // commit(): pinned/recent statistics must survive an immediate process kill.
        prefs.edit().putString("pinned_apps", next.joinToString("|")).commit()
        return packageName in next
    }

    fun recentApps(): List<String> =
        prefs.getString("recent_apps", null).orEmpty().split('|').filter(String::isNotBlank)

    fun recordRecentApp(packageName: String) {
        val previous = recentApps()
        val updated = AppDrawerCatalog.recordRecent(previous, packageName)
        // Synchronous commit: exactly one durable increment per confirmed launch,
        // preserved across kill/relaunch. Settings import replaces only
        // settings_json, so these keys survive import on the same device.
        prefs.edit().putString("recent_apps", updated.joinToString("|"))
            .putLong("use_count_$packageName", (appUseCount(packageName) + 1L).coerceAtMost(1_000_000L)).commit()
    }
}
