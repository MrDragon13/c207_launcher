package com.c207.drive.windowing

import org.junit.Assert.assertTrue
import org.junit.Test

class ReflectionSafetyTest {
    @Test
    fun taskDisplayMover_returnsFailureWhenActivityTaskManagerMissing() {
        val mover = TaskDisplayMover(FakeReflectionGateway(service = null))
        val result = mover.move(taskId = 1, displayId = 2)
        assertTrue(result.isFailure)
    }
}