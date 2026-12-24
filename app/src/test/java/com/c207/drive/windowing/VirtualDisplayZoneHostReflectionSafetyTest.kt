package com.c207.drive.windowing

import org.junit.Assert.assertNull
import org.junit.Test

class VirtualDisplayZoneHostReflectionSafetyTest {
    @Test
    fun `resolveTaskApi returns null when reflection target is unavailable`() {
        val resolved = VirtualDisplayZoneHostReflection.resolveTaskApi(
            className = "android.app.NoSuchTaskManager",
            methodName = "getService"
        )
        assertNull(resolved)
    }
}
