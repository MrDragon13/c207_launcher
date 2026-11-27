package com.c207.drive

import org.junit.Assert.assertEquals
import org.junit.Test

class DriveSettingsTest {
    @Test
    fun roundTripJsonPreservesAllFields() {
        val original = DriveSettings(
            startupMode = StartupMode.DRIVING_7030,
            defaultNavPackage = "ru.dublgis.dgismobile",
            accentTheme = AccentTheme.AMG_ICE,
            speedSource = SpeedSource.GPS_ONLY,
            autoRestoreAfterAcc = false,
            autoRestoreAfter360 = true,
            showSystemApps = true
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
}
