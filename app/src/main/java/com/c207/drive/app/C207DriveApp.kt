package com.c207.drive.app

import android.app.Application
import com.c207.drive.journal.BoardJournalOwner
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject

@HiltAndroidApp
class C207DriveApp : Application() {
    @Inject lateinit var boardJournalOwner: BoardJournalOwner

    // Preserve Part 1 app-level diagnostics owner (survives Activity recreate).
    val debugDiagnosticsOwner: com.c207.drive.system.DebugDiagnosticsOwner by lazy {
        com.c207.drive.system.DebugDiagnosticsOwner()
    }

    override fun onCreate() {
        super.onCreate()
        boardJournalOwner.start()
    }
}
