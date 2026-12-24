package com.c207.drive.app

class C207DriveApp : android.app.Application() {
    val debugDiagnosticsOwner: com.c207.drive.system.DebugDiagnosticsOwner by lazy { com.c207.drive.system.DebugDiagnosticsOwner() }
}
