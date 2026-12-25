package com.c207.drive.vehicle

import com.c207.drive.core.model.CentralLockState

data class LockLatchSnapshot(val bootCount: Int, val state: CentralLockState)

interface LockLatchStore {
    fun load(): LockLatchSnapshot?
    fun save(snapshot: LockLatchSnapshot)
}

/**
 * Latches the central-lock state from CAN pulses so a process restart inside the
 * same boot does not show a stale UNLOCKED chip. A new boot or a new ACC session
 * starts from UNLOCKED, matching the owner's decision that the car is unlocked
 * when you get in.
 */
class CentralLockLatch(private val store: LockLatchStore? = null) {
    private var current: LockLatchSnapshot? = null

    fun onProcessStart(bootCount: Int): CentralLockState {
        val stored = store?.load()?.takeIf { it.bootCount == bootCount }
        val snapshot = stored ?: LockLatchSnapshot(bootCount, CentralLockState.UNLOCKED)
        current = snapshot
        if (stored == null) store?.save(snapshot)
        return snapshot.state
    }

    fun onPulse(command: RawCanC207Decoder.CentralLockCommand, bootCount: Int): CentralLockState {
        val next = if (command == RawCanC207Decoder.CentralLockCommand.LOCK) {
            CentralLockState.LOCKED
        } else {
            CentralLockState.UNLOCKED
        }
        val snapshot = LockLatchSnapshot(bootCount, next)
        current = snapshot
        store?.save(snapshot)
        return next
    }

    fun onAccSessionReset(bootCount: Int): CentralLockState {
        val snapshot = LockLatchSnapshot(bootCount, CentralLockState.UNLOCKED)
        current = snapshot
        store?.save(snapshot)
        return CentralLockState.UNLOCKED
    }

    fun state(): CentralLockState = current?.state ?: CentralLockState.UNLOCKED
}
