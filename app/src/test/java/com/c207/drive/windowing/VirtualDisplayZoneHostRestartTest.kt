package com.c207.drive.windowing

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.graphics.Rect
import android.widget.FrameLayout
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class VirtualDisplayZoneHostRestartTest {

    @Suppress("DEPRECATION")
    private fun registerLaunchablePackage(app: Application, pkg: String, activityCls: String) {
        val pm = Shadows.shadowOf(app.packageManager)
        val pkgInfo = PackageInfo().apply {
            packageName = pkg
            applicationInfo = ApplicationInfo().apply {
                packageName = pkg
                name = pkg
            }
            activities = arrayOf(
                ActivityInfo().apply {
                    packageName = pkg
                    name = activityCls
                    exported = true
                }
            )
        }
        pm.installPackage(pkgInfo)
        val resolveInfo = android.content.pm.ResolveInfo().apply {
            activityInfo = pkgInfo.activities[0]
        }
        val queryIntent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
            setPackage(pkg)
        }
        pm.addResolveInfoForIntent(queryIntent, resolveInfo)
    }

    private fun setZoneDisplayId(host: VirtualDisplayZoneHost, zoneId: String, displayId: Int) {
        val zonesField = VirtualDisplayZoneHost::class.java.getDeclaredField("zones")
        zonesField.isAccessible = true
        @Suppress("UNCHECKED_CAST")
        val zones = zonesField.get(host) as Map<String, Any>
        val holder = zones.getValue(zoneId)
        val displayIdField = holder.javaClass.getDeclaredField("displayId")
        displayIdField.isAccessible = true
        displayIdField.setInt(holder, displayId)
    }

    @Test
    fun restartZoneApp_fallsBackToLaunchIntent_whenActiveActivityIsNull() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val pkg = "com.example.nav"
        val activityCls = "com.example.nav.MainActivity"
        registerLaunchablePackage(app, pkg, activityCls)

        val container = FrameLayout(app)
        val host = VirtualDisplayZoneHost(
            context = app,
            parentContainer = container,
            onZoneTouched = {}
        )
        host.applyZones(
            expected = mapOf("left" to (pkg to Rect(0, 0, 800, 600))),
            activities = emptyMap()
        )
        setZoneDisplayId(host, "left", 42)

        val restarted = host.restartZoneApp("left")
        assertTrue("restartZoneApp should succeed via getLaunchIntentForPackage fallback", restarted)

        val started = Shadows.shadowOf(app).nextStartedActivity
        assertNotNull("Expected startActivity to be called", started)
        assertEquals(ComponentName(pkg, activityCls), started.component)
        assertTrue((started.flags and Intent.FLAG_ACTIVITY_NEW_TASK) != 0)
        assertTrue((started.flags and Intent.FLAG_ACTIVITY_CLEAR_TASK) != 0)
    }

    @Test
    fun restartZoneApp_returnsFalse_whenActiveActivityAndLaunchIntentMissing() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val pkg = "com.example.missing"
        val container = FrameLayout(app)
        val host = VirtualDisplayZoneHost(
            context = app,
            parentContainer = container,
            onZoneTouched = {}
        )
        host.applyZones(
            expected = mapOf("left" to (pkg to Rect(0, 0, 800, 600))),
            activities = emptyMap()
        )
        setZoneDisplayId(host, "left", 42)

        val restarted = host.restartZoneApp("left")
        assertFalse(restarted)
    }
}
