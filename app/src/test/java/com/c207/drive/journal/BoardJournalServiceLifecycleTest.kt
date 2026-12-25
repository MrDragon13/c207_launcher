package com.c207.drive.journal

import com.c207.drive.infra.concurrency.LifecycleBound
import com.c207.drive.journal.db.BoardJournalDatabase
import java.time.Clock
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BoardJournalServiceLifecycleTest {
    @Test
    fun serviceImplementsLifecycleBoundAndStopsAfterRelease() {
        val context = RuntimeEnvironment.getApplication()
        val db = BoardJournalDatabase.open(context, "test_journal_lifecycle.db")
        try {
            val repo = JournalRepository(db, db.journalDao())
            val service = BoardJournalService(
                context = context,
                repo = repo,
                clock = Clock.systemDefaultZone(),
                ioDispatcher = Dispatchers.Unconfined,
                defaultDispatcher = Dispatchers.Unconfined
            )
            assertTrue(service is LifecycleBound)
            service.start()
            service.release()
            assertFalse(service.isRunningForTest())
        } finally {
            context.deleteDatabase("test_journal_lifecycle.db")
        }
    }
}
