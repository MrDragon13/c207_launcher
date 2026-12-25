package com.c207.drive.vehicle

import android.content.Context
import android.content.Intent

data class OemActionResult(
    val action: String,
    val success: Boolean,
    val error: String? = null
)

class OemActionGate(private val context: Context) {
    private val systemPropertyGet by lazy {
        runCatching {
            Class.forName("android.os.SystemProperties").getMethod("get", String::class.java)
        }.getOrNull()
    }

    private fun readSystemProperty(name: String): String? = runCatching {
        systemPropertyGet?.invoke(null, name) as? String
    }.getOrNull()

    fun bluetoothCallStatus(): Int? = readSystemProperty("sys.data.bt_status")?.toIntOrNull()

    fun accSleeping(): Boolean? =
        BroadcastSanitizer.accSleeping(readSystemProperty("zxw.sys.data.acc_state")?.toIntOrNull())

    fun originalDisplayActive(): Boolean? {
        val status = readSystemProperty("sys.interface.status")
        // ZXW MipiViewOriginal writes 2 after showing its window and 1 after removing it.
        return when (status) {
            "2" -> true
            "1" -> false
            else -> null
        }
    }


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
            // Verified in GT7HPro-CAR EventCenter.apk (EvtModel) -> EventService.backLightOff()
            // -> sendKSW_0x00_0x6CSwitch(false) + MipiModeUtil.startMode("MODE_RESTING").
            context.sendBroadcast(
                Intent("com.android.quicksetting.BROADCAST")
                    .setPackage("com.szchoiceway.eventcenter")
                    .putExtra("msg", "backlight")
            )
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
