package com.c207.drive.boot

import android.content.Intent
import android.content.pm.PackageManager
import android.os.UserManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.android.controller.ActivityController

@RunWith(RobolectricTestRunner::class)
class BootHomeActivityTest {
    @Test fun unlockedStartsMainAndFinishes() {
        val shadow = Shadows.shadowOf(RuntimeEnvironment.getApplication().getSystemService(UserManager::class.java))
        shadow.setUserUnlocked(true)
        val controller = Robolectric.buildActivity(BootHomeActivity::class.java)
        controller.setup()
        val activity = controller.get()
        val next = Shadows.shadowOf(activity).nextStartedActivity
        assertNotNull(next)
        assertEquals("com.c207.drive.MainActivity", next?.component?.className)
        assertTrue(activity.isFinishing)
        controller.destroy()
    }

    @Test fun lockedWaitsForUnlockBroadcastOnce() {
        val shadow = Shadows.shadowOf(RuntimeEnvironment.getApplication().getSystemService(UserManager::class.java))
        shadow.setUserUnlocked(false)
        val controller = Robolectric.buildActivity(BootHomeActivity::class.java)
        controller.setup()
        val activity = controller.get()
        assertEquals(null, Shadows.shadowOf(activity).nextStartedActivity)
        shadow.setUserUnlocked(true)
        RuntimeEnvironment.getApplication()
            .sendBroadcast(Intent(Intent.ACTION_USER_UNLOCKED))
        org.robolectric.shadows.ShadowLooper.idleMainLooper()
        val next = Shadows.shadowOf(activity).nextStartedActivity
        assertNotNull(next)
        assertEquals("com.c207.drive.MainActivity", next?.component?.className)
        assertTrue(activity.isFinishing)
        controller.destroy()
    }

    @Test fun manifestBootHomeIsDirectBootAndMainIsNot() {
        val ctx = RuntimeEnvironment.getApplication()
        val pm = ctx.packageManager
        val boot = pm.getActivityInfo(
            android.content.ComponentName(ctx, BootHomeActivity::class.java),
            PackageManager.GET_META_DATA
        )
        // ActivityInfo carries the per-component directBootAware flag; read it reflectively on API 34.
        val bootFlag = runCatching {
            boot.javaClass.getField("directBootAware").getBoolean(boot)
        }.getOrDefault(false)
        assertTrue(bootFlag)
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        val resolved = pm.queryIntentActivities(home, PackageManager.MATCH_DEFAULT_ONLY)
        assertTrue(resolved.any { it.activityInfo.name.contains("BootHomeActivity") })
    }

    @Test fun `only sanitized boot handoff is public and direct commands require DUMP`() {
        val ctx = RuntimeEnvironment.getApplication()
        val pm = ctx.packageManager
        val main = pm.getActivityInfo(android.content.ComponentName(ctx, com.c207.drive.MainActivity::class.java), 0)
        assertFalse(main.directBootAware)
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        val resolved = pm.queryIntentActivities(home, PackageManager.GET_RESOLVED_FILTER)
        assertEquals("android.permission.DUMP", main.permission)
        assertFalse(resolved.any { it.activityInfo.name == main.name })
        assertTrue(resolved.any { it.activityInfo.name == BootHomeActivity::class.java.name })
        val entry = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        assertTrue(pm.queryIntentActivities(entry, 0).any { it.activityInfo.name == BootHomeActivity::class.java.name })
    }
}

