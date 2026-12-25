package com.c207.drive.settings

import com.c207.drive.catalog.AppDrawerCatalog
import com.c207.drive.core.model.BuiltInProfiles
import com.c207.drive.core.model.ContentSpec
import com.c207.drive.core.model.SceneContent
import com.c207.drive.shell.v3.MotionMode
import com.c207.drive.ui.theme.CockpitAppearance
import com.c207.drive.ui.theme.CockpitTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DriveSettingsTest {
    @Test
    fun existingSettingsUseClassicAndKeepTheirAppearancePreferences() {
        val legacy = """{"activeProfileId":"split_50_50","accentTheme":"AMG_ICE","motionMode":"REDUCED"}"""
        val settings = DriveSettingsCodec.fromJson(legacy)

        assertEquals(CockpitTheme.CLASSIC, settings.cockpitTheme)
        assertEquals(CockpitAppearance.AUTO, settings.cockpitAppearance)
        assertEquals(AccentTheme.AMG_ICE, settings.accentTheme)
        assertEquals(MotionMode.REDUCED, settings.motionMode)
        assertEquals(BuiltInProfiles.ID_SPLIT_50_50, settings.activeProfileId)
    }

    @Test
    fun modernThemeRoundTripsWithoutChangingTheScene() {
        val settings = DriveSettings(
            cockpitTheme = CockpitTheme.MODERN,
            cockpitAppearance = CockpitAppearance.DAY,
            activeProfileId = BuiltInProfiles.ID_INFO_50_25_25
        )
        assertEquals(settings, DriveSettingsCodec.fromJson(DriveSettingsCodec.toJson(settings)))
    }
    @Test
    fun musicArtworkDefaultsToFullBackgroundAndExplicitChoicesPersist() {
        val classic = DriveSettingsCodec.fromJson("{}")
        val modern = DriveSettingsCodec.fromJson("""{"cockpitTheme":"MODERN"}""")
        assertEquals(false, classic.blurMusicArtwork)
        assertEquals(false, classic.showCenteredMusicArtwork)
        assertEquals(true, modern.musicArtworkBackground)
        assertEquals(false, modern.blurMusicArtwork)
        assertEquals(false, modern.showCenteredMusicArtwork)

        assertEquals(false, modern.musicBackgroundTexture)
        val customized = modern.copy(
            musicArtworkBackground = false, musicArtworkBlur = true, musicArtworkCenter = false,
            musicBackgroundTexture = true
        )
        assertEquals(customized, DriveSettingsCodec.fromJson(DriveSettingsCodec.toJson(customized)))
    }

    @Test
    fun artworkDurationPersistsAndClampsLegacyValues() {
        for (ms in listOf(500, 1400, 2000, 5000)) {
            val settings = DriveSettings(artworkTransitionMs = ms)
            assertEquals(ms, DriveSettingsCodec.fromJson(DriveSettingsCodec.toJson(settings)).artworkTransitionMs)
        }
        assertEquals(500, DriveSettingsCodec.fromJson("""{"artworkTransitionMs":10}""").artworkTransitionMs)
        assertEquals(5000, DriveSettingsCodec.fromJson("""{"artworkTransitionMs":9000}""").artworkTransitionMs)
        assertEquals(1400, DriveSettingsCodec.fromJson("{}").artworkTransitionMs)
    }

    @Test fun windowSmartLogicDefaultsTrueAndRoundTrips() {
        assertTrue(DriveSettings().windowSmartLogic)
        assertTrue(DriveSettingsCodec.fromJson("{}").windowSmartLogic)
        assertTrue(DriveSettingsCodec.toJson(DriveSettings()).contains("\"windowSmartLogic\":true"))
        val off = DriveSettings(windowSmartLogic = false)
        assertEquals(off, DriveSettingsCodec.fromJson(DriveSettingsCodec.toJson(off)))
        assertFalse(DriveSettingsCodec.fromJson(DriveSettingsCodec.toJson(off)).windowSmartLogic)
    }

    @Test
    fun swappedZonesKeepTheirContentAndWidthAfterReload() {
        val city = BuiltInProfiles.ID_CITY_70_30
        val settings = DriveSettings().withSceneContent(
            city, SceneContent("ru.yandex.yandexnavi", null, zoneOrder = listOf("media", "nav"))
        )
        val restored = DriveSettingsCodec.fromJson(DriveSettingsCodec.toJson(settings))

        assertEquals(settings, restored)
        assertEquals(listOf("media", "nav"), restored.profile(city).zones.map { it.id })
        assertEquals(listOf(30, 70), restored.profile(city).zones.map { it.fractionPercent })
        assertEquals(ContentSpec.MiniMedia("ru.yandex.music"), restored.profile(city).zones.first().content)
        assertEquals(listOf("nav", "media"), restored.profile(BuiltInProfiles.ID_SPLIT_50_50).zones.map { it.id })
    }

    @Test
    fun malformedSavedOrderKeepsEveryZoneOnce() {
        val raw = """{"scene.info_50_25_25.nav":"ru.yandex.yandexnavi","scene.info_50_25_25.order":"media,nav,nav"}"""
        val scene = DriveSettingsCodec.fromJson(raw).profile(BuiltInProfiles.ID_INFO_50_25_25)

        assertEquals(listOf("nav", "media", "vehicle"), scene.zones.map { it.id })
    }

    @Test
    fun coldStartMigratesARemovedSceneAndKeepsTheSavedSplit() {
        val persisted = """{"activeProfileId":"unknown_scene","lastSplitSceneId":"split_50_50"}"""
        val settings = DriveSettingsCodec.fromJson(persisted)

        assertEquals(BuiltInProfiles.ID_CITY_70_30, settings.activeProfileId)
        assertEquals(BuiltInProfiles.ID_SPLIT_50_50, settings.lastSplitSceneId)
    }

    @Test
    fun migratesFormerDrivePresetToCustomAndKeepsItAsTheReturnScene() {
        val persisted = """{"activeProfileId":"drive_80_20","lastSplitSceneId":"drive_80_20","preferredMediaPackage":"ru.yandex.music","scene.drive_80_20.nav":"com.google.android.apps.maps","scene.drive_80_20.media":"ru.yandex.music"}"""
        val settings = DriveSettingsCodec.fromJson(persisted)
        val scene = settings.profile(settings.activeProfileId)

        assertEquals(BuiltInProfiles.ID_CUSTOM, scene.id)
        assertEquals(scene.id, settings.lastSplitSceneId)
        assertEquals(false, BuiltInProfiles.all().any { it.id == "drive_80_20" })
        assertEquals(listOf(80, 20), scene.zones.map { it.fractionPercent })
        assertEquals(ContentSpec.AndroidApp("com.google.android.apps.maps"), scene.zones[0].content)
        assertEquals(ContentSpec.MiniMedia("ru.yandex.music"), scene.zones[1].content)
        assertEquals(listOf("nav"), AppDrawerCatalog.zoneTargets(scene, null, null))
        assertEquals(settings, DriveSettingsCodec.fromJson(DriveSettingsCodec.toJson(settings)))
    }

    @Test
    fun removedPresetDoesNotOverwriteAnExistingCustomScene() {
        val persisted = """{"activeProfileId":"drive_80_20","lastSplitSceneId":"drive_80_20","customPrimaryPercent":65,"scene.custom_split.nav":"ru.dublgis.dgismobile"}"""
        val settings = DriveSettingsCodec.fromJson(persisted)

        assertEquals(BuiltInProfiles.ID_CITY_70_30, settings.activeProfileId)
        assertEquals(BuiltInProfiles.ID_CITY_70_30, settings.lastSplitSceneId)
        assertEquals(65, settings.customPrimaryPercent)
        assertEquals(SceneContent("ru.dublgis.dgismobile", null), settings.sceneContent(BuiltInProfiles.ID_CUSTOM))
    }

    @Test
    fun customEightyPercentKeepsTheMiniPlayerEvenWithAFullMediaPreference() {
        val scene = DriveSettings(customPrimaryPercent = 80, fullMusicInZone = true)
            .profile(BuiltInProfiles.ID_CUSTOM)

        assertEquals(listOf(80, 20), scene.zones.map { it.fractionPercent })
        assertEquals(ContentSpec.MiniMedia("ru.yandex.music"), scene.zones[1].content)
        assertEquals(listOf("nav"), AppDrawerCatalog.zoneTargets(scene, null, null))
    }

    @Test
    fun roundTripJsonPreservesAllFields() {
        val original = DriveSettings(
            startupMode = StartupMode.DRIVING_7030,
            defaultNavPackage = "ru.dublgis.dgismobile",
            accentTheme = AccentTheme.AMG_ICE,
            speedSource = SpeedSource.GPS_ONLY,
            autoRestoreAfterAcc = false,
            autoRestoreAfter360 = true,
            showSystemApps = true,
            motionMode = MotionMode.REDUCED,
            preferredMediaPackage = "ru.yandex.music"
        )
        val json = DriveSettingsCodec.toJson(original)
        val parsed = DriveSettingsCodec.fromJson(json, DriveSettings())
        assertEquals(original, parsed)
    }

    @Test
    fun malformedJsonOrUnknownEnumsFallBackSafely() {
        val fallback = DriveSettings()
        assertEquals(fallback, DriveSettingsCodec.fromJson("{not-valid", fallback))
        val badEnum = DriveSettingsCodec.fromJson(
            """{"startupMode":"BOGUS","accentTheme":"UNKNOWN","autoRestoreAfterAcc":false}""",
            fallback
        )
        assertEquals(StartupMode.DASHBOARD, badEnum.startupMode)
        assertEquals(AccentTheme.NTG_AMBER, badEnum.accentTheme)
        assertEquals(false, badEnum.autoRestoreAfterAcc)
    }

    @Test
    fun savesSceneContentsIndependentlyAndKeepsExplicitMiniMedia() {
        val city = BuiltInProfiles.ID_CITY_70_30
        val balance = BuiltInProfiles.ID_SPLIT_50_50
        val original = DriveSettings(preferredMediaPackage = "ru.yandex.music").withSceneContent(
            city, SceneContent("ru.dublgis.dgismobile", null)
        ).withSceneContent(balance, SceneContent("ru.yandex.yandexnavi", "ru.yandex.music"))
        val persisted = DriveSettingsCodec.fromJson(DriveSettingsCodec.toJson(original))
        assertEquals(original, persisted)
        assertEquals(ContentSpec.AndroidApp("ru.dublgis.dgismobile"), persisted.profile(city).zones[0].content)
        assertEquals(ContentSpec.MiniMedia("ru.yandex.music"), persisted.profile(city).zones[1].content)
        assertEquals(ContentSpec.AndroidApp("ru.yandex.music"), persisted.profile(balance).zones[1].content)
    }

    @Test
    fun v3ScenesReplaceLegacyYandexMusicPlacementWithTheWidget() {
        val saved = """{"schemaVersion":3,"preferredMediaPackage":"ru.yandex.music",
            "scene.city_70_30.nav":"ru.dublgis.dgismobile","scene.city_70_30.media":"ru.yandex.music",
            "scene.split_50_50.nav":"ru.yandex.yandexnavi","scene.split_50_50.media":"com.example.player"}"""
        val settings = DriveSettingsCodec.fromJson(saved)

        assertEquals(ContentSpec.AndroidApp("ru.dublgis.dgismobile"), settings.profile(BuiltInProfiles.ID_CITY_70_30).zones[0].content)
        assertEquals(ContentSpec.MiniMedia("ru.yandex.music"), settings.profile(BuiltInProfiles.ID_CITY_70_30).zones[1].content)
        assertEquals(ContentSpec.AndroidApp("com.example.player"), settings.profile(BuiltInProfiles.ID_SPLIT_50_50).zones[1].content)
        assertEquals(ContentSpec.MiniMedia("ru.yandex.music"), settings.profile(BuiltInProfiles.ID_INFO_50_25_25).zones[1].content)
    }

    @Test
    fun legacyMusicPlacementRemainsAvailableAndFocusHasNoMediaZone() {
        val old = DriveSettingsCodec.fromJson("""{"preferredMediaPackage":"ru.yandex.music","activeProfileId":"split_50_50"}""")
        assertEquals(ContentSpec.AndroidApp("ru.yandex.music"), old.profile(BuiltInProfiles.ID_SPLIT_50_50).zones[1].content)
        assertEquals(listOf("nav"), old.profile(BuiltInProfiles.ID_FOCUS_100).zones.map { it.id })
    }

    @Test
    fun newGt7SettingsRoundTripAndClampVdDpi() {
        val s = DriveSettings(vdDpi = 240, clockShowsSpeed = true, wifiAdbAutoStart = true, thirdPartyMediaBroadcast = false)
        assertEquals(s, DriveSettingsCodec.fromJson(DriveSettingsCodec.toJson(s)))
        val clamped = DriveSettingsCodec.fromJson("""{"vdDpi":999}""")
        assertEquals(300, clamped.vdDpi)
    }

    @Test fun musicAutostartDefaultsOnAndRoundTripsDisabled() {
        assertTrue(DriveSettings().musicAutostart)
        val decoded = DriveSettingsCodec.fromJson(DriveSettingsCodec.toJson(DriveSettings(musicAutostart = false)))
        assertFalse(decoded.musicAutostart)
        assertTrue(DriveSettingsCodec.fromJson("{}").musicAutostart)
    }

    @Test fun `steering threshold steps cycle and wrap`() {
        assertEquals(15, SteeringThresholdSteps.next(10))
        assertEquals(45, SteeringThresholdSteps.next(30))
        assertEquals(10, SteeringThresholdSteps.next(45))
        assertEquals(10, SteeringThresholdSteps.next(99))
    }

    @Test
    fun debugHttpEnabledDefaultsOffAndRoundTrips() {
        assertFalse(DriveSettings().debugHttpEnabled)
        assertFalse(DriveSettingsCodec.fromJson("{}").debugHttpEnabled)
        val enabled = DriveSettings(debugHttpEnabled = true)
        assertEquals(enabled, DriveSettingsCodec.fromJson(DriveSettingsCodec.toJson(enabled)))
        assertTrue(DriveSettingsCodec.toJson(enabled).contains("\"debugHttpEnabled\":true"))
    }

    @Test
    fun legacyWindowHostModeKeyIsIgnored() {
        val json = """{"windowHostMode":"FREEFORM","vdDpi":240}"""
        val settings = DriveSettingsCodec.fromJson(json)
        assertEquals(240, settings.vdDpi)
        assertFalse(DriveSettingsCodec.toJson(settings).contains("windowHostMode"))
    }

    @Test
    fun fuelToggleDefaultsToPercentAndRoundTrips() {
        val decoded = DriveSettingsCodec.fromJson("""{"schemaVersion":4}""")
        assertFalse(decoded.showFuelLiters)
        val encoded = DriveSettingsCodec.toJson(decoded.copy(showFuelLiters = true))
        assertTrue(encoded.contains("\"showFuelLiters\":true"))
        assertTrue(DriveSettingsCodec.fromJson(encoded).showFuelLiters)
    }
}
