package com.c207.drive.system

import com.c207.drive.DriveSettings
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
            thirdPartyMediaBroadcast = true
        )
        val exported = SettingsBackup.exportToFile(original, tmp)
        assertTrue(exported.isSuccess)

        val imported = SettingsBackup.importFromFile(tmp).getOrThrow()
        assertEquals(240, imported.vdDpi)
        assertEquals(true, imported.clockShowsSpeed)
        assertEquals(true, imported.thirdPartyMediaBroadcast)
        // Security invariant: remote debugging must NEVER be enabled by importing a backup file.
        assertFalse(imported.wifiAdbAutoStart)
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
    fun strictImportRejectsEmptyUnknownSchemaTruncatedDuplicateBadBoundsAndPackages() {
        assertTrue(SettingsBackup.importStrictFromJson("{}").isFailure)
        assertTrue(SettingsBackup.importStrictFromJson("""{"schemaVersion":99,"vdDpi":300}""").isFailure)
        assertTrue(SettingsBackup.importStrictFromJson("""{"schemaVersion":4,"vdDpi":300""").isFailure)
        assertTrue(SettingsBackup.importStrictFromJson("""{"schemaVersion":4,"vdDpi":300,"vdDpi":240}""").isFailure)
        assertTrue(SettingsBackup.importStrictFromJson("""{"schemaVersion":4,"customPrimaryPercent":99}""").isFailure)
        assertTrue(SettingsBackup.importStrictFromJson("""{"schemaVersion":4,"customPrimaryPercent":10}""").isFailure)
        assertTrue(SettingsBackup.importStrictFromJson("""{"schemaVersion":4,"vdDpi":180}""").isFailure)
        assertTrue(SettingsBackup.importStrictFromJson("""{"schemaVersion":4,"defaultNavPackage":"bad pkg!"}""").isFailure)
        assertTrue(SettingsBackup.importStrictFromJson("""{"unrelatedKey":"hello"}""").isFailure)
    }
}
