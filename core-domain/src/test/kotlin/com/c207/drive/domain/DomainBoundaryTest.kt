package com.c207.drive.domain

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class DomainBoundaryTest {
    @Test
    fun coreDomainHasNoAndroidImports() {
        val root = File("../core-domain/src/main/kotlin")
        val offenders = root.walkTopDown().filter { it.extension == "kt" }
            .filter { it.readText().lineSequence().any { l -> l.trimStart().startsWith("import android.") } }
            .map { it.path }
            .toList()
        assertTrue(offenders.toString(), offenders.isEmpty())
    }
}
