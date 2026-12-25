package com.c207.drive.ui.controllers

import android.app.Activity
import android.content.Intent
import android.provider.Settings
import android.widget.Toast
import com.c207.drive.system.SysVarAdapter
import com.c207.drive.system.WifiAdbAdapter
import com.c207.drive.vehicle.IEventServiceBridge
import com.c207.drive.vehicle.OemActionGate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal class PlatformActionsController(
    private val activity: Activity,
    private val scope: CoroutineScope,
    private val oemGate: OemActionGate,
    private val sysVarAdapter: SysVarAdapter,
    private val wifiAdbAdapter: WifiAdbAdapter,
    private val iEventServiceBridge: IEventServiceBridge,
    private val quickControlsStateHolder: QuickControlsStateHolder? = null,
    private val preferredWifiController: com.c207.drive.system.PreferredWifiController? = null,
) {
    fun screenOff() {
        val res = oemGate.triggerScreenOff()
        if (!res.success) {
            showToast("Screen off failed")
        }
    }

    fun openHeadUnitSettings() {
        runCatching {
            activity.startActivity(activity.packageManager.getLaunchIntentForPackage("com.szchoiceway.settings"))
        }.onFailure {
            showToast("Settings app not found")
        }
    }

    fun openAllSettings() {
        runCatching { activity.startActivity(Intent(Settings.ACTION_SETTINGS)) }
    }

    fun dimForNightDrive() { applyBrightness(10) }

    fun toggleWifiAdb() {
        scope.launch(Dispatchers.IO) {
            val res = if (wifiAdbAdapter.isTcpEnabled()) wifiAdbAdapter.disableTcp() else wifiAdbAdapter.enableTcp5555()
            val enabled = wifiAdbAdapter.isTcpEnabled()
            quickControlsStateHolder?.update { it.copy(wifiAdbEnabled = enabled) }
            val msg = res.getOrElse { "ADB error: ${it.message}" }
            withContext(Dispatchers.Main) {
                showToast(msg, Toast.LENGTH_LONG)
            }
        }
    }

    fun connectPreferredWifi() {
        val controller = preferredWifiController
        if (controller != null) {
            controller.connect()
        } else {
            runCatching { activity.startActivity(Intent(Settings.ACTION_WIFI_SETTINGS)) }
                .onFailure { showToast("Настройки Wi-Fi недоступны") }
        }
    }

    private fun showToast(message: String, duration: Int = Toast.LENGTH_SHORT) {
        if (!activity.isDestroyed && !activity.isFinishing) {
            Toast.makeText(activity, message, duration).show()
        }
    }

    fun refreshQuickControlsState() {
        scope.launch(Dispatchers.IO) {
            val adb = runCatching { wifiAdbAdapter.isTcpEnabled() }.getOrDefault(false)
            val brightness = runCatching {
                val light = sysVarAdapter.readInt(activity, "KSW_DATA_SMALL_LIGHT_ON")?.takeIf { it == 0 || it == 1 }
                val key = when (light) {
                    0 -> "COM.SZCHOICEWAY_BRIGHTNESS_SETTINGS"
                    1 -> "KSW_SETTINGS_DISPLAY_BRIGHTNESS_NIGHT"
                    else -> "COM.SZCHOICEWAY_BRIGHTNESS_SETTINGS"
                }
                sysVarAdapter.readInt(activity, key)
            }.getOrNull() ?: 0
            quickControlsStateHolder?.update { it.copy(brightnessPercent = brightness.coerceIn(0, 100), wifiAdbEnabled = adb) }
        }
    }

    fun applyBrightness(value: Int) {
        val clamped = value.coerceIn(5, 100)
        quickControlsStateHolder?.update { it.copy(brightnessPercent = clamped) }
        scope.launch(Dispatchers.IO) {
            val sysValue = ((clamped * 255f) / 100f).toInt().coerceIn(10, 255)
            runCatching {
                Settings.System.putInt(activity.contentResolver, Settings.System.SCREEN_BRIGHTNESS, sysValue)
            }
            val light = sysVarAdapter.readInt(activity, "KSW_DATA_SMALL_LIGHT_ON")?.takeIf { it == 0 || it == 1 }
            val key = when (light) {
                0 -> "COM.SZCHOICEWAY_BRIGHTNESS_SETTINGS"
                1 -> "KSW_SETTINGS_DISPLAY_BRIGHTNESS_NIGHT"
                else -> null
            }
            if (key != null) {
                if (iEventServiceBridge.putSettingInt(key, clamped)) iEventServiceBridge.commitSetting()
            }
            val day = sysVarAdapter.readInt(activity, "COM.SZCHOICEWAY_BRIGHTNESS_SETTINGS") ?: clamped
            val night = sysVarAdapter.readInt(activity, "KSW_SETTINGS_DISPLAY_BRIGHTNESS_NIGHT") ?: clamped
            val nextDay = if (light == 0) clamped else day
            val nextNight = if (light == 1) clamped else night
            iEventServiceBridge.setBacklight(nextDay, nextNight)
        }
    }
}
