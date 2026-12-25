package com.c207.drive.ui.shell

import android.view.LayoutInflater
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.c207.drive.R
import com.c207.drive.settings.AccentTheme
import com.c207.drive.settings.DriveSettings
import com.c207.drive.settings.SpeedSource
import com.c207.drive.settings.StartupMode
import com.c207.drive.shell.v3.MotionMode
import com.c207.drive.ui.theme.CockpitAppearance
import com.c207.drive.ui.theme.CockpitTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class QuickControlsAndSettingsTest {

    private fun makeCallbacks(brightnessLog: MutableList<Int>, events: MutableList<String>) =
        object : QuickControlsAndSettingsController.Callbacks {
            override fun onBrightnessChanged(percent: Int) { brightnessLog += percent }
            override fun onScreenOff() { events += "off" }
            override fun onPreferredWifiClick() { events += "wifi" }
            override fun onPreferredWifiLongClick() { events += "wifi_long" }
            override fun onOpenSettingsV3() { events += "settings" }
            override fun onOpenHeadUnitSettings() { events += "hu" }
            override fun onOpenAndroidSettings() { events += "android" }
            override fun onChooseHomeApp() { events += "home" }
            override fun onOpenSceneEditor() { events += "scene_editor" }
            override fun onSyncCarTime() { events += "ntp" }
            override fun onCheckLocalApk() { events += "apk" }
            override fun onBackupSettings() { events += "backup" }
            override fun onRestoreSettings() { events += "restore" }
            override fun onOpenDiagnostics() { events += "diag" }
            override fun onToggleWifiAdb() { events += "adb" }
            override fun onOpenWireGuard() { events += "wg" }
            override fun onSaveDiagLog() { events += "save_log" }
            override fun onShareDiagLog() { events += "share_log" }
            override fun onToggleEvtCallbacks() { events += "evt" }
            override fun onDemoArtworkMotion() { events += "demo_art" }
            override fun onOpenVdLab() { events += "vd_lab" }
            override fun onToggleDebugRecord() { events += "rec" }
            override fun onCloseOverlay() { events += "close" }
            override fun onApplyAppearance(theme: CockpitTheme, appearance: CockpitAppearance, accent: AccentTheme, motionMode: MotionMode) {
                events += "apply:$theme:$appearance:$accent"
            }
            override fun onToggleDebugHttp(enabled: Boolean) { events += "http:$enabled" }
            override fun onNightDriveChanged(active: Boolean) { events += "night:$active" }
        }

    @Test
    fun nightDriveRestoresRealSyncedBrightnessAndThemePreviewIsInflated() {
        val activity = Robolectric.buildActivity(AppCompatActivity::class.java).setup().get()
        activity.setTheme(androidx.appcompat.R.style.Theme_AppCompat_NoActionBar)
        val root = LayoutInflater.from(activity).inflate(R.layout.activity_main, null, false)
        var settings = DriveSettings()
        val brightnessLog = mutableListOf<Int>()
        val events = mutableListOf<String>()
        val controller = QuickControlsAndSettingsController(
            root = root,
            settingsProvider = { settings },
            onSettingsMutated = { settings = it },
            callbacks = makeCallbacks(brightnessLog, events),
            isDebuggable = true
        )

        // view_theme_preview.xml must be inflated into appearancePreview
        val preview = root.findViewById<FrameLayout>(R.id.appearancePreview)
        assertTrue("Expected inflated theme preview child", preview.childCount > 0)

        // Quick controls render brightness and Wi-Fi status without triggering listener
        controller.renderQuickControls(73, "подкл.")
        assertEquals("73%", root.findViewById<TextView>(R.id.tvQuickBrightnessVal).text.toString())
        assertTrue(root.findViewById<Button>(R.id.btnPreferredWifi).text.toString().contains("подкл."))
        assertTrue("renderQuickControls must not fire onBrightnessChanged", brightnessLog.isEmpty())

        // Night Drive saves 73%, dims to 10%, restores 73%
        controller.enterNightDrive()
        assertTrue(controller.isNightDriveActive)
        controller.exitNightDrive(animate = false)
        assertFalse(controller.isNightDriveActive)
        assertEquals(listOf(10, 73), brightnessLog)

        // btnToggleAccRestore toggles autoRestoreAfterAcc (NOT opening scene editor)
        val before = settings.autoRestoreAfterAcc
        root.findViewById<View>(R.id.btnToggleAccRestore).performClick()
        assertEquals(!before, settings.autoRestoreAfterAcc)
        assertFalse("btnToggleAccRestore must not open scene editor", "scene_editor" in events)

        // Localized labels for StartupMode and SpeedSource
        controller.renderSettings(DriveSettings(startupMode = StartupMode.DRIVING_7030, speedSource = SpeedSource.GPS_ONLY))
        assertEquals("Старт: Город 70/30", root.findViewById<Button>(R.id.btnToggleStartup).text.toString())
        assertEquals("Скорость: только GPS", root.findViewById<Button>(R.id.btnToggleSpeedSource).text.toString())

        // Debuggable exposes Demo Artwork button
        assertEquals(View.VISIBLE, root.findViewById<View>(R.id.btnDemoArtworkMotion).visibility)

        // VD DPI cycles strictly between 240 and 300 (matches DriveSettingsCodec)
        settings = settings.copy(vdDpi = 240)
        controller.renderSettings(settings)
        root.findViewById<View>(R.id.btnToggleVdDpi).performClick()
        assertEquals(300, settings.vdDpi)
        root.findViewById<View>(R.id.btnToggleVdDpi).performClick()
        assertEquals(240, settings.vdDpi)

        // Diagnostics shows real port or OFF (never hardcoded 5555 when null)
        controller.renderDiagnostics("status", "events", recording = true, wifiAdbPort = null)
        assertEquals("Wi-Fi ADB: нет подтверждения", root.findViewById<Button>(R.id.btnToggleWifiAdb).text.toString())
        assertEquals("REC: ON", root.findViewById<Button>(R.id.btnToggleDebugRecord).text.toString())
    }
}
