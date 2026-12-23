package com.c207.drive.system

import com.c207.drive.settings.DriveSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class SettingsBackupTest {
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
        val exported = SettingsBackup.exportToFile(original, tmp)
        assertTrue(exported.isSuccess)

        val imported = SettingsBackup.importFromFile(tmp).getOrThrow()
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

        val res = SettingsBackup.exportToFile(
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
        assertTrue(SettingsBackup.importFromFile(missing).isFailure)

        val bad = File.createTempFile("c207_bad", ".json")
        bad.deleteOnExit()
        bad.writeText("not-json-at-all")
        assertTrue(SettingsBackup.importFromFile(bad).isFailure)
    }

    @Test
    fun exportAndStrictImportPreserveMusicAutostartAndRejectNonBoolean() {
        val offFile = File.createTempFile("c207_music_off", ".json").apply { deleteOnExit() }
        val offJson = SettingsBackup.exportToFile(DriveSettings(musicAutostart = false), offFile)
            .getOrThrow().readText(Charsets.UTF_8)
        assertFalse(SettingsBackup.importStrictFromJson(offJson).getOrThrow().musicAutostart)

        val onFile = File.createTempFile("c207_music_on", ".json").apply { deleteOnExit() }
        val onJson = SettingsBackup.exportToFile(DriveSettings(), onFile)
            .getOrThrow().readText(Charsets.UTF_8)
        assertTrue(onJson.contains("\"musicAutostart\":true"))
        assertTrue(
            SettingsBackup.importStrictFromJson(onJson.replace("\"musicAutostart\":true", "\"musicAutostart\":\"yes\""))
                .isFailure
        )
    }

    @Test
    fun exportAndStrictImportPreserveWindowSmartLogicAndRejectNonBoolean() {
        val offFile = File.createTempFile("c207_window_off", ".json").apply { deleteOnExit() }
        val offJson = SettingsBackup.exportToFile(DriveSettings(windowSmartLogic = false), offFile)
            .getOrThrow().readText(Charsets.UTF_8)
        assertFalse(SettingsBackup.importStrictFromJson(offJson).getOrThrow().windowSmartLogic)
        val onJson = SettingsBackup.exportToFile(DriveSettings(), File.createTempFile("c207_window_on", ".json").apply { deleteOnExit() })
            .getOrThrow().readText(Charsets.UTF_8)
        assertTrue(onJson.contains("\"windowSmartLogic\":true"))
        assertTrue(
            SettingsBackup.importStrictFromJson(onJson.replace("\"windowSmartLogic\":true", "\"windowSmartLogic\":\"yes\""))
                .isFailure
        )
        // Old backups without the key fall back to the default (smart on).
        assertTrue(SettingsBackup.importStrictFromJson(onJson.replace("\"windowSmartLogic\":true,", "")).getOrThrow().windowSmartLogic)
    }

    @Test
    fun exportAndStrictImportPreserveDebugHttpEnabledAndRejectNonBoolean() {
        val onFile = File.createTempFile("c207_debug_on", ".json").apply { deleteOnExit() }
        val onJson = SettingsBackup.exportToFile(DriveSettings(debugHttpEnabled = true), onFile)
            .getOrThrow().readText(Charsets.UTF_8)
        assertTrue(onJson.contains("\"debugHttpEnabled\":true"))
        assertTrue(SettingsBackup.importStrictFromJson(onJson).getOrThrow().debugHttpEnabled)

        val offFile = File.createTempFile("c207_debug_off", ".json").apply { deleteOnExit() }
        val offJson = SettingsBackup.exportToFile(DriveSettings(debugHttpEnabled = false), offFile)
            .getOrThrow().readText(Charsets.UTF_8)
        assertFalse(SettingsBackup.importStrictFromJson(offJson).getOrThrow().debugHttpEnabled)

        assertTrue(
            SettingsBackup.importStrictFromJson(onJson.replace("\"debugHttpEnabled\":true", "\"debugHttpEnabled\":\"yes\""))
                .isFailure
        )
        // Old backups without the key fall back to default (off).
        assertFalse(SettingsBackup.importStrictFromJson(onJson.replace(",\"debugHttpEnabled\":true", "")).getOrThrow().debugHttpEnabled)
    }

    @Test
    fun `a missing windowSmartLogic key uses the supplied fallback, not the default`() {
        val json = """{"schemaVersion":4,"vdDpi":300}"""
        val parsed = SettingsBackup.importStrictFromJson(json, DriveSettings(windowSmartLogic = false)).getOrThrow()
        assertFalse(parsed.windowSmartLogic)
        val withTrue = SettingsBackup.importStrictFromJson(
            json.replace("\"vdDpi\":300", "\"vdDpi\":300,\"windowSmartLogic\":true"),
            DriveSettings(windowSmartLogic = false)
        ).getOrThrow()
        assertTrue(withTrue.windowSmartLogic)
    }

    @Test
    fun strictImportRejectsInvalidTypesEnumsSchemaOnlyAndOutOfRangePercent() {
        assertTrue(SettingsBackup.importStrictFromJson("{}").isFailure)
        assertTrue(SettingsBackup.importStrictFromJson("""{"schemaVersion":4}""").isFailure)
        assertTrue(SettingsBackup.importStrictFromJson("""{"schemaVersion":99,"vdDpi":300}""").isFailure)
        assertTrue(SettingsBackup.importStrictFromJson("""{"schemaVersion":4,"vdDpi":"240"}""").isFailure)
        // Legacy key from pre-VD-only builds is accepted and ignored.
        assertTrue(SettingsBackup.importStrictFromJson("""{"schemaVersion":4,"windowHostMode":"FREEFORM","vdDpi":240}""").isSuccess)
        assertTrue(SettingsBackup.importStrictFromJson("""{"schemaVersion":4,"windowHostMode":"bad","vdDpi":240}""").isSuccess)
        assertTrue(SettingsBackup.importStrictFromJson("""{"schemaVersion":4,"wifiAdbAutoStart":"true"}""").isFailure)
        assertTrue(SettingsBackup.importStrictFromJson("""{"schemaVersion":4,"vdDpi":300""").isFailure)
        assertTrue(SettingsBackup.importStrictFromJson("""{"schemaVersion":4,"vdDpi":300,"vdDpi":240}""").isFailure)
        assertTrue(SettingsBackup.importStrictFromJson("""{"schemaVersion":4,"customPrimaryPercent":49}""").isFailure)
        assertTrue(SettingsBackup.importStrictFromJson("""{"schemaVersion":4,"customPrimaryPercent":81}""").isFailure)
        assertTrue(SettingsBackup.importStrictFromJson("""{"schemaVersion":4,"vdDpi":180}""").isFailure)
        assertTrue(SettingsBackup.importStrictFromJson("""{"schemaVersion":4,"defaultNavPackage":"bad pkg!"}""").isFailure)
        assertTrue(SettingsBackup.importStrictFromJson("""{"schemaVersion":4,"activeProfileId":"unknown_scene"}""").isFailure)
        assertTrue(SettingsBackup.importStrictFromJson("""{"schemaVersion":4,"scene.city_70_30.nav":"ru.yandex.yandexnavi","scene.city_70_30.order":"nav,bad"}""").isFailure)

        // Exact inclusive bounds 50 and 80 must succeed.
        assertEquals(50, SettingsBackup.importStrictFromJson("""{"schemaVersion":4,"customPrimaryPercent":50}""").getOrThrow().customPrimaryPercent)
        assertEquals(80, SettingsBackup.importStrictFromJson("""{"schemaVersion":4,"customPrimaryPercent":80}""").getOrThrow().customPrimaryPercent)
    }
}
