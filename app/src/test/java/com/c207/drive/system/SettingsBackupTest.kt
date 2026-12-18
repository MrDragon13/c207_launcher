package com.c207.drive.system

import com.c207.drive.DriveSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class SettingsBackupTest {
    @Test
    fun exportAndImportRoundTripPreservesNewSettings() {
        val tmp = File.createTempFile("c207_settings_test", ".json")
        tmp.deleteOnExit()
        val original = DriveSettings(
            vdDpi = 240,
            clockShowsSpeed = true,
            wifiAdbAutoStart = false,
            thirdPartyMediaBroadcast = true
        )
        val exported = SettingsBackup.exportToFile(original, tmp)
        assertTrue(exported.isSuccess)

        val imported = SettingsBackup.importFromFile(tmp)
        assertTrue(imported.isSuccess)
        assertEquals(original, imported.getOrThrow())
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
}
