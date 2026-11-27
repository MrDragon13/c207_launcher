package com.c207.drive.shell.v3

enum class ContextSlotKind {
    EMPTY,
    MEDIA,
    MEDIA_RETURN,
    VOLUME,
    VERIFIED_VEHICLE_ALERT,
    USER_PANEL,
    SCENE_TRANSITION,
    OEM_SUSPENDED
}

data class ContextSlotState(
    val kind: ContextSlotKind,
    val title: String = "",
    val subtitle: String = "",
    val alertId: String? = null
)

/**
 * Pure arbitration policy for the fixed center Context Slot in the v3 Adaptive Dock.
 * Guarantees no duplicate media controls when music zone is visible and strict OEM priority.
 */
object AdaptiveSurfacePolicy {
    fun select(state: ShellStateV3): ContextSlotState = when {
        state.oemCameraActive -> ContextSlotState(ContextSlotKind.OEM_SUSPENDED)
        state.verifiedVehicleAlert != null -> ContextSlotState(
            kind = ContextSlotKind.VERIFIED_VEHICLE_ALERT,
            title = state.verifiedVehicleAlert.title,
            subtitle = state.verifiedVehicleAlert.subtitle,
            alertId = state.verifiedVehicleAlert.id
        )
        state.systemCallActive -> ContextSlotState(ContextSlotKind.EMPTY)
        state.isUserPanelOpen -> ContextSlotState(ContextSlotKind.USER_PANEL)
        state.isSceneTransitionActive -> ContextSlotState(
            kind = ContextSlotKind.SCENE_TRANSITION,
            title = "Применяю сцену...",
            subtitle = state.selectedSceneId
        )
        state.volumeAdjusting -> ContextSlotState(
            kind = ContextSlotKind.VOLUME,
            title = "Громкость"
        )
        state.musicZoneVisibility == ObservedVisibility.VISIBLE -> ContextSlotState(ContextSlotKind.EMPTY)
        state.playingYandexMusic && state.musicZoneVisibility == ObservedVisibility.HIDDEN -> ContextSlotState(
            kind = ContextSlotKind.MEDIA,
            title = state.mediaTitle.ifBlank { "Яндекс Музыка" },
            subtitle = state.mediaArtist
        )
        state.playingYandexMusic && state.musicZoneVisibility == ObservedVisibility.UNKNOWN -> ContextSlotState(
            kind = ContextSlotKind.MEDIA_RETURN,
            title = "Вернуть музыку",
            subtitle = state.mediaTitle
        )
        else -> ContextSlotState(ContextSlotKind.EMPTY)
    }
}

/**
 * Anti-flapping hysteresis filter for observed task visibility.
 * Requires sustained visibility change for [holdMs] (default 220ms) before switching state.
 */
class VisibilityHysteresis(
    private val holdMs: Long = 220L,
    initial: ObservedVisibility = ObservedVisibility.UNKNOWN
) {
    private var stable: ObservedVisibility = initial
    private var candidate: ObservedVisibility = initial
    private var candidateSinceMs: Long = 0L

    fun update(observed: ObservedVisibility, nowMs: Long): ObservedVisibility {
        if (observed == stable) {
            candidate = observed
            candidateSinceMs = nowMs
            return stable
        }
        if (observed != candidate) {
            candidate = observed
            candidateSinceMs = nowMs
            return stable
        }
        if (nowMs - candidateSinceMs >= holdMs) {
            stable = candidate
        }
        return stable
    }

    fun forceImmediate(observed: ObservedVisibility, nowMs: Long): ObservedVisibility {
        stable = observed
        candidate = observed
        candidateSinceMs = nowMs
        return stable
    }

    fun current(): ObservedVisibility = stable
}
