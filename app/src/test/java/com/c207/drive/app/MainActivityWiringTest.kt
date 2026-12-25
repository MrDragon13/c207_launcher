package com.c207.drive.app

import com.c207.drive.MainActivity
import com.c207.drive.domain.LifecycleBound
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class MainActivityWiringTest {

    private fun mainActivitySource(): String = File("src/main/java/com/c207/drive/MainActivity.kt")
        .let { if (it.exists()) it else File("../app/src/main/java/com/c207/drive/MainActivity.kt") }
        .readText()

    @Test
    fun mainActivityDelegatesLifecycleToControllers() {
        val controller = FakeLifecycleBound()
        val ac = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = ac.get()
        activity.testControllers = listOf(controller)
        ac.pause().stop()
        assertEquals(listOf("stop"), controller.calls)
        activity.testControllers = null
        ac.destroy()
    }

    @Test
    fun mainActivityStaysThinWithoutRawThreadsAndWiresAllHardwareStacks() {
        val source = mainActivitySource()
        val session = File("src/main/java/com/c207/drive/app/RuntimeSession.kt").readText()
        val lineCount = source.lines().size
        assertTrue("MainActivity.kt must be <= 280 LOC, got $lineCount", lineCount <= 280)
        assertTrue("Keep lifecycle code readable", source.lineSequence().all { it.length <= 160 })
        assertFalse("MainActivity must not create raw Thread directly", Regex("""\bThread\s*\(""").containsMatchIn(source))
        listOf(
            "iEventServiceBridge",
            "mcuLogObserver",
            "eventCenterBridge",
            "mediaSessionController",
            "mediaAutostartCoordinator",
            "preferredWifiController",
            "oemGate.openComand()",
            "SceneResumeGate",
            "onPriorityChanged"
        ).forEach { symbol ->
            assertTrue("Expected $symbol to be wired in MainActivity.kt", source.contains(symbol) || session.contains(symbol))
        }
    }

    private class FakeLifecycleBound : LifecycleBound {
        val calls = mutableListOf<String>()
        override fun start() { calls += "start" }
        override fun stop() { calls += "stop" }
        override fun release() { calls += "release" }
    }
}
