package com.c207.drive.media

object MediaSessionMapper {
    private val PRIORITY_PACKAGES = listOf(
        "ru.yandex.music",
        "com.szchoiceway.musicplayer",
        "com.google.android.youtube"
    )
    private val IGNORED_PACKAGES = setOf("com.szchoiceway.eventcenter")

    fun selectPreferredPackage(activePackages: List<String>): String? {
        val allowed = activePackages.filterNot { it in IGNORED_PACKAGES }
        for (p in PRIORITY_PACKAGES) {
            if (p in allowed) return p
        }
        return null
    }

    fun isMusicPackage(packageName: String): Boolean = packageName in PRIORITY_PACKAGES

    fun formatTime(ms: Long): String {
        if (ms <= 0L) return "00:00"
        val totalSec = ms / 1000L
        val min = totalSec / 60L
        val sec = totalSec % 60L
        return "%02d:%02d".format(min, sec)
    }

    fun calculatePermille(positionMs: Long, durationMs: Long): Int {
        if (durationMs <= 0L) return 0
        return ((positionMs.coerceIn(0L, durationMs) * 1000L) / durationMs).toInt()
    }
}
