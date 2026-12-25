package com.c207.drive.system

import android.content.Context
import android.net.Uri
import javax.inject.Inject

/**
 * Strictly read-only probe for content://com.szchoiceway.eventcenter.SysVarProvider/SysVar.
 * Never writes values — used to inspect firmware config, brightness, and bar auto-hide keys.
 */
class SysVarAdapter @Inject constructor() {
    private val SYSVAR_URI: Uri = Uri.parse("content://com.szchoiceway.eventcenter.SysVarProvider/SysVar")

    val INTERESTING_KEYS = listOf(
        "KSW_AGREEMENT_SELECT_INDEX",
        "KESAIWEI_RECORD_CAR_TYPE",
        "KESAIWEI_RECORD_IAP_VER",
        "Sys_StatusBar_NaviBar_Auto_Hide_Pkg_Class",
        "COM.SZCHOICEWAY_BRIGHTNESS_SETTINGS",
        "KSW_SETTINGS_DISPLAY_BRIGHTNESS_NIGHT",
        "KSW_DATA_SMALL_LIGHT_ON",
        "KESAIWEI_RECORD_PARK",
        "KESAIWEI_RECORD_BELT",
        "KSW_SHOW_AIR",
        "Sys_AppVersion"
    )

    fun readKey(context: Context, key: String): String? {
        return runCatching {
            context.contentResolver.query(
                SYSVAR_URI,
                arrayOf("keyname", "keyvalue"),
                "keyname=?",
                arrayOf(key),
                null
            )?.use { c ->
                if (c.moveToFirst()) c.getString(1) else null
            }
        }.getOrNull()
    }

    fun readInt(context: Context, key: String): Int? = readKey(context, key)?.trim()?.toIntOrNull()

    /** Null denotes an unavailable provider; an absent setting is the factory default. */
    fun canCaptureIndex(context: Context): Int? = runCatching {
        context.contentResolver.query(SYSVAR_URI, arrayOf("keyvalue"), "keyname=?",
            arrayOf("KSW_COLLECT_CAN_DATA_SWITCH_INDEX"), null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0)?.trim()?.toIntOrNull() else 0
        }
    }.getOrNull()

    fun dumpSnapshot(context: Context): String {
        val lines = INTERESTING_KEYS.map { key ->
            val v = readKey(context, key) ?: "<unavailable>"
            "$key=$v"
        }
        return lines.joinToString("\n")
    }
}
