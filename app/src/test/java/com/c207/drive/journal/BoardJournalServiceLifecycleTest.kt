package com.c207.drive.journal

import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BoardJournalServiceLifecycleTest {
    @Test
    fun `shutdown is idempotent`() {
        val ctx = RuntimeEnvironment.getApplication()
        val svc = BoardJournalService(ctx)
        svc.shutdown()
        svc.shutdown() // must not throw
    }
}
