package com.c207.drive.settings

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MainSettingsStateTest {

    @Test
    fun `sequential updates preserve unrelated fields without stale overwrite`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = SettingsRepository.createForTest(context)
        repo.update { it.copy(activeProfileId = "split_50_50") }
        repo.update { it.copy(debugHttpEnabled = true) }

        val loaded = repo.load()
        assertEquals("split_50_50", loaded.activeProfileId)
        assertTrue(loaded.debugHttpEnabled)
    }

    @Test
    fun `MainActivity contains no runBlocking calls`() {
        val mainActivity = java.io.File("src/main/java/com/c207/drive/MainActivity.kt")
        val hits = mainActivity.readLines().mapIndexedNotNull { idx, line ->
            if ("runBlocking" in line) "${idx + 1}: ${line.trim()}" else null
        }
        assertTrue("Unexpected runBlocking in MainActivity:\n${hits.joinToString("\n")}", hits.isEmpty())
    }

    @Test fun importIsStagedAndRecoversOnFailureWithoutLosingQueuedEdits() = runTest {
        val repo = SettingsRepository.createForTest(ApplicationProvider.getApplicationContext())
        val original = repo.load()
        val candidate = original.copy(activeProfileId = "split_50_50")
        lateinit var edit: kotlinx.coroutines.Deferred<Boolean>
        val ok = repo.importWithPlacement(candidate) {
            assertEquals(original, repo.pendingHostImport())
            assertEquals(original, repo.load())
            edit = repo.enqueue { it.copy(clockShowsSpeed = true) }
            false
        }
        assertTrue(!ok)
        assertTrue(edit.await())
        assertEquals(original.copy(clockShowsSpeed = true), repo.load())
        assertEquals(null, repo.pendingHostImport())
        assertTrue(repo.importWithPlacement(candidate) { true })
        assertEquals(candidate, repo.load())
        assertEquals(null, repo.pendingHostImport())
    }
}
