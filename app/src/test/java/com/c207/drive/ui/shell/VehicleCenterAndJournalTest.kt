package com.c207.drive.ui.shell

import android.view.LayoutInflater
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.c207.drive.R
import com.c207.drive.core.model.CentralLockState
import com.c207.drive.core.model.DriveMode
import com.c207.drive.settings.DriveSettings
import com.c207.drive.vehicle.VehicleStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class VehicleCenterAndJournalTest {

    @Test
    fun vehicleCenterPopulatesSemanticPillRowClimateAndRoutesJournalButton() {
        val activity = Robolectric.buildActivity(AppCompatActivity::class.java).setup().get()
        activity.setTheme(androidx.appcompat.R.style.Theme_AppCompat_NoActionBar)
        val root = LayoutInflater.from(activity).inflate(R.layout.activity_main, null, false)
        val events = mutableListOf<String>()
        val controller = VehicleCenterController(
            root,
            object : VehicleCenterController.Callbacks {
                override fun onCloseVehicleCenter() { events += "close" }
                override fun onOpenBoardJournal() { events += "journal" }
            }
        )

        val status = VehicleStatus(
            speed = 0,
            speedFromGps = false,
            rpm = 0,
            gearLabel = "P",
            driveMode = DriveMode.E,
            centralLock = CentralLockState.UNLOCKED,
            outsideTempC = 12.5f,
            tripDistanceKm = 14.3f,
            climateTempDriverC = 21.5f,
            climateTempPassengerC = 22f,
            climateFanLevelCan1 = 3,
            climateAutoCan1 = true,
            limActive = true,
            temp355B1C = 87
        )
        controller.render(status, DriveSettings(), nowMs = 1_000L)

        val pillRow = root.findViewById<LinearLayout>(R.id.vehiclePillRow)
        assertTrue("Expected semantic chips in vehiclePillRow", pillRow.childCount >= 3)
        val labels = (0 until pillRow.childCount).map { (pillRow.getChildAt(it) as TextView).text.toString() }
        assertTrue("Expected E chip in $labels", labels.any { it == "E" })
        assertTrue("Expected unlock chip in $labels", labels.any { it.contains("отперт") })
        assertTrue("Expected Режим LIM chip in $labels", labels.any { it == "Режим LIM" })
        assertTrue(labels.none { it.contains("0x355") || it.contains("87°C") })
        assertTrue(root.findViewById<TextView>(R.id.tvVehicleStatus).text.contains("поездка"))

        assertEquals(View.VISIBLE, root.findViewById<View>(R.id.vehicleClimate).visibility)
        assertEquals("21.5°", root.findViewById<TextView>(R.id.tvClimateTempLeft).text.toString())
        assertEquals("22°", root.findViewById<TextView>(R.id.tvClimateTempRight).text.toString())
        assertEquals("AUTO", root.findViewById<TextView>(R.id.tvClimateStatus).text.toString())

        root.findViewById<View>(R.id.btnOpenBoardJournal).performClick()
        assertEquals(listOf("close", "journal"), events)
    }
}
