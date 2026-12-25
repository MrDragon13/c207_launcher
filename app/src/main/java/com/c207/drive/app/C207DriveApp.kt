package com.c207.drive.app

import android.app.Application
import com.c207.drive.journal.BoardJournalOwner
import com.c207.drive.system.DebugDiagnosticsOwner
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject

@HiltAndroidApp
class C207DriveApp : Application() {
    @Inject lateinit var boardJournalOwner: javax.inject.Provider<BoardJournalOwner>
    @Inject lateinit var debugDiagnosticsOwner: DebugDiagnosticsOwner

    override fun onCreate() {
        super.onCreate()
        val users = getSystemService(android.os.UserManager::class.java)
        if (users.isUserUnlocked) {
            boardJournalOwner.get().start()
        } else {
            val receiver = object : android.content.BroadcastReceiver() {
                override fun onReceive(context: android.content.Context, intent: android.content.Intent) {
                    if (users.isUserUnlocked) startOnce()
                }

                fun startOnce() {
                    if (started) return
                    started = true
                    unregisterReceiver(this)
                    boardJournalOwner.get().start()
                }

                private var started = false
            }
            registerReceiver(receiver, android.content.IntentFilter(android.content.Intent.ACTION_USER_UNLOCKED), RECEIVER_NOT_EXPORTED)
            if (users.isUserUnlocked) receiver.startOnce()
        }
    }
}
