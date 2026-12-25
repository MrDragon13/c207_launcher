package com.c207.drive.architecture

import org.junit.Test

class RuntimeSafetyGuardrailTest {
    @Test
    fun `critical packages have no kotlin not-null assertions`() {
        val roots = listOf("windowing", "vehicle", "journal")
            .map { java.io.File("src/main/java/com/c207/drive/$it") }
        val offenders = roots.flatMap { root ->
            root.walkTopDown().filter { it.isFile && it.extension == "kt" }
                .flatMap { file ->
                    file.readLines().mapIndexedNotNull { idx, line ->
                        if ("!!" in line) "${file.path}:${idx + 1}: ${line.trim()}" else null
                    }
                }
        }
        org.junit.Assert.assertTrue("Forbidden !! in critical packages:\n${offenders.joinToString("\n")}", offenders.isEmpty())
    }
}
