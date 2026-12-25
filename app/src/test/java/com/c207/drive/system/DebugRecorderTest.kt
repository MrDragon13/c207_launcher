package com.c207.drive.system

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class DebugRecorderTest {

    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun `start creates file append writes lines rotate caps files and stop closes`() {
        val dir = tmp.newFolder("debug")
        var now = 1_700_000_000_000L
        val recorder = DebugRecorder(
            dir = dir,
            maxBytes = 2L * (18 + System.lineSeparator().length),
            maxFiles = 2,
            nowMs = { now }
        )

        assertFalse(recorder.isRunning())
        val first = recorder.start()
        assertTrue(recorder.isRunning())
        assertTrue(first.exists())
        assertEquals(first, recorder.currentFile())
        assertTrue(first.name.endsWith(".ndjson"))

        recorder.append("""{"kind":"a","n":1}""")
        recorder.append("""{"kind":"a","n":2}""")

        val linesAfterFirstTwo = first.readLines()
        assertEquals(2, linesAfterFirstTwo.size)
        assertEquals("""{"kind":"a","n":1}""", linesAfterFirstTwo[0])
        assertEquals("""{"kind":"a","n":2}""", linesAfterFirstTwo[1])

        // Two 18-byte records and their platform-specific line endings fill the file.
        now += 1_000L
        recorder.append("""{"kind":"b","n":3}""")

        val second = recorder.currentFile()
        assertNotNull(second)
        assertTrue(second!!.exists())
        assertTrue(second != first)
        assertTrue(second.name.endsWith(".ndjson"))

        // Both files exist at this point (cap is 2)
        val filesAfterRotate = dir.listFiles()?.filter { it.extension == "ndjson" }.orEmpty()
        assertEquals(2, filesAfterRotate.size)
        assertTrue(filesAfterRotate.contains(first))
        assertTrue(filesAfterRotate.contains(second))
        assertEquals(listOf("""{"kind":"b","n":3}"""), second.readLines())

        // Force another rotation; oldest should be deleted so total stays at maxFiles=2
        now += 1_000L
        // make second file exceed limit
        recorder.append("""{"kind":"b","n":4,"pad":"xxxxxxxxxxxxxxxx"}""")
        now += 1_000L
        recorder.append("""{"kind":"c","n":5}""")

        val third = recorder.currentFile()
        assertNotNull(third)
        assertTrue(third!!.exists())
        assertTrue(third != second)

        val filesAfterCap = dir.listFiles()?.filter { it.extension == "ndjson" }.orEmpty()
        assertEquals(2, filesAfterCap.size)
        assertFalse("oldest file should be deleted", filesAfterCap.contains(first))
        assertTrue(filesAfterCap.contains(second))
        assertTrue(filesAfterCap.contains(third))

        recorder.stop()
        assertFalse(recorder.isRunning())
        // stop is idempotent
        recorder.stop()
        assertFalse(recorder.isRunning())
    }

    @Test
    fun `append before start is ignored and does not throw`() {
        val dir = tmp.newFolder("debug2")
        val recorder = DebugRecorder(dir = dir, maxBytes = 100L, maxFiles = 2, nowMs = { 1L })

        // should not throw
        recorder.append("""{"x":1}""")

        val files = dir.listFiles()?.filter { it.isFile }.orEmpty()
        assertTrue(files.isEmpty())
        assertEquals(null, recorder.currentFile())
        assertFalse(recorder.isRunning())
    }
}
