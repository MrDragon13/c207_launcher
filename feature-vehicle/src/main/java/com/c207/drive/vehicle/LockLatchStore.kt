package com.c207.drive.vehicle

import android.content.Context
import com.c207.drive.core.model.CentralLockState

/** SharedPreferences-backed [LockLatchStore] ("c207_lock_latch": boot, state). */
class SharedPrefsLockLatchStore(context: Context) : LockLatchStore {
    private val prefs = context.getSharedPreferences("c207_lock_latch", Context.MODE_PRIVATE)

    override fun load(): LockLatchSnapshot? {
        val boot = prefs.getInt("boot", -1)
        if (boot < 0) return null
        val state = runCatching { CentralLockState.valueOf(prefs.getString("state", "") ?: "") }.getOrNull() ?: return null
        return LockLatchSnapshot(boot, state)
    }

    override fun save(snapshot: LockLatchSnapshot) {
        prefs.edit()
            .putInt("boot", snapshot.bootCount)
            .putString("state", snapshot.state.name)
            .apply()
    }
}
