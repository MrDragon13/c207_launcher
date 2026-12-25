package com.c207.drive.di

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

class CriticalNoBangTest {
    @Test
    fun criticalPackagesDoNotUseDoubleBang() {
        val root = File("src/main/java/com/c207/drive")
        val critical = listOf("vehicle", "journal", "windowing")
        val offenders = critical.flatMap { pkg ->
            File(root, pkg).walkTopDown()
                .filter { it.isFile && it.extension == "kt" }
                .filter { file -> file.readText().contains("!!") }
                .map { "${pkg}/${it.name}" }
                .toList()
        }
        assertTrue("Remove !! from: $offenders", offenders.isEmpty())
    }

    @Test
    fun noLegacySingletonObjectsRemain() {
        val root = File("src/main/java/com/c207/drive")
        val forbidden = listOf(
            "object WifiAdbController",
            "object SettingsBackup",
            "object SysVarProbe",
            "class DriveSettingsStore",
            "class BoardJournalDb",
        )
        val offenders = root.walkTopDown().filter { it.isFile && it.extension == "kt" }.flatMap { file ->
            val text = file.readText()
            forbidden.filter { text.contains(it) }.map { "${file.name}: $it" }
        }.toList()
        assertTrue("Legacy singletons remain: $offenders", offenders.isEmpty())
    }
}
