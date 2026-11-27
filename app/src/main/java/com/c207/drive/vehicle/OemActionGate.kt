package com.c207.drive.vehicle

import android.content.Context
import android.content.Intent

data class OemActionResult(
    val action: String,
    val success: Boolean,
    val error: String? = null
)

class OemActionGate(private val context: Context) {

    fun openComand(): OemActionResult {
        return runCatching {
            context.sendBroadcast(Intent(BroadcastSanitizer.ACTION_SWITCH_ORIGINACAR))
            OemActionResult("COMAND", true)
        }.getOrElse {
            OemActionResult("COMAND", false, it.message)
        }
    }

    fun triggerScreenOff(): OemActionResult {
        return runCatching {
            context.sendBroadcast(Intent(BroadcastSanitizer.ACTION_SHOW_BLACK_SCREEN))
            OemActionResult("SCREEN_OFF", true)
        }.getOrElse {
            OemActionResult("SCREEN_OFF", false, it.message)
        }
    }

    fun openCamera360(): OemActionResult = launchOemPackage("com.ivicar.avm", "CAMERA_360")

    fun openDsp(): OemActionResult = launchOemPackage("com.szchoiceway.dsp", "DSP")

    fun openZlink(): OemActionResult = launchOemPackage("com.zjinnova.zlink", "ZLINK")

    fun openZxwSettings(): OemActionResult {
        val intent = Intent(android.provider.Settings.ACTION_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(intent)
            OemActionResult("ANDROID_SETTINGS", true)
        }.getOrElse {
            OemActionResult("ANDROID_SETTINGS", false, it.message)
        }
    }

    fun launchFullPackage(packageName: String): OemActionResult = launchOemPackage(packageName, packageName)

    private fun launchOemPackage(packageName: String, label: String): OemActionResult {
        val intent = context.packageManager.getLaunchIntentForPackage(packageName)
            ?: return OemActionResult(label, false, "package_not_found:$packageName")
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching {
            context.startActivity(intent)
            OemActionResult(label, true)
        }.getOrElse {
            OemActionResult(label, false, it.message)
        }
    }
}
