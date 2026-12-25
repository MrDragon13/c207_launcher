package com.c207.drive.ui.shell

import android.view.LayoutInflater
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.c207.drive.R
import com.c207.drive.catalog.AppCategory
import com.c207.drive.catalog.CuratedAppEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class AppCatalogControllerTest {

    @Test
    fun filterItemsAppliesSearchAndFavoritesAndSortsByUseCount() {
        val activity = Robolectric.buildActivity(AppCompatActivity::class.java).setup().get()
        activity.setTheme(androidx.appcompat.R.style.Theme_AppCompat_NoActionBar)
        val root = LayoutInflater.from(activity).inflate(R.layout.activity_main, null, false)
        val events = mutableListOf<String>()
        val controller = AppCatalogController(
            context = activity,
            root = root,
            pinnedProvider = { setOf("ru.yandex.music") },
            recentProvider = { listOf("com.example.b", "com.example.a") },
            callbacks = object : AppCatalogController.Callbacks {
                override fun onLaunchInZone(packageName: String, zoneId: String?) { events += "launch:$packageName:$zoneId" }
                override fun onLaunchFullscreen(packageName: String) { events += "full:$packageName" }
                override fun onTogglePinned(packageName: String) { events += "pin:$packageName" }
                override fun onOpenTargetPicker(packageName: String, label: String) { events += "pick:$packageName" }
                override fun onCloseTargetPicker() { events += "close" }
                override fun onCatalogModeChanged(expanded: Boolean) { events += "expanded:$expanded" }
            },
            useCountsProvider = { mapOf("com.example.b" to 10L, "com.example.a" to 2L) }
        )

        val items = listOf(
            AppCatalogController.Item(CuratedAppEntry("com.example.a", ".A", "Alpha", AppCategory.ALL), "Alpha", null, false),
            AppCatalogController.Item(CuratedAppEntry("com.example.b", ".B", "Beta", AppCategory.ALL), "Beta", null, false),
            AppCatalogController.Item(CuratedAppEntry("ru.yandex.music", ".M", "Яндекс Музыка", AppCategory.ALL), "Музыка", null, true)
        )
        val sorted = controller.filterItems(items)
        assertEquals("com.example.b", sorted.first().entry.packageName)

        // Click "Избранные" tab after expanding
        controller.setExpanded(true)
        assertTrue(events.isEmpty())
        val filtersRow = root.findViewById<LinearLayout>(R.id.catalogFilters)
        assertEquals(4, filtersRow.childCount)
        filtersRow.getChildAt(0).performClick() // Избранные
        assertTrue(filtersRow.getChildAt(0).isSelected)
        assertEquals(listOf("ru.yandex.music"), controller.filterItems(items).map { it.entry.packageName })

        // Target picker routes explicit zone
        controller.bindTargetPicker("ru.yandex.yandexnavi", "Навигатор")
        assertEquals("Навигатор", root.findViewById<TextView>(R.id.tvTargetPickerPackage).text.toString())
        root.findViewById<View>(R.id.btnTargetRightZone).performClick()
        assertEquals(listOf("launch:ru.yandex.yandexnavi:media", "close"), events)
    }

    @Test
    fun toggleSearchVisibilitySwitchesEditTextVisibility() {
        val activity = Robolectric.buildActivity(AppCompatActivity::class.java).setup().get()
        activity.setTheme(androidx.appcompat.R.style.Theme_AppCompat_NoActionBar)
        val root = LayoutInflater.from(activity).inflate(R.layout.activity_main, null, false)
        val controller = AppCatalogController(
            activity, root, { emptySet() }, { emptyList() },
            object : AppCatalogController.Callbacks {
                override fun onLaunchInZone(packageName: String, zoneId: String?) = Unit
                override fun onLaunchFullscreen(packageName: String) = Unit
                override fun onTogglePinned(packageName: String) = Unit
                override fun onOpenTargetPicker(packageName: String, label: String) = Unit
                override fun onCloseTargetPicker() = Unit
                override fun onCatalogModeChanged(expanded: Boolean) = Unit
            }
        )
        assertEquals(View.GONE, controller.etStartSearch.visibility)
        controller.toggleSearchVisibility()
        assertEquals(View.VISIBLE, controller.etStartSearch.visibility)
        controller.toggleSearchVisibility()
        assertEquals(View.GONE, controller.etStartSearch.visibility)
    }

    @Test
    fun handleBackStepClosesSearchThenCollapsesExpandedThenReturnsFalse() {
        val activity = Robolectric.buildActivity(AppCompatActivity::class.java).setup().get()
        activity.setTheme(androidx.appcompat.R.style.Theme_AppCompat_NoActionBar)
        val root = LayoutInflater.from(activity).inflate(R.layout.activity_main, null, false)
        val modeChanges = mutableListOf<Boolean>()
        val controller = AppCatalogController(
            activity, root, { emptySet() }, { emptyList() },
            object : AppCatalogController.Callbacks {
                override fun onLaunchInZone(packageName: String, zoneId: String?) = Unit
                override fun onLaunchFullscreen(packageName: String) = Unit
                override fun onTogglePinned(packageName: String) = Unit
                override fun onOpenTargetPicker(packageName: String, label: String) = Unit
                override fun onCloseTargetPicker() = Unit
                override fun onCatalogModeChanged(expanded: Boolean) { modeChanges += expanded }
            }
        )
        controller.setExpanded(true)
        controller.toggleSearchVisibility()
        assertEquals(View.VISIBLE, controller.etStartSearch.visibility)

        // 1st back closes search
        assertTrue(controller.handleBackStep())
        assertEquals(View.GONE, controller.etStartSearch.visibility)
        assertTrue(modeChanges.isEmpty())

        // 2nd back collapses expanded -> compact 3x3
        assertTrue(controller.handleBackStep())
        assertEquals(listOf(false), modeChanges)

        // 3rd back returns false (close panel)
        assertEquals(false, controller.handleBackStep())

        // Zone catalog mode closes immediately instead of collapsing to 3x3
        controller.setExpanded(true)
        assertEquals(false, controller.handleBackStep(zoneCatalog = true))
    }

    @Test
    fun assignModeRoutesTapToZoneWhileNormalModeOpensFullscreen() {
        val activity = Robolectric.buildActivity(AppCompatActivity::class.java).setup().get()
        activity.setTheme(androidx.appcompat.R.style.Theme_AppCompat_NoActionBar)
        val root = LayoutInflater.from(activity).inflate(R.layout.activity_main, null, false)
        val events = mutableListOf<String>()
        val controller = AppCatalogController(
            activity, root, { emptySet() }, { emptyList() },
            object : AppCatalogController.Callbacks {
                override fun onLaunchInZone(packageName: String, zoneId: String?) { events += "zone:$packageName:$zoneId" }
                override fun onLaunchFullscreen(packageName: String) { events += "full:$packageName" }
                override fun onTogglePinned(packageName: String) = Unit
                override fun onOpenTargetPicker(packageName: String, label: String) = Unit
                override fun onCloseTargetPicker() = Unit
                override fun onCatalogModeChanged(expanded: Boolean) = Unit
            }
        )
        controller.onAppTap("com.example.nav")
        controller.setAssignMode(true)
        controller.onAppTap("com.example.nav")
        controller.setAssignMode(false)
        controller.onAppTap("com.example.media")
        assertEquals(listOf("full:com.example.nav", "zone:com.example.nav:null", "full:com.example.media"), events)
    }
}
