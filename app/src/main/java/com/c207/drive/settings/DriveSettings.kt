package com.c207.drive.settings

import com.c207.drive.catalog.AppSort
import com.c207.drive.core.model.BuiltInProfiles
import com.c207.drive.core.model.ContentSpec
import com.c207.drive.core.model.SceneContent
import com.c207.drive.core.model.WorkspaceProfile
import com.c207.drive.shell.v3.MotionMode
import com.c207.drive.ui.theme.CockpitAppearance
import com.c207.drive.ui.theme.CockpitTheme

enum class StartupMode { DASHBOARD, DRIVING_7030 }
enum class AccentTheme(val hexColor: Int) {
    NTG_AMBER(0xFFC4A77A.toInt()),
    AMG_ICE(0xFF8EAECF.toInt()),
    POLAR_WHITE(0xFFEDF1F3.toInt())
}
enum class SpeedSource { AUTO_CAN_GPS, GPS_ONLY, HIDDEN }
enum class FullCatalogTab { FAV, FREQ, RECENT, ALPHA }
enum class WindowHostMode { VIRTUAL_DISPLAY, FREEFORM }

data class DriveSettings(
    val startupMode: StartupMode = StartupMode.DASHBOARD,
    val defaultNavPackage: String = "ru.yandex.yandexnavi",
    val accentTheme: AccentTheme = AccentTheme.NTG_AMBER,
    val speedSource: SpeedSource = SpeedSource.AUTO_CAN_GPS,
    val autoRestoreAfterAcc: Boolean = true,
    val autoRestoreAfter360: Boolean = true,
    val showSystemApps: Boolean = false,
    val activeProfileId: String = BuiltInProfiles.ID_CITY_70_30,
    val fullMusicInZone: Boolean = false,
    val customPrimaryPercent: Int = 70,
    val hideStatusBar: Boolean = false,
    val lastSplitSceneId: String = BuiltInProfiles.ID_CITY_70_30,
    val preferredMediaPackage: String? = null,
    val sceneContents: Map<String, SceneContent> = emptyMap(),
    val motionMode: MotionMode = MotionMode.FULL,
    val cockpitTheme: CockpitTheme = CockpitTheme.CLASSIC,
    val cockpitAppearance: CockpitAppearance = CockpitAppearance.AUTO,
    val musicArtworkBackground: Boolean = true,
    val musicArtworkBlur: Boolean? = null,
    val musicArtworkCenter: Boolean? = null,
    val musicBackgroundTexture: Boolean = false,
    val musicAutostart: Boolean = true,
    val activeZoneApps: Set<String> = emptySet(),
    val windowHostMode: WindowHostMode = WindowHostMode.VIRTUAL_DISPLAY,
    val vdDpi: Int = 300,
    val clockShowsSpeed: Boolean = false,
    val wifiAdbAutoStart: Boolean = false,
    val preferredWifiAutoConnect: Boolean = true,
    val catalogSort: AppSort = AppSort.FREQUENT,
    val fullCatalogTab: FullCatalogTab = FullCatalogTab.FREQ,
    val favoritePackages: List<String>? = null,
    val thirdPartyMediaBroadcast: Boolean = true,
    val artworkTransitionMs: Int = 1400,
    val showSteeringArtwork: Boolean = true,
    val steeringThresholdDeg: Int = 15,
    val blinkerHalfPeriodMs: Int = 333,
    val windowSmartLogic: Boolean = true,
    val debugHttpEnabled: Boolean = false
) {
    val blurMusicArtwork: Boolean get() = musicArtworkBlur ?: false
    val showCenteredMusicArtwork: Boolean get() = musicArtworkCenter ?: false

    fun sceneContent(sceneId: String): SceneContent {
        val legacyMedia = preferredMediaPackage ?: "ru.yandex.music".takeIf { fullMusicInZone }
        return sceneContents[sceneId]
            ?: SceneContent(defaultNavPackage, legacyMedia?.takeUnless { it == defaultNavPackage })
    }

    fun withSceneContent(sceneId: String, content: SceneContent): DriveSettings =
        copy(sceneContents = sceneContents + (sceneId to content))

    fun profile(
        sceneId: String,
        content: SceneContent = sceneContent(sceneId),
        primaryPercent: Int = customPrimaryPercent
    ): WorkspaceProfile {
        val media = content.mediaPackage
        val base = BuiltInProfiles.byId(sceneId, content.navPackage, media != null, primaryPercent)
        val byId = base.zones.associateBy { it.id }
        val order = content.zoneOrder
        val zones = if (order.size == byId.size && order.toSet() == byId.keys) order.map(byId::getValue)
            else base.zones
        return base.copy(zones = zones.map { zone ->
            if (zone.id == "media" && base.supportsMediaApp && media != null) {
                zone.copy(content = ContentSpec.AndroidApp(media), minWidthDp = maxOf(zone.minWidthDp, 240))
            } else {
                zone
            }
        })
    }
}

/** Selectable steering-angle thresholds; [next] cycles through [STEPS] and wraps. */
object SteeringThresholdSteps {
    val STEPS: List<Int> = listOf(10, 15, 20, 25, 30, 45)
    fun next(currentDeg: Int): Int = STEPS[(STEPS.indexOf(currentDeg) + 1) % STEPS.size]
}

object DriveSettingsCodec {
    private const val REMOVED_DRIVE_PRESET = "drive_80_20"

    fun toJson(s: DriveSettings): String = buildString {
        append('{')
        append("\"schemaVersion\":4,")
        append("\"startupMode\":\"").append(s.startupMode.name).append("\",")
        append("\"defaultNavPackage\":\"").append(escape(s.defaultNavPackage)).append("\",")
        append("\"accentTheme\":\"").append(s.accentTheme.name).append("\",")
        append("\"speedSource\":\"").append(s.speedSource.name).append("\",")
        append("\"autoRestoreAfterAcc\":").append(s.autoRestoreAfterAcc).append(',')
        append("\"autoRestoreAfter360\":").append(s.autoRestoreAfter360).append(',')
        append("\"showSystemApps\":").append(s.showSystemApps).append(',')
        append("\"activeProfileId\":\"").append(escape(s.activeProfileId)).append("\",")
        append("\"fullMusicInZone\":").append(s.fullMusicInZone).append(',')
        append("\"customPrimaryPercent\":").append(s.customPrimaryPercent).append(',')
        append("\"hideStatusBar\":").append(s.hideStatusBar).append(',')
        append("\"lastSplitSceneId\":\"").append(escape(s.lastSplitSceneId)).append("\",")
        append("\"preferredMediaPackage\":\"").append(escape(s.preferredMediaPackage.orEmpty())).append('"')
        append(",\"motionMode\":\"").append(s.motionMode.name).append('"')
        append(",\"cockpitTheme\":\"").append(s.cockpitTheme.name).append('"')
        append(",\"cockpitAppearance\":\"").append(s.cockpitAppearance.name).append('"')
        append(",\"musicArtworkBackground\":").append(s.musicArtworkBackground)
        s.musicArtworkBlur?.let { append(",\"musicArtworkBlur\":").append(it) }
        s.musicArtworkCenter?.let { append(",\"musicArtworkCenter\":").append(it) }
        append(",\"musicBackgroundTexture\":").append(s.musicBackgroundTexture)
        append(",\"musicAutostart\":").append(s.musicAutostart)
        append(",\"activeZoneApps\":\"").append(escape(s.activeZoneApps.sorted().joinToString(","))).append('"')
        append(",\"windowHostMode\":\"").append(s.windowHostMode.name).append('"')
        append(",\"vdDpi\":").append(if (s.vdDpi == 240) 240 else 300)
        append(",\"clockShowsSpeed\":").append(s.clockShowsSpeed)
        append(",\"wifiAdbAutoStart\":").append(s.wifiAdbAutoStart)
        append(",\"preferredWifiAutoConnect\":").append(s.preferredWifiAutoConnect)
        append(",\"catalogSort\":\"").append(s.catalogSort.name).append('\"')
        append(",\"fullCatalogTab\":\"").append(s.fullCatalogTab.name).append('\"')
        s.favoritePackages?.let { append(",\"favoritePackages\":\"").append(escape(it.joinToString(","))).append('"') }
        append(",\"thirdPartyMediaBroadcast\":").append(s.thirdPartyMediaBroadcast)
        append(",\"artworkTransitionMs\":").append(s.artworkTransitionMs.coerceIn(500, 5000))
        append(",\"showSteeringArtwork\":").append(s.showSteeringArtwork)
        append(",\"steeringThresholdDeg\":").append(s.steeringThresholdDeg.coerceIn(5, 60))
        append(",\"blinkerHalfPeriodMs\":").append(s.blinkerHalfPeriodMs.coerceIn(150, 1000))
        append(",\"windowSmartLogic\":").append(s.windowSmartLogic)
        append(",\"debugHttpEnabled\":").append(s.debugHttpEnabled)
        for ((sceneId, content) in s.sceneContents.toSortedMap()) {
            append(",\"scene.").append(escape(sceneId)).append(".nav\":\"")
                .append(escape(content.navPackage)).append('"')
            append(",\"scene.").append(escape(sceneId)).append(".media\":\"")
                .append(escape(content.mediaPackage.orEmpty())).append('"')
            if (content.zoneOrder.isNotEmpty()) {
                append(",\"scene.").append(escape(sceneId)).append(".order\":\"")
                    .append(escape(content.zoneOrder.joinToString(","))).append('"')
            }
        }
        append('}')
    }

    fun fromJson(json: String, fallback: DriveSettings = DriveSettings()): DriveSettings {
        val trimmed = json.trim()
        if (!trimmed.startsWith("{") || !trimmed.endsWith("}")) return fallback
        val map = parseFlatObject(trimmed) ?: return fallback
        val activeProfile = map["activeProfileId"] ?: fallback.activeProfileId
        val lastSplit = map["lastSplitSceneId"]
        val defaultNav = map["defaultNavPackage"]?.takeIf { it.isNotBlank() } ?: fallback.defaultNavPackage
        val customPercent = map["customPrimaryPercent"]?.toIntOrNull()?.coerceIn(50, 80)
            ?: fallback.customPrimaryPercent
        val migrateMusicPlacement = map["schemaVersion"] == "3"
        fun migrateMedia(packageName: String?): String? =
            packageName.takeUnless { migrateMusicPlacement && it == "ru.yandex.music" }
        val sceneContents = (fallback.sceneContents + BuiltInProfiles.all().mapNotNull { profile ->
            val nav = map["scene.${profile.id}.nav"]?.takeIf(String::isNotBlank)
                ?: return@mapNotNull null
            val media = map["scene.${profile.id}.media"].orEmpty().takeIf { it.isNotBlank() && it != nav }
            val order = map["scene.${profile.id}.order"].orEmpty().split(',').filter(String::isNotBlank)
            profile.id to SceneContent(nav, migrateMedia(media), order)
        }.toMap()).toMutableMap()
        val customScene = BuiltInProfiles.ID_CUSTOM
        val restoreAsCustom = (activeProfile == REMOVED_DRIVE_PRESET || lastSplit == REMOVED_DRIVE_PRESET) &&
            activeProfile != customScene && customScene !in sceneContents && customPercent == 70
        val replacement = if (restoreAsCustom) customScene else BuiltInProfiles.ID_CITY_70_30
        if (restoreAsCustom) {
            val nav = map["scene.$REMOVED_DRIVE_PRESET.nav"]?.takeIf { it.isNotBlank() } ?: defaultNav
            sceneContents[customScene] = SceneContent(nav, null)
        }
        val profileId = BuiltInProfiles.byId(
            if (activeProfile == REMOVED_DRIVE_PRESET) replacement else activeProfile
        ).id
        return DriveSettings(
            startupMode = parseEnum(map["startupMode"], fallback.startupMode),
            defaultNavPackage = defaultNav,
            accentTheme = parseEnum(map["accentTheme"], fallback.accentTheme),
            speedSource = parseEnum(map["speedSource"], fallback.speedSource),
            autoRestoreAfterAcc = map["autoRestoreAfterAcc"]?.toBooleanStrictOrNull() ?: fallback.autoRestoreAfterAcc,
            autoRestoreAfter360 = map["autoRestoreAfter360"]?.toBooleanStrictOrNull() ?: fallback.autoRestoreAfter360,
            showSystemApps = map["showSystemApps"]?.toBooleanStrictOrNull() ?: fallback.showSystemApps,
            activeProfileId = profileId,
            fullMusicInZone = !migrateMusicPlacement &&
                (map["fullMusicInZone"]?.toBooleanStrictOrNull() ?: fallback.fullMusicInZone),
            customPrimaryPercent = if (restoreAsCustom) 80 else customPercent,
            hideStatusBar = map["hideStatusBar"]?.toBooleanStrictOrNull() ?: fallback.hideStatusBar,
            lastSplitSceneId = (if (lastSplit == REMOVED_DRIVE_PRESET) replacement else lastSplit)
                ?.takeIf(BuiltInProfiles::isSplitScene)
                ?: profileId.takeIf(BuiltInProfiles::isSplitScene) ?: fallback.lastSplitSceneId,
            preferredMediaPackage = migrateMedia((map["preferredMediaPackage"] ?: fallback.preferredMediaPackage)
                ?.takeIf { it.isNotBlank() }),
            sceneContents = sceneContents,
            motionMode = parseEnum(map["motionMode"], fallback.motionMode),
            cockpitTheme = parseEnum(map["cockpitTheme"], fallback.cockpitTheme),
            cockpitAppearance = parseEnum(map["cockpitAppearance"], fallback.cockpitAppearance),
            musicArtworkBackground = map["musicArtworkBackground"]?.toBooleanStrictOrNull() ?: fallback.musicArtworkBackground,
            musicArtworkBlur = map["musicArtworkBlur"]?.toBooleanStrictOrNull() ?: fallback.musicArtworkBlur,
            musicArtworkCenter = map["musicArtworkCenter"]?.toBooleanStrictOrNull() ?: fallback.musicArtworkCenter,
            musicBackgroundTexture = map["musicBackgroundTexture"]?.toBooleanStrictOrNull() ?: fallback.musicBackgroundTexture,
            musicAutostart = map["musicAutostart"]?.toBooleanStrictOrNull() ?: fallback.musicAutostart,
            activeZoneApps = map["activeZoneApps"]
                ?.split(',')
                ?.map(String::trim)
                ?.filter(String::isNotBlank)
                ?.toSet()
                ?: fallback.activeZoneApps,
            windowHostMode = parseEnum(map["windowHostMode"], fallback.windowHostMode),
            vdDpi = if (map["vdDpi"] == "240") 240 else 300,
            clockShowsSpeed = map["clockShowsSpeed"]?.toBooleanStrictOrNull() ?: fallback.clockShowsSpeed,
            wifiAdbAutoStart = map["wifiAdbAutoStart"]?.toBooleanStrictOrNull() ?: fallback.wifiAdbAutoStart,
            preferredWifiAutoConnect = map["preferredWifiAutoConnect"]?.toBooleanStrictOrNull() ?: fallback.preferredWifiAutoConnect,
            catalogSort = parseEnum(map["catalogSort"], fallback.catalogSort),
            fullCatalogTab = parseEnum(map["fullCatalogTab"], fallback.fullCatalogTab),
            favoritePackages = map["favoritePackages"]?.split(',')?.filter(String::isNotBlank)?.distinct() ?: fallback.favoritePackages,
            thirdPartyMediaBroadcast = map["thirdPartyMediaBroadcast"]?.toBooleanStrictOrNull() ?: fallback.thirdPartyMediaBroadcast,
            artworkTransitionMs = map["artworkTransitionMs"]?.toIntOrNull()?.coerceIn(500, 5000) ?: fallback.artworkTransitionMs,
            showSteeringArtwork = map["showSteeringArtwork"]?.toBooleanStrictOrNull() ?: fallback.showSteeringArtwork,
            steeringThresholdDeg = map["steeringThresholdDeg"]?.toIntOrNull()?.coerceIn(5, 60) ?: fallback.steeringThresholdDeg,
            blinkerHalfPeriodMs = map["blinkerHalfPeriodMs"]?.toIntOrNull()?.coerceIn(150, 1000) ?: fallback.blinkerHalfPeriodMs,
            windowSmartLogic = map["windowSmartLogic"]?.toBooleanStrictOrNull() ?: fallback.windowSmartLogic,
            debugHttpEnabled = map["debugHttpEnabled"]?.toBooleanStrictOrNull() ?: fallback.debugHttpEnabled
        )
    }

    private inline fun <reified T : Enum<T>> parseEnum(raw: String?, default: T): T =
        raw?.let { runCatching { enumValueOf<T>(it) }.getOrNull() } ?: default

    private fun escape(v: String): String = v.replace("\\", "\\\\").replace("\"", "\\\"")

    private fun parseFlatObject(obj: String): Map<String, String>? {
        val inner = obj.substring(1, obj.length - 1).trim()
        if (inner.isEmpty()) return emptyMap()
        val result = mutableMapOf<String, String>()
        val pairRegex = Regex("\"([^\"]+)\"\\s*:\\s*(\"([^\"]*)\"|true|false|\\d+)")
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
