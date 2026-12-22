package com.c207.drive.catalog

import org.junit.Assert.assertEquals
import org.junit.Test

class AppCatalogSortTest {
    private val first = CuratedAppEntry("example.first", "Main", "Alpha", AppCategory.ALL)
    private val second = CuratedAppEntry("example.second", "Main", "Beta", AppCategory.ALL)
    private val third = CuratedAppEntry("example.third", "Main", "Gamma", AppCategory.ALL)
    private val apps = listOf(third, second, first)

    @Test
    fun sortsByNameRecencyAndRealUsage() {
        assertEquals(listOf(first, second, third), AppDrawerCatalog.sortApps(apps, AppSort.ALPHABET, emptyList(), emptyMap(), emptyList()))
        assertEquals(listOf(third, first, second), AppDrawerCatalog.sortApps(apps, AppSort.RECENT, listOf(third.packageName), emptyMap(), emptyList()))
        assertEquals(listOf(second, third, first), AppDrawerCatalog.sortApps(apps, AppSort.FREQUENT, emptyList(), mapOf(second.packageName to 3L, third.packageName to 2L), emptyList()))
        assertEquals(listOf(third, first, second), AppDrawerCatalog.sortApps(apps, AppSort.FREQUENT, emptyList(), emptyMap(), listOf(third.packageName)))
    }
}
