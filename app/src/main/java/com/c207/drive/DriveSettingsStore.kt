package com.c207.drive

import android.content.Context

class DriveSettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("c207_drive_settings", Context.MODE_PRIVATE)

    fun load(): DriveSettings {
        val raw = prefs.getString("settings_json", null) ?: return DriveSettings()
        return DriveSettingsCodec.fromJson(raw, DriveSettings())
    }

    fun save(settings: DriveSettings) {
        prefs.edit().putString("settings_json", DriveSettingsCodec.toJson(settings)).apply()
    }

    fun recentApps(): List<String> =
        prefs.getString("recent_apps", null).orEmpty().split('|').filter(String::isNotBlank)

    fun recordRecentApp(packageName: String) {
        val previous = recentApps()
        val updated = AppDrawerCatalog.recordRecent(previous, packageName)
        if (updated != previous) {
            prefs.edit().putString("recent_apps", updated.joinToString("|")).apply()
        }
    }
}
