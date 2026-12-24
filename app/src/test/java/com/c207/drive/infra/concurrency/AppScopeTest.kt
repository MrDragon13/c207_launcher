package com.c207.drive.infra.concurrency

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppScopeTest {
    @Test
    fun `release cancels scope`() {
        val scope = AppScope(Dispatchers.Unconfined)
        assertTrue(scope.coroutineScope.isActive)
        scope.release()
        assertFalse(scope.coroutineScope.isActive)
    }
}
