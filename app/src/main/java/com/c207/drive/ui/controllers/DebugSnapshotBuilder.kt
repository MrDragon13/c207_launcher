package com.c207.drive.ui.controllers

import org.json.JSONObject

object DebugSnapshotBuilder {
    fun buildJson(
        payload: DebugSnapshotPayload,
        debugStatus: String,
        debugPort: Int,
        recordEnabled: Boolean,
        recordPath: String?,
        recordLines: Long,
    ): String {
        val root = JSONObject()
        root.put("ts", payload.ts)
        root.put("speed_kmh", payload.speed.toDouble())
        root.put("rpm", payload.rpm.toDouble())
        root.put("gear", payload.gear)
        root.put("coolant_c", payload.coolant.toDouble())
        root.put("oil_c", payload.oil.toDouble())
        root.put("fuel_pct", payload.fuel.toDouble())
        root.put("outside_c", payload.outside.toDouble())
        root.put("battery_v", payload.battery.toDouble())
        root.put("debug_status", debugStatus)
        root.put("debug_port", debugPort)
        root.put("record_enabled", recordEnabled)
        root.put("record_path", recordPath ?: JSONObject.NULL)
        root.put("record_lines", recordLines)
        val json = root.toString()
        // org.json strips ".0" from whole-number doubles; keep one decimal for float fields.
        return json.replace(Regex("\"(speed_kmh|rpm|coolant_c|oil_c|fuel_pct|outside_c|battery_v)\":(-?\\d+)([,}])")) {
            "\"${it.groupValues[1]}\":${it.groupValues[2]}.0${it.groupValues[3]}"
        }
    }
}
