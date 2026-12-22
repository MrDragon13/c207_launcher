package com.c207.drive.vehicle

import org.junit.Assert.assertTrue
import org.junit.Test

class SourceFreshnessTest {
    @Test
    fun `mark then fresh within inclusive ttl and stale after`() {
        val f = SourceFreshness(3000L)
        assertTrue(!f.isFresh(1000L))
        f.mark(1000L)
        assertTrue(f.isFresh(1000L)); assertTrue(f.isFresh(4000L)); assertTrue(!f.isFresh(4001L)); assertTrue(!f.isFresh(999L))
        f.reset(); assertTrue(!f.isFresh(1000L))
    }
}
