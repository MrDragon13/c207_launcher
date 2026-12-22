package com.c207.drive.media

import com.c207.drive.MediaSessionMapper

/**
 * Pure state machine for waking background music through one acknowledged path.
 *
 * [start] sends a targeted play to [targetPackage] and waits for its session; when the
 * package is missing or the session does not arrive in time, [onTimeout] falls back to a
 * single global play and waits for any music session before giving up.
 */
internal class MediaWakePlanner(
    private val targetPackage: String = "ru.yandex.music",
    private val isSuccessPackage: (String) -> Boolean = MediaSessionMapper::isMusicPackage
) {
    enum class Action { SEND_TARGETED_PLAY, SEND_GLOBAL_PLAY }
    enum class Phase { IDLE, WAIT_TARGET_SESSION, WAIT_GLOBAL_SESSION }

    var phase: Phase = Phase.IDLE
        private set

    val isPending: Boolean
        get() = phase != Phase.IDLE

    fun start(targetInstalled: Boolean): List<Action> {
        if (isPending) return emptyList()
        return if (targetInstalled) {
            phase = Phase.WAIT_TARGET_SESSION
            listOf(Action.SEND_TARGETED_PLAY)
        } else {
            phase = Phase.WAIT_GLOBAL_SESSION
            listOf(Action.SEND_GLOBAL_PLAY)
        }
    }

    fun onSessionsChanged(packages: List<String>): List<Action> {
        when (phase) {
            Phase.WAIT_TARGET_SESSION -> if (targetPackage in packages) phase = Phase.IDLE
            Phase.WAIT_GLOBAL_SESSION -> if (packages.any(isSuccessPackage)) phase = Phase.IDLE
            Phase.IDLE -> Unit
        }
        return emptyList()
    }

    fun onTimeout(): List<Action> = when (phase) {
        Phase.WAIT_TARGET_SESSION -> {
            phase = Phase.WAIT_GLOBAL_SESSION
            listOf(Action.SEND_GLOBAL_PLAY)
        }
        Phase.WAIT_GLOBAL_SESSION -> {
            phase = Phase.IDLE
            emptyList()
        }
        Phase.IDLE -> emptyList()
    }

    fun cancel() {
        phase = Phase.IDLE
    }
}
