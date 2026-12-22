package com.c207.drive.catalog

import com.c207.drive.core.model.BuiltInProfiles
import com.c207.drive.shell.v3.Destination
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppDrawerCatalogTest {
    @Test
    fun mapsFriendlyNamesAndHidesUtilityAppsByDefault() {
        val raw = listOf(
            RawAppInfo("com.ivicar.avm", "com.szchoiceway.AvmActivity", "AVM"),
            RawAppInfo("com.szchoiceway.ksw_fc", "FrontCameraActivity", "Front camera"),
            RawAppInfo("com.szchoiceway.dsp", "MainActivity", "Audio"),
            RawAppInfo("com.szchoiceway.fatset", "com.szchoiceway.fatset.FatSetMainActivity", "FatSet"),
            RawAppInfo("ru.yandex.yandexnavi", "ru.yandex.yandexnavi.core.NavigatorActivity", "Яндекс Навигатор")
        )
        val defaultList = AppDrawerCatalog.curate(raw, showSystemApps = false)
        assertEquals(2, defaultList.size)
        assertEquals("DSP", defaultList.first { it.packageName == "com.szchoiceway.dsp" }.displayLabel)
        assertEquals(AppCategory.AUTO, defaultList.first { it.packageName == "com.szchoiceway.dsp" }.category)
        assertFalse(defaultList.any { it.packageName == "com.szchoiceway.fatset" })

        val fullList = AppDrawerCatalog.curate(raw, showSystemApps = true)
        assertTrue(fullList.any { it.packageName == "com.szchoiceway.fatset" })
        val excludedCameras = setOf("com.ivicar.avm", "com.szchoiceway.ksw_fc")
        assertTrue(defaultList.none { it.packageName in excludedCameras })
        assertTrue(fullList.none { it.packageName in excludedCameras })
    }

    @Test
    fun showsOnlyAvailableAppZonesAndKeepsAnExistingTaskInItsZone() {
        val info = BuiltInProfiles.byId(BuiltInProfiles.ID_INFO_50_25_25)
        assertEquals(listOf("nav", "media"), AppDrawerCatalog.zoneTargets(info, null, null))
        assertEquals(listOf("nav"), AppDrawerCatalog.zoneTargets(info, "nav", null))
        assertEquals(emptyList<String>(), AppDrawerCatalog.zoneTargets(info, "nav", "media"))
        assertEquals(listOf("media"), AppDrawerCatalog.zoneTargets(info, null, "media"))
        val music = BuiltInProfiles.byId(BuiltInProfiles.ID_MEDIA_100)
        assertEquals(listOf("media"), AppDrawerCatalog.zoneTargets(music, null, null))
    }

    @Test
    fun defaultLaunchRespectsAssignmentsAndKeepsOemAppsOutOfZones() {
        val targets = listOf("nav", "media")
        assertEquals(Destination.Zone("nav"), AppDrawerCatalog.primaryDestination(AppCategory.NAVI, targets, "media", "nav"))
        assertEquals(Destination.Zone("media"), AppDrawerCatalog.primaryDestination(AppCategory.MEDIA, targets, "media", null))
        assertEquals(Destination.AskUser, AppDrawerCatalog.primaryDestination(AppCategory.NAVI, targets, "media", null))
        assertEquals(Destination.Fullscreen, AppDrawerCatalog.primaryDestination(AppCategory.AUTO, targets, "nav", null))
    }

    @Test
    fun recentAppsAreUniqueMostRecentFirstAndCappedAtFour() {
        assertEquals(listOf("b", "a", "c", "d"), AppDrawerCatalog.recordRecent(listOf("a", "b", "c", "d"), "b"))
        assertEquals(listOf("e", "a", "b", "c"), AppDrawerCatalog.recordRecent(listOf("a", "b", "c", "d"), "e"))
    }
}
