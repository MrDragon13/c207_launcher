package com.c207.drive.app

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.view.KeyEvent
import android.widget.Toast
import androidx.core.content.FileProvider
import com.c207.drive.journal.BoardJournalService
import com.c207.drive.media.MediaSessionController
import com.c207.drive.system.SettingsBackupManager
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Keeps `MainActivity` thin (<= 280 LOC) while implementing exact `8b17617` semantics for:
 * - Cross-source hardware media key dedupe (100ms) + `MEDIA_PLAY`/`PAUSE` + ACC-sleep suspend pause
 * - Display-priority flags (ACC sleep, OEM 360 camera, system call, COMAND display takeover)
 * - Activity-scoped `OpenDocument` APK update verify-and-install (<=256 MB)
 * - Activity-scoped `OpenDocument` Board Journal restore with confirm dialog
 */
internal class ActivityMediaAndPriorityHelper(
    private val mediaSessionController: MediaSessionController? = null,
    private val onAccSleepSuspendPause: () -> Unit,
    private val isSuspended: () -> Boolean,
    private val isAccSleeping: () -> Boolean,
    private val activePackageProvider: () -> String? = { mediaSessionController?.activePackage() },
    private val onNext: () -> Unit = { mediaSessionController?.next() },
    private val onPrev: () -> Unit = { mediaSessionController?.prev() },
    private val onToggle: () -> Unit = { mediaSessionController?.togglePlayPause() },
    private val onPlay: () -> Unit = { mediaSessionController?.play() },
    private val onPause: () -> Unit = { mediaSessionController?.pause() },
    private val onPauseForSuspend: () -> Unit = { mediaSessionController?.pauseForSuspend() },
) {
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))
    private var lastHardwareKey = 0
    private var lastHardwareSource = ""
    private var lastHardwareAt = 0L

    @Volatile var accSleeping: Boolean = false
    @Volatile var cameraLaunchPending: Boolean = false
    @Volatile var oemCameraActive: Boolean = false
    @Volatile var systemCallActive: Boolean = false
    @Volatile var comandDisplayActive: Boolean = false

    fun hasPriorityTakeover(): Boolean =
        accSleeping || cameraLaunchPending || oemCameraActive || systemCallActive || comandDisplayActive

    fun handleHardwareMedia(
        key: Int,
        source: String,
        scanCode: Int = -1,
        eventTimeMs: Long = 0L,
        repeatCount: Int = 0,
    ): Boolean {
        if (repeatCount > 0) return true
        if (isSuspended()) return true
        if (activePackageProvider() == null) return false
        val now = SystemClock.elapsedRealtime()
        if (lastHardwareKey == key && lastHardwareSource != source && now - lastHardwareAt <= 100L) {
            return true
        }
        lastHardwareKey = key
        lastHardwareSource = source
        lastHardwareAt = now
        if (key == KeyEvent.KEYCODE_MEDIA_PAUSE && isAccSleeping()) {
            onAccSleepSuspendPause()
            onPauseForSuspend()
            return true
        }
        when (key) {
            KeyEvent.KEYCODE_MEDIA_NEXT -> onNext()
            KeyEvent.KEYCODE_MEDIA_PREVIOUS -> onPrev()
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> onToggle()
            KeyEvent.KEYCODE_MEDIA_PLAY -> onPlay()
            KeyEvent.KEYCODE_MEDIA_PAUSE -> onPause()
            else -> return false
        }
        return true
    }

    fun verifyAndInstallSelectedApk(
        activity: Activity,
        uri: Uri,
        settingsBackupManager: SettingsBackupManager,
        onBusyChanged: (Boolean) -> Unit = {},
    ) {
        onBusyChanged(true)
        ioScope.launch {
            var temp: File? = null
            val checked = runCatching {
                val file = File.createTempFile("update-", ".apk", activity.cacheDir)
                temp = file
                val input = activity.contentResolver.openInputStream(uri) ?: error("Файл недоступен")
                input.use { stream ->
                    file.outputStream().use { out ->
                        val buffer = ByteArray(64 * 1024)
                        var total = 0L
                        while (true) {
                            val read = stream.read(buffer)
                            if (read < 0) break
                            total += read
                            require(total <= 256L * 1024 * 1024) { "APK слишком большой" }
                            out.write(buffer, 0, read)
                        }
                    }
                }
                settingsBackupManager.verifyCandidateApk(file).getOrThrow()
            }
            temp?.delete()
            activity.runOnUiThread {
                if (activity.isDestroyed || activity.isFinishing) return@runOnUiThread
                onBusyChanged(false)
                checked.onSuccess { info ->
                    val apkUri = FileProvider.getUriForFile(
                        activity,
                        "${activity.packageName}.fileprovider",
                        info.file
                    )
                    val launch = Intent(Intent.ACTION_VIEW).apply {
                        setDataAndType(apkUri, "application/vnd.android.package-archive")
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    runCatching { activity.startActivity(launch) }.onFailure {
                        Toast.makeText(activity, "Системный установщик недоступен", Toast.LENGTH_LONG).show()
                    }
                }.onFailure { err ->
                    Toast.makeText(activity, "APK отклонён: ${err.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    fun confirmAndRestoreJournalBackup(
        activity: Activity,
        uri: Uri,
        boardJournalService: BoardJournalService,
    ) {
        AlertDialog.Builder(activity)
            .setTitle("Восстановить бортжурнал?")
            .setMessage("История из файла заменит текущую. Перед восстановлением будет сохранена резервная копия текущего журнала.")
            .setNegativeButton("Отмена", null)
            .setPositiveButton("Восстановить") { _, _ ->
                boardJournalService.restoreBackup(uri) { result ->
                    activity.runOnUiThread {
                        if (!activity.isDestroyed && !activity.isFinishing) {
                            val msg = result.fold(
                                onSuccess = { "Журнал восстановлен" },
                                onFailure = { "Ошибка: ${it.message}" }
                            )
                            Toast.makeText(activity, msg, Toast.LENGTH_LONG).show()
                        }
                    }
                }
            }
            .show()
    }

    fun release() {
        ioScope.cancel()
    }
}
