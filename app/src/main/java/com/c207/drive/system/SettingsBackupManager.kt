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
            ?: error("?? ??????? ?????????? ??????? ??? ????? ??????")
        if (!parent.exists() && !parent.mkdirs()) {
            error("?? ??????? ??????? ???????: ${parent.absolutePath}")
        }
        val payload = DriveSettingsCodec.toJson(settings).toByteArray(Charsets.UTF_8)
        val tmp = File(parent, "${target.name}.${System.nanoTime()}.tmp")
        try {
            FileOutputStream(tmp).use { out ->
                out.write(payload)
                out.flush()
                out.fd.sync()
            }
            if (!atomicMove(tmp, target)) {
                error("?? ??????? ????????? ???? ?????? (????????? ??????)")
            }
        } catch (err: Throwable) {
            runCatching { tmp.delete() }
            throw err
        }
        target
    }

    fun importFromFile(target: File, fallback: DriveSettings = DriveSettings()): Result<DriveSettings> = runCatching {
        require(target.exists() && target.isFile) { "???? ?? ??????: ${target.name}" }
        val size = target.length()
        require(size in 2..BackupCodec.MAX_BACKUP_BYTES.toLong()) { "???????????? ?????? ????? ($size ????)" }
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
        require(sourceApk.exists() && sourceApk.isFile) { "APK ?? ??????" }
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
            ?: error("?? ??????? ????????? APK")
        val ownInfo = pm.getPackageInfo(context.packageName, flags)

        val candidatePkg = candidateInfo.packageName.orEmpty()
        require(candidatePkg == context.packageName) {
            "????? ?????: $candidatePkg (???????? ${context.packageName})"
        }

        val candidateCert = signingCertSha256(candidateInfo)
            ?: error("? APK ??????????? ???????")
        val ownCert = signingCertSha256(ownInfo)
            ?: error("?? ??????? ????????? ??????? ???????? ??????????")
        require(candidateCert.equals(ownCert, ignoreCase = true)) {
            "??????? APK ?? ????????? ? ????????????? ???????????"
        }

        val candidateCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            candidateInfo.longVersionCode
        } else {
            candidateInfo.versionCode.toLong()
        }
        val installedCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            ownInfo.longVersionCode
        } else {
            ownInfo.versionCode.toLong()
        }
        require(candidateCode >= installedCode) {
            "?????? APK ?????? ????????????? ($candidateCode < $installedCode)"
        }

        ApkVerificationResult(
            file = safeCopy,
            packageName = candidatePkg,
            versionCode = candidateCode,
            versionName = candidateInfo.versionName.orEmpty(),
            certSha256 = candidateCert
        )
    }

    companion object {
        private const val FILE_NAME = "c207drive_settings.json"

        private fun defaultAtomicReplace(source: File, target: File): Boolean {
            if (source.renameTo(target)) return true
            if (target.exists() && !target.delete()) return false
            return source.renameTo(target)
        }

        @Suppress("DEPRECATION")
        private fun signingCertSha256(info: PackageInfo): String? {
            val bytes = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                info.signingInfo?.apkContentsSigners?.firstOrNull()?.toByteArray()
            } else {
                info.signatures?.firstOrNull()?.toByteArray()
            } ?: return null
            val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
            return digest.joinToString(":") { "%02X".format(it) }
        }
    }
}
