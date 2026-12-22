package com.c207.drive.settings

import android.content.Context
import com.c207.drive.catalog.AppDrawerCatalog
import com.c207.drive.ui.theme.CockpitAppearance
import com.c207.drive.ui.theme.CockpitTheme

class DriveSettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("c207_drive_settings", Context.MODE_PRIVATE)

    fun load(): DriveSettings {
        val raw = prefs.getString("settings_json", null) ?: return DriveSettings(
            cockpitTheme = CockpitTheme.MODERN, cockpitAppearance = CockpitAppearance.NIGHT,
            musicArtworkBackground = true, musicArtworkBlur = true, musicBackgroundTexture = true
        )
        val loaded = DriveSettingsCodec.fromJson(raw, DriveSettings())
        return if (loaded.favoritePackages == null) loaded.copy(favoritePackages = legacyPinnedApps()) else loaded
    }

    fun save(settings: DriveSettings) {
        prefs.edit().putString("settings_json", DriveSettingsCodec.toJson(settings)).apply()
    }

    fun saveConfirmed(settings: DriveSettings): Boolean =
        prefs.edit().putString("settings_json", DriveSettingsCodec.toJson(settings)).commit()

    fun saveHostImport(previous: DriveSettings, next: DriveSettings): Boolean =
        prefs.edit().putString("host_import_rollback", DriveSettingsCodec.toJson(previous))
            .putString("settings_json", DriveSettingsCodec.toJson(next)).commit()

    fun pendingHostImport(): DriveSettings? = prefs.getString("host_import_rollback", null)
        ?.let { DriveSettingsCodec.fromJson(it) }

    fun finishHostImport(rollback: DriveSettings?): Boolean {
        val editor = prefs.edit().remove("host_import_rollback")
        if (rollback != null) editor.putString("settings_json", DriveSettingsCodec.toJson(rollback))
        return editor.commit()
    }

    fun appUseCount(packageName: String): Long = prefs.getLong("use_count_$packageName", 0L)

    private fun legacyPinnedApps(): List<String>? =
        prefs.getString("pinned_apps", null)?.split('|')?.filter(String::isNotBlank)?.distinct()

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
