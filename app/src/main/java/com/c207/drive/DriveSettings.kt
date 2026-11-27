package com.c207.drive

enum class StartupMode { DASHBOARD, DRIVING_7030 }
enum class AccentTheme(val hexColor: Int) {
    NTG_AMBER(0xFFF5A642.toInt()),
    AMG_ICE(0xFF86B4FF.toInt()),
    POLAR_WHITE(0xFFE1E6ED.toInt())
}
enum class SpeedSource { AUTO_CAN_GPS, GPS_ONLY, HIDDEN }

data class DriveSettings(
    val startupMode: StartupMode = StartupMode.DASHBOARD,
    val defaultNavPackage: String = "ru.yandex.yandexnavi",
    val accentTheme: AccentTheme = AccentTheme.NTG_AMBER,
    val speedSource: SpeedSource = SpeedSource.AUTO_CAN_GPS,
    val autoRestoreAfterAcc: Boolean = true,
    val autoRestoreAfter360: Boolean = true,
    val showSystemApps: Boolean = false
)

object DriveSettingsCodec {
    fun toJson(s: DriveSettings): String = buildString {
        append('{')
        append("\"startupMode\":\"").append(s.startupMode.name).append("\",")
        append("\"defaultNavPackage\":\"").append(escape(s.defaultNavPackage)).append("\",")
        append("\"accentTheme\":\"").append(s.accentTheme.name).append("\",")
        append("\"speedSource\":\"").append(s.speedSource.name).append("\",")
        append("\"autoRestoreAfterAcc\":").append(s.autoRestoreAfterAcc).append(',')
        append("\"autoRestoreAfter360\":").append(s.autoRestoreAfter360).append(',')
        append("\"showSystemApps\":").append(s.showSystemApps)
        append('}')
    }

    fun fromJson(json: String, fallback: DriveSettings = DriveSettings()): DriveSettings {
        val trimmed = json.trim()
        if (!trimmed.startsWith("{") || !trimmed.endsWith("}")) return fallback
        val map = parseFlatObject(trimmed) ?: return fallback
        return DriveSettings(
            startupMode = parseEnum(map["startupMode"], fallback.startupMode),
            defaultNavPackage = map["defaultNavPackage"]?.takeIf { it.isNotBlank() } ?: fallback.defaultNavPackage,
            accentTheme = parseEnum(map["accentTheme"], fallback.accentTheme),
            speedSource = parseEnum(map["speedSource"], fallback.speedSource),
            autoRestoreAfterAcc = map["autoRestoreAfterAcc"]?.toBooleanStrictOrNull() ?: fallback.autoRestoreAfterAcc,
            autoRestoreAfter360 = map["autoRestoreAfter360"]?.toBooleanStrictOrNull() ?: fallback.autoRestoreAfter360,
            showSystemApps = map["showSystemApps"]?.toBooleanStrictOrNull() ?: fallback.showSystemApps
        )
    }

    private inline fun <reified T : Enum<T>> parseEnum(raw: String?, default: T): T =
        raw?.let { runCatching { enumValueOf<T>(it) }.getOrNull() } ?: default

    private fun escape(v: String): String = v.replace("\\", "\\\\").replace("\"", "\\\"")

    private fun parseFlatObject(obj: String): Map<String, String>? {
        val inner = obj.substring(1, obj.length - 1).trim()
        if (inner.isEmpty()) return emptyMap()
        val result = mutableMapOf<String, String>()
        val pairRegex = Regex("\"([^\"]+)\"\\s*:\\s*(\"([^\"]*)\"|true|false)")
        val matches = pairRegex.findAll(inner).toList()
        if (matches.isEmpty()) return null
        for (m in matches) {
            val k = m.groupValues[1]
            val v = if (m.groupValues[2].startsWith("\"")) m.groupValues[3] else m.groupValues[2]
            result[k] = v
        }
        return result
    }
}
