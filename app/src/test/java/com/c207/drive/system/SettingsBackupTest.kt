package com.c207.drive.system

import com.c207.drive.settings.DriveSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.File

@RunWith(RobolectricTestRunner::class)
class SettingsBackupTest {
    private val manager by lazy { SettingsBackupManager(RuntimeEnvironment.getApplication()) }
    @Test
    fun exportAndImportRoundTripPreservesSafeSettingsAndDisablesWifiAdbAutoStart() {
        val tmp = File.createTempFile("c207_settings_test", ".json")
        tmp.deleteOnExit()
        val original = DriveSettings(
            vdDpi = 240,
            clockShowsSpeed = true,
            wifiAdbAutoStart = true,
            thirdPartyMediaBroadcast = true,
            customPrimaryPercent = 65,
            fullCatalogTab = com.c207.drive.settings.FullCatalogTab.ALPHA,
            favoritePackages = (1..9).map { "com.example.app" + it }
        )
        val exported = manager.exportToFile(original, tmp)
        assertTrue(exported.isSuccess)

        val imported = manager.importFromFile(tmp).getOrThrow()
        assertEquals(240, imported.vdDpi)
        assertEquals(true, imported.clockShowsSpeed)
        assertEquals(true, imported.thirdPartyMediaBroadcast)
        assertEquals(65, imported.customPrimaryPercent)
        assertEquals(original.fullCatalogTab, imported.fullCatalogTab)
        assertEquals(original.favoritePackages, imported.favoritePackages)
        // Security invariant: remote debugging must NEVER be enabled by importing a backup file.
        assertFalse(imported.wifiAdbAutoStart)
    }

    @Test
    fun exportPreservesPreviousBackupWhenAtomicMoveFails() {
        val tmp = File.createTempFile("c207_keep_old", ".json")
        tmp.deleteOnExit()
        tmp.writeText("ORIGINAL_BACKUP_CONTENT", Charsets.UTF_8)

        val res = manager.exportToFile(
            DriveSettings(vdDpi = 240),
            tmp,
            atomicMove = { _, _ -> false }
        )
        assertTrue(res.isFailure)
        assertEquals("ORIGINAL_BACKUP_CONTENT", tmp.readText(Charsets.UTF_8))
    }

    @Test
    fun importFailsGracefullyOnMissingOrMalformedFile() {
        val missing = File(System.getProperty("java.io.tmpdir"), "does_not_exist_c207.json")
        assertTrue(manager.importFromFile(missing).isFailure)

        val bad = File.createTempFile("c207_bad", ".json")
        bad.deleteOnExit()
        bad.writeText("not-json-at-all")
        assertTrue(manager.importFromFile(bad).isFailure)
    }

    @Test
    fun exportAndStrictImportPreserveMusicAutostartAndRejectNonBoolean() {
        val offFile = File.createTempFile("c207_music_off", ".json").apply { deleteOnExit() }
        val offJson = manager.exportToFile(DriveSettings(musicAutostart = false), offFile)
            .getOrThrow().readText(Charsets.UTF_8)
        assertFalse(SettingsBackupCodec.importStrictFromJson(offJson).getOrThrow().musicAutostart)

        val onFile = File.createTempFile("c207_music_on", ".json").apply { deleteOnExit() }
        val onJson = manager.exportToFile(DriveSettings(), onFile)
            .getOrThrow().readText(Charsets.UTF_8)
        assertTrue(onJson.contains("\"musicAutostart\":true"))
        assertTrue(
            SettingsBackupCodec.importStrictFromJson(onJson.replace("\"musicAutostart\":true", "\"musicAutostart\":\"yes\""))
                .isFailure
        )
    }

    @Test
    fun exportAndStrictImportPreserveWindowSmartLogicAndRejectNonBoolean() {
        val offFile = File.createTempFile("c207_window_off", ".json").apply { deleteOnExit() }
        val offJson = manager.exportToFile(DriveSettings(windowSmartLogic = false), offFile)
            .getOrThrow().readText(Charsets.UTF_8)
        assertFalse(SettingsBackupCodec.importStrictFromJson(offJson).getOrThrow().windowSmartLogic)
        val onJson = manager.exportToFile(DriveSettings(), File.createTempFile("c207_window_on", ".json").apply { deleteOnExit() })
            .getOrThrow().readText(Charsets.UTF_8)
        assertTrue(onJson.contains("\"windowSmartLogic\":true"))
        assertTrue(
            SettingsBackupCodec.importStrictFromJson(onJson.replace("\"windowSmartLogic\":true", "\"windowSmartLogic\":\"yes\""))
                .isFailure
        )
        // Old backups without the key fall back to the default (smart on).
        assertTrue(SettingsBackupCodec.importStrictFromJson(onJson.replace("\"windowSmartLogic\":true,", "")).getOrThrow().windowSmartLogic)
    }

    @Test
    fun exportAndStrictImportPreserveDebugHttpEnabledAndRejectNonBoolean() {
        val onFile = File.createTempFile("c207_debug_on", ".json").apply { deleteOnExit() }
        val onJson = manager.exportToFile(DriveSettings(debugHttpEnabled = true), onFile)
            .getOrThrow().readText(Charsets.UTF_8)
        assertTrue(onJson.contains("\"debugHttpEnabled\":true"))
        assertTrue(SettingsBackupCodec.importStrictFromJson(onJson).getOrThrow().debugHttpEnabled)

        val offFile = File.createTempFile("c207_debug_off", ".json").apply { deleteOnExit() }
        val offJson = manager.exportToFile(DriveSettings(debugHttpEnabled = false), offFile)
            .getOrThrow().readText(Charsets.UTF_8)
        assertFalse(SettingsBackupCodec.importStrictFromJson(offJson).getOrThrow().debugHttpEnabled)

        assertTrue(
            SettingsBackupCodec.importStrictFromJson(onJson.replace("\"debugHttpEnabled\":true", "\"debugHttpEnabled\":\"yes\""))
                .isFailure
        )
        // Old backups without the key fall back to default (off).
        assertFalse(SettingsBackupCodec.importStrictFromJson(onJson.replace(",\"debugHttpEnabled\":true", "")).getOrThrow().debugHttpEnabled)
    }

    @Test
    fun `a missing windowSmartLogic key uses the supplied fallback, not the default`() {
        val json = """{"schemaVersion":4,"vdDpi":300}"""
        val parsed = SettingsBackupCodec.importStrictFromJson(json, DriveSettings(windowSmartLogic = false)).getOrThrow()
        assertFalse(parsed.windowSmartLogic)
        val withTrue = SettingsBackupCodec.importStrictFromJson(
            json.replace("\"vdDpi\":300", "\"vdDpi\":300,\"windowSmartLogic\":true"),
            DriveSettings(windowSmartLogic = false)
        ).getOrThrow()
        assertTrue(withTrue.windowSmartLogic)
    }

    @Test
    fun strictImportRejectsInvalidTypesEnumsSchemaOnlyAndOutOfRangePercent() {
        assertTrue(SettingsBackupCodec.importStrictFromJson("{}").isFailure)
        assertTrue(SettingsBackupCodec.importStrictFromJson("""{"schemaVersion":4}""").isFailure)
        assertTrue(SettingsBackupCodec.importStrictFromJson("""{"schemaVersion":99,"vdDpi":300}""").isFailure)
        assertTrue(SettingsBackupCodec.importStrictFromJson("""{"schemaVersion":4,"vdDpi":"240"}""").isFailure)
        // Legacy key from pre-VD-only builds is accepted and ignored.
        assertTrue(SettingsBackupCodec.importStrictFromJson("""{"schemaVersion":4,"windowHostMode":"FREEFORM","vdDpi":240}""").isSuccess)
        assertTrue(SettingsBackupCodec.importStrictFromJson("""{"schemaVersion":4,"windowHostMode":"bad","vdDpi":240}""").isSuccess)
        assertTrue(SettingsBackupCodec.importStrictFromJson("""{"schemaVersion":4,"wifiAdbAutoStart":"true"}""").isFailure)
        assertTrue(SettingsBackupCodec.importStrictFromJson("""{"schemaVersion":4,"vdDpi":300""").isFailure)
        assertTrue(SettingsBackupCodec.importStrictFromJson("""{"schemaVersion":4,"vdDpi":300,"vdDpi":240}""").isFailure)
        assertTrue(SettingsBackupCodec.importStrictFromJson("""{"schemaVersion":4,"customPrimaryPercent":49}""").isFailure)
        assertTrue(SettingsBackupCodec.importStrictFromJson("""{"schemaVersion":4,"customPrimaryPercent":81}""").isFailure)
        assertTrue(SettingsBackupCodec.importStrictFromJson("""{"schemaVersion":4,"vdDpi":180}""").isFailure)
        assertTrue(SettingsBackupCodec.importStrictFromJson("""{"schemaVersion":4,"defaultNavPackage":"bad pkg!"}""").isFailure)
        assertTrue(SettingsBackupCodec.importStrictFromJson("""{"schemaVersion":4,"activeProfileId":"unknown_scene"}""").isFailure)
        assertTrue(SettingsBackupCodec.importStrictFromJson("""{"schemaVersion":4,"scene.city_70_30.nav":"ru.yandex.yandexnavi","scene.city_70_30.order":"nav,bad"}""").isFailure)

        // Exact inclusive bounds 50 and 80 must succeed.
        assertEquals(50, SettingsBackupCodec.importStrictFromJson("""{"schemaVersion":4,"customPrimaryPercent":50}""").getOrThrow().customPrimaryPercent)
        assertEquals(80, SettingsBackupCodec.importStrictFromJson("""{"schemaVersion":4,"customPrimaryPercent":80}""").getOrThrow().customPrimaryPercent)
    }

    @Test
    fun importPreservesFuelToggleAndKeepsWifiAdbForcedOff() {
        val json = """{"schemaVersion":4,"clockShowsSpeed":true,"showFuelLiters":true,"wifiAdbAutoStart":true}"""
        val imported = SettingsBackupCodec.importStrictFromJson(json, DriveSettings()).getOrThrow()
        assertTrue(imported.showFuelLiters)
        assertFalse(imported.wifiAdbAutoStart)
    }
}

