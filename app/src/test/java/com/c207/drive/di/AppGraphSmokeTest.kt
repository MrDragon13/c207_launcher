package com.c207.drive.di

import com.c207.drive.infra.concurrency.LifecycleBound
import org.junit.Assert.assertTrue
import org.junit.Test

class AppGraphSmokeTest {
    @Test
    fun lifecycleBoundContractExists() {
        val methods = LifecycleBound::class.java.methods.map { it.name }.toSet()
        assertTrue(methods.containsAll(listOf("start", "stop", "release")))
    }
}
