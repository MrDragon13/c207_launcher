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

    fun toggleWifiAdb(onFinished: (() -> Unit)? = null) {
        scope.launch(Dispatchers.IO) {
            val res = if (wifiAdbAdapter.isTcpEnabled()) wifiAdbAdapter.disableTcp() else wifiAdbAdapter.enableTcp5555()
            val enabled = wifiAdbAdapter.isTcpEnabled()
            quickControlsStateHolder?.update { it.copy(wifiAdbEnabled = enabled) }
            val msg = res.getOrElse { "ADB error: ${it.message}" }
            withContext(Dispatchers.Main) {
                showToast(msg, Toast.LENGTH_LONG)
                onFinished?.invoke()
            }
        }
    }

    fun connectPreferredWifi(connectedStatus: String? = null) {
        val isConnected = !connectedStatus.isNullOrBlank() &&
            (connectedStatus.contains("подкл", ignoreCase = true) ||
                connectedStatus.contains("connected", ignoreCase = true))
        if (isConnected) {
            runCatching { activity.startActivity(Intent(Settings.ACTION_WIFI_SETTINGS)) }
                .onFailure { showToast("Настройки Wi-Fi недоступны") }
            return
        }
        val controller = preferredWifiController
        if (controller != null) {
            controller.connect()
        } else {
            runCatching { activity.startActivity(Intent(Settings.ACTION_WIFI_SETTINGS)) }
                .onFailure { showToast("Настройки Wi-Fi недоступны") }
        }
    }

    private var savedNightDay: Int? = null
    private var savedNightNight: Int? = null
    private var savedNightSystem: Int? = null

    fun applyNightDriveDim() {
        if (savedNightDay != null) return
        scope.launch(Dispatchers.IO) {
            val day = sysVarAdapter.readInt(activity, "COM.SZCHOICEWAY_BRIGHTNESS_SETTINGS")
            val night = sysVarAdapter.readInt(activity, "KSW_SETTINGS_DISPLAY_BRIGHTNESS_NIGHT")
            val system = runCatching {
                Settings.System.getInt(activity.contentResolver, Settings.System.SCREEN_BRIGHTNESS)
            }.getOrNull()
            savedNightDay = day ?: 68
            savedNightNight = night ?: 60
            savedNightSystem = system
            val dimDay = ((day ?: 68) / 4).coerceIn(5, 30)
            val dimNight = ((night ?: 60) / 4).coerceIn(5, 30)
            applyBacklightPair(dimDay, dimNight)
        }
    }

    fun restoreNightDriveBrightness() {
        val day = savedNightDay ?: return
        val night = savedNightNight ?: day
        val system = savedNightSystem
        savedNightDay = null
        savedNightNight = null
        savedNightSystem = null
        scope.launch(Dispatchers.IO) {
            if (system != null) {
                runCatching {
                    Settings.System.putInt(activity.contentResolver, Settings.System.SCREEN_BRIGHTNESS, system)
                }
            }
            applyBacklightPair(day, night)
        }
    }

    private fun applyBacklightPair(day: Int, night: Int) {
        val light = sysVarAdapter.readInt(activity, "KSW_DATA_SMALL_LIGHT_ON")?.takeIf { it == 0 || it == 1 }
        val active = if (light == 0) day else night
        runCatching {
            Settings.System.putInt(
                activity.contentResolver,
                Settings.System.SCREEN_BRIGHTNESS,
                (active * 255f / 100f).toInt().coerceIn(10, 255)
            )
        }
        val key = when (light) {
            0 -> "COM.SZCHOICEWAY_BRIGHTNESS_SETTINGS"
            1 -> "KSW_SETTINGS_DISPLAY_BRIGHTNESS_NIGHT"
            else -> null
        }
        if (key != null && iEventServiceBridge.putSettingInt(key, active)) iEventServiceBridge.commitSetting()
        sendBrightnessBroadcast(active)
        iEventServiceBridge.setBacklight(day, night)
    }

    private fun sendBrightnessBroadcast(value: Int) {
        runCatching {
            activity.sendBroadcast(
                Intent("ZXW_ACTION_CHANGE_BRIGHTNESS_SYSTEM")
                    .putExtra("ZXW_ACTION_CHANGE_BRIGHTNESS_EXTRA", value)
            )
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
            sendBrightnessBroadcast(clamped)
            iEventServiceBridge.setBacklight(nextDay, nextNight)
        }
    }
}
