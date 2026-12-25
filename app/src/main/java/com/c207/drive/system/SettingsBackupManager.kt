package com.c207.drive.system

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import com.c207.drive.settings.DriveSettings
import com.c207.drive.settings.DriveSettingsCodec
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import javax.inject.Inject

data class ApkVerificationResult(
    val file: File,
    val packageName: String,
    val versionCode: Long,
    val versionName: String,
    val certSha256: String
)

class SettingsBackupManager @Inject constructor(
    @ApplicationContext private val context: Context
) {
    fun backupFile(): File =
        File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), FILE_NAME)

    fun exportToFile(
        settings: DriveSettings,
        target: File,
        atomicMove: (File, File) -> Boolean = ::defaultAtomicReplace
    ): Result<File> = runCatching {
        val parent = target.parentFile ?: target.absoluteFile.parentFile
            ?: error("Не удалось определить каталог для бэкапа")
        if (!parent.exists() && !parent.mkdirs()) {
            error("Не удалось создать каталог: ${parent.absolutePath}")
        }
        val json = DriveSettingsCodec.toJson(settings)
        BackupCodec.importStrictFromJson(json).getOrThrow()
        val payload = json.toByteArray(Charsets.UTF_8)
        val tmp = File(parent, "${target.name}.${System.nanoTime()}.tmp")
        try {
            FileOutputStream(tmp).use { out ->
                out.write(payload)
                out.flush()
                out.fd.sync()
            }
            if (!atomicMove(tmp, target)) {
                error("Не удалось безопасно заменить файл бэкапа (старый бэкап сохранён)")
            }
        } catch (err: Throwable) {
            runCatching { tmp.delete() }
            throw err
        }
        target
    }

    fun importFromFile(target: File, fallback: DriveSettings = DriveSettings()): Result<DriveSettings> = runCatching {
        require(target.exists() && target.isFile) { "Файл не найден: ${target.name}" }
        val size = target.length()
        require(size in 2..BackupCodec.MAX_BACKUP_BYTES.toLong()) { "Некорректный размер файла ($size байт)" }
        val raw = target.readText(Charsets.UTF_8)
        BackupCodec.importStrictFromJson(raw, fallback).getOrThrow()
    }

    fun findDownloadedApks(): List<File> {
        val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        return dir.listFiles()
            ?.filter {
                it.isFile &&
                    it.name.endsWith(".apk", ignoreCase = true) &&
                    (it.name.contains("C207", ignoreCase = true) ||
                        it.name.contains("E-Coupe", ignoreCase = true) ||
                        it.name.contains("ECoupe", ignoreCase = true))
            }
            ?.sortedByDescending { it.lastModified() }
            .orEmpty()
    }

    fun findLatestDownloadedApk(): File? = findDownloadedApks().firstOrNull()

    /**
     * Copies [sourceApk] into a private cache file and verifies packageName,
     * signing certificate SHA-256, and versionCode (must be >= installed).
     */
    @Suppress("DEPRECATION")
    fun verifyCandidateApk(sourceApk: File): Result<ApkVerificationResult> = runCatching {
        require(sourceApk.exists() && sourceApk.isFile) { "APK не найден" }
        val cacheDir = File(context.cacheDir, "updates").apply { mkdirs() }
        val safeCopy = File(cacheDir, "candidate.apk")
        sourceApk.inputStream().use { inp -> safeCopy.outputStream().use { out -> inp.copyTo(out) } }

        val pm = context.packageManager
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            PackageManager.GET_SIGNATURES
        }
        val candidateInfo = pm.getPackageArchiveInfo(safeCopy.absolutePath, flags)
            ?: error("Не удалось прочитать APK")
        val ownInfo = pm.getPackageInfo(context.packageName, flags)

        val candidatePkg = candidateInfo.packageName.orEmpty()
        require(candidatePkg == context.packageName) {
            "Чужой пакет: $candidatePkg (ожидался ${context.packageName})"
        }

        val candidateCert = signingCertSha256(candidateInfo)
            ?: error("У APK отсутствует подпись")
        val ownCert = signingCertSha256(ownInfo)
            ?: error("Не удалось прочитать подпись текущего приложения")
        require(candidateCert.equals(ownCert, ignoreCase = true)) {
            "Подпись APK не совпадает с текущей установкой"
        }

        val candidateCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            candidateInfo.longVersionCode
        } else {
            candidateInfo.versionCode.toLong()
        }
        val ownCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            ownInfo.longVersionCode
        } else {
            ownInfo.versionCode.toLong()
        }
        require(candidateCode >= ownCode) {
            "Версия APK ниже установленной ($candidateCode < $ownCode)"
        }

        ApkVerificationResult(
            file = safeCopy,
            packageName = candidatePkg,
            versionCode = candidateCode,
            versionName = candidateInfo.versionName ?: candidateCode.toString(),
            certSha256 = candidateCert
        )
    }

    companion object {
        const val FILE_NAME = "c207_settings_backup.json"

        fun defaultAtomicReplace(tmp: File, target: File): Boolean {
            if (tmp.renameTo(target)) return true
            return runCatching {
                java.nio.file.Files.move(
                    tmp.toPath(),
                    target.toPath(),
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                    java.nio.file.StandardCopyOption.ATOMIC_MOVE
                )
                true
            }.getOrElse {
                runCatching {
                    java.nio.file.Files.move(
                        tmp.toPath(),
                        target.toPath(),
                        java.nio.file.StandardCopyOption.REPLACE_EXISTING
                    )
                    true
                }.getOrDefault(false)
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun signingCertSha256(info: PackageInfo): String? {
        val sig = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.signingInfo?.apkContentsSigners?.firstOrNull()
                ?: info.signingInfo?.signingCertificateHistory?.firstOrNull()
        } else {
            info.signatures?.firstOrNull()
        } ?: return null
        val digest = MessageDigest.getInstance("SHA-256").digest(sig.toByteArray())
        return digest.joinToString("") { "%02x".format(it) }
    }
}
