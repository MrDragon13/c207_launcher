package com.c207.drive.app

import android.app.Activity
import android.os.Handler
import com.c207.drive.core.model.VehicleState
import com.c207.drive.ui.shell.CockpitShellBinder
import com.c207.drive.vehicle.VehicleStatus
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal class CockpitClock(
    private val handler: Handler,
    private val started: () -> Boolean,
    private val vehicle: () -> VehicleState,
    private val speedMode: () -> Boolean,
    private val binder: () -> CockpitShellBinder,
    private val activity: Activity,
) : Runnable {
    private val format = SimpleDateFormat("HH:mm", Locale.US)
    private var badgeAt = 0L
    fun refresh() {
        handler.removeCallbacks(this)
        if (started()) handler.post(this)
    }

    override fun run() {
        if (!started()) return
        val time = format.format(Date())
        val status = VehicleStatus.from(vehicle())
        val display = if (speedMode()) status.speed?.let { "$it км/ч" } ?: "— км/ч" else time
        val shell = binder()
        shell.shellHost.updateClock(display, stale = speedMode() && status.speedStale)
        val now = android.os.SystemClock.elapsedRealtime()
        if (now >= badgeAt) {
            shell.shellHost.updateNetworkBadgeFromContext(activity)
            badgeAt = now + 10_000
        }
        shell.quickAndSettings.updateNightDrive(time, status.speed)
        handler.removeCallbacks(this)
        handler.postDelayed(this, 10_000L)
    }
}
