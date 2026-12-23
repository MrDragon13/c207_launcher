package com.c207.drive.boot

/** One-shot handoff from the locked-boot splash to the full launcher. */
internal class BootHomeHandoff(
    private val isUserUnlocked: () -> Boolean,
    private val launchMain: () -> Unit
) {
    var handedOff: Boolean = false
        private set

    fun handOffIfUnlocked(): Boolean {
        if (handedOff || !isUserUnlocked()) return false
        handedOff = true
        launchMain()
        return true
    }
}
