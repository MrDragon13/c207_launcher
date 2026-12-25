package com.c207.drive.app

import android.app.Application
import dagger.hilt.android.HiltAndroidApp

@HiltAndroidApp
class C207DriveApp : Application() {
    // Preserve Part 1 app-level diagnostics owner (survives Activity recreate).
    val debugDiagnosticsOwner: com.c207.drive.system.DebugDiagnosticsOwner by lazy {
        com.c207.drive.system.DebugDiagnosticsOwner()
    }
}
