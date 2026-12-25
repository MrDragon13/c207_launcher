package com.c207.drive.core.model

import com.c207.drive.core.geometry.ResolvedZoneRect

enum class ShellOverlay {
    NONE,
    START_MENU,
    VEHICLE_CENTER,
    QUICK_CONTROLS,
    WORKSPACE_STUDIO
}

sealed class ContentSpec {
    data class AndroidApp(val packageName: String, val activityName: String? = null) : ContentSpec()
    data class MiniMedia(val sourcePackage: String) : ContentSpec()
    data class VehicleWidget(val widgetId: String) : ContentSpec()
    data class QuickActions(val setId: String) : ContentSpec()
    object Empty : ContentSpec()
}

data class SceneContent(
    val navPackage: String,
    val mediaPackage: String?,
    val zoneOrder: List<String> = emptyList()
)

data class ZoneSpec(
    val id: String,
    val fractionPercent: Int,
    val content: ContentSpec,
    val minWidthDp: Int = 220
)

data class WorkspaceProfile(
    val id: String,
    val title: String,
    val version: Int = 3,
    val zones: List<ZoneSpec>,
    val dockHeightPx: Int = 0
) {
    val supportsMediaApp: Boolean
        get() = zones.any { it.id == "media" && it.fractionPercent >= 25 }
}

data class WorkspaceValidationResult(
    val valid: Boolean,
    val reason: String? = null
)

object WorkspaceValidator {
    fun validate(zones: List<ZoneSpec>, rects: List<ResolvedZoneRect>): WorkspaceValidationResult {
        if (zones.isEmpty()) return WorkspaceValidationResult(false, "empty_zones")
        if (zones.sumOf { it.fractionPercent } != 100) {
            return WorkspaceValidationResult(false, "fraction_sum_must_be_100")
        }
        val rectById = rects.associateBy { it.zoneId }
        for (z in zones) {
            val r = rectById[z.id] ?: return WorkspaceValidationResult(false, "missing_rect:${z.id}")
            if (r.widthDp < z.minWidthDp) {
                return WorkspaceValidationResult(
                    false,
                    "zone_${z.id}_too_narrow:${r.widthDp.toInt()}dp<${z.minWidthDp}dp"
                )
            }
        }
        return WorkspaceValidationResult(true)
    }
}

object BuiltInProfiles {
    const val ID_CITY_70_30 = "city_70_30"
    const val ID_SPLIT_50_50 = "split_50_50"
    const val ID_INFO_50_25_25 = "info_50_25_25"
    const val ID_FOCUS_100 = "focus_100"
    const val ID_MEDIA_100 = "media_100"
    const val ID_CUSTOM = "custom_split"

    fun isSplitScene(id: String): Boolean =
        id == ID_CITY_70_30 || id == ID_SPLIT_50_50 || id == ID_INFO_50_25_25 || id == ID_CUSTOM

    fun all(
        defaultNavPackage: String = "ru.yandex.yandexnavi",
        fullMusicInZone: Boolean = false,
        customPrimaryPercent: Int = 70
    ): List<WorkspaceProfile> {
        val media30Content: ContentSpec = if (fullMusicInZone) {
            ContentSpec.AndroidApp("ru.yandex.music")
        } else {
            ContentSpec.MiniMedia("ru.yandex.music")
        }
        val media100Content: ContentSpec = if (fullMusicInZone) {
            ContentSpec.AndroidApp("ru.yandex.music")
        } else {
            ContentSpec.MiniMedia("ru.yandex.music")
        }
        val customNav = customPrimaryPercent.coerceIn(50, 80)
        val customMedia = 100 - customNav

        return listOf(
            WorkspaceProfile(
                id = ID_CITY_70_30,
                title = "Город 70/30",
                version = 3,
                zones = listOf(
                    ZoneSpec("nav", 70, ContentSpec.AndroidApp(defaultNavPackage), minWidthDp = 420),
                    ZoneSpec("media", 30, media30Content, minWidthDp = if (fullMusicInZone) 320 else 220)
                )
            ),
            WorkspaceProfile(
                id = ID_SPLIT_50_50,
                title = "Баланс 50/50",
                version = 3,
                zones = listOf(
                    ZoneSpec("nav", 50, ContentSpec.AndroidApp(defaultNavPackage), minWidthDp = 360),
                    ZoneSpec("media", 50, media30Content, minWidthDp = 320)
                )
            ),
            WorkspaceProfile(
                id = ID_INFO_50_25_25,
                title = "Инфо 50/25/25",
                version = 3,
                zones = listOf(
                    ZoneSpec("nav", 50, ContentSpec.AndroidApp(defaultNavPackage), minWidthDp = 360),
                    ZoneSpec("media", 25, if (fullMusicInZone) ContentSpec.AndroidApp("ru.yandex.music") else ContentSpec.MiniMedia("ru.yandex.music"), minWidthDp = 240),
                    ZoneSpec("vehicle", 25, ContentSpec.VehicleWidget("c207_summary"), minWidthDp = 220)
                )
            ),
            WorkspaceProfile(
                id = ID_FOCUS_100,
                title = "Навигация 100%",
                version = 3,
                zones = listOf(
                    ZoneSpec("nav", 100, ContentSpec.AndroidApp(defaultNavPackage), minWidthDp = 420)
                )
            ),
            WorkspaceProfile(
                id = ID_MEDIA_100,
                title = "Музыка 100%",
                version = 3,
                zones = listOf(
                    ZoneSpec("media", 100, media100Content, minWidthDp = 320)
                )
            ),
            WorkspaceProfile(
                id = ID_CUSTOM,
                title = "Свой $customNav/$customMedia",
                version = 3,
                zones = listOf(
                    ZoneSpec("nav", customNav, ContentSpec.AndroidApp(defaultNavPackage), minWidthDp = 360),
                    ZoneSpec("media", customMedia, if (fullMusicInZone && customMedia >= 25) ContentSpec.AndroidApp("ru.yandex.music") else ContentSpec.MiniMedia("ru.yandex.music"), minWidthDp = 220)
                )
            )
        )
    }

    fun byId(
        id: String,
        defaultNavPackage: String = "ru.yandex.yandexnavi",
        fullMusicInZone: Boolean = false,
        customPrimaryPercent: Int = 70
    ): WorkspaceProfile =
        all(defaultNavPackage, fullMusicInZone, customPrimaryPercent).firstOrNull { it.id == id }
            ?: all(defaultNavPackage, fullMusicInZone, customPrimaryPercent).first()
}
