package com.c207.drive.boot

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Bundle
import android.os.UserManager
import androidx.core.content.ContextCompat
import com.c207.drive.MainActivity
import com.c207.drive.R

/**
 * Locked-boot HOME entry point. Shows only a neutral splash until the user is
 * unlocked, then hands off to [MainActivity]. It must never touch
 * credential-protected storage (settings, database, files).
 */
class BootHomeActivity : Activity() {
    private var handoff: BootHomeHandoff? = null
    private var receiverRegistered = false
    private val unlockReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            handoff?.handOffIfUnlocked()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_boot_home)
        val userManager = getSystemService(UserManager::class.java)
        val h = BootHomeHandoff(
            isUserUnlocked = { userManager?.isUserUnlocked == true },
            launchMain = {
                startActivity(
                    Intent(this, MainActivity::class.java).addFlags(
                        Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    )
                )
                finish()
                overridePendingTransition(0, 0)
            }
        )
        handoff = h
        if (!h.handOffIfUnlocked()) {
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_USER_UNLOCKED)
                addAction(Intent.ACTION_USER_PRESENT)
            }
            ContextCompat.registerReceiver(this, unlockReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
            receiverRegistered = true
        }
    }

    override fun onResume() {
        super.onResume()
        handoff?.handOffIfUnlocked()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handoff?.handOffIfUnlocked()
    }

    override fun onDestroy() {
        if (receiverRegistered) {
            runCatching { unregisterReceiver(unlockReceiver) }
            receiverRegistered = false
        }
        super.onDestroy()
    }
}
