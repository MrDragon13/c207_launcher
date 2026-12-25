package com.c207.drive.app

import android.app.Application
import com.c207.drive.journal.BoardJournalOwner
import com.c207.drive.system.DebugDiagnosticsOwner
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject

@HiltAndroidApp
class C207DriveApp : Application() {
    @Inject lateinit var boardJournalOwner: BoardJournalOwner
    @Inject lateinit var debugDiagnosticsOwner: DebugDiagnosticsOwner

    override fun onCreate() {
        super.onCreate()
        boardJournalOwner.start()
    }
}
