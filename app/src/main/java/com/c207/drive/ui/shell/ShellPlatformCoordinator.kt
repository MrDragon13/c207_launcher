package com.c207.drive.ui.shell

import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.input.InputManager
import android.os.Process
import android.os.SystemClock
import android.view.InputEvent
import android.view.KeyEvent
import com.c207.drive.catalog.AppDrawerCatalog
import com.c207.drive.core.geometry.DisplayLayoutSnapshot
import com.c207.drive.core.model.VehicleState
import com.c207.drive.media.MediaSessionController
import com.c207.drive.settings.DriveSettings
import com.c207.drive.system.NetworkTimeProbe
import com.c207.drive.system.SensorProbe
import com.c207.drive.system.SettingsBackupManager
import com.c207.drive.system.WifiAdbAdapter
import com.c207.drive.ui.RangeFormatter
import com.c207.drive.ui.controllers.DebugToolsController
import com.c207.drive.ui.controllers.VdHostController
import com.c207.drive.vehicle.IEventServiceBridge
import com.c207.drive.vehicle.VehicleStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Handles shell-level platform operations: NTP sync, settings backup/restore,
 * system shade & recents expansion, app label resolution, and diagnostics rendering.
 */
internal class ShellPlatformCoordinator(
    private val activity: Activity,
    private val scope: CoroutineScope,
    private val settingsProvider: () -> DriveSettings,
    private val settingsBackupManager: SettingsBackupManager,
    private val wifiAdbAdapter: WifiAdbAdapter,
    private val iEventServiceBridge: IEventServiceBridge,
    private val mediaSessionController: MediaSessionController,
    private val debugToolsController: DebugToolsController,
    private val vdHostController: VdHostController,
    private val latestVehicleState: () -> VehicleState,
    private val eventCenterDumpProvider: () -> String,
    private val autostartDiagnosticsProvider: () -> String,
    private val layoutProvider: () -> DisplayLayoutSnapshot,
    private val onTransactionalSettingsImport: (DriveSettings, (Boolean) -> Unit) -> Unit,
    private val onApplyRestoredProfile: (DriveSettings) -> Unit,
    private val onToast: (String) -> Unit,
) {
    fun resolveAppLabel(pkg: String): String {
        val raw = runCatching {
            val pm = activity.packageManager
            pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
        }.getOrDefault(pkg)
        return AppDrawerCatalog.shortLabel(pkg, raw)
    }

    fun resolveCurrentHomeLabel(): String? = runCatching {
        val homeIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        val currentHome = activity.packageManager.resolveActivity(homeIntent, PackageManager.MATCH_DEFAULT_ONLY)
        currentHome?.takeUnless { it.activityInfo.packageName == "android" }
            ?.loadLabel(activity.packageManager)?.toString()
    }.getOrNull()

    fun expandSystemShade() {
        runCatching {
            activity.getSystemService("statusbar")?.let {
                it.javaClass.getMethod("expandNotificationsPanel").invoke(it)
            }
        }
    }

    fun expandSystemRecents() {
        val viaStatusBar = runCatching {
            val sbm = activity.getSystemService("statusbar") ?: return@runCatching false
            val cls = Class.forName("android.app.StatusBarManager")
            cls.getMethod("expandRecentsPanel").invoke(sbm)
            true
        }.getOrDefault(false)
        if (viaStatusBar) return
        runCatching {
            val im = activity.getSystemService(Activity.INPUT_SERVICE) as InputManager
            val inject = im.javaClass.getMethod(
                "injectInputEvent",
                InputEvent::class.java,
                Int::class.javaPrimitiveType,
            )
            val now = SystemClock.uptimeMillis()
            val down = KeyEvent(now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_APP_SWITCH, 0)
            val up = KeyEvent(now, now, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_APP_SWITCH, 0)
            inject.invoke(im, down, 0)
            inject.invoke(im, up, 0)
        }.onFailure { onToast("Недавние приложения недоступны") }
    }

    private var syncJob: kotlinx.coroutines.Job? = null

    fun runNtpSync() {
        if (syncJob?.isActive == true) return
        syncJob = scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val cm = activity.getSystemService(android.net.ConnectivityManager::class.java)
                    val caps = cm?.activeNetwork?.let { cm.getNetworkCapabilities(it) }
                    check(caps?.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true) {
                        "Нет подтверждённого доступа к сети"
                    }
                    val time = NetworkTimeProbe.queryNtp(timeoutMs = 1500).getOrThrow()
                    val cal = java.util.Calendar.getInstance().apply { timeInMillis = time.epochMillis }
                    val sent = with(cal) {
                        iEventServiceBridge.sendRtcTime(get(java.util.Calendar.YEAR), get(java.util.Calendar.MONTH) + 1,
                            get(java.util.Calendar.DAY_OF_MONTH), get(java.util.Calendar.HOUR_OF_DAY),
                            get(java.util.Calendar.MINUTE), get(java.util.Calendar.SECOND))
                    }
                    check(sent) { "IEventService недоступен" }
                    time.source
                }
            }
            result.onSuccess { onToast("Команда RTC отправлена в MCU ($it)") }
                .onFailure { onToast("RTC не отправлено. ${it.message}") }
        }
    }

    fun runExportBackup() {
        scope.launch(Dispatchers.IO) {
            val target = settingsBackupManager.backupFile()
            val res = settingsBackupManager.exportToFile(settingsProvider(), target)
            withContext(Dispatchers.Main) {
                res.onSuccess { onToast("Настройки сохранены: ${it.name}") }
                    .onFailure { onToast("Ошибка экспорта: ${it.message}") }
            }
        }
    }

    fun runRestoreBackup() {
        scope.launch(Dispatchers.IO) {
            val target = settingsBackupManager.backupFile()
            val prev = settingsProvider()
            val res = settingsBackupManager.importFromFile(target, prev)
            withContext(Dispatchers.Main) {
                res.onSuccess { loaded ->
                    onTransactionalSettingsImport(loaded) { ok ->
                        if (ok) {
                            onApplyRestoredProfile(loaded)
                            onToast("Настройки восстановлены")
                        } else {
                            onToast("Импорт откатан: ошибка сохранения/сцены")
                        }
                    }
                }.onFailure { onToast("Ошибка импорта: ${it.message}") }
            }
        }
    }

    fun buildDiagnosticsSummary(): String {
        val probe = runCatching { wifiAdbAdapter.probeStatus() }.getOrNull()
        val vs = latestVehicleState()
        val s = settingsProvider()
        return buildString {
            appendLine("UID: ${Process.myUid()} | Host: VD (DPI ${s.vdDpi}) | ${probe?.formatLine() ?: "ADB: n/a"} | NL: ${mediaSessionController.isListenerGranted()}")
            appendLine(debugToolsController.debugStatusLine())
            appendLine(iEventServiceBridge.summaryStatus())
            appendLine("Gear: ${vs.gearLabel.value} [${vs.gearLabel.quality}] | VIN: ${vs.vinMasked.value ?: "—"}")
            appendLine(vdHostController.vdHost?.diagnosticsSummary() ?: "vd:not-initialized")
            append("Scene: ${s.activeProfileId} | Media: ${mediaSessionController.activePackage() ?: "none"}")
        }
    }

    fun buildFullDiagnosticsInfo(probe: com.c207.drive.system.AdbProbeStatus? = null): Pair<String, Int?> {
        val adbPort = probe?.takeIf { it.localPortReachable == true }?.requestedPort?.toIntOrNull()
        val vs = latestVehicleState()
        val status = VehicleStatus.from(vs)
        val s = settingsProvider()
        val layout = layoutProvider()
        val info = buildString {
            appendLine("UID: ${Process.myUid()} | Host: VD (DPI ${s.vdDpi}) | ${probe?.formatLine() ?: "ADB: n/a"} | NL: ${mediaSessionController.isListenerGranted()}")
            appendLine(debugToolsController.debugStatusLine())
            appendLine(iEventServiceBridge.summaryStatus())
            appendLine("Gear: ${vs.gearLabel.value} [${vs.gearLabel.quality}] | belt: ${vs.seatbeltAlert.value} [${vs.seatbeltAlert.quality}] | light: ${vs.lights.value}")
            appendLine("Range km: ${vs.rangeKm.value} | est=${status.rangeKmIsEstimate} | basis=${RangeFormatter.basisNote(status.rangeBasisL100) ?: "—"} | fuel raw: ${vs.rawFuel.value} | consumption raw: ${vs.rawConsumption.value}")
            appendLine("VIN: ${vs.vinMasked.value ?: "—"} [${vs.vinMasked.quality}]")
            appendLine(SensorProbe.memorySummary(activity))
            appendLine(vdHostController.vdHost?.diagnosticsSummary() ?: "vd:not-initialized")
            appendLine("Scene: ${s.activeProfileId} | Dock: ${layout.topCommandBarBounds()}")
            appendLine("Snapshot: ${layout.widthPx}x${layout.heightPx} insetTop=${layout.effectiveInsetTop} | Motion: ${s.motionMode}")
            appendLine("Active Media: ${mediaSessionController.activePackage() ?: "none"}")
            append("Автозапуск музыки: ${autostartDiagnosticsProvider()}")
        }
        return info to adbPort
    }

    fun currentDiagnosticsEvents(): String =
        eventCenterDumpProvider().ifBlank { iEventServiceBridge.recentEventsDump(120) }
}
