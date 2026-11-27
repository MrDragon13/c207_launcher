package com.c207.drive.core.model

enum class ShellOverlay {
    NONE,
    START_MENU,
    VEHICLE_CENTER,
    QUICK_CONTROLS,
    WORKSPACE_PREVIEW
}

sealed class ContentSpec {
    data class AndroidApp(val packageName: String, val activityName: String? = null) : ContentSpec()
    data class MiniMedia(val sourcePackage: String) : ContentSpec()
    data class VehicleWidget(val widgetId: String) : ContentSpec()
    data class QuickActions(val setId: String) : ContentSpec()
    object Empty : ContentSpec()
}

data class ZoneSpec(
    val id: String,
    val fractionPercent: Int,
    val content: ContentSpec,
    val minWidthDp: Int = 220
)

data class WorkspaceProfile(
    val id: String,
    val title: String,
    val version: Int = 1,
    val zones: List<ZoneSpec>,
    val dockHeightPx: Int = 104
)

object BuiltInProfiles {
    const val ID_CITY_70_30 = "city_70_30"
    const val ID_DRIVE_80_20 = "drive_80_20"
    const val ID_INFO_50_25_25 = "info_50_25_25"

    fun all(defaultNavPackage: String = "ru.yandex.yandexnavi"): List<WorkspaceProfile> = listOf(
        WorkspaceProfile(
            id = ID_CITY_70_30,
            title = "Город 70/30",
            zones = listOf(
                ZoneSpec("nav", 70, ContentSpec.AndroidApp(defaultNavPackage), minWidthDp = 420),
                ZoneSpec("media", 30, ContentSpec.MiniMedia("ru.yandex.music"), minWidthDp = 280)
            )
        ),
        WorkspaceProfile(
            id = ID_DRIVE_80_20,
            title = "Поездка 80/20",
            zones = listOf(
                ZoneSpec("nav", 80, ContentSpec.AndroidApp(defaultNavPackage), minWidthDp = 420),
                ZoneSpec("media", 20, ContentSpec.MiniMedia("ru.yandex.music"), minWidthDp = 220)
            )
        ),
        WorkspaceProfile(
            id = ID_INFO_50_25_25,
            title = "Инфо 50/25/25",
            zones = listOf(
                ZoneSpec("nav", 50, ContentSpec.AndroidApp(defaultNavPackage), minWidthDp = 360),
                ZoneSpec("media", 25, ContentSpec.MiniMedia("ru.yandex.music"), minWidthDp = 240),
                ZoneSpec("vehicle", 25, ContentSpec.VehicleWidget("c207_summary"), minWidthDp = 240)
            )
        )
    )

    fun byId(id: String, defaultNavPackage: String = "ru.yandex.yandexnavi"): WorkspaceProfile =
        all(defaultNavPackage).firstOrNull { it.id == id } ?: all(defaultNavPackage).first()
}
