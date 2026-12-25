package com.c207.drive.settings

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsRepositoryCancellationTest {

    private class FakeDataStore(
        private val onUpdate: suspend (Preferences) -> Preferences
    ) : DataStore<Preferences> {
        override val data: Flow<Preferences> = flowOf(emptyPreferences())
        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences {
            return onUpdate(emptyPreferences())
        }
    }

    @Test(expected = CancellationException::class)
    fun saveConfirmed_rethrowsCancellationException() = runBlocking {
        val repo = SettingsRepository(
            FakeDataStore { throw CancellationException("cancelled") }
        )
        repo.saveConfirmed(DriveSettings())
        Unit
    }

    @Test
    fun saveConfirmed_returnsFalseOnIoException_andTrueOnSuccess() = runBlocking {
        val failingRepo = SettingsRepository(
            FakeDataStore { throw IOException("disk full") }
        )
        assertFalse(failingRepo.saveConfirmed(DriveSettings()))

        val okRepo = SettingsRepository(
            FakeDataStore { it }
        )
        assertTrue(okRepo.saveConfirmed(DriveSettings()))
    }
}
