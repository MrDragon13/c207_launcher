package com.c207.drive.quality

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.charset.Charset

class ArchitectureGuardTest {

    @Test
    fun noRawThreadInMainSources() {
        val roots = listOf(
            "src/main/java",
            "../core-domain/src/main/java",
            "../core-ui/src/main/java",
            "../feature-cockpit/src/main/java",
            "../feature-vehicle/src/main/java",
            "../feature-media/src/main/java",
            "../feature-journal/src/main/java",
            "../infra-can/src/main/java",
            "../infra-windowing/src/main/java",
            "../infra-system/src/main/java",
            "../infra-storage/src/main/java"
        ).map { File(it) }.filter { it.exists() }
        val hits = roots.flatMap { it.walkTopDown().filter { f -> f.isFile && f.extension == "kt" } }
            .filter { f -> f.readText().contains(Regex("""\bThread\s*\(|\bHandlerThread\s*\(""")) }
            .map { it.path }
        assertTrue("raw Thread usage: $hits", hits.isEmpty())
    }

    @Test
    fun noDoubleBangInCriticalPackages() {
        val roots = listOf(
            "../infra-windowing/src/main/java",
            "../feature-vehicle/src/main/java",
            "../feature-journal/src/main/java",
            "../infra-can/src/main/java"
        ).map { File(it) }.filter { it.exists() }
        val hits = roots.flatMap { root ->
            root.walkTopDown().filter { it.isFile && it.extension == "kt" }
                .flatMap { file ->
                    file.readLines().mapIndexedNotNull { idx, line ->
                        if ("!!" in line) "${file.path}:${idx + 1}: ${line.trim()}" else null
                    }
                }
        }
        assertTrue("Forbidden !! in critical packages:\n${hits.joinToString("\n")}", hits.isEmpty())
    }

    @Test
    fun uiStringsAreUtf8Clean() {
        val files = mutableListOf<File>()
        val strings = File("src/main/res/values/strings.xml")
        if (strings.exists()) files += strings
        val mainJava = File("src/main/java")
        if (mainJava.exists()) {
            files += mainJava.walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()
        }
        val bad = mutableListOf<String>()
        val utf8 = Charset.forName("UTF-8").newDecoder()
        for (file in files) {
            val bytes = file.readBytes()
            if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) {
                bad += "BOM: ${file.path}"
                continue
            }
            val text = try {
                utf8.decode(java.nio.ByteBuffer.wrap(bytes)).toString()
            } catch (_: Exception) {
                bad += "INVALID_UTF8: ${file.path}"
                continue
            }
            if (text.contains('\uFFFD')) {
                bad += "REPLACEMENT_CHAR: ${file.path}"
            }
        }
        assertTrue("UTF-8/encoding issues:\n${bad.joinToString("\n")}", bad.isEmpty())
    }
}
