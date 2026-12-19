package com.c207.drive.system

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import com.c207.drive.DriveSettings
import com.c207.drive.DriveSettingsCodec
import java.io.File
import java.security.MessageDigest

data class ApkVerificationResult(
    val file: File,
    val packageName: String,
    val versionCode: Long,
    val versionName: String,
    val certSha256: String
)

/**
 * Exports and strictly imports DriveSettings JSON in Download/c207_settings_backup.json
 * so scenes/preferences survive resets or APK reinstalls without ADB.
 *
 * Security & data-safety guarantees:
 * - Atomic temp-file write on export.
 * - Strict structural/range/schema validation on import (never silently returns fallback).
 * - Never enables wifiAdbAutoStart from an imported file.
 * - APK verification requires matching packageName, matching signing cert, and non-downgrading versionCode.
 */
object SettingsBackup {
    const val FILE_NAME = "c207_settings_backup.json"
    const val MAX_BACKUP_BYTES = 64 * 1024
    const val SUPPORTED_SCHEMA_MIN = 1
    const val SUPPORTED_SCHEMA_MAX = 4

    private val PACKAGE_NAME_REGEX = Regex("^[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z][a-zA-Z0-9_]*)+$")

    fun backupFile(): File =
        File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), FILE_NAME)

    fun exportToFile(settings: DriveSettings, target: File): Result<File> = runCatching {
        val parent = target.parentFile
        if (parent != null && !parent.exists()) parent.mkdirs()
        val payload = DriveSettingsCodec.toJson(settings)
        val tmp = File(target.parentFile ?: target.absoluteFile.parentFile, "${target.name}.tmp")
        tmp.writeText(payload, Charsets.UTF_8)
        if (!tmp.renameTo(target)) {
            target.writeText(payload, Charsets.UTF_8)
            tmp.delete()
        }
        target
    }

    fun importFromFile(target: File, fallback: DriveSettings = DriveSettings()): Result<DriveSettings> = runCatching {
        require(target.exists() && target.isFile) { "Файл не найден: ${target.name}" }
        val size = target.length()
        require(size in 2..MAX_BACKUP_BYTES.toLong()) { "Недопустимый размер файла ($size байт)" }
        val raw = target.readText(Charsets.UTF_8)
        importStrictFromJson(raw, fallback).getOrThrow()
    }

    /**
     * Pure JVM-testable strict parser for settings backup JSON.
     * Rejects empty objects, truncated JSON, unknown schemaVersion, duplicate keys,
     * out-of-range percentages, invalid DPI, and invalid package names.
     * Never activates remote debugging (wifiAdbAutoStart) from a file.
     */
    fun importStrictFromJson(rawInput: String, fallback: DriveSettings = DriveSettings()): Result<DriveSettings> = runCatching {
        val raw = rawInput.trim()
        require(raw.length in 2..MAX_BACKUP_BYTES) { "Пустой или слишком большой JSON" }
        require(raw.startsWith("{") && raw.endsWith("}")) { "Некорректный формат JSON" }

        val entries = parseStrictFlatObject(raw)
        require(entries.isNotEmpty()) { "Резервная копия пуста ({})" }

        val schemaRaw = entries["schemaVersion"]
        if (schemaRaw != null) {
            val schema = schemaRaw.toIntOrNull()
                ?: error("Некорректный schemaVersion: $schemaRaw")
            require(schema in SUPPORTED_SCHEMA_MIN..SUPPORTED_SCHEMA_MAX) {
                "Неподдерживаемая версия схемы: $schema"
            }
        } else {
            // Require at least one recognized core settings key when schemaVersion is absent (legacy v1 backup).
            val coreKeys = setOf("startupMode", "activeProfileId", "cockpitTheme", "windowHostMode", "vdDpi", "customPrimaryPercent")
            require(entries.keys.any { it in coreKeys }) {
                "В файле отсутствуют ключевые поля настроек"
            }
        }

        entries["customPrimaryPercent"]?.let { v ->
            val pct = v.toIntOrNull() ?: error("Некорректный customPrimaryPercent: $v")
            require(pct in 20..85) { "Процент основной зоны вне диапазона (20..85): $pct" }
        }
        entries["vdDpi"]?.let { v ->
            val dpi = v.toIntOrNull() ?: error("Некорректный vdDpi: $v")
            require(dpi == 240 || dpi == 300) { "Недопустимый vdDpi (ожидается 240 или 300): $dpi" }
        }
        for ((k, v) in entries) {
            if (k == "defaultNavPackage" || k == "preferredMediaPackage" || (k.startsWith("scene.") && (k.endsWith(".nav") || k.endsWith(".media")))) {
                if (v.isNotBlank()) {
                    require(PACKAGE_NAME_REGEX.matches(v)) { "Недопустимое имя пакета в $k: $v" }
                }
            }
        }

        val parsed = DriveSettingsCodec.fromJson(raw, fallback)
        // Security invariant: never turn on remote Wi-Fi ADB from an imported backup.
        parsed.copy(wifiAdbAutoStart = false)
    }

    private fun parseStrictFlatObject(raw: String): Map<String, String> {
        val result = LinkedHashMap<String, String>()
        var i = 1
        val end = raw.length - 1
        fun skipWs() {
            while (i < end && raw[i].isWhitespace()) i++
        }
        fun readQuotedString(): String {
            require(i < end && raw[i] == '"') { "Ожидалась строка на позиции $i" }
            i++
            val sb = StringBuilder()
            while (i < end) {
                val ch = raw[i++]
                if (ch == '\\') {
                    require(i < end) { "Незавершённое экранирование" }
                    val esc = raw[i++]
                    when (esc) {
                        '"' -> sb.append('"')
                        '\\' -> sb.append('\\')
                        '/' -> sb.append('/')
                        'n' -> sb.append('\n')
                        'r' -> sb.append('\r')
                        't' -> sb.append('\t')
                        else -> error("Неизвестная escape-последовательность \\$esc")
                    }
                } else if (ch == '"') {
                    return sb.toString()
                } else {
                    sb.append(ch)
                }
            }
            error("Незакрытая строка JSON")
        }

        skipWs()
        if (i == end) return result
        while (true) {
            skipWs()
            val key = readQuotedString()
            require(key !in result) { "Дубликат ключа JSON: $key" }
            skipWs()
            require(i < end && raw[i] == ':') { "Ожидалось ':' после ключа $key" }
            i++
            skipWs()
            val value = when {
                i < end && raw[i] == '"' -> readQuotedString()
                raw.startsWith("true", i) -> { i += 4; "true" }
                raw.startsWith("false", i) -> { i += 5; "false" }
                raw.startsWith("null", i) -> { i += 4; "" }
                i < end && (raw[i].isDigit() || raw[i] == '-') -> {
                    val start = i
                    if (raw[i] == '-') i++
                    require(i < end && raw[i].isDigit()) { "Некорректное число на позиции $start" }
                    while (i < end && raw[i].isDigit()) i++
                    raw.substring(start, i)
                }
                else -> error("Недопустимое значение JSON для ключа $key на позиции $i")
            }
            result[key] = value
            skipWs()
            if (i == end) return result
            require(raw[i] == ',') { "Ожидалась ',' или '}' на позиции $i" }
            i++
            skipWs()
            require(i < end) { "Висячая запятая в JSON" }
        }
    }

    fun findDownloadedApks(context: Context): List<File> {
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

    fun findLatestDownloadedApk(context: Context): File? = findDownloadedApks(context).firstOrNull()

    /**
     * Copies [sourceApk] into a private cache file and verifies packageName,
     * signing certificate SHA-256, and versionCode (must be >= installed).
     */
    @Suppress("DEPRECATION")
    fun verifyCandidateApk(context: Context, sourceApk: File): Result<ApkVerificationResult> = runCatching {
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
