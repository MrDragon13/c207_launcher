package com.c207.drive.system

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Process
import androidx.core.content.FileProvider
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

data class DiagnosticsReportResult(
    val shareFile: File,
    val downloadsPath: String?,
    val ksuUidOutput: String,
    val sizeBytes: Long
)

/**
 * Strictly read-only diagnostic exporter for in-car verification on GT7HPro-CAR.
 * Saves a report to cache/diag/ (for FileProvider sharing to Google Drive / Gmail / etc.)
 * and best-effort to Download/.
 */
object DiagnosticsExporter {
    private const val KSU_PATH = "/system/xbin/ksu"
    private const val CMD_TIMEOUT_SEC = 4L

    fun collectAndSave(
        context: Context,
        summaryText: String,
        eventsText: String,
        vdSummary: String,
        eventServiceStatus: String = "IEventService: n/a",
        eventServiceEvents: String = "no_events",
        sysVarSnapshot: String = "",
        sensorSnapshot: String = "",
        memorySnapshot: String = "",
        adbStatus: String = ""
    ): DiagnosticsReportResult {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val fileName = "c207_diag_$stamp.txt"
        val ksuFile = File(KSU_PATH)
        val ksuId = probeKsuId(ksuFile)
        val hasRoot = ksuId.contains("uid=0")

        val report = buildString {
            appendLine("=== C207 Drive Diagnostics Report ===")
            appendLine("Timestamp: ${SimpleDateFormat("yyyy-MM-dd HH:mm:ss Z", Locale.US).format(Date())}")
            appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL} (${Build.DEVICE} / ${Build.HARDWARE})")
            appendLine("Build: ${Build.DISPLAY} | Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})")
            val dm = context.resources.displayMetrics
            appendLine("DisplayMetrics: ${dm.widthPixels}x${dm.heightPixels} @ ${dm.densityDpi}dpi")
            appendLine("Process UID: ${Process.myUid()}")
            val packageInfo = context.packageManager.getPackageInfo(context.packageName, 0)
            appendLine("Application: ${packageInfo.versionName} (${packageInfo.longVersionCode})")
            appendLine("Elapsed realtime: ${android.os.SystemClock.elapsedRealtime()} ms")
            appendLine("ksu exists: ${ksuFile.exists()} | canExecute: ${ksuFile.canExecute()}")
            appendLine("ksu -c id: $ksuId")
            appendLine()
            appendLine("--- Launcher State ---")
            appendLine(summaryText.trim())
            appendLine("VD Summary: $vdSummary")
            if (adbStatus.isNotBlank()) appendLine(adbStatus)
            if (memorySnapshot.isNotBlank()) appendLine(memorySnapshot)
            if (sensorSnapshot.isNotBlank()) appendLine("Sensors: $sensorSnapshot")
            appendLine()
            appendLine("--- IEventService (AIDL) ---")
            appendLine(eventServiceStatus)
            appendLine(eventServiceEvents.trim().truncate(16_000))
            appendLine()
            if (sysVarSnapshot.isNotBlank()) {
                appendLine("--- SysVarProvider (read-only) ---")
                appendLine(sysVarSnapshot.trim())
                appendLine()
            }
            appendLine("--- EventCenter Log ---")
            appendLine(eventsText.trim())
            appendLine()
            appendLine("--- Key System Properties ---")
            appendLine(
                runReadOnly(
                    "getprop | grep -iE 'zxw|kesaiwei|choiceway|ro\\.build\\.type|ro\\.debuggable|ro\\.secure|adb|verity|verifiedbootstate|selinux' | sort",
                    useRoot = hasRoot
                ).truncate(8_000)
            )
            appendLine()
            appendLine("--- dumpsys display (VD & physical) ---")
            appendLine(runReadOnly("dumpsys display", useRoot = hasRoot).truncate(18_000))
            appendLine()
            appendLine("--- dumpsys window (focus & overlays) ---")
            appendLine(
                runReadOnly(
                    "dumpsys window | grep -iE 'mCurrentFocus|mFocusedApp|Display #|C207|NotificationShade|VirtualDisplay|alpha='",
                    useRoot = hasRoot
                ).truncate(12_000)
            )
            appendLine()
            appendLine("--- logcat (filtered, recent) ---")
            appendLine(
                runReadOnly(
                    "logcat -d -t 500 | grep -iE 'C207|VirtualDisplay|DisplayManager|SurfaceFlinger|EventCenter|Choiceway|ZXW|yandex|AndroidRuntime|SELinux|Permission'",
                    useRoot = hasRoot
                ).truncate(32_000)
            )
        }

        val diagDir = File(context.cacheDir, "diag").apply { mkdirs() }
        // Keep only the last 5 reports in cache to stay tidy.
        diagDir.listFiles()?.sortedByDescending { it.lastModified() }?.drop(4)?.forEach { it.delete() }
        val shareFile = File(diagDir, fileName)
        shareFile.writeText(report, Charsets.UTF_8)

        val downloadsPath = runCatching {
            val dlDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            if (dlDir.exists() || dlDir.mkdirs()) {
                val out = File(dlDir, fileName)
                out.writeText(report, Charsets.UTF_8)
                out.absolutePath
            } else {
                null
            }
        }.getOrNull()

        return DiagnosticsReportResult(
            shareFile = shareFile,
            downloadsPath = downloadsPath,
            ksuUidOutput = ksuId,
            sizeBytes = shareFile.length()
        )
    }

    fun buildShareIntent(context: Context, file: File): Intent {
        val uri: Uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
        return Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "C207 Drive diagnostic report (${file.name})")
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    private fun probeKsuId(ksuFile: File): String {
        if (!ksuFile.exists()) return "not_found"
        return runProcess(listOf(KSU_PATH, "-c", "id"))
    }

    private fun runReadOnly(shellCmd: String, useRoot: Boolean): String {
        // GT7HPro /system/xbin/ksu executes its -c target directly via execvp (not via sh),
        // so pass shell pipes/builtins explicitly to /system/bin/sh -c.
        val cmd = if (useRoot) {
            listOf(KSU_PATH, "-c", "/system/bin/sh", "-c", shellCmd)
        } else {
            listOf("/system/bin/sh", "-c", shellCmd)
        }
        return runProcess(cmd)
    }

    private fun runProcess(command: List<String>): String {
        return runCatching {
            val proc = ProcessBuilder(command)
                .redirectErrorStream(true)
                .start()
            val output = StringBuilder()
            val reader = Thread {
                runCatching {
                    proc.inputStream.bufferedReader(Charsets.UTF_8).use { stream ->
                        val buffer = CharArray(4096)
                        while (true) {
                            val count = stream.read(buffer)
                            if (count < 0) break
                            val remaining = 128_000 - output.length
                            if (remaining > 0) output.append(buffer, 0, minOf(count, remaining))
                        }
                    }
                }
            }.apply { isDaemon = true; start() }
            val finished = proc.waitFor(CMD_TIMEOUT_SEC, TimeUnit.SECONDS)
            if (!finished) proc.destroyForcibly()
            reader.join(500L)
            if (reader.isAlive) return@runCatching "[output stream did not close]"
            val text = output.toString().trim()
            when {
                !finished -> "[timeout]\n" + text
                proc.exitValue() != 0 -> "[nonzero exit]\n" + text
                else -> text.ifEmpty { "[empty, exit=0]" }
            }
        }.getOrElse { err ->
            "[error: ${err.javaClass.simpleName}: ${err.message}]"
        }
    }

    private fun String.truncate(maxChars: Int): String =
        if (length <= maxChars) this else take(maxChars) + "\n...[truncated at $maxChars chars]"
}
