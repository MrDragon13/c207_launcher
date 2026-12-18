package com.c207.drive.system

import android.content.Context
import android.os.Environment
import com.c207.drive.DriveSettings
import com.c207.drive.DriveSettingsCodec
import java.io.File

/**
 * Exports and imports DriveSettings JSON in Download/c207_settings_backup.json
 * so scenes/preferences survive resets or APK reinstalls without ADB.
 */
object SettingsBackup {
    const val FILE_NAME = "c207_settings_backup.json"

    fun backupFile(): File =
        File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), FILE_NAME)

    fun exportToFile(settings: DriveSettings, target: File): Result<File> = runCatching {
        target.parentFile?.mkdirs()
        target.writeText(DriveSettingsCodec.toJson(settings), Charsets.UTF_8)
        target
    }

    fun importFromFile(target: File, fallback: DriveSettings = DriveSettings()): Result<DriveSettings> = runCatching {
        require(target.exists() && target.isFile) { "Файл не найден: ${target.name}" }
        val raw = target.readText(Charsets.UTF_8).trim()
        require(raw.startsWith("{") && raw.endsWith("}")) { "Некорректный формат JSON" }
        DriveSettingsCodec.fromJson(raw, fallback)
    }

    fun findLatestDownloadedApk(context: Context): File? {
        val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        return dir.listFiles()
            ?.filter { it.isFile && it.name.endsWith(".apk", ignoreCase = true) && it.name.contains("C207", ignoreCase = true) }
            ?.maxByOrNull { it.lastModified() }
    }
}
