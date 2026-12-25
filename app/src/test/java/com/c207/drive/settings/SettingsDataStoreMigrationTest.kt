package com.c207.drive.settings

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SettingsDataStoreMigrationTest {
    // Note: DataStore singleton is process-static; use an isolated app context/name per test (or clear store file) to avoid Robolectric cross-test leakage.
    @Test
    fun importsLegacyPrefsAndPreservesAllKeys() = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        ctx.deleteDatabase("c207_drive_settings_ds.preferences_pb") // isolate from other tests; or use a per-test store name helper
        val legacy = ctx.getSharedPreferences("c207_drive_settings", Context.MODE_PRIVATE)
        legacy.edit().clear()
            .putString("settings_json", """{"schemaVersion":4,"clockShowsSpeed":true}""")
            .putString("recent_apps", "ru.yandex.music|com.android.settings")
            .putString("pinned_apps", "com.android.settings|ru.yandex.music")
            .putString("host_import_rollback", """{"schemaVersion":4,"clockShowsSpeed":false}""")
            .putLong("use_count_ru.yandex.music", 7L)
            .commit()

        val repo = SettingsRepository.createForTest(ctx) // createForTest must use isolated DataStore name/file in test setup
        val loaded = repo.load()

        assertEquals(true, loaded.clockShowsSpeed)
        assertFalse(loaded.showFuelLiters) // default preserved when missing
        assertEquals(7L, repo.appUseCount("ru.yandex.music"))
        assertEquals(listOf("ru.yandex.music", "com.android.settings"), repo.recentApps())
        assertEquals(listOf("com.android.settings", "ru.yandex.music"), repo.pinnedApps()) // adapt name to actual API
        assertTrue(!repo.hostImportRollbackJson().isNullOrBlank()) // adapt name to actual API
    }
}
