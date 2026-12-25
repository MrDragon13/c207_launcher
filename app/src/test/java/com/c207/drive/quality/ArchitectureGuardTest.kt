package com.c207.drive.quality

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.file.Files

class ArchitectureGuardTest {

    private val allModuleRoots = listOf(
        ".",
        "../core-domain",
        "../core-ui",
        "../feature-cockpit",
        "../feature-vehicle",
        "../feature-media",
        "../feature-journal",
        "../infra-can",
        "../infra-windowing",
        "../infra-system",
        "../infra-storage"
    )

    @Test
    fun noRawThreadInMainSources() {
        val roots = allModuleRoots.map { File(it, "src/main/java") }.filter { it.exists() }
        val hits = roots.flatMap { it.walkTopDown().filter { f -> f.isFile && f.extension == "kt" } }
            .filter { f -> f.readText().contains(Regex("""\bThread\s*\(|\bHandlerThread\s*\(""")) }
            .map { it.path }
        assertTrue("raw Thread usage: $hits", hits.isEmpty())
    }

    @Test
    fun noDoubleBangInCriticalPackages() {
        val roots = listOf(
            "src/main/java/com/c207/drive/windowing",
            "src/main/java/com/c207/drive/vehicle",
            "src/main/java/com/c207/drive/journal",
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
        for (moduleRoot in allModuleRoots) {
            val valuesDir = File(moduleRoot, "src/main/res/values")
            if (valuesDir.exists()) {
                files += valuesDir.walkTopDown().filter { it.isFile && it.extension == "xml" }.toList()
            }
            val mainJava = File(moduleRoot, "src/main/java")
            if (mainJava.exists()) {
                files += mainJava.walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()
            }
        }
        val bad = findUtf8Issues(files)
        assertTrue("UTF-8/encoding issues:\n${bad.joinToString("\n")}", bad.isEmpty())
    }

    @Test
    fun utf8GuardDetectsBomAndReplacementCharInNonAppFile() {
        val tempDir = Files.createTempDirectory("c207_utf8_guard_test").toFile()
        try {
            val featureDir = File(tempDir, "feature-vehicle/src/main/java").apply { mkdirs() }
            val bomFile = File(featureDir, "BomSample.kt")
            bomFile.writeBytes(byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + "class BomSample".toByteArray())
            val fffdFile = File(featureDir, "BadCharSample.kt")
            fffdFile.writeText("val broken = \"\uFFFD\"", Charsets.UTF_8)

            val issues = findUtf8Issues(listOf(bomFile, fffdFile))
            assertTrue("Expected BOM issue, got: $issues", issues.any { it.startsWith("BOM:") })
            assertTrue("Expected REPLACEMENT_CHAR issue, got: $issues", issues.any { it.startsWith("REPLACEMENT_CHAR:") })
        } finally {
            tempDir.deleteRecursively()
        }
    }

    internal fun findUtf8Issues(files: Iterable<File>): List<String> {
        val bad = mutableListOf<String>()
        val utf8 = Charset.forName("UTF-8").newDecoder()
        for (file in files) {
            val bytes = file.readBytes()
            if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) {
                bad += "BOM: ${file.path}"
                continue
            }
            val text = try {
                utf8.reset()
                utf8.decode(ByteBuffer.wrap(bytes)).toString()
            } catch (_: Exception) {
                bad += "INVALID_UTF8: ${file.path}"
                continue
            }
            if (text.contains('\uFFFD')) {
                bad += "REPLACEMENT_CHAR: ${file.path}"
            }
        }
        return bad
    }
}
