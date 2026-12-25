package com.c207.drive.compat

import android.content.Context
import com.c207.drive.settings.DriveSettings
import com.c207.drive.settings.SettingsRepository
import com.c207.drive.system.AdbProbeStatus
import com.c207.drive.system.ApkVerificationResult
import com.c207.drive.system.SettingsBackupManager
import com.c207.drive.system.SysVarAdapter
import com.c207.drive.system.WifiAdbAdapter
import java.io.File
import kotlinx.coroutines.runBlocking

/**
 * Thin compatibility facades delegating directly to `redesign-techdebt`'s clean
 * injected infrastructure (`SettingsRepository` DataStore, `SettingsBackupManager`,
 * `WifiAdbAdapter`, `SysVarAdapter`) so the full 1:1 `main` UI/animation/VD/interaction
 * shell runs unchanged with zero lost UX polish.
 */
class SettingsStoreFacade(
    private val context: Context,
    private val repo: SettingsRepository
) {
    fun load(): DriveSettings = runBlocking { repo.load() }
    fun save(settings: DriveSettings) { runBlocking { repo.save(settings) } }
    fun saveConfirmed(settings: DriveSettings): Boolean = runBlocking { repo.saveConfirmed(settings) }
    fun recordRecentApp(packageName: String) { runBlocking { repo.recordRecentApp(packageName) } }
    fun appUseCount(packageName: String): Long = runBlocking { repo.appUseCount(packageName) }
    fun recentApps(): List<String> = runBlocking { repo.recentApps() }
    fun pinnedApps(): List<String> = runBlocking { repo.pinnedApps() }
    fun pendingHostImport(): DriveSettings? = runBlocking { repo.pendingHostImport() }
    fun finishHostImport(): Boolean = runBlocking { repo.finishHostImport() }
    fun finishHostImport(rollback: DriveSettings?): Boolean = runBlocking { repo.finishHostImport(rollback) }
}

object BackupSettingsFacade {
    fun backupFile(): File = File(
        android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS),
        "c207drive_settings_backup.json"
    )
    fun exportToFile(context: Context, settings: DriveSettings, target: File): Result<File> =
        SettingsBackupManager(context).exportToFile(settings, target)
    fun exportToFile(settings: DriveSettings, target: File): Result<File> = runCatching {
        target.parentFile?.mkdirs()
        target.writeText(com.c207.drive.settings.DriveSettingsCodec.toJson(settings))
        target
    }
    fun importFromFile(target: File, fallback: DriveSettings = DriveSettings()): Result<DriveSettings> = runCatching {
        require(target.exists()) { "Файл бэкапа не найден" }
        com.c207.drive.settings.DriveSettingsCodec.fromJson(target.readText(), fallback)
    }
    fun verifyCandidateApk(context: Context, sourceApk: File): Result<ApkVerificationResult> =
        SettingsBackupManager(context).verifyCandidateApk(sourceApk)
}

object WifiAdbFacade {
    private val adapter = WifiAdbAdapter()
    fun isTcpEnabled(): Boolean = adapter.isTcpEnabled()
    fun enableTcp5555(): Result<String> = adapter.enableTcp5555()
    fun disableTcp(): Result<String> = adapter.disableTcp()
    fun probeStatus(checkSocket: Boolean = false): AdbProbeStatus = adapter.probeStatus(checkSocket)
    fun statusLine(cached: AdbProbeStatus? = null): String = adapter.statusLine(cached)
}

object SysVarFacade {
    private val adapter = SysVarAdapter()
    fun readInt(context: Context, key: String): Int? = adapter.readInt(context, key)
    fun dumpSnapshot(context: Context): String = adapter.dumpSnapshot(context)
}
