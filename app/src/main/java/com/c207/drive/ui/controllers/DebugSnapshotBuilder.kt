package com.c207.drive.ui.controllers

import org.json.JSONObject

object DebugSnapshotBuilder {
    fun buildJson(
        payload: DebugSnapshotPayload,
        debugStatus: String,
        debugPort: Int,
        recordEnabled: Boolean,
        recordPath: String?,
        recordLines: Int,
    ): String {
        val root = JSONObject()
            .put("ts", payload.ts)
            .put("speed_kmh", payload.speed?.toDouble())
            .put("rpm", payload.rpm?.toDouble())
            .put("gear", payload.gear)
            .put("coolant_c", payload.coolant?.toDouble())
            .put("oil_c", payload.oil?.toDouble())
            .put("fuel_pct", payload.fuel?.toDouble())
            .put("outside_c", payload.outside?.toDouble())
            .put("battery_v", payload.battery?.toDouble())
            .put("debug_status", debugStatus)
            .put("debug_port", debugPort)
            .put("record_enabled", recordEnabled)
            .put("record_path", recordPath)
            .put("record_lines", recordLines)
        return root.toString().replace(Regex("(\"(?:speed_kmh|rpm|coolant_c|oil_c|fuel_pct|outside_c|battery_v)\":(-?\\d+))(?![.\\d])"), "$1.0")
    }
}
