package com.c207.drive.ui.controllers

import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.Button
import android.widget.ImageButton
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import com.c207.drive.infra.concurrency.LifecycleBound
import com.c207.drive.infra.concurrency.UiScheduler
import com.c207.drive.settings.DriveSettings
import com.c207.drive.shell.v3.CockpitCommand
import com.c207.drive.shell.v3.Destination
import com.c207.drive.system.PreferredWifiController
import com.c207.drive.system.WifiAdbAdapter
import com.c207.drive.vehicle.IEventServiceBridge
import com.c207.drive.system.SysVarAdapter
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

object QuickControlsDefaults {
    fun clampBrightnessPercent(value: Int): Int = value.coerceIn(0, 100)
    fun brightnessLabel(activeLight: Int?, value: Int): String = when (activeLight) {
        0 -> "Р”РµРЅСЊ: $value%"
        1 -> "РќРѕС‡СЊ: $value%"
        else -> "$value%"
    }
}

internal data class QuickControlsViews(
    val btnPreferredWifi: Button,
    val btnCloseQuickControls: ImageButton,
    val btnNormalDisplay: Button,
    val btnQuickScreenOff: Button,
    val btnQuickHeadUnitSettings: Button,
    val btnNightDrive: Button,
    val seekQuickBrightness: SeekBar,
    val tvQuickBrightnessVal: TextView,
    val btnOpenAllSettings: Button,
    val btnToggleWifiAdb: Button,
)

internal class QuickControlsController(
    private val context: Context,
    private val deviceWorker: ExecutorService,
    private val uiScheduler: UiScheduler,
    private val iEventServiceBridge: IEventServiceBridge,
    private val sysVarAdapter: SysVarAdapter,
    private val wifiAdbAdapter: WifiAdbAdapter,
    private val isDestroyed: () -> Boolean,
    private val runOnUiThread: (Runnable) -> Unit,
    private val dispatch: (CockpitCommand) -> Unit,
    private val showNightDrive: () -> Unit,
    private val openAllSettings: (View) -> Unit,
    private val updateDiagnosticsView: () -> Unit,
    private val wifiStatusConsumer: (String) -> Unit = {},
) : LifecycleBound {

    private var views: QuickControlsViews? = null
    private lateinit var preferredWifi: PreferredWifiController
    private var preferredWifiStatus: String = ""

    private var brightnessKnown = false
    private var lastApplied = 0
    private var brightnessTracking = false
    private var activeLight: Int? = null
    private var brightnessCommit: Runnable? = null
    private val bgExecutor: ExecutorService = Executors.newSingleThreadExecutor { r -> Thread(r, "QuickControls-bg") }

    private var nightDriveSavedDay: Int? = null
    private var nightDriveSavedNight: Int? = null
    private var nightDriveSavedSystem: Int? = null

    fun bind(views: QuickControlsViews) {
        this.views = views
        setupPreferredWifi(views)
        setupButtons(views)
        setupBrightness(views)
        setupWifiAdbToggle(views)
    }

    fun render(settings: DriveSettings) {
        // Quick controls reflect live device state; settings-driven labels are refreshed by callers.
        updateWifiAdbLabel()
    }

    fun refreshBrightnessLabel() {
        refreshQuickBrightness()
    }

    fun refreshQuickBrightness() {
        val seek = views?.seekQuickBrightness ?: return
        val tv = views?.tvQuickBrightnessVal ?: return
        deviceWorker.execute {
            val day = sysVarAdapter.readInt(context, "COM.SZCHOICEWAY_BRIGHTNESS_SETTINGS")
            val night = sysVarAdapter.readInt(context, "KSW_SETTINGS_DISPLAY_BRIGHTNESS_NIGHT")
            val light = sysVarAdapter.readInt(context, "KSW_DATA_SMALL_LIGHT_ON")?.takeIf { it == 0 || it == 1 }
            val sysRaw = runCatching {
                android.provider.Settings.System.getInt(context.contentResolver, android.provider.Settings.System.SCREEN_BRIGHTNESS)
            }.getOrNull()
            val initial = when {
                light == 1 -> night?.takeIf { it in 0..100 }
                light == 0 -> day?.takeIf { it in 0..100 }
                sysRaw != null && sysRaw in 0..255 -> ((sysRaw * 100f) / 255f).toInt().coerceIn(5, 100)
                else -> null
            }
            runOnUiThread(Runnable {
                if (isDestroyed() || initial == null || brightnessTracking) return@Runnable
                activeLight = light
                val clamped = initial.coerceIn(5, 100)
                lastApplied = clamped
                brightnessKnown = true
                seek.progress = clamped
                tv.text = brightnessLabel(clamped)
                seek.isEnabled = true
            })
        }
    }

    fun applyNightDriveDim() {
        if (nightDriveSavedDay != null) return
        deviceWorker.execute {
            val day = sysVarAdapter.readInt(context, "COM.SZCHOICEWAY_BRIGHTNESS_SETTINGS")
            val night = sysVarAdapter.readInt(context, "KSW_SETTINGS_DISPLAY_BRIGHTNESS_NIGHT")
            val system = runCatching {
                android.provider.Settings.System.getInt(context.contentResolver, android.provider.Settings.System.SCREEN_BRIGHTNESS)
            }.getOrNull()
            nightDriveSavedDay = day
            nightDriveSavedNight = night
            nightDriveSavedSystem = system
            val dimDay = ((day ?: 68) / 4).coerceIn(5, 30)
            val dimNight = ((night ?: 60) / 4).coerceIn(5, 30)
            applyBacklightValues(dimDay, dimNight)
        }
    }

    fun restoreNightDriveBrightness() {
        val day = nightDriveSavedDay ?: return
        val night = nightDriveSavedNight ?: day
        val system = nightDriveSavedSystem
        nightDriveSavedDay = null
        nightDriveSavedNight = null
        nightDriveSavedSystem = null
        deviceWorker.execute {
            if (system != null) {
                runCatching {
                    android.provider.Settings.System.putInt(
                        context.contentResolver, android.provider.Settings.System.SCREEN_BRIGHTNESS, system
                    )
                }
            }
            applyBacklightValues(day, night)
        }
    }

    fun applyBacklightValues(day: Int, night: Int) {
        val light = sysVarAdapter.readInt(context, "KSW_DATA_SMALL_LIGHT_ON")?.takeIf { it == 0 || it == 1 }
        val active = if (light == 0) day else night
        runCatching {
            android.provider.Settings.System.putInt(
                context.contentResolver, android.provider.Settings.System.SCREEN_BRIGHTNESS,
                (active * 255f / 100f).toInt().coerceIn(10, 255)
            )
        }
        runCatching {
            context.sendBroadcast(
                Intent("ZXW_ACTION_CHANGE_BRIGHTNESS_SYSTEM")
                    .putExtra("ZXW_ACTION_CHANGE_BRIGHTNESS_EXTRA", active)
            )
        }
        val key = when (light) {
            0 -> "COM.SZCHOICEWAY_BRIGHTNESS_SETTINGS"
            1 -> "KSW_SETTINGS_DISPLAY_BRIGHTNESS_NIGHT"
            else -> null
        }
        if (key != null && iEventServiceBridge.putSettingInt(key, active)) iEventServiceBridge.commitSetting()
        iEventServiceBridge.setBacklight(day, night)
    }

    fun startPreferredWifi() {
        if (::preferredWifi.isInitialized) preferredWifi.start()
    }

    fun stopPreferredWifi() {
        if (::preferredWifi.isInitialized) preferredWifi.stop()
    }

    fun closePreferredWifi() {
        if (::preferredWifi.isInitialized) preferredWifi.close()
    }

    fun connectPreferredWifi() {
        if (::preferredWifi.isInitialized) preferredWifi.connect()
    }

    fun preferredWifiStatus(): String = preferredWifiStatus

    fun updateWifiAdbLabel() {
        val v = views ?: return
        v.btnToggleWifiAdb.text = if (wifiAdbAdapter.isTcpEnabled()) "Wi-Fi ADB: Р’РљР›" else "Wi-Fi ADB: 5555"
    }

    private fun setupPreferredWifi(views: QuickControlsViews) {
        val wifiButton = views.btnPreferredWifi
        preferredWifi = PreferredWifiController(context) { status ->
            preferredWifiStatus = status
            wifiStatusConsumer(status)
            wifiButton.text = "Wi-Fi -> iPhone 16 pro - $status"
        }
        wifiButton.setOnClickListener {
            if (preferredWifiStatus == "РџРѕРґРєР»СЋС‡РµРЅ" || preferredWifiStatus == "РЈР¶Рµ РїРѕРґРєР»СЋС‡РµРЅ" || preferredWifiStatus == "Р’РєР»СЋС‡Р°СЋ Wi-Fi" || preferredWifiStatus == "Wi-Fi РѕС‚РєР»СЋС‡РµРЅ") {
                runCatching { context.startActivity(Intent(android.provider.Settings.ACTION_WIFI_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            } else preferredWifi.connect()
        }
        wifiButton.setOnLongClickListener {
            runCatching { context.startActivity(Intent(android.provider.Settings.ACTION_WIFI_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            true
        }
    }

    private fun setupButtons(views: QuickControlsViews) {
        views.btnCloseQuickControls.setOnClickListener { dispatch(CockpitCommand.ClosePanels) }
        views.btnNormalDisplay.isSelected = true
        views.btnNormalDisplay.setOnClickListener { dispatch(CockpitCommand.ClosePanels) }
        views.btnQuickScreenOff.setOnClickListener { dispatch(CockpitCommand.ScreenOff) }
        views.btnQuickHeadUnitSettings.setOnClickListener {
            dispatch(CockpitCommand.OpenApp("com.szchoiceway.settings", Destination.Fullscreen))
        }
        views.btnNightDrive.setOnClickListener { showNightDrive() }
        views.btnOpenAllSettings.setOnClickListener { v ->
            updateDiagnosticsView()
            openAllSettings(v)
        }
    }

    private fun setupBrightness(views: QuickControlsViews) {
        val seek = views.seekQuickBrightness
        val tv = views.tvQuickBrightnessVal
        tv.text = "-"
        seek.isEnabled = false
        seek.max = 100
        refreshQuickBrightness()
        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            val commit = Runnable {
                val value = seek.progress.coerceIn(5, 100)
                if (!brightnessKnown || value == lastApplied) return@Runnable
                deviceWorker.execute {
                    val sysValue = ((value * 255f) / 100f).toInt().coerceIn(10, 255)
                    val sysOk = runCatching {
                        android.provider.Settings.System.putInt(
                            context.contentResolver,
                            android.provider.Settings.System.SCREEN_BRIGHTNESS,
                            sysValue
                        )
                    }.getOrDefault(false)
                    runCatching {
                        context.sendBroadcast(
                            Intent("ZXW_ACTION_CHANGE_BRIGHTNESS_SYSTEM")
                                .putExtra("ZXW_ACTION_CHANGE_BRIGHTNESS_EXTRA", value)
                        )
                    }
                    val light = sysVarAdapter.readInt(context, "KSW_DATA_SMALL_LIGHT_ON")?.takeIf { it == 0 || it == 1 }
                    val curDay = sysVarAdapter.readInt(context, "COM.SZCHOICEWAY_BRIGHTNESS_SETTINGS")
                    val curNight = sysVarAdapter.readInt(context, "KSW_SETTINGS_DISPLAY_BRIGHTNESS_NIGHT")
                    val nextDay = if (light == 0) value else curDay
                    val nextNight = if (light == 1) value else curNight
                    val key = when (light) { 0 -> "COM.SZCHOICEWAY_BRIGHTNESS_SETTINGS"; 1 -> "KSW_SETTINGS_DISPLAY_BRIGHTNESS_NIGHT"; else -> null }
                    val sysVarOk = key?.let { iEventServiceBridge.putSettingInt(it, value) } == true
                    if (sysVarOk) iEventServiceBridge.commitSetting()
                    val mcuOk = light != null && nextDay != null && nextNight != null && iEventServiceBridge.setBacklight(nextDay, nextNight)
                    val ok = sysOk || sysVarOk || mcuOk
                    runOnUiThread(Runnable {
                        if (isDestroyed()) return@Runnable
                        if (ok) lastApplied = value
                        else if (seek.progress == value) {
                            seek.progress = lastApplied
                            tv.text = brightnessLabel(lastApplied)
                            Toast.makeText(context, "Р“РЈ РЅРµ РїСЂРёРЅСЏР»Рѕ СЏСЂРєРѕСЃС‚СЊ", Toast.LENGTH_SHORT).show()
                        }
                    })
                }
            }.also { brightnessCommit = it }
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                val clamped = progress.coerceIn(5, 100)
                if (fromUser && clamped != progress && sb != null) sb.progress = clamped
                tv.text = brightnessLabel(clamped)
                if (fromUser) {
                    uiScheduler.remove(commit)
                    uiScheduler.postDelayed(commit, 120L)
                }
            }
            override fun onStartTrackingTouch(sb: SeekBar?) { brightnessTracking = true }
            override fun onStopTrackingTouch(sb: SeekBar?) {
                brightnessTracking = false
                uiScheduler.remove(commit)
                commit.run()
            }
        })
    }

    private fun setupWifiAdbToggle(views: QuickControlsViews) {
        views.btnToggleWifiAdb.setOnClickListener {
            views.btnToggleWifiAdb.isEnabled = false
            runCatching {
                bgExecutor.execute {
                    val res = if (wifiAdbAdapter.isTcpEnabled()) wifiAdbAdapter.disableTcp() else wifiAdbAdapter.enableTcp5555()
                    runOnUiThread(Runnable {
                        if (isDestroyed()) return@Runnable
                        views.btnToggleWifiAdb.isEnabled = true
                        val msg = res.getOrElse { "РћС€РёР±РєР° ADB: ${it.message}" }
                        Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                        updateWifiAdbLabel()
                        updateDiagnosticsView()
                    })
                }
            }.onFailure {
                views.btnToggleWifiAdb.isEnabled = true
            }
        }
        updateWifiAdbLabel()
    }

    override fun stop() {
        brightnessCommit?.let { uiScheduler.remove(it) }
    }

    override fun release() {
        brightnessCommit?.let { uiScheduler.remove(it) }
        brightnessCommit = null
        bgExecutor.shutdownNow()
    }

    private fun brightnessLabel(value: Int): String = QuickControlsDefaults.brightnessLabel(activeLight, value)
}


