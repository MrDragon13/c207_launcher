package com.c207.drive.shell

import com.c207.drive.core.model.BuiltInProfiles
import com.c207.drive.core.model.ShellOverlay

data class ShellState(
    val activeOverlay: ShellOverlay = ShellOverlay.NONE,
    val activeProfileId: String = BuiltInProfiles.ID_CITY_70_30,
    val activeNavPackage: String = "ru.yandex.yandexnavi",
    val navFullscreen: Boolean = false,
    val oemCameraActive: Boolean = false
)

class CockpitCoordinator(initialState: ShellState = ShellState()) {
    var state: ShellState = initialState
        private set

    fun toggleOverlay(target: ShellOverlay): ShellState {
        if (state.oemCameraActive && target != ShellOverlay.NONE) {
            return state
        }
        val next = if (state.activeOverlay == target) ShellOverlay.NONE else target
        state = state.copy(activeOverlay = next)
        return state
    }

    fun openOverlay(target: ShellOverlay): ShellState {
        if (state.oemCameraActive && target != ShellOverlay.NONE) {
            return state
        }
        state = state.copy(activeOverlay = target)
        return state
    }

    fun closeOverlay(): ShellState {
        if (state.activeOverlay != ShellOverlay.NONE) {
            state = state.copy(activeOverlay = ShellOverlay.NONE)
        }
        return state
    }

    fun onBackPressed(): Boolean {
        if (state.activeOverlay != ShellOverlay.NONE) {
            state = state.copy(activeOverlay = ShellOverlay.NONE)
            return true
        }
        return false
    }

    fun selectProfile(profileId: String): ShellState {
        state = state.copy(activeProfileId = profileId)
        return state
    }

    fun selectNavPackage(pkg: String): ShellState {
        state = state.copy(activeNavPackage = pkg)
        return state
    }

    fun setNavFullscreen(fullscreen: Boolean): ShellState {
        state = state.copy(navFullscreen = fullscreen)
        return state
    }

    /**
     * Returns true only on a valid true -> false transition when OEM Camera 360 closes
     * so the workspace can safely restore.
     */
    fun onOemCameraChanged(active: Boolean): Boolean {
        val wasActive = state.oemCameraActive
        state = if (active) {
            state.copy(oemCameraActive = true, activeOverlay = ShellOverlay.NONE)
        } else {
            state.copy(oemCameraActive = false)
        }
        return wasActive && !active
    }
}
