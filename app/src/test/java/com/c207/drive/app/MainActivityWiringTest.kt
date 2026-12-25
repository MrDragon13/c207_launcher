package com.c207.drive.app

import com.c207.drive.MainActivity
import com.c207.drive.domain.LifecycleBound
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class MainActivityWiringTest {
    @Test
    fun mainActivityDelegatesLifecycleToControllers() {
        val controller = FakeLifecycleBound()
        val ac = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = ac.get()
        activity.testControllers = listOf(controller)
        ac.pause().stop()
        assertEquals(listOf("stop"), controller.calls)
    }

    @Test
    fun mainActivityHasNoDirectThreadCreation() {
        val source = java.io.File("src/main/java/com/c207/drive/MainActivity.kt")
            .let { if (it.exists()) it else java.io.File("../app/src/main/java/com/c207/drive/MainActivity.kt") }
            .readText()
        assertFalse("MainActivity must not create raw Thread directly", Regex("""\bThread\s*\(""").containsMatchIn(source))
    }

    private class FakeLifecycleBound : LifecycleBound {
        val calls = mutableListOf<String>()
        override fun start() { calls += "start" }
        override fun stop() { calls += "stop" }
        override fun release() { calls += "release" }
    }
}
