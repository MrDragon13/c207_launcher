package com.c207.drive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppDrawerCatalogTest {
    @Test
    fun mapsFriendlyNamesAndHidesUtilityAppsByDefault() {
        val raw = listOf(
            RawAppInfo("com.ivicar.avm", "com.szchoiceway.AvmActivity", "AVM"),
            RawAppInfo("com.szchoiceway.fatset", "com.szchoiceway.fatset.FatSetMainActivity", "FatSet"),
            RawAppInfo("ru.yandex.yandexnavi", "ru.yandex.yandexnavi.core.NavigatorActivity", "Яндекс Навигатор")
        )
        val defaultList = AppDrawerCatalog.curate(raw, showSystemApps = false)
        assertEquals(2, defaultList.size)
        assertEquals("Камера 360", defaultList.first { it.packageName == "com.ivicar.avm" }.displayLabel)
        assertEquals(AppCategory.AUTO, defaultList.first { it.packageName == "com.ivicar.avm" }.category)
        assertFalse(defaultList.any { it.packageName == "com.szchoiceway.fatset" })

        val fullList = AppDrawerCatalog.curate(raw, showSystemApps = true)
        assertTrue(fullList.any { it.packageName == "com.szchoiceway.fatset" })
    }
}
